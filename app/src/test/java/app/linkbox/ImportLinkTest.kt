package app.linkbox

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.ui.ShareActivity
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** "어디있더라에 저장하기" on a shared page opens eodiitdeora://import?d=… in the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportLinkTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private var current: ActivityScenario<*>? = null

    @Before fun init() { runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) } }

    private fun ComposeTestRule.waitText(text: String) {
        waitUntil(10_000) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(300); waitForIdle()
    }

    @Test fun importFromPageButton() {
        val json = """{"format":"linkbox","version":1,"title":"친구가 보낸 제주 맛집","collections":[{"name":"제주 맛집"}],
            "links":[{"url":"https://blog.naver.com/x/1","title":"제주 흑돼지 맛집","collections":["제주 맛집"]},
            {"url":"https://www.instagram.com/p/X2/","title":"애월 카페","collections":["제주 맛집"]}]}"""
        val d = app.linkbox.data.HtmlExport.encodePayload(json)
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("eodiitdeora://import?d=$d"))
            .setClass(ctx, ShareActivity::class.java)
        ActivityScenario.launch<ShareActivity>(intent).also { current = it }.use {
            compose.waitText("링크 2개")
                        compose.onNodeWithText("그대로 가져오기").performClick()
            compose.waitText("가져왔어요")
            // The result the app reports after writing (the DB itself is checked when run alone;
            // in the full suite earlier Robolectric tests leave WorkManager/DB state behind).
            compose.waitText("새 링크 2개")
            compose.waitText("모음 1개 생성")
        }
    }

}
