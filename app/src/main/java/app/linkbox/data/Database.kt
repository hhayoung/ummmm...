package app.linkbox.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** Ids of everything in a locked collection. Such items show up only inside that collection, once unlocked. */
internal const val HIDDEN_LINKS =
    "(SELECT hr.linkId FROM link_collection hr JOIN collections hc ON hc.id = hr.collectionId WHERE hc.locked = 1)"
internal const val HIDDEN_MEDIA =
    "(SELECT hr.mediaId FROM media_collection hr JOIN collections hc ON hc.id = hr.collectionId WHERE hc.locked = 1)"
/** Not in the trash and not in a locked collection. */
internal const val LINK_SHOWN = "links.deletedAt IS NULL AND links.id NOT IN $HIDDEN_LINKS"
internal const val MEDIA_SHOWN = "media.deletedAt IS NULL AND media.id NOT IN $HIDDEN_MEDIA"

@Dao
interface LinkDao {
    @RawQuery(observedEntities = [LinkEntity::class, LinkCollectionRef::class, CollectionEntity::class])
    fun observeLinks(query: SupportSQLiteQuery): Flow<List<LinkEntity>>

    @RawQuery
    suspend fun queryLinks(query: SupportSQLiteQuery): List<LinkEntity>

    @Query("SELECT * FROM links WHERE id = :id")
    fun observeLink(id: Long): Flow<LinkEntity?>

    @Query("SELECT * FROM links WHERE id = :id")
    suspend fun getLink(id: Long): LinkEntity?

    @Query("SELECT * FROM links WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): LinkEntity?

    @Query("SELECT * FROM links WHERE id IN (:ids)")
    suspend fun getLinks(ids: List<Long>): List<LinkEntity>

    /** Everything not in the trash, locked collections included (backup). */
    @Query("SELECT * FROM links WHERE deletedAt IS NULL ORDER BY createdAt ASC")
    suspend fun allLinks(): List<LinkEntity>

    @Query("SELECT id FROM links WHERE deletedAt IS NULL ORDER BY lastCheckedAt ASC")
    suspend fun allIdsByCheckAge(): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLink(link: LinkEntity): Long

    @Update
    suspend fun updateLink(link: LinkEntity)

    @Query("DELETE FROM links WHERE id IN (:ids)")
    suspend fun deleteLinks(ids: List<Long>)

    @Query("UPDATE links SET favorite = :fav, updatedAt = :now WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<Long>, fav: Boolean, now: Long)

    @Query("SELECT id FROM links WHERE fetchStatus = :status AND deletedAt IS NULL")
    suspend fun idsWithFetchStatus(status: Int): List<Long>

    @Query("SELECT id FROM links WHERE deletedAt IS NULL")
    suspend fun allIds(): List<Long>

    @Query("SELECT platform, COUNT(*) AS count FROM links WHERE $LINK_SHOWN GROUP BY platform ORDER BY count DESC")
    fun observePlatformCounts(): Flow<List<PlatformCount>>

    @Query("SELECT tags FROM links WHERE tags != '' AND $LINK_SHOWN")
    fun observeAllTags(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM links WHERE $LINK_SHOWN")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM links WHERE linkStatus = ${LinkStatus.DEAD} AND $LINK_SHOWN")
    fun observeDeadCount(): Flow<Int>

    // ---------- trash, locked collections, reminders ----------

    @Query("UPDATE links SET deletedAt = :now WHERE id IN (:ids)")
    suspend fun trashLinks(ids: List<Long>, now: Long)

    /** Back from the trash. A reminder that came due meanwhile is dropped instead of firing late. */
    @Query("UPDATE links SET deletedAt = NULL, remindAt = CASE WHEN remindAt < :now THEN NULL ELSE remindAt END WHERE id IN (:ids)")
    suspend fun restoreLinks(ids: List<Long>, now: Long)

    @Query("SELECT * FROM links WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<LinkEntity>>

    @Query("SELECT id FROM links WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun trashedBefore(before: Long): List<Long>

    /** Links that sit in a locked collection. */
    @Query("SELECT DISTINCT hr.linkId FROM link_collection hr JOIN collections hc ON hc.id = hr.collectionId WHERE hc.locked = 1")
    fun observeHiddenIds(): Flow<List<Long>>

    @Query("SELECT COUNT(*) > 0 FROM link_collection r JOIN collections c ON c.id = r.collectionId WHERE c.locked = 1 AND r.linkId = :id")
    fun observeIsHidden(id: Long): Flow<Boolean>

    @Query("UPDATE links SET remindAt = :at WHERE id = :id")
    suspend fun setRemindAt(id: Long, at: Long?)

    @Query("SELECT * FROM links WHERE remindAt IS NOT NULL AND deletedAt IS NULL ORDER BY remindAt")
    fun observeReminders(): Flow<List<LinkEntity>>

    @Query("SELECT * FROM links WHERE remindAt <= :now AND deletedAt IS NULL")
    suspend fun dueReminders(now: Long): List<LinkEntity>

    @Query("SELECT MIN(remindAt) FROM links WHERE remindAt > :now AND deletedAt IS NULL")
    suspend fun nextReminder(now: Long): Long?

    @Query("UPDATE collections SET locked = :locked WHERE id = :id")
    suspend fun setLocked(id: Long, locked: Boolean)

    @Query("SELECT COUNT(*) FROM collections WHERE locked = 1")
    suspend fun lockedCount(): Int

    // ---------- collections ----------

    @Query(
        """
        SELECT c.*,
          (SELECT COUNT(*) FROM link_collection r JOIN links l ON l.id = r.linkId WHERE r.collectionId = c.id
             AND l.deletedAt IS NULL AND (c.locked = 1 OR l.id NOT IN $HIDDEN_LINKS)) AS linkCount,
          (SELECT COUNT(*) FROM media_collection mr JOIN media m ON m.id = mr.mediaId WHERE mr.collectionId = c.id
             AND m.deletedAt IS NULL AND (c.locked = 1 OR m.id NOT IN $HIDDEN_MEDIA)) AS mediaCount,
          (SELECT l.imageUrl FROM link_collection r2 JOIN links l ON l.id = r2.linkId
             WHERE r2.collectionId = c.id AND l.deletedAt IS NULL AND l.id NOT IN $HIDDEN_LINKS AND (l.imageUrl IS NOT NULL OR l.thumbPath IS NOT NULL)
             ORDER BY r2.addedAt DESC LIMIT 1) AS coverImage,
          (SELECT l.thumbPath FROM link_collection r3 JOIN links l ON l.id = r3.linkId
             WHERE r3.collectionId = c.id AND l.deletedAt IS NULL AND l.id NOT IN $HIDDEN_LINKS AND (l.imageUrl IS NOT NULL OR l.thumbPath IS NOT NULL)
             ORDER BY r3.addedAt DESC LIMIT 1) AS coverThumb
        FROM collections c ORDER BY c.name COLLATE NOCASE
        """
    )
    fun observeCollections(): Flow<List<CollectionWithCount>>

    @Query(
        "SELECT r.collectionId AS collectionId, l.thumbPath AS thumbPath, l.imageUrl AS imageUrl, r.addedAt AS addedAt " +
            "FROM link_collection r JOIN links l ON l.id = r.linkId " +
            "WHERE (l.thumbPath IS NOT NULL OR l.imageUrl IS NOT NULL) AND l.deletedAt IS NULL AND l.id NOT IN $HIDDEN_LINKS " +
            "UNION ALL SELECT mr.collectionId, m.thumbPath, NULL, mr.addedAt " +
            "FROM media_collection mr JOIN media m ON m.id = mr.mediaId WHERE m.thumbPath IS NOT NULL " +
            "AND m.deletedAt IS NULL AND m.id NOT IN $HIDDEN_MEDIA " +
            "ORDER BY addedAt DESC"
    )
    fun observeCoverRows(): Flow<List<CoverRow>>

    @Query("SELECT * FROM collections ORDER BY name COLLATE NOCASE")
    suspend fun allCollections(): List<CollectionEntity>

    @Query("SELECT * FROM collections WHERE id = :id")
    fun observeCollection(id: Long): Flow<CollectionEntity?>

    @Query("SELECT * FROM collections WHERE id = :id")
    suspend fun getCollection(id: Long): CollectionEntity?

    @Query("SELECT * FROM collections WHERE name = :name LIMIT 1")
    suspend fun getCollectionByName(name: String): CollectionEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCollection(c: CollectionEntity): Long

    @Update
    suspend fun updateCollection(c: CollectionEntity)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRefs(refs: List<LinkCollectionRef>)

    @Query("DELETE FROM link_collection WHERE collectionId = :collectionId AND linkId IN (:linkIds)")
    suspend fun removeRefs(collectionId: Long, linkIds: List<Long>)

    @Query("SELECT collectionId FROM link_collection WHERE linkId = :linkId")
    fun observeCollectionIdsForLink(linkId: Long): Flow<List<Long>>

    @Query("SELECT collectionId FROM link_collection WHERE linkId = :linkId")
    suspend fun collectionIdsForLink(linkId: Long): List<Long>

    @Query(
        "SELECT l.* FROM links l JOIN link_collection r ON r.linkId = l.id " +
            "WHERE r.collectionId = :collectionId AND l.deletedAt IS NULL"  +
            " AND (:collectionId IN (SELECT id FROM collections WHERE locked = 1) OR l.id NOT IN $HIDDEN_LINKS) ORDER BY r.addedAt DESC"
    )
    suspend fun linksInCollection(collectionId: Long): List<LinkEntity>

    @Query(
        "SELECT c.name FROM collections c JOIN link_collection r ON r.collectionId = c.id " +
            "WHERE r.linkId = :linkId ORDER BY c.name"
    )
    suspend fun collectionNamesForLink(linkId: Long): List<String>
}

@Database(
    entities = [
        LinkEntity::class, CollectionEntity::class, LinkCollectionRef::class,
        MediaEntity::class, MediaCollectionRef::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): LinkDao
    abstract fun mediaDao(): MediaDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "linkbox.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE links ADD COLUMN thumbAspect REAL NOT NULL DEFAULT 0")
            }
        }

        /** Trash, reminders, text in photos, locked collections. */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE links ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE links ADD COLUMN remindAt INTEGER")
                db.execSQL("ALTER TABLE media ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE media ADD COLUMN remindAt INTEGER")
                db.execSQL("ALTER TABLE media ADD COLUMN ocrText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media ADD COLUMN ocrStatus INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE collections ADD COLUMN locked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Photos and videos. Must match the Room schema of [MediaEntity] / [MediaCollectionRef] exactly. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`uri` TEXT NOT NULL, `isVideo` INTEGER NOT NULL, `mime` TEXT NOT NULL, " +
                        "`displayName` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `width` INTEGER NOT NULL, " +
                        "`height` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `takenAt` INTEGER NOT NULL, " +
                        "`thumbPath` TEXT, `aspect` REAL NOT NULL, `copied` INTEGER NOT NULL, " +
                        "`aiDescription` TEXT NOT NULL, `aiStatus` INTEGER NOT NULL, `memo` TEXT NOT NULL, " +
                        "`tags` TEXT NOT NULL, `favorite` INTEGER NOT NULL, `missing` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_media_uri` ON `media` (`uri`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `media_collection` (`mediaId` INTEGER NOT NULL, " +
                        "`collectionId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`mediaId`, `collectionId`), " +
                        "FOREIGN KEY(`mediaId`) REFERENCES `media`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                        "FOREIGN KEY(`collectionId`) REFERENCES `collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_collection_collectionId` ON `media_collection` (`collectionId`)")
            }
        }
    }
}
