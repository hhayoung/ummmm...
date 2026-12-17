package app.linkbox.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/**
 * A photo or video kept in 어디있더라. Normally it only points at the original ([uri], a MediaStore or
 * photo-picker content:// URI); a small JPEG ([thumbPath]) is kept so the gallery shows without
 * permission and after the original is gone. When a sharing app hands over a URI that cannot be
 * reopened later, the file is copied into the app instead ([copied], [uri] = file path).
 */
@Entity(tableName = "media", indices = [Index(value = ["uri"], unique = true)])
data class MediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val isVideo: Boolean = false,
    val mime: String = "",
    val displayName: String = "",
    val sizeBytes: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    /** When the photo was taken (falls back to when it was saved). */
    val takenAt: Long = System.currentTimeMillis(),
    val thumbPath: String? = null,
    val aspect: Float = 0f,
    val copied: Boolean = false,
    val aiDescription: String = "",
    val aiStatus: Int = MediaAi.PENDING,
    val memo: String = "",
    /** Stored like links: ",a,b," */
    val tags: String = "",
    val favorite: Boolean = false,
    val missing: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val tagList: List<String> get() = Tags.parse(tags)
    val ratio: Float get() = (if (aspect > 0f) aspect else 1f).coerceIn(0.56f, 1.8f)
}

object MediaAi {
    const val PENDING = 0
    const val DONE = 1
    const val UNAVAILABLE = 2
    const val FAILED = 3
    const val OFF = 4
}

@Entity(
    tableName = "media_collection",
    primaryKeys = ["mediaId", "collectionId"],
    foreignKeys = [
        ForeignKey(MediaEntity::class, ["id"], ["mediaId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CollectionEntity::class, ["id"], ["collectionId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("collectionId")]
)
data class MediaCollectionRef(
    val mediaId: Long,
    val collectionId: Long,
    val addedAt: Long = System.currentTimeMillis(),
)

data class CollectionMediaCount(val collectionId: Long, val count: Int)

enum class MediaKind { ALL, PHOTO, VIDEO }

/** Search over memo, tags, AI description, file name and the taken date ("2025년 8월 3일"). */
data class MediaQuery(
    val text: String = "",
    val collectionId: Long? = null,
    val kind: MediaKind = MediaKind.ALL,
    val favoritesOnly: Boolean = false,
    /** Any of these tags (태그 ▾ filter). */
    val tags: List<String> = emptyList(),
) {
    fun toSql(): SupportSQLiteQuery {
        val args = ArrayList<Any>()
        val where = ArrayList<String>()
        val from = if (collectionId != null) {
            args += collectionId
            "media m JOIN media_collection r ON r.mediaId = m.id AND r.collectionId = ?"
        } else "media m"
        when (kind) {
            MediaKind.PHOTO -> where += "m.isVideo = 0"
            MediaKind.VIDEO -> where += "m.isVideo = 1"
            MediaKind.ALL -> Unit
        }
        if (favoritesOnly) where += "m.favorite = 1"
        if (tags.isNotEmpty()) {
            // Any of the chosen tags (OR): picking #바다 and #캠핑 shows both.
            where += tags.joinToString(" OR ", "(", ")") { "m.tags LIKE ? ESCAPE '\\'" }
            for (t in tags) args += "%," + esc(t) + ",%"
        }
        val hay = "(' ' || m.memo || ' ' || m.tags || ' ' || m.aiDescription || ' ' || m.displayName || ' ' || " +
            "strftime('%Y', m.takenAt / 1000, 'unixepoch', 'localtime') || '년 ' || " +
            "CAST(strftime('%m', m.takenAt / 1000, 'unixepoch', 'localtime') AS INTEGER) || '월 ' || " +
            "CAST(strftime('%d', m.takenAt / 1000, 'unixepoch', 'localtime') AS INTEGER) || '일 ' || " +
            "CASE WHEN m.isVideo = 1 THEN '동영상 영상 video' ELSE '사진 photo' END)"
        for (term in LinkQuery.tokenize(text)) {
            when {
                term.startsWith("#") && term.length > 1 -> {
                    where += "m.tags LIKE ? ESCAPE '\\'"
                    args += "%," + esc(term.drop(1)) + ",%"
                }
                term.startsWith("-") && term.length > 1 -> {
                    where += "$hay NOT LIKE ? ESCAPE '\\'"
                    args += "%" + esc(term.drop(1)) + "%"
                }
                else -> {
                    where += "$hay LIKE ? ESCAPE '\\'"
                    args += "%" + esc(term) + "%"
                }
            }
        }
        val order = if (collectionId != null) "r.addedAt DESC, m.takenAt DESC" else "m.takenAt DESC, m.id DESC"
        val sql = "SELECT m.* FROM $from" +
            (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
            " ORDER BY $order"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }
}

@Dao
interface MediaDao {
    @RawQuery(observedEntities = [MediaEntity::class, MediaCollectionRef::class])
    fun observe(query: SupportSQLiteQuery): Flow<List<MediaEntity>>

    @RawQuery
    suspend fun query(query: SupportSQLiteQuery): List<MediaEntity>

    @Query("SELECT * FROM media WHERE id = :id")
    fun observeOne(id: Long): Flow<MediaEntity?>

    @Query("SELECT * FROM media WHERE id = :id")
    suspend fun get(id: Long): MediaEntity?

    @Query("SELECT * FROM media WHERE id IN (:ids)")
    suspend fun getMany(ids: List<Long>): List<MediaEntity>

    @Query("SELECT * FROM media WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): MediaEntity?

    @Query("SELECT * FROM media ORDER BY takenAt DESC")
    suspend fun all(): List<MediaEntity>

    @Query("SELECT * FROM media WHERE aiStatus = 0 ORDER BY createdAt DESC")
    suspend fun pendingAi(): List<MediaEntity>

    @Query("SELECT COUNT(*) FROM media")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: MediaEntity): Long

    @Update
    suspend fun update(m: MediaEntity)

    @Query("DELETE FROM media WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRefs(refs: List<MediaCollectionRef>)

    @Query("DELETE FROM media_collection WHERE collectionId = :collectionId AND mediaId IN (:mediaIds)")
    suspend fun removeRefs(collectionId: Long, mediaIds: List<Long>)

    @Query("DELETE FROM media_collection WHERE mediaId = :mediaId")
    suspend fun clearRefs(mediaId: Long)

    @Query("SELECT collectionId FROM media_collection WHERE mediaId = :mediaId")
    fun observeCollectionIds(mediaId: Long): Flow<List<Long>>

    @Query("SELECT collectionId FROM media_collection WHERE mediaId = :mediaId")
    suspend fun collectionIds(mediaId: Long): List<Long>

    @Query(
        "SELECT c.name FROM collections c JOIN media_collection r ON r.collectionId = c.id " +
            "WHERE r.mediaId = :mediaId ORDER BY c.name"
    )
    suspend fun collectionNames(mediaId: Long): List<String>

    @Query("SELECT collectionId, COUNT(*) AS count FROM media_collection GROUP BY collectionId")
    fun observeCountsPerCollection(): Flow<List<CollectionMediaCount>>

    @Query(
        "SELECT m.* FROM media m JOIN media_collection r ON r.mediaId = m.id " +
            "WHERE r.collectionId = :collectionId ORDER BY r.addedAt DESC"
    )
    suspend fun inCollection(collectionId: Long): List<MediaEntity>

    @Query("SELECT tags FROM media WHERE tags != ''")
    fun observeAllTags(): Flow<List<String>>
}

private fun esc(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
