package app.linkbox

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.data.ExportCollection
import app.linkbox.data.ExportLink
import app.linkbox.data.ExportMedia
import app.linkbox.data.LinkBoxFile
import app.linkbox.data.MediaQuery
import app.linkbox.data.PackOptions
import app.linkbox.data.ReceiveEdit
import app.linkbox.data.SharePack
import app.linkbox.ui.ShareActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharePackTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    @Before fun init() { runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) } }

    private fun photo(name: String, color: Int): Uri {
        val b = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(color) }
        return Uri.fromFile(File(ctx.cacheDir, name).apply { outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) } })
    }

    // Android 9: received files are kept in the app, which Robolectric can store for real.
    @Config(sdk = [28])
    @Test fun sendAndReceive() = runBlocking {
        val repo = ctx.repo
        val media = repo.media
        val a = media.add(listOf(photo("a.jpg", 0xFF2196F3.toInt())), "image/jpeg", tags = listOf("제주", "바다"), memo = "비밀 메모").ids[0]
        val b = media.add(listOf(photo("b.jpg", 0xFFFF0000.toInt())), "image/jpeg").ids[0]
        media.update(media.get(a)!!.copy(takenAt = 1_700_000_000_000, aiDescription = "바닷가"))
        val trip = repo.createCollection("여행"); val other = repo.createCollection("다른 모음")
        media.addToCollections(listOf(a, b), listOf(trip)); media.addToCollections(listOf(a), listOf(other))
        val original = File(Uri.parse(media.get(a)!!.uri).path!!).readBytes()

        val r = repo.packs.create(media.inCollection(trip), emptyList(), "여행", "여행", PackOptions()) {}!!
        assertEquals(2, r.media); assertEquals(0, r.skipped)
        val file = File(ctx.cacheDir, "exports").listFiles()!!.single { it.name.endsWith(".zip") }
        ZipFile(file).use { z ->
            val json = z.getInputStream(z.getEntry(SharePack.MANIFEST)).readBytes().toString(Charsets.UTF_8)
            assertFalse("memo only when asked", "비밀 메모" in json)
            assertFalse("other collections are not told", "다른 모음" in json)
            assertFalse("no local paths", "file:" in json)
        }
        val sent = Uri.fromFile(file)
        assertTrue(repo.packs.looksLikeZip(sent))

        // Same phone again: nothing doubled.
        val again = repo.packs.open(sent)!!
        repo.packs.receive(again.pack!!, again.file) {}.let { assertEquals(0, it.media); assertEquals(2, it.mediaExisting) }
        assertEquals(2, media.dao.all().size)

        // A friend's phone.
        media.purge(listOf(a, b)); repo.deleteCollection(trip); repo.deleteCollection(other)
        val p = repo.packs.open(sent)!!
        assertEquals(2, p.pack!!.thumbs.count { it != null })
        val edit = ReceiveEdit(collections = mapOf("여행" to "친구 여행"), dropTags = setOf("바다"), addTags = listOf("받음"))
        val res = repo.packs.receive(p.pack!!, edit.apply(p.file)) {}
        assertEquals(2, res.media); assertEquals(0, res.mediaFailed)
        assertFalse(p.pack!!.zip.exists())
        val got = media.query(MediaQuery("#제주")).single()
        assertEquals(listOf("제주", "받음"), got.tagList); assertEquals("", got.memo)
        assertEquals(1_700_000_000_000, got.takenAt); assertEquals("바닷가", got.aiDescription)
        assertEquals(listOf("친구 여행"), media.collectionNames(got.id))
        assertTrue(original.contentEquals(File(Uri.parse(got.uri).path!!).readBytes()))
        assertNull(repo.dao.getCollectionByName("여행"))
    }

    /** Android 10 and later: received photos go into the phone's gallery. */
    @Test fun receivesIntoGallery() = runBlocking {
        val gallery = org.robolectric.Robolectric.buildContentProvider(FakeGallery::class.java).create("media").get()
        val repo = ctx.repo
        val src = photo("g.jpg", 0xFF2196F3.toInt())
        val bytes = File(src.path!!).readBytes()
        val sent = repo.media.add(listOf(src), "image/jpeg", tags = listOf("제주")).ids
        repo.packs.create(sent.map { repo.media.get(it)!! }, emptyList(), "갤러리", null, PackOptions()) {}!!
        val zip = Uri.fromFile(File(ctx.cacheDir, "exports").listFiles()!!.single { it.name.endsWith(".zip") })
        repo.media.purge(sent)

        suspend fun receive() = repo.packs.open(zip)!!.let { repo.packs.receive(it.pack!!, it.file) {} }
        val first = receive()
        assertEquals("failed ${first.mediaFailed}", 1, first.media)
        val m = repo.media.dao.all().single()
        assertFalse("kept in the gallery, not in the app", m.copied)
        assertTrue(m.uri, m.uri.startsWith("content://media/external/images/media/"))
        assertEquals(listOf("제주"), m.tagList)
        val row = gallery.rows.values.single()
        assertEquals("Pictures/어디있더라", row.getAsString("relative_path"))
        assertEquals("finished files are not left pending", 0, row.getAsInteger("is_pending"))
        assertTrue(bytes.contentEquals(gallery.files.values.single().readBytes()))

        assertEquals(1, receive().mediaExisting); assertEquals(1, gallery.rows.size)
        // The original was deleted from the gallery: receiving again brings it back.
        gallery.files.values.single().delete()
        assertEquals(1, receive().media)

        // A write that fails leaves nothing half-done behind.
        val before = gallery.rows.size
        val e = ExportMedia("", mime = "image/jpeg", displayName = "broken.jpg")
        assertTrue(runCatching { repo.media.receive(e, 10) { throw java.io.IOException("full") } }.isFailure)
        assertEquals(before, gallery.rows.size)
    }

    @Test fun rejectsForeignAndHostileZips() = runBlocking {
        fun zip(vararg e: Pair<String, String>) = Uri.fromFile(File(ctx.cacheDir, "x${System.nanoTime()}.zip").apply {
            ZipOutputStream(outputStream()).use { z -> e.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        })
        assertNull(ctx.repo.packs.open(zip("a.txt" to "hello")))
        assertNull(ctx.repo.packs.open(zip(SharePack.MANIFEST to "not json")))
        // An entry that is not a photo, or not there, is left out.
        assertNull(ctx.repo.packs.open(zip(SharePack.MANIFEST to """{"media":[{"uri":"","mime":"application/x-sh","file":"a"},{"uri":"","mime":"image/png","file":"none"}]}""", "a" to "x")))
        val p = ctx.repo.packs.open(zip(SharePack.MANIFEST to """{"collections":[{"name":"c","locked":true}],"links":[{"url":"https://example.com","remindAt":5}]}"""))!!
        assertFalse(p.file.collections[0].locked); assertNull(p.file.links[0].remindAt)
        assertEquals("passwd.jpg", SharePack.safeName("../../etc/passwd", "image/jpeg", false))
        assertEquals("photo.jpg", SharePack.safeName("..", "image/jpeg", false).replace("..jpg", "photo.jpg"))
    }

    @Test fun editing() {
        val f = LinkBoxFile(
            collections = listOf(ExportCollection("A"), ExportCollection("B")),
            media = listOf(ExportMedia("", tags = listOf("x", "y"), collections = listOf("A"), memo = "m"), ExportMedia("", collections = listOf("B"))),
            links = listOf(ExportLink("https://a.b", collections = listOf("A", "B"))),
        )
        assertEquals("untouched = as it came", f, ReceiveEdit().apply(f))
        val r = ReceiveEdit(skipMedia = setOf(1), collections = mapOf("A" to "C", "B" to null), addCollections = listOf("D"), dropTags = setOf("x"), addTags = listOf("z"), memo = false).apply(f)
        assertEquals(1, r.media.size)
        assertEquals(listOf("C", "D"), r.media[0].collections); assertEquals(listOf("y", "z"), r.media[0].tags); assertEquals("", r.media[0].memo)
        assertEquals(listOf("C", "D"), r.links[0].collections); assertEquals(listOf("C"), r.collections.map { it.name })
    }

    /** A collection that is not locked must not hand out items that also sit in a locked one. */
    @Test fun lockedItemsAreNotShared() = runBlocking {
        val repo = ctx.repo
        val l = repo.addUrl("https://example.com/s").linkId
        val m = repo.media.add(listOf(photo("s.jpg", 0xFF00FF00.toInt())), "image/jpeg").ids
        val open = repo.createCollection("열린"); val locked = repo.createCollection("잠긴")
        repo.addToCollections(listOf(l), listOf(open, locked)); repo.media.addToCollections(m, listOf(open, locked))
        repo.setCollectionLocked(locked, true)
        assertTrue(repo.dao.linksInCollection(open).isEmpty()); assertTrue(repo.media.inCollection(open).isEmpty())
        assertEquals(1, repo.dao.linksInCollection(locked).size); assertEquals(1, repo.media.inCollection(locked).size)
    }
}

/** The parts of the phone's gallery that receiving uses. */
class FakeGallery : android.content.ContentProvider() {
    val rows = linkedMapOf<Long, android.content.ContentValues>()
    val files = linkedMapOf<Long, File>()
    private fun id(u: Uri) = android.content.ContentUris.parseId(u)
    override fun onCreate() = true
    override fun getType(uri: Uri) = rows[id(uri)]?.getAsString("mime_type")
    override fun insert(uri: Uri, values: android.content.ContentValues?): Uri {
        val id = (rows.keys.maxOrNull() ?: 0) + 1
        rows[id] = android.content.ContentValues(values); files[id] = File.createTempFile("gallery", ".jpg")
        return android.content.ContentUris.withAppendedId(uri, id)
    }
    override fun update(uri: Uri, values: android.content.ContentValues?, s: String?, a: Array<String>?): Int { rows[id(uri)]!!.putAll(values); return 1 }
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int { files.remove(id(uri))?.delete(); return if (rows.remove(id(uri)) != null) 1 else 0 }
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): android.database.Cursor {
        val r = rows[id(uri)]
        return android.database.MatrixCursor(arrayOf("_display_name", "_size", "mime_type")).apply {
            if (r != null) addRow(arrayOf<Any?>(r.getAsString("_display_name"), files[id(uri)]!!.length(), r.getAsString("mime_type")))
        }
    }
    override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor {
        val f = files[id(uri)]?.takeIf { it.exists() } ?: throw java.io.FileNotFoundException()
        return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.parseMode(mode))
    }
}

@Config(sdk = [28])
class SharePackUiTest : SeededUiTest() {
    @Test fun shareCollectionAndReceive() {
        ActivityScenario.launch(app.linkbox.ui.HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_모음").performClick()
            compose.waitText("여행 계획")
            compose.onNodeWithText("여행 계획").performClick()
            compose.waitText("사진·동영상 3")
            compose.onNodeWithContentDescription("더보기").performClick()
            compose.onNodeWithText("모음 공유").performClick()
            compose.waitText("어디있더라 쓰는 친구에게")
            compose.onNodeWithText("어디있더라 쓰는 친구에게").performClick()
            compose.waitText("함께 보낼 것")
            compose.onNodeWithText("보내기").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("묶는 중이에요").fetchSemanticsNodes().isEmpty() }
        }
        val zip = File(ctx.cacheDir, "exports").listFiles()!!.single { it.name.endsWith(".zip") }
        runBlocking { // friend's empty phone
            ctx.repo.purge(ctx.repo.dao.allIds()); ctx.repo.media.purge(ctx.repo.media.dao.all().map { it.id })
            ctx.repo.dao.allCollections().forEach { ctx.repo.deleteCollection(it.id) }
        }
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(zip), "application/zip").setClass(ctx, ShareActivity::class.java)
        ActivityScenario.launch<ShareActivity>(open).also { current = it }.use {
            compose.waitText("친구가 보낸 묶음")
            shot("24_receive")
            compose.onNodeWithText("#우리집").performScrollTo().performClick() // leave this tag out
            compose.onNodeWithText("모두에 더할 태그").performScrollTo().performTextInput("친구")
            shot("25_receive_edit")
            compose.onNodeWithText("가져오기").performScrollTo().performClick()
            compose.waitText("가져왔어요")
            compose.waitText("사진·동영상 3개")
        }
        runBlocking {
            val c = ctx.repo.dao.getCollectionByName("여행 계획")!!.id
            val got = ctx.repo.media.inCollection(c)
            check(got.size == 3 && got.all { "친구" in it.tagList && "우리집" !in it.tagList }) { got.map { it.tags } }
            check(ctx.repo.dao.linksInCollection(c).size == 3)
        }
    }
}
