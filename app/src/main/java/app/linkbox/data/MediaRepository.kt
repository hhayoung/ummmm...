package app.linkbox.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.linkbox.fetch.MediaDescriber
import app.linkbox.fetch.PhotoTextReader
import app.linkbox.work.MediaAiWorker
import app.linkbox.work.MediaOcrWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class MediaAddResult(val ids: List<Long>, val added: Int, val existed: Int, val failed: Int)

/** Whether the app may open the originals of photos and videos. */
enum class MediaAccess { FULL, PARTIAL, NONE }

/**
 * Photos and videos. The originals stay in the phone's gallery; 어디있더라 stores where they are,
 * a small thumbnail, and what the user (and the on-device AI) wrote about them.
 */
class MediaRepository(
    private val context: Context,
    db: AppDatabase,
    private val prefs: Prefs,
) {
    val dao = db.mediaDao()
    val describer = MediaDescriber()
    /** Replaced in tests: ML Kit text recognition needs its native library. */
    var textReader: PhotoTextReader = app.linkbox.fetch.MlKitTextReader()
    /** Set by [LinkRepository]; reschedules the next reminder alarm. */
    internal var onRemindersChanged: suspend () -> Unit = {}
    private val cr: ContentResolver get() = context.contentResolver

    fun observe(q: MediaQuery): Flow<List<MediaEntity>> = dao.observe(q.toSql())
    fun observeOne(id: Long) = dao.observeOne(id)
    fun observeCount() = dao.observeCount()
    fun observeCollectionIds(id: Long) = dao.observeCollectionIds(id)
    suspend fun query(q: MediaQuery) = dao.query(q.toSql())
    suspend fun get(id: Long) = dao.get(id)
    suspend fun getMany(ids: List<Long>) = dao.getMany(ids)
    suspend fun inCollection(collectionId: Long) = dao.inCollection(collectionId)

    fun observeTags(): Flow<List<String>> = dao.observeAllTags().map { rows ->
        rows.flatMap { Tags.parse(it) }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }

    fun observeTagCounts(): Flow<List<Pair<String, Int>>> = dao.observeAllTags().map { tagCounts(it) }

    // ------------------------------------------------------------------ permission

    fun access(): MediaAccess {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 33 &&
                granted(Manifest.permission.READ_MEDIA_IMAGES) && granted(Manifest.permission.READ_MEDIA_VIDEO) -> MediaAccess.FULL
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
            Build.VERSION.SDK_INT in 33..33 &&
                (granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO)) -> MediaAccess.PARTIAL
            Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.FULL
            else -> MediaAccess.NONE
        }
    }

    // ------------------------------------------------------------------ add

    /**
     * Saves shared or picked photos/videos. Must run while the sender's temporary read grant is
     * still valid (i.e. right after the share), because the thumbnail is read from it.
     */
    suspend fun add(
        uris: List<Uri>,
        mimeHint: String? = null,
        collectionIds: Collection<Long> = emptyList(),
        tags: List<String> = emptyList(),
        memo: String = "",
        persistable: Boolean = false,
    ): MediaAddResult = withContext(Dispatchers.IO) {
        val ids = ArrayList<Long>()
        var added = 0
        var existed = 0
        var failed = 0
        for (src in uris.distinct()) {
            if (persistable) runCatching { cr.takePersistableUriPermission(src, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val r = runCatching { addOne(src, mimeHint, tags, memo) }.getOrNull()
            when {
                r == null -> failed++
                r.second -> { existed++; ids += r.first }
                else -> { added++; ids += r.first }
            }
        }
        if (collectionIds.isNotEmpty() && ids.isNotEmpty()) addToCollections(ids, collectionIds)
        if (added > 0) { enqueueAi(); enqueueOcr() }
        MediaAddResult(ids, added, existed, failed)
    }

    /** Returns (id, alreadySaved). */
    private suspend fun addOne(src: Uri, mimeHint: String?, tags: List<String>, memo: String): Pair<Long, Boolean>? {
        val reference = resolveReference(src)
        if (reference != null) {
            dao.getByUri(reference.toString())?.let { old ->
                val merged = old.copy(
                    tags = Tags.join(old.tagList + tags),
                    memo = old.memo.ifBlank { memo.trim() },
                    missing = false,
                    updatedAt = System.currentTimeMillis(),
                )
                if (merged != old) dao.update(merged)
                // Was in the trash: bring it back, and tell the user it was added.
                if (old.deletedAt != null) { restore(listOf(old.id)); return old.id to false }
                return old.id to true
            }
        }
        val info = readInfo(src, mimeHint)
        if (!info.mime.startsWith("image/") && !info.mime.startsWith("video/")) return null

        // Keep a reference when the gallery owns the file; otherwise keep our own copy.
        var stored = reference?.toString()
        var copied = false
        if (stored == null) {
            stored = copyIn(src, info) ?: return null
            copied = true
        }
        val thumb = makeThumb(src, info.isVideo) ?: if (copied) makeThumb(Uri.parse(stored), info.isVideo) else null
        val now = System.currentTimeMillis()
        val entity = MediaEntity(
            uri = stored,
            isVideo = info.isVideo,
            mime = info.mime,
            displayName = info.name,
            sizeBytes = info.size.takeIf { it > 0 || !copied } ?: Uri.parse(stored).path?.let { File(it).length() } ?: 0,
            width = thumb?.srcWidth?.takeIf { it > 0 } ?: info.width,
            height = thumb?.srcHeight?.takeIf { it > 0 } ?: info.height,
            durationMs = thumb?.durationMs?.takeIf { it > 0 } ?: info.durationMs,
            takenAt = info.takenAt ?: thumb?.takenAt ?: now,
            thumbPath = thumb?.path,
            aspect = thumb?.aspect ?: if (info.width > 0 && info.height > 0) info.width.toFloat() / info.height else 0f,
            copied = copied,
            aiStatus = if (prefs.aiSummary) MediaAi.PENDING else MediaAi.OFF,
            memo = memo.trim(),
            tags = Tags.join(tags),
            createdAt = now,
            updatedAt = now,
        )
        val id = dao.insert(entity)
        if (id <= 0) return dao.getByUri(stored)?.let { it.id to true }
        return id to false
    }

    /**
     * A photo from a friend's share pack: [write] puts the original into this phone's gallery, then it is
     * saved like any other. Returns (id, alreadyHere); the same file is not stored twice.
     */
    suspend fun receive(e: ExportMedia, size: Long, write: (java.io.OutputStream) -> Unit): Pair<Long, Boolean>? {
        val isVideo = e.mime.startsWith("video/")
        val name = SharePack.safeName(e.displayName, e.mime, isVideo)
        dao.findSameFile(e.displayName, size)?.takeIf { old ->
            // Its original may be gone from the gallery: then the received one is wanted.
            runCatching { cr.openInputStream(Uri.parse(old.uri))?.use { it.read() >= 0 } }.getOrNull() == true
        }?.let { old ->
            if (old.deletedAt != null) restore(listOf(old.id))
            val now = dao.get(old.id) ?: return null
            update(now.copy(tags = Tags.join(now.tagList + e.tags), memo = now.memo.ifBlank { e.memo.trim() }))
            return old.id to (old.deletedAt == null)
        }
        val r = if (Build.VERSION.SDK_INT >= 29) {
            val table = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val dir = if (isVideo) android.os.Environment.DIRECTORY_MOVIES else android.os.Environment.DIRECTORY_PICTURES
            val row = cr.insert(table, android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, e.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/어디있더라")
                if (e.takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, e.takenAt)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }) ?: return null
            try {
                (cr.openOutputStream(row) ?: throw java.io.IOException("no output")).use(write)
                cr.update(row, android.content.ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                val uri = android.content.ContentUris.withAppendedId(table, android.content.ContentUris.parseId(row))
                addOne(uri, e.mime, e.tags, e.memo) ?: throw java.io.IOException("not a photo")
            } catch (t: Throwable) {
                runCatching { cr.delete(row, null, null) }
                throw t
            }
        } else {
            // Writing to the gallery needs a storage permission before Android 10: keep a copy in the app.
            val dir = File(context.cacheDir, "incoming/" + UUID.randomUUID()).apply { mkdirs() }
            try {
                val f = File(dir, name).apply { outputStream().use(write) }
                addOne(Uri.fromFile(f), e.mime, e.tags, e.memo)
            } finally { dir.deleteRecursively() }
        } ?: return null
        dao.get(r.first)?.let { m ->
            update(
                m.copy(
                    displayName = e.displayName.ifBlank { m.displayName }, sizeBytes = size,
                    takenAt = e.takenAt.takeIf { it > 0 } ?: m.takenAt,
                    aiDescription = e.aiDescription, aiStatus = if (e.aiDescription.isNotBlank()) MediaAi.DONE else m.aiStatus,
                )
            )
        }
        return r
    }

    // ------------------------------------------------------------------ uri

    /**
     * The gallery (MediaStore) Uri behind a shared Uri, or null when there is none and the file
     * has to be copied. Samsung Gallery shares content://media/… directly; Google Photos wraps it.
     */
    fun resolveReference(uri: Uri): Uri? = resolveReference(uri) { u ->
        if (Build.VERSION.SDK_INT >= 29) runCatching { MediaStore.getMediaUri(context, u) }.getOrNull() else null
    }

    companion object {
        const val GOOGLE_PHOTOS = "com.google.android.apps.photos.contentprovider"
        const val MEDIA_DOCUMENTS = "com.android.providers.media.documents"

        fun resolveReference(uri: Uri, fromDocument: (Uri) -> Uri?): Uri? {
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
            return when (uri.authority) {
                MediaStore.AUTHORITY -> uri
                GOOGLE_PHOTOS -> uri.pathSegments.firstOrNull { it.startsWith("content://media/") }
                    ?.let { Uri.parse(it) }
                MEDIA_DOCUMENTS -> fromDocument(uri) ?: run {
                    // Document id is "image:123" / "video:45".
                    val parts = uri.lastPathSegment?.split(':') ?: return@run null
                    val id = parts.getOrNull(1)?.toLongOrNull() ?: return@run null
                    when (parts[0]) {
                        "image" -> Uri.parse("content://media/external/images/media/$id")
                        "video" -> Uri.parse("content://media/external/video/media/$id")
                        else -> null
                    }
                }
                else -> null
            }
        }

        private val VIDEO_DATE = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        private val EXIF_DATE = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

        fun parseVideoDate(s: String?): Long? = s?.takeIf { it.length >= 15 && !it.startsWith("1904") }
            ?.let { runCatching { synchronized(VIDEO_DATE) { VIDEO_DATE.parse(it.take(15))?.time } }.getOrNull() }

        fun parseExifDate(s: String?): Long? = s?.takeIf { it.length >= 19 && !it.startsWith("0000") }
            ?.let { runCatching { synchronized(EXIF_DATE) { EXIF_DATE.parse(it.take(19))?.time } }.getOrNull() }
    }

    /** A Uri other apps can open (FileProvider for copies). */
    fun shareUri(m: MediaEntity): Uri =
        if (m.copied) FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(Uri.parse(m.uri).path!!))
        else Uri.parse(m.uri)

    // ------------------------------------------------------------------ metadata

    private data class Info(
        val name: String, val mime: String, val size: Long, val width: Int, val height: Int,
        val durationMs: Long, val takenAt: Long?,
    ) {
        val isVideo get() = mime.startsWith("video/")
    }

    private fun readInfo(uri: Uri, mimeHint: String?): Info {
        var name = ""
        var size = 0L
        var width = 0
        var height = 0
        var duration = 0L
        var taken: Long? = null
        var mime = runCatching { cr.getType(uri) }.getOrNull()
        runCatching {
            cr.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    fun str(col: String) = c.getColumnIndex(col).takeIf { it >= 0 }?.let { c.getString(it) }
                    fun long(col: String) = c.getColumnIndex(col).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
                    name = str(OpenableColumns.DISPLAY_NAME) ?: ""
                    size = long(OpenableColumns.SIZE) ?: 0
                    width = long(MediaStore.MediaColumns.WIDTH)?.toInt() ?: 0
                    height = long(MediaStore.MediaColumns.HEIGHT)?.toInt() ?: 0
                    duration = long("duration") ?: 0
                    taken = long("datetaken")?.takeIf { it > 0 }
                        ?: long(MediaStore.MediaColumns.DATE_ADDED)?.takeIf { it > 0 }?.let { it * 1000 }
                    if (mime.isNullOrBlank()) mime = str(MediaStore.MediaColumns.MIME_TYPE)
                }
            }
        }
        if (mime.isNullOrBlank() || mime == "application/octet-stream") {
            val ext = MimeTypeMap.getFileExtensionFromUrl(name.ifBlank { uri.toString() }).lowercase()
            mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: mimeHint?.takeIf { !it.endsWith("/*") }
                ?: mimeHint?.replace("*", if (mimeHint.startsWith("video")) "mp4" else "jpeg") ?: ""
        }
        if (mime!!.startsWith("image/") && taken == null) {
            taken = runCatching {
                cr.openInputStream(uri)?.use { s ->
                    val exif = ExifInterface(s)
                    parseExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME))
                }
            }.getOrNull()
        }
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/') ?: ""
        return Info(name, mime!!, size, width, height, duration, taken)
    }

    private fun copyIn(src: Uri, info: Info): String? = runCatching {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(info.mime) ?: if (info.isVideo) "mp4" else "jpg"
        val dir = File(context.filesDir, "media").apply { mkdirs() }
        val out = File(dir, UUID.randomUUID().toString() + "." + ext)
        cr.openInputStream(src)?.use { input -> out.outputStream().use { input.copyTo(it) } } ?: return null
        if (out.length() == 0L) { out.delete(); return null }
        Uri.fromFile(out).toString()
    }.getOrNull()

    // ------------------------------------------------------------------ thumbnails

    private class Thumb(
        val path: String, val aspect: Float, val srcWidth: Int, val srcHeight: Int,
        val durationMs: Long = 0, val takenAt: Long? = null,
    )

    private fun makeThumb(uri: Uri, isVideo: Boolean): Thumb? {
        var srcW = 0
        var srcH = 0
        var duration = 0L
        var taken: Long? = null
        val bmp: Bitmap? = if (isVideo) {
            runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    if (uri.scheme == "file") mmr.setDataSource(uri.path) else mmr.setDataSource(context, uri)
                    val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    if (rot == 90 || rot == 270) { srcW = h; srcH = w } else { srcW = w; srcH = h }
                    duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                    taken = parseVideoDate(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
                    val at = if (duration > 2000) 1_000_000L else 0L
                    if (Build.VERSION.SDK_INT >= 27 && srcW > 0) {
                        val scale = THUMB / maxOf(srcW, srcH).toFloat()
                        if (scale < 1f) mmr.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (w * scale).toInt(), (h * scale).toInt())
                        else mmr.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } else mmr.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { mmr.release() }
                }
            }.getOrNull()
        } else {
            decodeImage(uri, THUMB) { w, h -> srcW = w; srcH = h }
        } ?: if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
            runCatching { cr.loadThumbnail(uri, Size(THUMB, THUMB), null) }.getOrNull()
        } else null
        bmp ?: return null
        val scaled = scaleDown(bmp, THUMB)
        val dir = File(context.filesDir, "media_thumbs").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".jpg")
        file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 84, it) }
        val aspect = scaled.width.toFloat() / scaled.height.coerceAtLeast(1)
        if (scaled !== bmp) bmp.recycle()
        scaled.recycle()
        return Thumb(file.absolutePath, aspect, srcW, srcH, duration, taken)
    }

    private fun decodeImage(uri: Uri, max: Int, onSize: (Int, Int) -> Unit): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) runCatching {
            // ImageDecoder applies the EXIF rotation.
            val source = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!)) else ImageDecoder.createSource(cr, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                onSize(w, h)
                val scale = max / maxOf(w, h).toFloat()
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()?.let { return it }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return null
            onSize(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return null
            val rotation = runCatching {
                cr.openInputStream(uri)?.use { input ->
                    when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                }
            }.getOrNull() ?: 0
            if (rotation == 0) bmp else {
                val m = android.graphics.Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also {
                    if (it !== bmp) bmp.recycle()
                    if (rotation == 90 || rotation == 270) onSize(bounds.outHeight, bounds.outWidth)
                }
            }
        }.getOrNull()
    }

    private fun scaleDown(b: Bitmap, max: Int): Bitmap {
        val scale = max / maxOf(b.width, b.height).toFloat()
        if (scale >= 1f) return b
        return Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true)
    }

    /** Makes a thumbnail for items that have none (restored from a backup). */
    suspend fun fillMissingThumb(m: MediaEntity): MediaEntity = withContext(Dispatchers.IO) {
        if (m.thumbPath != null && File(m.thumbPath).exists()) return@withContext m
        val t = makeThumb(Uri.parse(m.uri), m.isVideo) ?: return@withContext m
        val u = m.copy(thumbPath = t.path, aspect = t.aspect, missing = false)
        dao.update(u)
        u
    }

    // ------------------------------------------------------------------ originals

    /**
     * Re-checks whether the originals still exist. Only marks an item missing when the gallery
     * clearly says it is gone (not when we simply lack permission).
     */
    suspend fun refreshMissing(): Int = withContext(Dispatchers.IO) {
        if (access() == MediaAccess.NONE) return@withContext 0
        var changed = 0
        for (m in dao.all()) {
            val exists = exists(m) ?: continue
            if (exists == m.missing) {
                dao.update(m.copy(missing = !exists))
                changed++
            }
        }
        changed
    }

    /** true / false, or null when it cannot be told. */
    fun exists(m: MediaEntity): Boolean? {
        val uri = Uri.parse(m.uri)
        if (uri.scheme == "file") return File(uri.path ?: return false).exists()
        return try {
            cr.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 }
        } catch (e: SecurityException) {
            null
        } catch (e: Exception) {
            if (e is IllegalArgumentException) false else null
        }
    }

    // ------------------------------------------------------------------ edit

    suspend fun update(m: MediaEntity) = dao.update(m.copy(updatedAt = System.currentTimeMillis()))

    suspend fun setMemo(id: Long, memo: String) { dao.get(id)?.let { update(it.copy(memo = memo.trim())) } }
    suspend fun setTags(id: Long, tags: List<String>) { dao.get(id)?.let { update(it.copy(tags = Tags.join(tags))) } }
    suspend fun addTags(ids: List<Long>, tags: List<String>) {
        dao.getMany(ids).forEach { update(it.copy(tags = Tags.join(it.tagList + tags))) }
    }
    suspend fun toggleFavorite(id: Long) { dao.get(id)?.let { update(it.copy(favorite = !it.favorite)) } }

    /** Moves items to the trash. The originals in the gallery are never touched. */
    suspend fun delete(ids: List<Long>) {
        ids.chunked(500).forEach { dao.trash(it, System.currentTimeMillis()) }
        onRemindersChanged()
    }

    suspend fun restore(ids: List<Long>) {
        ids.chunked(500).forEach { dao.restore(it, System.currentTimeMillis()) }
        onRemindersChanged()
        enqueueAi(); enqueueOcr()
    }

    suspend fun setReminder(id: Long, at: Long?) {
        dao.setRemindAt(id, at)
        onRemindersChanged()
    }

    /** Removes items for good; the originals in the gallery are kept. */
    suspend fun purge(ids: List<Long>) = withContext(Dispatchers.IO) {
        ids.chunked(500).forEach { purgeChunk(it) }
    }

    private suspend fun purgeChunk(ids: List<Long>) {
        dao.getMany(ids).forEach { m ->
            m.thumbPath?.let { File(it).delete() }
            if (m.copied) Uri.parse(m.uri).path?.let { File(it).delete() }
        }
        dao.delete(ids)
    }

    suspend fun addToCollections(ids: List<Long>, collectionIds: Collection<Long>) {
        val now = System.currentTimeMillis()
        dao.insertRefs(collectionIds.flatMap { c -> ids.map { MediaCollectionRef(it, c, now) } })
    }

    suspend fun removeFromCollection(collectionId: Long, ids: List<Long>) = dao.removeRefs(collectionId, ids)

    suspend fun setCollections(id: Long, collectionIds: Set<Long>) {
        val current = dao.collectionIds(id).toSet()
        (current - collectionIds).forEach { dao.removeRefs(it, listOf(id)) }
        addToCollections(listOf(id), collectionIds - current)
    }

    suspend fun collectionNames(id: Long) = dao.collectionNames(id)

    // ------------------------------------------------------------------ text in photos

    fun enqueueOcr() {
        val req = OneTimeWorkRequestBuilder<MediaOcrWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork("media-ocr", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** At app start: photos saved before this feature existed, or left over from last time. */
    suspend fun resumeOcr() { if (dao.pendingOcr().isNotEmpty()) enqueueOcr() }

    /** The user allowed access to all photos: read again what was only read from a thumbnail. */
    suspend fun retryThumbOcr() {
        if (access() == MediaAccess.FULL && dao.resetOcr(listOf(MediaOcr.FROM_THUMB)) > 0) enqueueOcr()
    }

    suspend fun rereadAllText() {
        dao.resetOcr(listOf(MediaOcr.DONE, MediaOcr.FAILED, MediaOcr.FROM_THUMB))
        enqueueOcr()
    }

    /** Reads the text in photos that have not been read yet. Everything happens on the phone. */
    suspend fun readPendingText(isStopped: () -> Boolean) = withContext(Dispatchers.IO) {
        for (id in dao.pendingOcr()) {
            if (isStopped()) return@withContext
            val m = dao.get(id) ?: continue
            val original = decodeImage(Uri.parse(m.uri), OCR_SIZE) { _, _ -> }
            val bmp = original ?: m.thumbPath?.let { BitmapFactory.decodeFile(it) }
            val sized = bmp?.let { b -> scaleDown(b, OCR_SIZE).also { if (it !== b) b.recycle() } }
            val text = sized?.let { b -> textReader.read(b).also { b.recycle() } }
            when {
                text == null -> dao.setOcr(id, "", MediaOcr.FAILED)
                else -> dao.setOcr(id, text.trim().take(8000), if (original != null) MediaOcr.DONE else MediaOcr.FROM_THUMB)
            }
        }
    }

    // ------------------------------------------------------------------ AI

    fun enqueueAi() {
        val req = OneTimeWorkRequestBuilder<MediaAiWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork("media-ai", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Describes pending photos one by one. Returns false when the model is not available at all. */
    suspend fun describePending(isStopped: () -> Boolean): Boolean {
        for (m in dao.all()) {
            if (isStopped()) return true
            if (m.thumbPath == null) fillMissingThumb(m)
        }
        for (m0 in dao.pendingAi()) {
            if (isStopped()) return true
            if (!prefs.aiSummary) { dao.get(m0.id)?.let { dao.update(it.copy(aiStatus = MediaAi.OFF)) }; continue }
            val m = fillMissingThumb(m0)
            val bmp = m.thumbPath?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it) } }
            if (bmp == null) { dao.update(m.copy(aiStatus = MediaAi.FAILED)); continue }
            val r = describer.describe(bmp, m.isVideo)
            bmp.recycle()
            val fresh = dao.get(m.id) ?: continue
            when (r) {
                is MediaDescriber.Result.Text -> dao.update(fresh.copy(aiDescription = r.text, aiStatus = MediaAi.DONE))
                MediaDescriber.Result.Failed -> dao.update(fresh.copy(aiStatus = MediaAi.FAILED))
                is MediaDescriber.Result.NotReady -> {
                    if (r.permanent) {
                        dao.pendingAi().forEach { dao.update(it.copy(aiStatus = MediaAi.UNAVAILABLE)) }
                        return false
                    }
                    return true // try again on the next run
                }
            }
        }
        return true
    }

    /** Describe again (after the model became available, or from the viewer). */
    suspend fun redescribe(ids: List<Long>) {
        dao.getMany(ids).forEach { dao.update(it.copy(aiStatus = MediaAi.PENDING)) }
        enqueueAi()
    }

    suspend fun retryUnavailableAi() {
        val ids = dao.all().filter { it.aiStatus == MediaAi.UNAVAILABLE || it.aiStatus == MediaAi.OFF || it.aiStatus == MediaAi.FAILED }.map { it.id }
        if (ids.isNotEmpty()) redescribe(ids)
    }

    // ------------------------------------------------------------------ backup

    suspend fun toExport(): List<ExportMedia> = dao.all().map { m ->
        ExportMedia(
            uri = m.uri, isVideo = m.isVideo, mime = m.mime, displayName = m.displayName,
            takenAt = m.takenAt, remindAt = m.remindAt, memo = m.memo, tags = m.tagList, aiDescription = m.aiDescription,
            favorite = m.favorite, createdAt = m.createdAt, collections = dao.collectionNames(m.id),
        )
    }.filter { !it.uri.startsWith("file:") }

    /** Restores entries that point into this phone's gallery. Returns how many were new. */
    suspend fun importFromBackup(items: List<ExportMedia>, collectionId: suspend (String) -> Long): Int {
        var added = 0
        for (e in items) {
            if (!e.uri.startsWith("content://media/")) continue
            val existing = dao.getByUri(e.uri)
            if (existing?.deletedAt != null) restore(listOf(existing.id))
            val id = existing?.id ?: dao.insert(
                MediaEntity(
                    uri = e.uri, isVideo = e.isVideo, mime = e.mime, displayName = e.displayName,
                    takenAt = e.takenAt, memo = e.memo, tags = Tags.join(e.tags), aiDescription = e.aiDescription,
                    aiStatus = if (e.aiDescription.isNotBlank()) MediaAi.DONE else MediaAi.PENDING,
                    favorite = e.favorite, createdAt = e.createdAt,
                    remindAt = e.remindAt?.takeIf { it > System.currentTimeMillis() },
                )
            ).also { if (it > 0) added++ }
            if (id <= 0) continue
            val cols = e.collections.map { collectionId(it) }.filter { it > 0 }
            if (cols.isNotEmpty()) addToCollections(listOf(id), cols)
        }
        if (added > 0) { enqueueAi(); enqueueOcr() }
        return added
    }

    fun close() { describer.close(); textReader.close() }
}

private const val THUMB = 640
/** Long side used for reading text: small print stays legible without using much memory. */
private const val OCR_SIZE = 2400
