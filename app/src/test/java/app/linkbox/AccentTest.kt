package app.linkbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.data.Accent
import app.linkbox.data.AppIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccentTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun init() { runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) } }

    private fun launchers(): List<String> = ctx.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ctx.packageName), 0,
    ).map { it.activityInfo.name }

    /** Entries other apps' share sheets show for a shared link. */
    private fun shareTargets(): List<String> = ctx.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(ctx.packageName), 0,
    ).map { it.activityInfo.name }

    /** Share sheets and the widget picker show the application icon: coral, whatever the accent is. */
    @Test fun baseIconIsCoralAndShareHasOneEntry() {
        assertEquals(listOf("app.linkbox.ui.ShareActivity"), shareTargets())
        assertEquals(R.mipmap.ic_launcher_coral, ctx.applicationInfo.icon)
        // Nothing on the way overrides it.
        val share = ctx.packageManager.getActivityInfo(ComponentName(ctx, "app.linkbox.ui.ShareActivity"), 0)
        assertEquals(R.mipmap.ic_launcher_coral, share.iconResource)
        val widget = ctx.packageManager.getReceiverInfo(ComponentName(ctx, "app.linkbox.widget.LinkWidgetReceiver"), 0)
        assertEquals(R.mipmap.ic_launcher_coral, widget.iconResource)
    }

    @Test fun defaultIsMintAndKeepsOldLauncherName() {
        assertEquals(Accent.MINT, ctx.repo.uiSettings.value.accent)
        assertEquals(Accent.MINT, AppIcon.current(ctx))
        // Same component as before 1.5.0, so the icon on the home screen survives the update.
        assertEquals(listOf("app.linkbox.ui.MainActivity"), launchers())
    }

    @Test fun accentOnlyChangesIconWhenAsked() {
        val repo = ctx.repo
        assertFalse(repo.setAccent(Accent.CORAL))
        assertEquals(Accent.MINT, AppIcon.current(ctx))

        assertTrue(repo.setIconFollowsAccent(true))
        assertEquals(Accent.CORAL, AppIcon.current(ctx))
        assertEquals(listOf("app.linkbox.ui.LauncherCoral"), launchers())
        val pm = ctx.packageManager
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName(ctx, "app.linkbox.ui.MainActivity")),
        )

        assertTrue(repo.setAccent(Accent.LEMON))
        assertEquals(listOf("app.linkbox.ui.LauncherLemon"), launchers())

        assertTrue(repo.setIconFollowsAccent(false))
        assertEquals(listOf("app.linkbox.ui.MainActivity"), launchers())
        assertEquals(Accent.LEMON, repo.uiSettings.value.accent)
        repo.setAccent(Accent.MINT)
    }
}
