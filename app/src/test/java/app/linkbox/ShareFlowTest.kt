package app.linkbox

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.ui.ShareActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Sharing links from other apps (one class per case: each runs in its own JVM). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun init() {
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) }
        runBlocking { ctx.repo.delete(ctx.repo.dao.allLinks().map { it.id }) }
    }

    private fun ComposeTestRule.waitText(text: String) =
        waitUntil(10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun share(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text).setClass(ctx, ShareActivity::class.java)

    @Test fun youtubeIntoEmptyBox() {
        val text = "https://youtu.be/dQw4w9WgXcQ?si=Ab12Cd34"
        ActivityScenario.launch<ShareActivity>(share(text)).use {
            compose.waitText("어디있더라에 저장했어요")
        }
        compose.waitUntil(10_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            runBlocking { ctx.repo.dao.allLinks().size } == 1
        }
        // Delete everything, then share the same link again: it is new again.
        runBlocking { ctx.repo.delete(ctx.repo.dao.allLinks().map { it.id }) }
        ActivityScenario.launch<ShareActivity>(share(text)).use {
            compose.waitText("어디있더라에 저장했어요")
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareAgainTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun init() {
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) }
        runBlocking { ctx.repo.delete(ctx.repo.dao.allLinks().map { it.id }) }
    }

    private fun ComposeTestRule.waitText(text: String) =
        waitUntil(10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun share(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text).setClass(ctx, ShareActivity::class.java)

    /** A second share reaching a sheet that is still open must save the new link. */
    @Test fun secondShareWhileSheetOpen() {
        val first = "https://www.instagram.com/p/AAA111/"
        val second = "https://blog.naver.com/someone/223344"
        ActivityScenario.launch<ShareActivity>(share(first)).use { sc ->
            compose.waitText("어디있더라에 저장했어요")
            sc.onActivity { act ->
                ShareActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
                    .apply { isAccessible = true }.invoke(act, share(second))
            }
            compose.waitUntil(10_000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(50)
                runBlocking { ctx.repo.dao.allLinks().size } == 2
            }
            compose.waitText("어디있더라에 저장했어요")
        }
        val urls = runBlocking { ctx.repo.dao.allLinks().map { it.url } }
        org.junit.Assert.assertTrue(urls.any { it.contains("blog.naver.com") })
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareOldLinkTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before fun init() {
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) }
        runBlocking { ctx.repo.delete(ctx.repo.dao.allLinks().map { it.id }) }
    }

    private fun ComposeTestRule.waitText(text: String) =
        waitUntil(10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun share(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text).setClass(ctx, ShareActivity::class.java)

    /** An old link shared again says so, with the date it was saved. */
    @Test fun oldLinkSaysWhen() {
        val url = "https://youtu.be/oldOldOld1"
        runBlocking {
            ctx.repo.addUrl(url)
            val l = ctx.repo.dao.allLinks().first()
            ctx.repo.dao.updateLink(l.copy(createdAt = l.createdAt - 3 * 86_400_000L))
        }
        ActivityScenario.launch<ShareActivity>(share(url)).use {
            compose.waitText("이미 저장된 링크예요")
            compose.waitText("에 저장한 링크예요")
        }
    }
}
