package app.linkbox.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What goes along with the photos. */
data class PackOptions(val tags: Boolean = true, val collections: Boolean = true, val memo: Boolean = false)

data class PackResult(val uri: Uri, val media: Int, val skipped: Int)

/** A received pack, copied into the cache. [thumbs] match the file's media by position. */
class OpenedPack(val zip: File, val thumbs: List<File?>) {
    fun delete() { zip.parentFile?.deleteRecursively() }
}

/**
 * Photos (and links) for a friend who also has the app: a plain zip with the original files plus
 * [MANIFEST], which carries tags, collections and descriptions. Without the app it is still a zip of photos.
 */
class SharePack(private val context: Context, private val repo: LinkRepository) {

    /** [onlyCollection]: sharing one collection names just that one, not the others an item is in. */
    suspend fun create(
        media: List<MediaEntity>, links: List<LinkEntity>, title: String, onlyCollection: String?,
        options: PackOptions, onProgress: (Int) -> Unit,
    ): PackResult? = withContext(Dispatchers.IO) {
        fun cols(names: List<String>) = if (!options.collections) emptyList() else onlyCollection?.let { listOf(it) } ?: names
        // Only what can really be opened: the manifest is written first, so check before.
        val usable = media.filter { m -> runCatching { open(m).use { it.read() >= 0 } }.getOrDefault(false) }
        if (usable.isEmpty() && links.isEmpty()) return@withContext null
        val names = usable.mapIndexed { i, m -> "%03d_%s".format(i + 1, safeName(m.displayName, m.mime, m.isVideo)) }
        val file = LinkBoxFile(
            title = title,
            media = usable.mapIndexed { i, m ->
                ExportMedia(
                    uri = "", isVideo = m.isVideo, mime = m.mime, displayName = m.displayName, takenAt = m.takenAt,
                    memo = if (options.memo) m.memo else "", tags = if (options.tags) m.tagList else emptyList(),
                    aiDescription = m.aiDescription, collections = cols(repo.media.collectionNames(m.id)), file = names[i],
                )
            },
            links = links.map { l ->
                ExportLink(
                    url = l.url, title = l.title, description = l.description, imageUrl = l.imageUrl, siteName = l.siteName,
                    author = l.author, platform = l.platform, tags = if (options.tags) l.tagList else emptyList(),
                    keywords = l.keywords, summary = l.summary, summaryType = l.summaryType,
                    memo = if (options.memo) l.memo else "", collections = cols(repo.dao.collectionNamesForLink(l.id)),
                )
            },
        ).let { f ->
            f.copy(collections = (f.media.flatMap { it.collections } + f.links.flatMap { it.collections }).distinct().map {
                ExportCollection(it, repo.dao.getCollectionByName(it)?.description.orEmpty())
            })
        }
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        // Packs can be large: drop earlier ones once they have surely been sent.
        dir.listFiles()?.filter { it.name.startsWith(PREFIX) && System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        val out = File(dir, PREFIX + title.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(40).ifBlank { "사진" } + ".zip")
        try {
            ZipOutputStream(out.outputStream().buffered()).use { zip ->
                zip.setLevel(Deflater.BEST_SPEED)
                fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
                put(MANIFEST, repo.json.encodeToString(file).toByteArray())
                put("어디있더라로 여는 방법.txt", GUIDE.toByteArray())
                usable.forEachIndexed { i, m ->
                    m.thumbPath?.let { File(it) }?.takeIf { it.exists() }?.let { put(thumbName(i), it.readBytes()) }
                }
                zip.setLevel(Deflater.NO_COMPRESSION) // photos and videos are compressed already
                usable.forEachIndexed { i, m ->
                    onProgress(i)
                    zip.putNextEntry(ZipEntry(names[i]))
                    open(m).use { input -> input.copyChecked(zip, Long.MAX_VALUE) { ensureActive() } }
                    zip.closeEntry()
                }
            }
        } catch (e: Throwable) {
            out.delete()
            throw e
        }
        PackResult(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", out), usable.size, media.size - usable.size)
    }

    private fun open(m: MediaEntity): InputStream =
        context.contentResolver.openInputStream(Uri.parse(m.uri)) ?: throw IOException("cannot open")

    fun looksLikeZip(uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)?.use { it.read() == 'P'.code && it.read() == 'K'.code } ?: false
    }.getOrDefault(false)

    /** Copies the zip in (the sender's permission ends with the screen) and reads what is inside. null = not ours. */
    suspend fun open(uri: Uri): ImportPreview? = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, "incoming").apply { mkdirs() }
        root.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
        val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        val zip = File(dir, "pack.zip")
        val preview = runCatching {
            context.contentResolver.openInputStream(uri)!!.use { i ->
                zip.outputStream().use { o -> i.copyChecked(o, (root.usableSpace - RESERVE).coerceAtLeast(0)) { ensureActive() } }
            }
            ZipFile(zip).use { z ->
                fun small(name: String, max: Long): ByteArray? = z.getEntry(name)?.takeIf { it.size in 0..max }?.let { e ->
                    java.io.ByteArrayOutputStream().also { o -> z.getInputStream(e).use { it.copyChecked(o, max) {} } }.toByteArray()
                }
                val parsed = repo.json.decodeFromString<LinkBoxFile>(small(MANIFEST, 20L * 1024 * 1024)!!.toString(Charsets.UTF_8))
                val file = parsed.copy(
                    // Someone else's file: it may not lock collections or set reminders here.
                    collections = parsed.collections.map { it.copy(locked = false) },
                    links = parsed.links.map { it.copy(remindAt = null, favorite = false) },
                    media = parsed.media.filter { m ->
                        (m.mime.startsWith("image/") || m.mime.startsWith("video/")) && m.file?.let { z.getEntry(it) } != null
                    }.map { it.copy(uri = "", remindAt = null, favorite = false) },
                )
                val kept = parsed.media.withIndex().filter { (_, m) -> file.media.any { it.file == m.file } }
                val thumbs = kept.map { (i, _) ->
                    runCatching { small(thumbName(i), 5L * 1024 * 1024) }.getOrNull()?.let { b -> File(dir, "$i.jpg").apply { writeBytes(b) } }
                }
                if (file.media.isEmpty() && file.links.isEmpty()) null
                else {
                    val known = file.links.count { l -> repo.dao.getByUrl(app.linkbox.fetch.UrlUtils.normalize(l.url))?.let { it.deletedAt == null } == true }
                    ImportPreview(file, file.links.size - known, known, false, OpenedPack(zip, thumbs))
                }
            }
        }.getOrNull()
        if (preview == null) dir.deleteRecursively()
        preview
    }

    /** Saves [file] (as edited by the receiver). Photos go into this phone's gallery first. */
    suspend fun receive(pack: OpenedPack, file: LinkBoxFile, onProgress: (Int) -> Unit): ImportResult = withContext(Dispatchers.IO) {
        try {
            val base = repo.applyImport(file.copy(media = emptyList()))
            var added = 0; var existed = 0; var failed = 0
            ZipFile(pack.zip).use { z ->
                file.media.forEachIndexed { i, m ->
                    onProgress(i)
                    val r = runCatching {
                        val e = z.getEntry(m.file) ?: throw IOException("missing")
                        repo.media.receive(m, e.size) { out -> z.getInputStream(e).use { it.copyChecked(out, e.size) {} } }
                    }.getOrNull()
                    if (r == null) failed++ else {
                        if (r.second) existed++ else added++
                        val ids = m.collections.map { repo.createCollection(it) }.filter { it > 0 }
                        if (ids.isNotEmpty()) repo.media.addToCollections(listOf(r.first), ids)
                    }
                }
            }
            if (added > 0) { repo.media.enqueueAi(); repo.media.enqueueOcr() }
            base.copy(media = added, mediaExisting = existed, mediaFailed = failed)
        } finally {
            pack.delete()
        }
    }

    companion object {
        const val MANIFEST = "eodiitdeora.json"
        const val PREFIX = "어디있더라_"
        private const val RESERVE = 100L * 1024 * 1024
        private fun thumbName(i: Int) = "eodiitdeora/$i.jpg"

        /** A plain file name: names from other phones must not contain paths. */
        fun safeName(name: String, mime: String, isVideo: Boolean): String {
            val clean = name.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimStart('.').takeLast(80)
            if (clean.contains('.')) return clean
            val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (isVideo) "mp4" else "jpg"
            return clean.ifBlank { if (isVideo) "video" else "photo" } + "." + ext
        }
    }
}

private inline fun InputStream.copyChecked(out: OutputStream, max: Long, check: () -> Unit) {
    val buf = ByteArray(128 * 1024)
    var total = 0L
    while (true) {
        check()
        val n = read(buf)
        if (n < 0) return
        total += n
        if (total > max) throw IOException("too large")
        out.write(buf, 0, n)
    }
}

/** What the receiver changed before saving. Positions refer to the received file. */
data class ReceiveEdit(
    val skipMedia: Set<Int> = emptySet(),
    val skipLinks: Set<Int> = emptySet(),
    /** Incoming collection → name here; null = do not use it. Missing = as it is. */
    val collections: Map<String, String?> = emptyMap(),
    val addCollections: List<String> = emptyList(),
    val dropTags: Set<String> = emptySet(),
    val addTags: List<String> = emptyList(),
    val memo: Boolean = true,
) {
    fun apply(f: LinkBoxFile): LinkBoxFile {
        fun name(c: String): String? = if (c in collections) collections[c]?.trim()?.ifBlank { null } else c
        fun cols(own: List<String>) = (own.mapNotNull(::name) + addCollections).distinct()
        fun tags(own: List<String>) = (own.filter { it !in dropTags } + addTags).distinct()
        val media = f.media.filterIndexed { i, _ -> i !in skipMedia }
            .map { it.copy(collections = cols(it.collections), tags = tags(it.tags), memo = if (memo) it.memo else "") }
        val links = f.links.filterIndexed { i, _ -> i !in skipLinks }
            .map { it.copy(collections = cols(it.collections), tags = tags(it.tags), memo = if (memo) it.memo else "") }
        val used = (media.flatMap { it.collections } + links.flatMap { it.collections }).toSet()
        val named = f.collections.mapNotNull { c -> name(c.name)?.let { c.copy(name = it) } }.filter { it.name in used }.distinctBy { it.name }
        return f.copy(media = media, links = links, collections = named)
    }
}

private const val GUIDE = """이 zip 파일은 '어디있더라' 앱에서 보낸 사진·링크 묶음이에요.

앱이 있으면: 이 zip 파일을 '어디있더라'로 열거나 공유하세요. 태그와 모음까지 그대로 받거나 고쳐서 받을 수 있어요. (1.9.0 이상)
앱이 없으면: 압축을 풀면 사진과 동영상이 그대로 들어 있어요.
"""
