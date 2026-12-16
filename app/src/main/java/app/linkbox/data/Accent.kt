package app.linkbox.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The accent color the user picked (설정 → 화면 → 강조색). Mint is the default.
 * [alias] is the launcher entry (activity-alias in the manifest) that carries the matching app icon.
 */
enum class Accent(
    val key: String,
    val label: String,
    val dark: Long, val onDark: Long, val darkContainer: Long, val onDarkContainer: Long,
    val light: Long, val lightContainer: Long, val onLightContainer: Long,
    val alias: String,
) {
    MINT("mint", "민트", 0xFF7CF0C3, 0xFF0B1F18, 0xFF1E3A31, 0xFFA8F7DA, 0xFF0B8A5F, 0xFFC9F5E3, 0xFF00382A, "MainActivity"),
    CORAL("coral", "코랄", 0xFFFF7A6B, 0xFF2B0A06, 0xFF4A2420, 0xFFFFC2BA, 0xFFC8473A, 0xFFFFDAD5, 0xFF410E08, "LauncherCoral"),
    LEMON("lemon", "레몬", 0xFFFFD84D, 0xFF241B00, 0xFF3D3410, 0xFFFFEBA3, 0xFF8A6D00, 0xFFFFF0B8, 0xFF2B2100, "LauncherLemon"),
    LAVENDER("lavender", "라벤더", 0xFFB59CFF, 0xFF1C0F45, 0xFF2F2650, 0xFFDCD0FF, 0xFF6A4FD1, 0xFFE7DFFF, 0xFF22125E, "LauncherLavender"),
    SKY("sky", "스카이", 0xFF5EC8FF, 0xFF001E2E, 0xFF12344A, 0xFFB5E5FF, 0xFF0A7BB5, 0xFFD3EEFF, 0xFF002A40, "LauncherSky"),
    ORANGE("orange", "오렌지", 0xFFFF9F43, 0xFF2B1400, 0xFF44290F, 0xFFFFD3A8, 0xFFB85E00, 0xFFFFE3C7, 0xFF3A1D00, "LauncherOrange");

    companion object {
        fun of(key: String?): Accent = entries.firstOrNull { it.key == key } ?: MINT
    }
}

/** Swaps the launcher icon by enabling one activity-alias and disabling the others. */
object AppIcon {
    private fun component(context: Context, a: Accent) = ComponentName(context.packageName, "app.linkbox.ui." + a.alias)

    fun current(context: Context): Accent = Accent.entries.firstOrNull { a ->
        val state = context.packageManager.getComponentEnabledSetting(component(context, a))
        state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && a == Accent.MINT)
    } ?: Accent.MINT

    /** The share-sheet entry with the same color (ShareMint, ShareCoral, ...). */
    private fun shareComponent(context: Context, a: Accent) = ComponentName(
        context.packageName, "app.linkbox.ui.Share" + a.name.lowercase().replaceFirstChar { it.uppercase() },
    )

    /** Returns true when the icon actually changed. */
    fun set(context: Context, target: Accent): Boolean {
        if (current(context) == target) { syncShare(context); return false }
        val pm = context.packageManager
        // Enable the new entry first so there is never a moment without a launcher icon.
        pm.setComponentEnabledSetting(
            component(context, target),
            if (target == Accent.MINT) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        Accent.entries.filter { it != target }.forEach {
            pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        syncShare(context)
        return true
    }

    /**
     * Makes the "어디있더라에 저장" entry in other apps' share sheets use the same icon color as the
     * home screen icon. Cheap when already in step; also run at start for installs from before this.
     */
    fun syncShare(context: Context) {
        val pm = context.packageManager
        val target = current(context)
        fun enabled(a: Accent): Boolean {
            val st = pm.getComponentEnabledSetting(shareComponent(context, a))
            return st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && a == Accent.MINT)
        }
        if (Accent.entries.all { enabled(it) == (it == target) }) return
        runCatching {
            pm.setComponentEnabledSetting(
                shareComponent(context, target),
                if (target == Accent.MINT) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            Accent.entries.filter { it != target }.forEach {
                pm.setComponentEnabledSetting(shareComponent(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
