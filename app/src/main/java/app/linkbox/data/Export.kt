package app.linkbox.data

import android.content.Context
import kotlinx.serialization.Serializable

/** File format for sharing and backup: *.linkbox.json */
@Serializable
data class LinkBoxFile(
    val format: String = FORMAT,
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val title: String? = null,
    val collections: List<ExportCollection> = emptyList(),
    val links: List<ExportLink> = emptyList(),
    /** Photos/videos (backup only: they point into this phone's gallery). */
    val media: List<ExportMedia> = emptyList(),
) {
    companion object {
        const val FORMAT = "linkbox"
        const val EXTENSION = ".linkbox.json"
    }
}

@Serializable
data class ExportCollection(
    val name: String,
    val description: String = "",
    /** Backup only. */
    val locked: Boolean = false,
)

@Serializable
data class ExportLink(
    val url: String,
    val title: String = "",
    val description: String = "",
    val imageUrl: String? = null,
    val siteName: String = "",
    val author: String = "",
    val platform: String = Platform.WEB.name,
    /** Backup only. */
    val remindAt: Long? = null,
    val tags: List<String> = emptyList(),
    val keywords: String = "",
    val summary: String = "",
    val summaryType: Int = SummaryType.NONE,
    val contentText: String = "",
    val memo: String = "",
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val collections: List<String> = emptyList(),
)

@Serializable
data class ExportMedia(
    val uri: String,
    val isVideo: Boolean = false,
    val mime: String = "",
    val displayName: String = "",
    val takenAt: Long = 0,
    val remindAt: Long? = null,
    /** Share pack only: the entry holding the original. */
    val file: String? = null,
    val memo: String = "",
    val tags: List<String> = emptyList(),
    val aiDescription: String = "",
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val collections: List<String> = emptyList(),
)

data class ImportPreview(
    val file: LinkBoxFile,
    val newLinks: Int,
    val existingLinks: Int,
    val isPlainText: Boolean,
    /** Set when it came as a share pack with the original photos. */
    val pack: OpenedPack? = null,
)

data class ImportResult(val added: Int, val merged: Int, val collections: Int, val media: Int = 0,
    val mediaExisting: Int = 0, val mediaFailed: Int = 0,
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var aiSummary: Boolean
        get() = sp.getBoolean("ai_summary", true)
        set(v) = sp.edit().putBoolean("ai_summary", v).apply()

    var autoCheck: Boolean
        get() = sp.getBoolean("auto_check", true)
        set(v) = sp.edit().putBoolean("auto_check", v).apply()

    var fontScale: Float
        get() = sp.getFloat("font_scale", 1f)
        set(v) = sp.edit().putFloat("font_scale", v).apply()

    /** 0 = dark (default), 1 = light, 2 = follow system */
    var themeMode: Int
        get() = sp.getInt("theme_mode", 0)
        set(v) = sp.edit().putInt("theme_mode", v).apply()

    var accent: String
        get() = sp.getString("accent", Accent.MINT.key) ?: Accent.MINT.key
        set(v) = sp.edit().putString("accent", v).apply()

    /** Change the app icon to the accent color too. Off by default (the launcher may move the icon). */
    var iconFollowsAccent: Boolean
        get() = sp.getBoolean("icon_follows_accent", false)
        set(v) = sp.edit().putBoolean("icon_follows_accent", v).apply()

    /** Collections recently chosen in the 모음 ▾ filter, newest first. */
    var recentFilterCollections: List<Long>
        get() = (sp.getString("recent_filter_collections", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }
        set(v) = sp.edit().putString("recent_filter_collections", v.take(5).joinToString(",")).apply()

    fun rememberFilterCollection(id: Long) {
        recentFilterCollections = listOf(id) + recentFilterCollections.filter { it != id }
    }

    var lastFullCheck: Long
        get() = sp.getLong("last_full_check", 0)
        set(v) = sp.edit().putLong("last_full_check", v).apply()
}

data class UiSettings(val fontScale: Float = 1f, val themeMode: Int = 0, val accent: Accent = Accent.MINT)

object FontSizes {
    val steps = listOf(0.85f to "작게", 1.0f to "보통", 1.15f to "크게", 1.3f to "더 크게", 1.45f to "아주 크게")
    fun label(scale: Float) = steps.minByOrNull { kotlin.math.abs(it.first - scale) }?.second ?: "보통"
}
