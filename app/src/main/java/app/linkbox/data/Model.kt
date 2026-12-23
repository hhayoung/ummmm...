package app.linkbox.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.sqlite.db.SimpleSQLiteQuery
import java.net.URI

enum class Platform(val label: String, val color: Long) {
    YOUTUBE("YouTube", 0xFFFF0033),
    INSTAGRAM("Instagram", 0xFFE1306C),
    NAVER_BLOG("네이버 블로그", 0xFF03C75A),
    NAVER("네이버", 0xFF03A94F),
    TISTORY("티스토리", 0xFFEB531F),
    FACEBOOK("Facebook", 0xFF1877F2),
    THREADS("Threads", 0xFF444444),
    X("X", 0xFF222222),
    TIKTOK("TikTok", 0xFF111111),
    WEB("웹", 0xFF607D8B);

    companion object {
        fun of(name: String?): Platform = entries.firstOrNull { it.name == name } ?: WEB

        fun fromUrl(url: String): Platform {
            val host = try {
                URI(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: ""
            } catch (e: Exception) {
                ""
            }
            return when {
                host == "youtube.com" || host == "youtu.be" || host.endsWith(".youtube.com") -> YOUTUBE
                host == "instagram.com" || host.endsWith(".instagram.com") -> INSTAGRAM
                host == "blog.naver.com" -> NAVER_BLOG
                host == "naver.com" || host.endsWith(".naver.com") || host == "naver.me" -> NAVER
                host.endsWith("tistory.com") -> TISTORY
                host == "facebook.com" || host.endsWith(".facebook.com") || host == "fb.watch" || host == "fb.com" -> FACEBOOK
                host == "threads.net" || host == "threads.com" -> THREADS
                host == "x.com" || host == "twitter.com" -> X
                host == "tiktok.com" || host.endsWith(".tiktok.com") -> TIKTOK
                else -> WEB
            }
        }
    }
}

object SummaryType {
    const val NONE = 0
    const val AI = 1
    const val EXTRACT = 2
    const val CAPTION = 3
}

object LinkStatus {
    const val UNKNOWN = 0
    const val ALIVE = 1
    const val DEAD = 2
    const val UNVERIFIABLE = 3
}

object FetchStatus {
    const val PENDING = 0
    const val OK = 1
    const val FAILED = 2
}

@Entity(
    tableName = "links",
    indices = [Index(value = ["url"], unique = true), Index("createdAt"), Index("platform")]
)
data class LinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String = "",
    val titleEdited: Boolean = false,
    val description: String = "",
    val imageUrl: String? = null,
    val thumbPath: String? = null,
    /** width / height of the saved thumbnail, 0 when unknown */
    @androidx.room.ColumnInfo(defaultValue = "0") val thumbAspect: Float = 0f,
    val siteName: String = "",
    val author: String = "",
    val platform: String = Platform.WEB.name,
    val keywords: String = "",
    val contentText: String = "",
    val summary: String = "",
    val summaryType: Int = SummaryType.NONE,
    val linkStatus: Int = LinkStatus.UNKNOWN,
    val deadStrikes: Int = 0,
    val lastCheckedAt: Long? = null,
    /** Stored as ",tag1,tag2," so that LIKE '%,tag,%' matches exactly. */
    val tags: String = "",
    val memo: String = "",
    val favorite: Boolean = false,
    val fetchStatus: Int = FetchStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** Moved to the trash at this time; null = not in the trash. */
    val deletedAt: Long? = null,
    /** "다시 보기" reminder. */
    val remindAt: Long? = null,
) {
    val tagList: List<String> get() = Tags.parse(tags)
    val platformEnum: Platform get() = Platform.of(platform)
    val displayTitle: String get() = title.ifBlank { url }
    val host: String
        get() = try {
            URI(url).host?.removePrefix("www.") ?: url
        } catch (e: Exception) {
            url
        }
}

@Entity(tableName = "collections", indices = [Index(value = ["name"], unique = true)])
data class CollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** Opens only after fingerprint/face/PIN; its items are hidden everywhere else. */
    @androidx.room.ColumnInfo(defaultValue = "0") val locked: Boolean = false,
)

@Entity(
    tableName = "link_collection",
    primaryKeys = ["linkId", "collectionId"],
    foreignKeys = [
        ForeignKey(LinkEntity::class, ["id"], ["linkId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CollectionEntity::class, ["id"], ["collectionId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("collectionId")]
)
data class LinkCollectionRef(
    val linkId: Long,
    val collectionId: Long,
    val addedAt: Long = System.currentTimeMillis(),
)

data class CollectionWithCount(
    @Embedded val collection: CollectionEntity,
    val linkCount: Int,
    val mediaCount: Int = 0,
    val coverImage: String?,
    val coverThumb: String?,
)

data class PlatformCount(val platform: String, val count: Int)

data class CoverRow(val collectionId: Long, val thumbPath: String?, val imageUrl: String?, val addedAt: Long)

object Tags {
    fun parse(s: String): List<String> = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun join(list: Collection<String>): String {
        val cleaned = list.map { clean(it) }.filter { it.isNotEmpty() }.distinct()
        return if (cleaned.isEmpty()) "" else cleaned.joinToString(",", prefix = ",", postfix = ",")
    }
    fun clean(t: String) = t.trim().trimStart('#').replace(",", " ").trim()
    fun fromInput(input: String): List<String> =
        input.split(',', '\n', ' ', '#').map { clean(it) }.filter { it.isNotEmpty() }.distinct()
}

enum class SortOrder(val label: String) {
    NEWEST("최근 추가순"),
    OLDEST("오래된순"),
    UPDATED("최근 수정순"),
    TITLE("제목순"),
    PLATFORM("플랫폼별"),
}

data class LinkQuery(
    val text: String = "",
    val platform: Platform? = null,
    val collectionId: Long? = null,
    val favoritesOnly: Boolean = false,
    val deadOnly: Boolean = false,
    val sort: SortOrder = SortOrder.NEWEST,
    /** Any of these tags (태그 ▾ filter). */
    val tags: List<String> = emptyList(),
    /** Only for an unlocked locked collection's own screen. */
    val includeLocked: Boolean = false,
) {
    fun toSql(): SimpleSQLiteQuery {
        val where = mutableListOf("l.deletedAt IS NULL")
        if (!includeLocked) where += "l.id NOT IN $HIDDEN_LINKS"
        val args = mutableListOf<Any>()
        val sb = StringBuilder("SELECT l.* FROM links l")
        if (collectionId != null) {
            sb.append(" JOIN link_collection r ON r.linkId = l.id")
            where += "r.collectionId = ?"
            args += collectionId
        }
        if (platform != null) {
            where += "l.platform = ?"
            args += platform.name
        }
        if (favoritesOnly) where += "l.favorite = 1"
        if (deadOnly) where += "l.linkStatus = ${LinkStatus.DEAD}"
        if (tags.isNotEmpty()) {
            // Any of the chosen tags (OR): picking #바다 and #캠핑 shows both.
            where += tags.joinToString(" OR ", "(", ")") { "l.tags LIKE ? ESCAPE '\\'" }
            for (t in tags) args += "%,${escape(t)},%"
        }

        val haystack = "(l.title || ' ' || l.description || ' ' || l.siteName || ' ' || l.author || ' ' || " +
            "l.url || ' ' || l.keywords || ' ' || l.tags || ' ' || l.memo || ' ' || l.summary || ' ' || l.contentText)"
        for (raw in tokenize(text)) {
            when {
                raw.startsWith("#") && raw.length > 1 -> {
                    val t = escape(raw.substring(1))
                    where += "(l.tags LIKE ? ESCAPE '\\' OR l.keywords LIKE ? ESCAPE '\\')"
                    args += "%,$t%"
                    args += "%#$t%"
                }
                raw.startsWith("-") && raw.length > 1 -> {
                    where += "$haystack NOT LIKE ? ESCAPE '\\'"
                    args += "%${escape(raw.substring(1))}%"
                }
                else -> {
                    where += "$haystack LIKE ? ESCAPE '\\'"
                    args += "%${escape(raw)}%"
                }
            }
        }
        if (where.isNotEmpty()) sb.append(" WHERE ").append(where.joinToString(" AND "))
        sb.append(
            when (sort) {
                SortOrder.NEWEST -> if (collectionId != null) " ORDER BY r.addedAt DESC" else " ORDER BY l.createdAt DESC"
                SortOrder.OLDEST -> if (collectionId != null) " ORDER BY r.addedAt ASC" else " ORDER BY l.createdAt ASC"
                SortOrder.UPDATED -> " ORDER BY l.updatedAt DESC"
                SortOrder.TITLE -> " ORDER BY CASE WHEN l.title = '' THEN 1 ELSE 0 END, l.title COLLATE NOCASE ASC"
                SortOrder.PLATFORM -> " ORDER BY l.platform ASC, l.createdAt DESC"
            }
        )
        return SimpleSQLiteQuery(sb.toString(), args.toTypedArray())
    }

    companion object {
        /** Splits on whitespace but keeps "quoted phrases" together. */
        fun tokenize(text: String): List<String> {
            val out = mutableListOf<String>()
            Regex("\"([^\"]+)\"|(\\S+)").findAll(text).forEach { m ->
                val v = (m.groups[1]?.value ?: m.groups[2]?.value)?.trim()
                if (!v.isNullOrEmpty()) out += v
            }
            return out
        }

        private fun escape(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }
}
