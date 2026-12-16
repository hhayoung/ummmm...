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

    @Test fun shareSheetIconFollowsHomeIcon() {
        assertEquals(listOf("app.linkbox.ui.ShareMint"), shareTargets())
        val repo = ctx.repo
        repo.setAccent(Accent.CORAL)
        assertEquals(listOf("app.linkbox.ui.ShareMint"), shareTargets()) // home icon stays mint too
        repo.setIconFollowsAccent(true)
        assertEquals(listOf("app.linkbox.ui.ShareCoral"), shareTargets())
        repo.setAccent(Accent.SKY)
        assertEquals(listOf("app.linkbox.ui.ShareSky"), shareTargets())
        // An install from before this change: home icon coral, share entry still mint → fixed at start.
        AppIcon.set(ctx, Accent.CORAL)
        val pm = ctx.packageManager
        pm.setComponentEnabledSetting(ComponentName(ctx, "app.linkbox.ui.ShareCoral"), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(ComponentName(ctx, "app.linkbox.ui.ShareMint"), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        assertEquals(listOf("app.linkbox.ui.ShareMint"), shareTargets())
        AppIcon.syncShare(ctx)
        assertEquals(listOf("app.linkbox.ui.ShareCoral"), shareTargets())
        repo.setIconFollowsAccent(false)
        assertEquals(listOf("app.linkbox.ui.ShareMint"), shareTargets())
        repo.setAccent(Accent.MINT)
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
