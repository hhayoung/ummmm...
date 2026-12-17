package app.linkbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.data.AppDatabase
import app.linkbox.data.CollectionEntity
import app.linkbox.data.MediaCollectionRef
import app.linkbox.data.MediaEntity
import app.linkbox.data.MediaKind
import app.linkbox.data.MediaQuery
import app.linkbox.data.MediaRepository
import app.linkbox.fetch.MediaDescriber
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun init() {
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) }
    }

    @Test fun resolvesGalleryUris() {
        val none: (Uri) -> Uri? = { null }
        val direct = Uri.parse("content://media/external/images/media/42")
        assertEquals(direct, MediaRepository.resolveReference(direct, none))
        val picker = Uri.parse("content://media/picker/0/com.android.providers.media.photopicker/media/1000000033")
        assertEquals(picker, MediaRepository.resolveReference(picker, none))
        val photos = Uri.parse(
            "content://com.google.android.apps.photos.contentprovider/-1/1/" +
                Uri.encode("content://media/external/images/media/77") + "/ORIGINAL/NONE/image%2Fjpeg/123"
        )
        assertEquals("content://media/external/images/media/77", MediaRepository.resolveReference(photos, none).toString())
        val doc = Uri.parse("content://com.android.providers.media.documents/document/video%3A55")
        assertEquals("content://media/external/video/media/55", MediaRepository.resolveReference(doc, none).toString())
        // Other apps' private files are copied instead.
        assertNull(MediaRepository.resolveReference(Uri.parse("content://com.kakao.talk.FileProvider/x/a.jpg"), none))
        assertNull(MediaRepository.resolveReference(Uri.parse("file:///sdcard/a.jpg"), none))
    }

    @Test fun parsesDates() {
        val v = MediaRepository.parseVideoDate("20250803T101500.000Z")!!
        val c = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = v }
        assertEquals(2025, c.get(Calendar.YEAR)); assertEquals(7, c.get(Calendar.MONTH)); assertEquals(10, c.get(Calendar.HOUR_OF_DAY))
        assertNull(MediaRepository.parseVideoDate("19040101T000000.000Z"))
        assertTrue(MediaRepository.parseExifDate("2024:12:25 18:30:00") != null)
        assertNull(MediaRepository.parseExifDate("0000:00:00 00:00:00"))
    }

    @Test fun cleansAiText() {
        val t = MediaDescriber.clean("설명: 바닷가의 노을\n- 키워드: 바다, 노을, 여름\n\n추가 줄\n넷째 줄")
        assertEquals("바닷가의 노을\n바다, 노을, 여름\n추가 줄", t)
    }

    @Test fun addSearchCollectAndDelete() = runBlocking {
        val repo = ctx.repo
        val media = repo.media
        val bmp = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(0xFF2196F3.toInt()) }
        val src = File(ctx.cacheDir, "beach.jpg").apply { outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val r = media.add(listOf(Uri.fromFile(src)), "image/*", tags = listOf("여행"), memo = "제주 협재")
        assertEquals(1, r.added)
        val m = media.get(r.ids[0])!!
        assertTrue("copied because a file: Uri is not a gallery item", m.copied)
        assertEquals("image/jpeg", m.mime)
        assertTrue(m.thumbPath != null && File(m.thumbPath!!).exists())
        assertEquals(4f / 3f, m.aspect, 0.02f)

        // Sharing the same gallery item twice keeps one entry.
        val ref = Uri.parse("content://media/external/images/media/9999")
        media.dao.insert(MediaEntity(uri = ref.toString(), mime = "image/jpeg"))
        val again = media.add(listOf(ref), "image/jpeg", tags = listOf("두번"))
        assertEquals(0, again.added); assertEquals(1, again.existed)

        media.update(m.copy(aiDescription = "에메랄드빛 바다와 모래사장\n바다, 해변"))
        assertEquals(1, media.query(MediaQuery("바다")).size)
        assertEquals(1, media.query(MediaQuery("#여행")).size)
        assertEquals(1, media.query(MediaQuery("협재")).size)
        assertEquals(0, media.query(MediaQuery("바다 -해변")).size)
        // 태그 ▾ with several tags is OR: 여행 or 두번 → both items.
        assertEquals(1, media.query(MediaQuery(tags = listOf("여행"))).size)
        assertEquals(2, media.query(MediaQuery(tags = listOf("여행", "두번"))).size)
        assertEquals(0, media.query(MediaQuery(tags = listOf("없는태그"))).size)
        // Links too.
        repo.addUrl("https://example.com/a").let { repo.setTags(it.linkId, listOf("바다")) }
        repo.addUrl("https://example.com/b").let { repo.setTags(it.linkId, listOf("캠핑")) }
        repo.addUrl("https://example.com/c")
        assertEquals(2, repo.observeLinks(app.linkbox.data.LinkQuery(tags = listOf("바다", "캠핑"))).first().size)
        assertEquals(1, repo.observeLinks(app.linkbox.data.LinkQuery(tags = listOf("캠핑"))).first().size)
        val cal = Calendar.getInstance().apply { timeInMillis = m.takenAt }
        assertTrue(media.query(MediaQuery("${cal.get(Calendar.MONTH) + 1}월")).any { it.id == m.id })
        assertEquals(0, media.query(MediaQuery(kind = MediaKind.VIDEO)).count { it.id == m.id })

        val cid = repo.createCollection("미디어 테스트")
        media.addToCollections(listOf(m.id), listOf(cid))
        val c = repo.observeCollections().first().first { it.collection.id == cid }
        assertEquals(1, c.mediaCount); assertEquals(0, c.linkCount)
        assertEquals(listOf(m.id), media.query(MediaQuery(collectionId = cid)).map { it.id })
        assertTrue(repo.observeCollectionCovers().first()[cid].orEmpty().isNotEmpty())

        val copy = File(Uri.parse(m.uri).path!!)
        assertTrue(copy.exists())
        media.delete(listOf(m.id))
        assertNull(media.get(m.id))
        assertTrue(!copy.exists())
        assertEquals(0, repo.observeCollections().first().first { it.collection.id == cid }.mediaCount)
    }

    /** A version-2 database (links only) opens as version 3 with the media tables. */
    @Test fun migratesFrom2To3() {
        val name = "migration-test.db"
        ctx.deleteDatabase(name)
        Room.databaseBuilder(ctx, AppDatabase::class.java, name).build().apply {
            runBlocking { dao().insertCollection(CollectionEntity(name = "기존 모음")) }
            openHelper.writableDatabase.apply {
                execSQL("DROP TABLE media_collection")
                execSQL("DROP TABLE media")
                version = 2
            }
            close()
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3).build()
        runBlocking {
            val cid = db.dao().getCollectionByName("기존 모음")!!.id
            val id = db.mediaDao().insert(MediaEntity(uri = "content://media/external/images/media/1", mime = "image/jpeg"))
            db.mediaDao().insertRefs(listOf(MediaCollectionRef(id, cid)))
            assertEquals(1, db.dao().observeCollections().first().first().mediaCount)
        }
        db.close()
    }
}
