package app.linkbox

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.data.AppDatabase
import app.linkbox.data.AppLock
import app.linkbox.data.LinkQuery
import app.linkbox.data.MediaEntity
import app.linkbox.data.MediaOcr
import app.linkbox.data.MediaQuery
import app.linkbox.data.ReminderTimes
import app.linkbox.fetch.PhotoTextReader
import app.linkbox.ui.HomeActivity
import app.linkbox.ui.pickedTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

private const val DAY = 86_400_000L
private val ctx: Context get() = ApplicationProvider.getApplicationContext()
private fun workManager() { runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) } }

@RunWith(RobolectricTestRunner::class)
class TrashTest {
    @Before fun init() = workManager()

    @Test fun trashedLinkIsHiddenRestorableAndPurged() = runBlocking {
        val repo = ctx.repo
        val id = repo.addUrl("https://example.com/trash").linkId
        repo.setTags(id, listOf("여행")); repo.setMemo(id, "꼭 보기")
        val cid = repo.createCollection("모음")
        repo.addToCollections(listOf(id), listOf(cid))

        repo.delete(listOf(id))
        assertEquals(0, repo.observeLinks(LinkQuery()).first().size)
        assertEquals(0, repo.observeLinks(LinkQuery(collectionId = cid)).first().size)
        assertEquals(0, repo.observeCount().first())
        assertTrue(repo.observeTags().first().isEmpty())
        assertTrue(repo.observePlatformCounts().first().isEmpty())
        assertEquals(0, repo.observeCollections().first().single().linkCount)
        assertEquals(0, repo.dao.allLinks().size)
        assertTrue(repo.dao.linksInCollection(cid).isEmpty())
        assertEquals(1, repo.dao.observeTrash().first().size)

        // Back with its tags, memo and collection.
        repo.restore(listOf(id))
        val l = repo.observeLinks(LinkQuery(collectionId = cid)).first().single()
        assertEquals("꼭 보기", l.memo); assertEquals(listOf("여행"), l.tagList)

        // Sharing a trashed link again brings it back instead of "이미 저장된 링크".
        repo.delete(listOf(id))
        val again = repo.addUrl("https://example.com/trash")
        assertEquals(id, again.linkId); assertFalse(again.existed); assertTrue(again.restored)
        assertEquals(1, repo.observeLinks(LinkQuery()).first().size)

        // 29 days: kept. 31 days: gone.
        repo.delete(listOf(id))
        repo.purgeOldTrash(System.currentTimeMillis() + 29 * DAY)
        assertNotNull(repo.getLink(id))
        repo.purgeOldTrash(System.currentTimeMillis() + 31 * DAY)
        assertNull(repo.getLink(id))
    }

    @Test fun backupLeavesTrashOutAndImportRestores() = runBlocking {
        val repo = ctx.repo
        val a = repo.addUrl("https://example.com/keep").linkId
        val b = repo.addUrl("https://example.com/gone").linkId
        val all = ByteArrayOutputStream().also { repo.exportBackup(it) }.toString("UTF-8")
        repo.delete(listOf(b))
        val json = ByteArrayOutputStream().also { repo.exportBackup(it) }.toString("UTF-8")
        assertTrue("example.com/keep" in json); assertFalse("example.com/gone" in json)
        val p = repo.parseImport(all)!!
        assertEquals(1, p.newLinks); assertEquals(1, p.existingLinks)
        val r = repo.applyImport(p.file)
        assertEquals(1, r.added); assertEquals(1, r.merged)
        assertEquals(setOf(a, b), repo.dao.allLinks().map { it.id }.toSet())
    }
}

@RunWith(RobolectricTestRunner::class)
class LockTest {
    @Before fun init() = workManager()

    @Test fun lockedItemsShowOnlyInsideTheirCollection() = runBlocking {
        val repo = ctx.repo
        val secret = repo.addUrl("https://example.com/secret").linkId
        val open = repo.addUrl("https://www.youtube.com/watch?v=abcdefghijk").linkId
        repo.setTags(secret, listOf("비밀"))
        repo.setTitle(secret, "비밀 계획")
        val locked = repo.createCollection("비밀 모음")
        val normal = repo.createCollection("보통 모음")
        repo.addToCollections(listOf(secret), listOf(locked, normal))
        repo.addToCollections(listOf(open), listOf(normal))
        val photo = repo.media.dao.insert(MediaEntity(uri = "content://media/external/images/media/5", memo = "비밀 사진", tags = ",비밀,"))
        repo.media.addToCollections(listOf(photo), listOf(locked))
        repo.setCollectionLocked(locked, true)

        assertEquals(listOf(open), repo.observeLinks(LinkQuery()).first().map { it.id })
        assertTrue(repo.observeLinks(LinkQuery(text = "비밀")).first().isEmpty())
        // Also not through another collection it is in, nor by asking for the locked one (widget).
        assertEquals(listOf(open), repo.observeLinks(LinkQuery(collectionId = normal)).first().map { it.id })
        assertTrue(repo.observeLinks(LinkQuery(collectionId = locked)).first().isEmpty())
        assertTrue(repo.media.query(MediaQuery("비밀")).isEmpty())
        assertTrue(repo.media.query(MediaQuery(collectionId = locked)).isEmpty())
        assertFalse("비밀" in repo.observeTags().first()); assertFalse("비밀" in repo.media.observeTags().first())
        assertEquals(1, repo.observeCount().first()); assertEquals(0, repo.media.observeCount().first())
        assertEquals(1, repo.observePlatformCounts().first().sumOf { it.count })
        val cols = repo.observeCollections().first().associateBy { it.collection.id }
        assertEquals(1, cols[normal]!!.linkCount); assertEquals(1, cols[locked]!!.linkCount)
        assertNull(cols[locked]!!.coverThumb)
        assertNull(repo.observeCollectionCovers().first()[locked])

        // Unlocked, inside the collection's own screen.
        assertEquals(listOf(secret), repo.observeLinks(LinkQuery(collectionId = locked, includeLocked = true)).first().map { it.id })
        assertEquals(1, repo.media.query(MediaQuery(collectionId = locked, includeLocked = true)).size)

        // Sharing the same link again says so without details.
        assertTrue(repo.addUrl("https://example.com/secret").hidden)

        // A backup keeps the lock for the next phone; an existing collection is not locked by a file.
        val json = ByteArrayOutputStream().also { repo.exportBackup(it) }.toString("UTF-8")
        val file = repo.parseImport(json)!!.file
        assertEquals(listOf("비밀 모음"), file.collections.filter { it.locked }.map { it.name })
        repo.setCollectionLocked(locked, false)
        repo.applyImport(file)
        assertFalse(repo.getCollection(locked)!!.locked)
        assertEquals(2, repo.observeLinks(LinkQuery()).first().size)
        repo.deleteCollection(locked)
        repo.applyImport(file)
        assertTrue(repo.dao.getCollectionByName("비밀 모음")!!.locked)
    }

    @Test fun relocks() {
        var now = 1_000L
        val lock = AppLock { now }
        assertFalse(lock.unlocked.value)
        lock.unlock(); lock.onLeave(screenOn = true); now += 20_000; lock.onReturn()
        assertTrue("short trip to another app", lock.unlocked.value)
        lock.onLeave(screenOn = true); now += 40_000; lock.onReturn()
        assertFalse("away for longer", lock.unlocked.value)
        lock.unlock(); lock.onLeave(screenOn = false)
        assertFalse("screen turned off", lock.unlocked.value)
    }
}

@RunWith(RobolectricTestRunner::class)
class ReminderTest {
    @Before fun init() = workManager()

    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private fun texts() = nm.activeNotifications.map { it.notification.extras.getCharSequence("android.text").toString() }

    @Config(sdk = [32]) // notification permission granted at install
    @Test fun firesOnceSetsNextAlarmAndHidesLocked() = runBlocking {
        val repo = ctx.repo
        val now = System.currentTimeMillis()
        val alarms = shadowOf(ctx.getSystemService(AlarmManager::class.java))
        val a = repo.addUrl("https://example.com/a").linkId.also { repo.setTitle(it, "제주 숙소") }
        val b = repo.addUrl("https://example.com/b").linkId.also { repo.setTitle(it, "비밀 링크") }
        val gone = repo.addUrl("https://example.com/gone").linkId
        val photo = repo.media.dao.insert(MediaEntity(uri = "content://media/external/images/media/9", memo = "전시 티켓"))
        repo.setReminder(a, now + 60_000)
        repo.setReminder(b, now + 120_000)
        repo.setReminder(gone, now + 30_000); repo.delete(listOf(gone))
        repo.media.setReminder(photo, now + 3 * DAY)
        assertEquals(now + 60_000, alarms.nextScheduledAlarm!!.triggerAtTime)
        val c = repo.createCollection("비밀"); repo.addToCollections(listOf(b), listOf(c)); repo.setCollectionLocked(c, true)

        repo.reminders.sync(now + 121_000)
        assertEquals(setOf("제주 숙소", "잠금 모음에 있는 항목이에요"), texts().toSet())
        assertNull(repo.getLink(a)!!.remindAt)
        assertEquals(now + 3 * DAY, alarms.nextScheduledAlarm!!.triggerAtTime)
        val open = nm.activeNotifications.first { it.tag == "link-$a" }.notification.contentIntent
        assertEquals(a, shadowOf(open).savedIntent.getLongExtra(HomeActivity.EXTRA_LINK_ID, -1))

        nm.cancelAll()
        repo.reminders.sync(now + 122_000)
        assertTrue("shown only once", texts().isEmpty())
        // A reminder that passed while in the trash does not fire on restore.
        repo.dao.setRemindAt(gone, now - 1000); repo.restore(listOf(gone))
        assertNull(repo.getLink(gone)!!.remindAt); assertTrue(texts().isEmpty())
        repo.media.setReminder(photo, null)
        assertNull(alarms.nextScheduledAlarm)
    }

    @Config(sdk = [34]) // permission not granted yet
    @Test fun keptWhenNotificationsAreOff() = runBlocking {
        val repo = ctx.repo
        val a = repo.addUrl("https://example.com/off").linkId
        val at = System.currentTimeMillis() + 60_000
        repo.setReminder(a, at)
        repo.reminders.sync(at + 1000)
        assertTrue(texts().isEmpty())
        assertEquals("still in the list", at, repo.getLink(a)!!.remindAt)
    }

    @Test fun quickChoices() {
        val zone = ZoneId.of("Asia/Seoul")
        fun ms(d: Int, h: Int, m: Int = 0) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant().toEpochMilli()
        // Wednesday noon
        assertEquals(
            listOf("오늘 저녁" to ms(23, 20), "내일 아침" to ms(24, 9), "이번 토요일" to ms(26, 10), "일주일 뒤" to ms(30, 9)),
            ReminderTimes.choices(ms(23, 12), zone).map { it.label to it.at },
        )
        // Late evening: no "오늘 저녁"
        assertFalse(ReminderTimes.choices(ms(23, 21), zone).any { it.label == "오늘 저녁" })
        // On Saturday: the next one
        assertTrue(ReminderTimes.choices(ms(19, 8), zone).any { it.label == "다음 토요일" && it.at == ms(26, 10) })
        val utcDay = java.time.LocalDate.of(2026, 12, 26).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(ms(26, 7, 30), pickedTime(utcDay, 7, 30, zone))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoTextTest {
    @Before fun init() = workManager()

    @Test fun findsPhotosByTheTextInThem() = runBlocking {
        val media = ctx.repo.media
        var seen = 0 to 0
        media.textReader = object : PhotoTextReader {
            override suspend fun read(image: Bitmap): String { seen = image.width to image.height; return "김치 찌개 9,000원\n합계 18,000원" }
        }
        val bmp = Bitmap.createBitmap(3000, 1500, Bitmap.Config.ARGB_8888).also { Canvas(it).drawColor(0xFFFFFFFF.toInt()) }
        val f = File(ctx.cacheDir, "receipt.jpg").apply { outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val id = media.add(listOf(Uri.fromFile(f)), "image/*").ids.single()
        val lost = media.dao.insert(MediaEntity(uri = "content://media/external/images/media/404"))
        val video = media.dao.insert(MediaEntity(uri = "content://media/external/video/media/1", isVideo = true))
        media.readPendingText { false }

        assertEquals("original at reading size, not the thumbnail", 2400 to 1200, seen)
        assertEquals(MediaOcr.DONE, media.get(id)!!.ocrStatus)
        assertEquals(MediaOcr.FAILED, media.get(lost)!!.ocrStatus)
        assertEquals(MediaOcr.PENDING, media.get(video)!!.ocrStatus)
        for (q in listOf("김치", "김치찌개", "18,000", "\"김치 찌개\"")) assertEquals(q, listOf(id), media.query(MediaQuery(q)).map { it.id })
        assertTrue(media.query(MediaQuery("된장")).isEmpty())
        assertTrue(media.dao.pendingOcr().isEmpty())
        media.rereadAllText()
        assertFalse("김치" in ByteArrayOutputStream().also { ctx.repo.exportBackup(it) }.toString("UTF-8"))
    }
}

@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    /** Real databases of 1.7.6 (v3) and of the link-only days (v2) open with nothing lost. */
    @Test fun from3() = check(3)
    @Test fun from2() = check(2)

    private fun check(version: Int) {
        val name = "migration-$version.db"
        ctx.deleteDatabase(name)
        val file = ctx.getDatabasePath(name).apply { parentFile!!.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `url` TEXT NOT NULL, `title` TEXT NOT NULL, `titleEdited` INTEGER NOT NULL, `description` TEXT NOT NULL, `imageUrl` TEXT, `thumbPath` TEXT, `thumbAspect` REAL NOT NULL DEFAULT 0, `siteName` TEXT NOT NULL, `author` TEXT NOT NULL, `platform` TEXT NOT NULL, `keywords` TEXT NOT NULL, `contentText` TEXT NOT NULL, `summary` TEXT NOT NULL, `summaryType` INTEGER NOT NULL, `linkStatus` INTEGER NOT NULL, `deadStrikes` INTEGER NOT NULL, `lastCheckedAt` INTEGER, `tags` TEXT NOT NULL, `memo` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `fetchStatus` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_links_url` ON `links` (`url`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_links_createdAt` ON `links` (`createdAt`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_links_platform` ON `links` (`platform`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `collections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_collections_name` ON `collections` (`name`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `link_collection` (`linkId` INTEGER NOT NULL, `collectionId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`linkId`, `collectionId`), FOREIGN KEY(`linkId`) REFERENCES `links`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`collectionId`) REFERENCES `collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_link_collection_collectionId` ON `link_collection` (`collectionId`)")
            db.execSQL("INSERT INTO links VALUES (7,'https://example.com/old','옛 링크',0,'',NULL,NULL,0,'','','WEB','','','',0,0,0,NULL,',여행,','메모',1,1,1000,1000)")
            db.execSQL("INSERT INTO collections VALUES (3,'기존 모음','',1000)")
            db.execSQL("INSERT INTO link_collection VALUES (7,3,1000)")
            if (version == 3) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `media` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `isVideo` INTEGER NOT NULL, `mime` TEXT NOT NULL, `displayName` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `takenAt` INTEGER NOT NULL, `thumbPath` TEXT, `aspect` REAL NOT NULL, `copied` INTEGER NOT NULL, `aiDescription` TEXT NOT NULL, `aiStatus` INTEGER NOT NULL, `memo` TEXT NOT NULL, `tags` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `missing` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_media_uri` ON `media` (`uri`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `media_collection` (`mediaId` INTEGER NOT NULL, `collectionId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`mediaId`, `collectionId`), FOREIGN KEY(`mediaId`) REFERENCES `media`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`collectionId`) REFERENCES `collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_collection_collectionId` ON `media_collection` (`collectionId`)")
                db.execSQL("INSERT INTO media VALUES (5,'content://media/external/images/media/1',0,'image/jpeg','a.jpg',1,1,1,0,1000,NULL,1.0,0,'바다',1,'','',0,0,1000,1000)")
                db.execSQL("INSERT INTO media_collection VALUES (5,3,1000)")
            }
            db.version = version
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
        runBlocking {
            val l = db.dao().linksInCollection(3).single()
            assertEquals("메모", l.memo); assertNull(l.deletedAt); assertNull(l.remindAt)
            assertFalse(db.dao().getCollection(3)!!.locked)
            if (version == 3) {
                val m = db.mediaDao().inCollection(3).single()
                assertEquals("바다", m.aiDescription); assertEquals("", m.ocrText)
                assertEquals("old photos get read too", listOf(5L), db.mediaDao().pendingOcr())
            }
        }
        db.close()
    }
}
