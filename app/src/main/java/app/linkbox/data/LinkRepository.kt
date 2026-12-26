package app.linkbox.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.linkbox.fetch.LinkSummarizer
import app.linkbox.fetch.MetadataFetcher
import app.linkbox.fetch.UrlUtils
import app.linkbox.widget.WidgetUpdater
import app.linkbox.work.CheckWorker
import app.linkbox.work.FetchWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** [restored]: it was in the trash and came back. [hidden]: it already sits in a locked collection. */
data class AddResult(val linkId: Long, val existed: Boolean, val restored: Boolean = false, val hidden: Boolean = false)

class LinkRepository(
    private val context: Context,
    db: AppDatabase,
    private val appScope: CoroutineScope,
) {
    val dao = db.dao()
    val prefs = Prefs(context)
    val media = MediaRepository(context, db, prefs)
    val lock = AppLock()
    val packs = SharePack(context, this)
    val reminders = Reminders(context, dao, media.dao)
    init { media.onRemindersChanged = { reminders.sync() } }
    private val _ui = kotlinx.coroutines.flow.MutableStateFlow(UiSettings(prefs.fontScale, prefs.themeMode, Accent.of(prefs.accent)))
    val uiSettings: kotlinx.coroutines.flow.StateFlow<UiSettings> = _ui

    fun setFontScale(v: Float) {
        prefs.fontScale = v; _ui.value = _ui.value.copy(fontScale = v); widgets.requestUpdate()
    }

    /** Sets the accent; also swaps the app icon when the user chose so. Returns true if the icon changed. */
    fun setAccent(a: Accent): Boolean {
        prefs.accent = a.key; _ui.value = _ui.value.copy(accent = a); widgets.requestUpdate()
        return if (prefs.iconFollowsAccent) runCatching { AppIcon.set(context, a) }.getOrDefault(false) else false
    }

    /** Returns true if the icon changed. */
    fun setIconFollowsAccent(on: Boolean): Boolean {
        prefs.iconFollowsAccent = on
        return runCatching { AppIcon.set(context, if (on) _ui.value.accent else Accent.MINT) }.getOrDefault(false)
    }

    fun setThemeMode(v: Int) {
        prefs.themeMode = v; _ui.value = _ui.value.copy(themeMode = v); widgets.requestUpdate()
    }
    val fetcher = MetadataFetcher()
    val summarizer = LinkSummarizer(context)
    private val widgets = WidgetUpdater(context, appScope)
    private val work get() = WorkManager.getInstance(context)

    val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = false
        explicitNulls = false
    }

    // ------------------------------------------------------------------ observe

    fun observeLinks(q: LinkQuery): Flow<List<LinkEntity>> = dao.observeLinks(q.toSql())
    fun observeLink(id: Long) = dao.observeLink(id)
    fun observeCollections() = dao.observeCollections()
    fun observeCollection(id: Long) = dao.observeCollection(id)

    /** Up to four cover images (local thumbnail path or remote URL) per collection. */
    fun observeCollectionCovers(): Flow<Map<Long, List<String>>> = dao.observeCoverRows().map { rows ->
        rows.groupBy { it.collectionId }.mapValues { (_, list) ->
            list.mapNotNull { r -> r.thumbPath?.takeIf { File(it).exists() } ?: r.imageUrl }.take(4)
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.IO)
    fun observeCollectionIdsForLink(id: Long) = dao.observeCollectionIdsForLink(id)
    fun observePlatformCounts() = dao.observePlatformCounts()
    fun observeCount() = dao.observeCount()
    fun observeDeadCount() = dao.observeDeadCount()

    /** All user tags ordered by how often they are used. */
    fun observeTags(): Flow<List<String>> = dao.observeAllTags().map { rows ->
        rows.flatMap { Tags.parse(it) }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key }
    }

    /** Tags with how many links use them, most used first. */
    fun observeTagCounts(): Flow<List<Pair<String, Int>>> = dao.observeAllTags().map { rows -> tagCounts(rows) }

    suspend fun getLink(id: Long) = dao.getLink(id)
    suspend fun queryLinks(q: LinkQuery) = dao.queryLinks(q.toSql())

    // ------------------------------------------------------------------ add

    /** Saves every URL found in shared text. */
    suspend fun addFromText(text: String, subject: String? = null): List<AddResult> {
        val urls = UrlUtils.extractUrls(text)
        if (urls.isEmpty()) return emptyList()
        val hintTitle = if (urls.size == 1) {
            subject?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("http") }
                ?: UrlUtils.textWithoutUrls(text).takeIf { it.length in 2..200 }
        } else null
        return urls.map { addUrl(it, hintTitle) }
    }

    suspend fun addUrl(rawUrl: String, hintTitle: String? = null): AddResult {
        val url = UrlUtils.normalize(rawUrl)
        // Saved a moment ago (the same share delivered twice) still counts as new.
        val now = System.currentTimeMillis()
        dao.getByUrl(url)?.let {
            val hidden = dao.observeIsHidden(it.id).first()
            if (it.deletedAt != null) {
                dao.updateLink(it.copy(createdAt = now, updatedAt = now))
                restore(listOf(it.id))
                return AddResult(it.id, existed = false, restored = true, hidden = hidden)
            }
            return AddResult(it.id, existed = now - it.createdAt > 15_000, hidden = hidden)
        }
        val id = dao.insertLink(
            LinkEntity(
                url = url,
                title = hintTitle ?: "",
                platform = Platform.fromUrl(url).name,
                fetchStatus = FetchStatus.PENDING,
                createdAt = now,
                updatedAt = now,
            )
        )
        if (id <= 0) return AddResult(dao.getByUrl(url)?.id ?: -1, true)
        enqueueFetch(id)
        widgets.requestUpdate()
        return AddResult(id, false)
    }

    // ------------------------------------------------------------------ fetching

    fun enqueueFetch(id: Long) {
        val req = OneTimeWorkRequestBuilder<FetchWorker>()
            .setInputData(workDataOf(FetchWorker.KEY_ID to id))
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork("fetch-$id", ExistingWorkPolicy.REPLACE, req)
    }

    suspend fun refetch(id: Long) {
        dao.getLink(id)?.let { dao.updateLink(it.copy(fetchStatus = FetchStatus.PENDING)) }
        enqueueFetch(id)
    }

    suspend fun refetchMany(ids: List<Long>): Int {
        ids.forEach { refetch(it) }
        return ids.size
    }

    suspend fun retryFailed(): Int = refetchMany(dao.idsWithFetchStatus(FetchStatus.FAILED))
    suspend fun refetchAll(): Int = refetchMany(dao.allIds())

    /** Called by [FetchWorker]. Throws IOException on network problems so the worker can retry. */
    suspend fun performFetch(id: Long) {
        val before = dao.getLink(id)?.takeIf { it.deletedAt == null } ?: return
        val meta = fetcher.fetch(before.url)
        // Read again: memo, tags, a reminder or the trash may have changed while the page loaded.
        val link = dao.getLink(id) ?: return

        val resolved = UrlUtils.normalize(meta.finalUrl)
        val newUrl = if (resolved != link.url && dao.getByUrl(resolved) == null && looksCanonical(link.url, resolved)
        ) resolved else link.url
        val platform = Platform.fromUrl(newUrl)

        var updated = link.copy(
            url = newUrl,
            platform = platform.name,
            title = when {
                link.titleEdited -> link.title
                !meta.title.isNullOrBlank() -> meta.title.take(300)
                link.title.isNotBlank() -> link.title
                else -> UrlUtils.fallbackTitle(newUrl)
            },
            description = meta.description?.take(5000) ?: link.description,
            imageUrl = meta.imageUrl ?: link.imageUrl,
            siteName = meta.siteName ?: link.siteName.ifBlank { platform.label.takeIf { platform != Platform.WEB } ?: "" },
            author = meta.author ?: link.author,
            keywords = meta.keywords.joinToString(" ").take(2000),
            contentText = meta.contentText ?: link.contentText,
            fetchStatus = FetchStatus.OK,
            linkStatus = LinkStatus.ALIVE,
            deadStrikes = 0,
            lastCheckedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        dao.updateLink(updated)
        widgets.requestUpdate()

        // Thumbnail (stored locally because social CDN links expire).
        val img = updated.imageUrl
        if (!img.isNullOrBlank()) {
            saveThumbnail(updated.id, img, updated.url)?.let { (path, aspect) ->
                updated.thumbPath?.takeIf { it != path }?.let { File(it).delete() }
                updated = (dao.getLink(id) ?: return).copy(thumbPath = path, thumbAspect = aspect)
                dao.updateLink(updated)
                widgets.requestUpdate()
            }
        }

        // Summary.
        makeSummary(updated)?.let { s ->
            val fresh = dao.getLink(id) ?: return
            dao.updateLink(fresh.copy(summary = s.summary, summaryType = s.summaryType))
        }
    }

    /** Only adopt the redirected URL when it is a real page, not a login wall or home page. */
    private fun looksCanonical(original: String, resolved: String): Boolean {
        val lower = resolved.lowercase()
        if (listOf("/login", "/accounts/login", "/signin", "nidlogin", "/auth").any { lower.contains(it) }) return false
        val path = runCatching { java.net.URI(resolved).path ?: "" }.getOrDefault("")
        return path.length > 1 || runCatching { java.net.URI(original).path ?: "" }.getOrDefault("").length <= 1
    }

    private suspend fun makeSummary(link: LinkEntity): LinkEntity? {
        val source = listOf(link.contentText, link.description).maxByOrNull { it.length } ?: ""
        val result = runCatching { summarizer.summarize(link.title, source, prefs.aiSummary) }.getOrNull()
        return when {
            result != null -> link.copy(
                summary = result.text,
                summaryType = if (result.isAi) SummaryType.AI else SummaryType.EXTRACT,
            )
            link.description.isNotBlank() -> link.copy(
                summary = link.description.lines().filter { it.isNotBlank() }.take(3).joinToString("\n").take(400),
                summaryType = SummaryType.CAPTION,
            )
            else -> null
        }
    }

    suspend fun resummarize(id: Long): Boolean {
        val link = dao.getLink(id) ?: return false
        val updated = makeSummary(link) ?: return false
        val fresh = dao.getLink(id) ?: return false
        dao.updateLink(fresh.copy(summary = updated.summary, summaryType = updated.summaryType, updatedAt = System.currentTimeMillis()))
        return updated.summaryType == SummaryType.AI
    }

    suspend fun markFetchFailed(id: Long) {
        val link = dao.getLink(id) ?: return
        dao.updateLink(
            link.copy(
                fetchStatus = FetchStatus.FAILED,
                title = link.title.ifBlank { UrlUtils.fallbackTitle(link.url) },
            )
        )
        widgets.requestUpdate()
    }

    private suspend fun saveThumbnail(id: Long, imageUrl: String, pageUrl: String): Pair<String, Float>? =
        withContext(Dispatchers.IO) {
            val bytes = fetcher.downloadBytes(imageUrl, pageUrl) ?: return@withContext null
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0) return@withContext null
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 480) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                    inSampleSize = sample
                }) ?: return@withContext null
                val dir = File(context.filesDir, "thumbs").apply { mkdirs() }
                val file = File(dir, "${id}_${System.currentTimeMillis()}.jpg")
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                val aspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1)
                bmp.recycle()
                file.absolutePath to aspect
            }.getOrNull()
        }

    // ------------------------------------------------------------------ liveness

    /**
     * Checks one link. With [confirmNow] a dead result is re-checked right away (manual check);
     * otherwise a link must fail on two separate runs before it is marked dead.
     * Returns the new status, or null when the network was unavailable.
     */
    suspend fun checkLink(id: Long, confirmNow: Boolean): Int? {
        val link = dao.getLink(id) ?: return null
        var status = try {
            fetcher.check(link.url)
        } catch (e: IOException) {
            return null
        }
        if (status == LinkStatus.DEAD && confirmNow) {
            kotlinx.coroutines.delay(2000)
            status = try { fetcher.check(link.url) } catch (e: IOException) { return null }
        }
        val now = System.currentTimeMillis()
        val fresh = dao.getLink(id) ?: return null
        val updated = when (status) {
            LinkStatus.DEAD -> {
                val strikes = fresh.deadStrikes + 1
                val confirmed = confirmNow || strikes >= 2
                fresh.copy(
                    deadStrikes = strikes,
                    linkStatus = if (confirmed) LinkStatus.DEAD else fresh.linkStatus,
                    lastCheckedAt = now,
                )
            }
            else -> fresh.copy(linkStatus = status, deadStrikes = 0, lastCheckedAt = now)
        }
        dao.updateLink(updated)
        return updated.linkStatus
    }

    fun startCheckAllNow() {
        val req = OneTimeWorkRequestBuilder<CheckWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .setInputData(workDataOf(CheckWorker.KEY_MANUAL to true))
            .build()
        work.enqueueUniqueWork("check-all-now", ExistingWorkPolicy.KEEP, req)
    }

    fun schedulePeriodicCheck() {
        if (!prefs.autoCheck) {
            work.cancelUniqueWork("check-periodic")
            return
        }
        val req = PeriodicWorkRequestBuilder<CheckWorker>(7, TimeUnit.DAYS)
            .setConstraints(
                Constraints(
                    requiredNetworkType = NetworkType.UNMETERED,
                    requiresCharging = true,
                    requiresBatteryNotLow = true,
                )
            )
            .setInitialDelay(1, TimeUnit.DAYS)
            .build()
        work.enqueueUniquePeriodicWork("check-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun observeCheckAllRunning(): Flow<Boolean> =
        work.getWorkInfosForUniqueWorkFlow("check-all-now").map { infos -> infos.any { !it.state.isFinished } }

    // ------------------------------------------------------------------ edit

    suspend fun update(link: LinkEntity) {
        dao.updateLink(link.copy(updatedAt = System.currentTimeMillis()))
        widgets.requestUpdate()
    }

    suspend fun setTitle(id: Long, title: String) {
        val l = dao.getLink(id) ?: return
        update(l.copy(title = title.trim(), titleEdited = title.isNotBlank()))
    }

    suspend fun setMemo(id: Long, memo: String) {
        val l = dao.getLink(id) ?: return
        update(l.copy(memo = memo.trim()))
    }

    suspend fun setTags(id: Long, tags: List<String>) {
        val l = dao.getLink(id) ?: return
        update(l.copy(tags = Tags.join(tags)))
    }

    suspend fun addTags(ids: List<Long>, tags: List<String>) {
        dao.getLinks(ids).forEach { l -> update(l.copy(tags = Tags.join(l.tagList + tags))) }
    }

    suspend fun toggleFavorite(id: Long) {
        val l = dao.getLink(id) ?: return
        update(l.copy(favorite = !l.favorite))
    }

    suspend fun setFavorite(ids: List<Long>, fav: Boolean) {
        dao.setFavorite(ids, fav, System.currentTimeMillis())
        widgets.requestUpdate()
    }

    /** Moves links to the trash ([TRASH_DAYS] days). */
    suspend fun delete(ids: List<Long>) {
        ids.chunked(500).forEach { dao.trashLinks(it, System.currentTimeMillis()) }
        ids.forEach { work.cancelUniqueWork("fetch-$it") }
        reminders.sync()
        widgets.requestUpdate()
    }

    suspend fun restore(ids: List<Long>) {
        ids.chunked(500).forEach { chunk ->
            dao.restoreLinks(chunk, System.currentTimeMillis())
            // Analysis was stopped when it went to the trash.
            dao.getLinks(chunk).filter { it.fetchStatus == FetchStatus.PENDING }.forEach { enqueueFetch(it.id) }
        }
        reminders.sync()
        widgets.requestUpdate()
    }

    /** Deletes links for good. */
    suspend fun purge(ids: List<Long>) {
        ids.chunked(500).forEach { chunk ->
            dao.getLinks(chunk).forEach { l -> l.thumbPath?.let { File(it).delete() } }
            dao.deleteLinks(chunk)
        }
    }

    /** Empties what has been in the trash for longer than [TRASH_DAYS] days. */
    suspend fun purgeOldTrash(now: Long = System.currentTimeMillis()) {
        val before = now - TRASH_DAYS * 86_400_000L
        purge(dao.trashedBefore(before))
        media.purge(media.dao.trashedBefore(before))
    }

    suspend fun setReminder(id: Long, at: Long?) {
        dao.setRemindAt(id, at)
        reminders.sync()
    }

    /** Locked items disappear from lists, search and the widget right away. */
    suspend fun setCollectionLocked(id: Long, locked: Boolean) {
        dao.setLocked(id, locked)
        widgets.requestUpdate()
    }

    // ------------------------------------------------------------------ collections

    suspend fun createCollection(name: String, description: String = ""): Long {
        val n = name.trim()
        if (n.isEmpty()) return -1
        dao.getCollectionByName(n)?.let { return it.id }
        val id = dao.insertCollection(CollectionEntity(name = n, description = description.trim()))
        return if (id > 0) id else dao.getCollectionByName(n)?.id ?: -1
    }

    suspend fun updateCollection(id: Long, name: String, description: String): Boolean {
        val c = dao.getCollection(id) ?: return false
        val other = dao.getCollectionByName(name.trim())
        if (other != null && other.id != id) return false
        dao.updateCollection(c.copy(name = name.trim(), description = description.trim()))
        widgets.requestUpdate()
        return true
    }

    suspend fun deleteCollection(id: Long) {
        dao.deleteCollection(id)
        widgets.requestUpdate()
    }

    suspend fun addToCollections(linkIds: List<Long>, collectionIds: Collection<Long>) {
        val now = System.currentTimeMillis()
        dao.insertRefs(collectionIds.flatMap { c -> linkIds.map { LinkCollectionRef(it, c, now) } })
        widgets.requestUpdate()
    }

    suspend fun removeFromCollection(collectionId: Long, linkIds: List<Long>) {
        dao.removeRefs(collectionId, linkIds)
        widgets.requestUpdate()
    }

    suspend fun setLinkCollections(linkId: Long, collectionIds: Set<Long>) {
        val current = dao.collectionIdsForLink(linkId).toSet()
        (current - collectionIds).forEach { dao.removeRefs(it, listOf(linkId)) }
        addToCollections(listOf(linkId), collectionIds - current)
    }

    suspend fun toggleLinkInCollection(linkId: Long, collectionId: Long) {
        val current = dao.collectionIdsForLink(linkId)
        if (collectionId in current) dao.removeRefs(collectionId, listOf(linkId))
        else addToCollections(listOf(linkId), listOf(collectionId))
        widgets.requestUpdate()
    }

    suspend fun getCollection(id: Long) = dao.getCollection(id)

    // ------------------------------------------------------------------ export

    private suspend fun toExport(links: List<LinkEntity>, personal: Boolean): LinkBoxFile {
        val collectionNames = mutableSetOf<String>()
        val exported = links.map { l ->
            val cols = dao.collectionNamesForLink(l.id)
            collectionNames += cols
            ExportLink(
                url = l.url, title = l.title, description = l.description, imageUrl = l.imageUrl,
                siteName = l.siteName, author = l.author, platform = l.platform, tags = l.tagList,
                keywords = l.keywords, summary = l.summary, summaryType = l.summaryType,
                contentText = if (personal) l.contentText else "",
                memo = if (personal) l.memo else "",
                favorite = personal && l.favorite,
                remindAt = if (personal) l.remindAt else null,
                createdAt = l.createdAt,
                collections = cols,
            )
        }
        val all = dao.allCollections().filter { it.name in collectionNames }
        return LinkBoxFile(
            collections = all.map { ExportCollection(it.name, it.description) },
            links = exported,
        )
    }

    /** Writes a share page for a collection into the cache and returns a content:// Uri. */
    suspend fun exportCollectionForShare(collectionId: Long): Uri? {
        val c = dao.getCollection(collectionId) ?: return null
        val links = dao.linksInCollection(collectionId)
        val file = toExport(links, personal = false).let { f ->
            // In a shared collection file each link belongs only to that collection.
            f.copy(
                title = c.name,
                collections = listOf(ExportCollection(c.name, c.description)),
                links = f.links.map { it.copy(collections = listOf(c.name)) },
            )
        }
        return writeShareFile(c.name, file, links)
    }

    suspend fun exportLinksForShare(ids: List<Long>, name: String): Uri? {
        val links = dao.getLinks(ids).sortedByDescending { it.createdAt }
        val file = toExport(links, personal = false).copy(title = name)
        return writeShareFile(name, file, links)
    }

    private fun exportDir() = File(context.cacheDir, "exports").apply {
        mkdirs()
        listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000) it.delete() }
    }

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)

    /** One web page that opens in any browser and that the app can import again. */
    private suspend fun writeShareFile(name: String, file: LinkBoxFile, links: List<LinkEntity>): Uri =
        withContext(Dispatchers.IO) {
            val safe = name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(60).ifBlank { "links" }
            val images = links.mapIndexed { i, l ->
                (if (i < 200) l.thumbPath?.let { inlineThumb(it) } else null)
                    ?: l.imageUrl?.takeIf { it.startsWith("https://") }
            }
            val html = HtmlExport.build(file, json.encodeToString(file), images)
            val out = File(exportDir(), safe + HtmlExport.EXTENSION)
            out.writeText(html)
            uriFor(out)
        }

    /** Small JPEG as a data: URI so the page shows thumbnails offline. */
    private fun inlineThumb(path: String): String? = runCatching {
        val f = File(path).takeIf { it.exists() } ?: return null
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 360) sample *= 2
        val src = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val bmp = if (src.width > 360) {
            android.graphics.Bitmap.createScaledBitmap(src, 360, (src.height * 360f / src.width).toInt().coerceAtLeast(1), true)
        } else src
        val bytes = java.io.ByteArrayOutputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it); it.toByteArray() }
        "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }.getOrNull()

    private fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: ""

    /**
     * This app's own APK wrapped in a zip (messengers often refuse .apk files), plus install steps.
     * Lets a friend without the app install it from what they were sent.
     */
    suspend fun exportAppZip(): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val apk = File(context.applicationInfo.sourceDir)
            val version = appVersion()
            val out = File(exportDir(), "어디있더라-설치파일-$version.zip")
            if (!out.exists() || out.lastModified() < apk.lastModified()) {
                java.util.zip.ZipOutputStream(out.outputStream().buffered()).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("어디있더라-$version.apk"))
                    apk.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    zip.putNextEntry(java.util.zip.ZipEntry("설치방법.txt"))
                    zip.write(INSTALL_GUIDE.toByteArray())
                    zip.closeEntry()
                }
            }
            uriFor(out)
        }.getOrNull()
    }

    /** The APK itself, for Quick Share / Bluetooth, which pass .apk files through. */
    suspend fun exportAppApk(): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val apk = File(context.applicationInfo.sourceDir)
            val out = File(exportDir(), "어디있더라-${appVersion()}.apk")
            if (!out.exists() || out.lastModified() < apk.lastModified()) apk.copyTo(out, overwrite = true)
            uriFor(out)
        }.getOrNull()
    }

    suspend fun exportBackup(out: OutputStream) {
        val file = toExport(dao.allLinks(), personal = true).let { f ->
            f.copy(
                title = "어디있더라 전체 백업",
                collections = dao.allCollections().map { ExportCollection(it.name, it.description, it.locked) },
                media = media.toExport(),
            )
        }
        withContext(Dispatchers.IO) { out.write(json.encodeToString(file).toByteArray()) }
    }

    fun backupFileName(): String =
        "linkbox-backup-" + SimpleDateFormat("yyyyMMdd", Locale.KOREA).format(Date()) + LinkBoxFile.EXTENSION

    suspend fun textList(links: List<LinkEntity>, header: String?): String = buildString {
        if (!header.isNullOrBlank()) append("📁 ").append(header).append("\n\n")
        links.forEach { l ->
            append("• ").append(l.displayTitle).append('\n').append(l.url).append("\n\n")
        }
    }.trim()

    suspend fun textListForCollection(collectionId: Long): String {
        val c = dao.getCollection(collectionId)
        return textList(dao.linksInCollection(collectionId), c?.name)
    }

    // ------------------------------------------------------------------ import

    suspend fun readImport(uri: Uri): ImportPreview? = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readNBytesCompat(20 * 1024 * 1024)
            String(bytes, Charsets.UTF_8)
        } ?: return@withContext null
        parseImport(text)
    }

    suspend fun parseImport(text: String): ImportPreview? {
        val trimmed0 = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        // A shared web page carries the JSON inside; any other HTML gives its links.
        val trimmed = if (HtmlExport.looksLikeHtml(trimmed0)) {
            HtmlExport.extractJson(trimmed0) ?: org.jsoup.Jsoup.parse(trimmed0).select("a[href^=http]")
                .map { it.attr("href") }.distinct().joinToString("\n")
        } else trimmed0
        val parsed = if (trimmed.startsWith("{")) {
            runCatching { json.decodeFromString<LinkBoxFile>(trimmed) }.getOrNull()
                ?.takeIf { it.links.isNotEmpty() || it.media.isNotEmpty() || it.format == LinkBoxFile.FORMAT }
        } else null
        val file = parsed ?: run {
            val urls = UrlUtils.extractUrls(trimmed)
            if (urls.isEmpty()) return null
            LinkBoxFile(links = urls.map { ExportLink(url = it) })
        }
        var existing = 0
        val seen = HashSet<String>()
        for (l in file.links) {
            val u = UrlUtils.normalize(l.url)
            if (!seen.add(u) || dao.getByUrl(u)?.let { it.deletedAt == null } == true) existing++
        }
        return ImportPreview(file, file.links.size - existing, existing, parsed == null)
    }

    suspend fun applyImport(file: LinkBoxFile): ImportResult {
        val colIds = HashMap<String, Long>()
        var createdCollections = 0
        for (c in file.collections) {
            val existed = dao.getCollectionByName(c.name.trim()) != null
            colIds[c.name] = createCollection(c.name, c.description)
            if (!existed) {
                createdCollections++
                if (c.locked) colIds[c.name]?.takeIf { it > 0 }?.let { dao.setLocked(it, true) }
            }
        }
        var added = 0
        var merged = 0
        for (l in file.links) {
            val url = UrlUtils.normalize(l.url)
            val existing = dao.getByUrl(url)
            val linkId: Long
            if (existing != null) {
                linkId = existing.id
                if (existing.deletedAt != null) { restore(listOf(linkId)); added++ } else merged++
                val mergedTags = Tags.join(existing.tagList + l.tags)
                dao.updateLink(
                    (dao.getLink(linkId) ?: existing).copy(
                        tags = mergedTags,
                        memo = existing.memo.ifBlank { l.memo },
                        favorite = existing.favorite || l.favorite,
                        summary = existing.summary.ifBlank { l.summary },
                        summaryType = if (existing.summary.isBlank()) l.summaryType else existing.summaryType,
                    )
                )
            } else {
                val hasMeta = l.title.isNotBlank()
                linkId = dao.insertLink(
                    LinkEntity(
                        url = url, title = l.title, description = l.description, imageUrl = l.imageUrl,
                        siteName = l.siteName, author = l.author,
                        platform = Platform.fromUrl(url).name,
                        keywords = l.keywords, summary = l.summary, summaryType = l.summaryType,
                        contentText = l.contentText, tags = Tags.join(l.tags), memo = l.memo,
                        favorite = l.favorite,
                        fetchStatus = if (hasMeta) FetchStatus.OK else FetchStatus.PENDING,
                        createdAt = l.createdAt, updatedAt = System.currentTimeMillis(),
                        remindAt = l.remindAt?.takeIf { it > System.currentTimeMillis() },
                    )
                )
                if (linkId <= 0) continue
                added++
                // Fetch again to get a local thumbnail and fresh info.
                enqueueFetch(linkId)
            }
            val ids = l.collections.mapNotNull { name ->
                colIds[name] ?: createCollection(name).also { if (it > 0) { colIds[name] = it; createdCollections++ } }
            }.filter { it > 0 }
            if (ids.isNotEmpty()) addToCollections(listOf(linkId), ids)
        }
        val mediaAdded = if (file.media.isEmpty()) 0 else media.importFromBackup(file.media) { name ->
            colIds[name] ?: createCollection(name).also { if (it > 0) { colIds[name] = it; createdCollections++ } }
        }
        reminders.sync()
        widgets.requestUpdate()
        return ImportResult(added, merged, createdCollections, mediaAdded)
    }

    fun shutdown() { summarizer.close(); media.close() }
}

/** How long deleted items can be brought back. */
const val TRASH_DAYS = 30

internal fun tagCounts(rows: List<String>): List<Pair<String, Int>> =
    rows.flatMap { Tags.parse(it) }.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key to it.value }

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

private const val INSTALL_GUIDE = """어디있더라 설치 방법 (안드로이드)

1. 이 zip 파일을 풀어요. (내 파일 앱에서 zip을 누르고 '압축 풀기')
2. 안에 있는 어디있더라-버전.apk 파일을 눌러요.
3. "출처를 알 수 없는 앱" 안내가 나오면 '설정'에서 허용하고 다시 '설치'를 눌러요.
   Play 프로텍트 안내가 나오면 '세부정보 더보기' → '무시하고 설치'를 눌러요.
   (스토어에 올라간 앱이 아니라서 나오는 안내예요.)
4. 함께 받은 웹페이지(.html)가 있다면 그 파일을 '어디있더라'로 열면
   링크가 한 번에 저장돼요.

나중에 새 버전을 받으면 같은 방법으로 설치하면 돼요. 저장한 건 그대로 남아요.

어디있더라: 유튜브·인스타·블로그 링크와 갤러리 사진·동영상을 모아 두고
"그거 어디 있더라?" 할 때 검색·모음·태그로 바로 찾는 앱이에요.
"""
