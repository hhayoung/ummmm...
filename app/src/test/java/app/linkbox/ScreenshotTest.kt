package app.linkbox

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.linkbox.data.CollectionEntity
import app.linkbox.data.FetchStatus
import app.linkbox.data.LinkCollectionRef
import app.linkbox.data.LinkEntity
import app.linkbox.data.LinkStatus
import app.linkbox.data.Platform
import app.linkbox.data.SummaryType
import app.linkbox.data.Tags
import app.linkbox.ui.HomeActivity
import app.linkbox.ui.ShareActivity
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The app filled with sample links, photos and collections, and helpers to look at it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-xxhdpi")
abstract class SeededUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    protected val ctx: Context get() = ApplicationProvider.getApplicationContext()
    protected val outDir = File(System.getProperty("user.dir"), "../screenshots").apply { mkdirs() }

    @Before fun seed() {
        runCatching { WorkManagerTestInitHelper.initializeTestWorkManager(ctx) }
        // Hardware bitmaps cannot be drawn into the software canvas used for screenshots.
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(ctx).allowHardware(false).crossfade(false).build())
        val dao = ctx.repo.dao
        runBlocking {
            // Start from a clean slate: other test classes may have left data in the same database.
            dao.deleteLinks(dao.allIds())
            dao.allCollections().forEach { dao.deleteCollection(it.id) }
            ctx.repo.media.dao.delete(ctx.repo.media.dao.all().map { it.id })
            val now = System.currentTimeMillis()
            val day = 86_400_000L
            fun thumb(name: String, c1: Int, c2: Int, w: Int = 480, h: Int = 270): String {
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val p = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP) }
                val cv = Canvas(bmp)
                cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val dot = Paint().apply { color = 0x40FFFFFF; isAntiAlias = true }
                cv.drawCircle(w * 0.72f, h * 0.32f, minOf(w, h) * 0.22f, dot)
                cv.drawRect(0f, h * 0.78f, w.toFloat(), h.toFloat(), Paint().apply { color = 0x26000000 })
                val f = File(ctx.filesDir, "thumbs/$name.jpg").apply { parentFile!!.mkdirs() }
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                return f.absolutePath
            }
            val links = listOf(
                LinkEntity(
                    url = "https://www.youtube.com/watch?v=abc123XYZ_1",
                    title = "제주도 3박4일 캠핑 브이로그 | 협재 해변 캠핑장 추천",
                    author = "캠핑하는 주말", siteName = "YouTube", platform = Platform.YOUTUBE.name,
                    description = "제주 서쪽 해안 캠핑장 세 곳을 직접 다녀왔습니다.",
                    summary = "제주 서쪽 협재·금능 해변 근처 캠핑장 3곳을 비교했다\n바람이 강한 날을 대비한 타프 설치 요령을 소개한다\n예약은 최소 2주 전에 하는 것이 좋다",
                    summaryType = SummaryType.AI, tags = Tags.join(listOf("여행", "캠핑", "제주")),
                    favorite = true, fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.ALIVE,
                    thumbPath = thumb("1", 0xFF1E88E5.toInt(), 0xFF26C6DA.toInt()), thumbAspect = 16f / 9f,
                    memo = "8월 여행 때 참고. 금능 캠핑장 1순위", createdAt = now - day / 3,
                    keywords = "캠핑 제주 브이로그 #캠핑 #제주여행",
                    contentText = "제주 서쪽 해안 캠핑장 세 곳을 직접 다녀왔습니다. 협재 해변 캠핑장은 바다가 가깝고...",
                ),
                LinkEntity(
                    url = "https://blog.naver.com/sample/223000000001",
                    title = "성수동 브런치 카페 5곳 솔직 후기 (주차 정보 포함)",
                    author = "맛집탐방러", siteName = "네이버 블로그", platform = Platform.NAVER_BLOG.name,
                    summary = "성수동 브런치 카페 다섯 곳의 메뉴와 가격을 정리했다\n주말 오전 11시 전에 가야 대기가 짧다\n두 곳은 근처 공영주차장을 이용해야 한다",
                    summaryType = SummaryType.EXTRACT, tags = Tags.join(listOf("카페", "서울")),
                    fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.ALIVE,
                    thumbPath = thumb("2", 0xFF8D6E63.toInt(), 0xFFFFCC80.toInt(), 400, 400), thumbAspect = 1f, createdAt = now - day,
                ),
                LinkEntity(
                    url = "https://www.instagram.com/p/SAMPLE01/",
                    title = "홈카페 레시피 ☕ 5분 달고나 라떼",
                    author = "homecafe.daily", siteName = "Instagram", platform = Platform.INSTAGRAM.name,
                    description = "집에서 5분이면 만드는 달고나 라떼 레시피 #홈카페 #레시피",
                    summary = "집에서 5분이면 만드는 달고나 라떼 레시피 #홈카페 #레시피", summaryType = SummaryType.CAPTION,
                    tags = Tags.join(listOf("레시피")), fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.UNVERIFIABLE,
                    thumbPath = thumb("3", 0xFFE1306C.toInt(), 0xFFFFB74D.toInt(), 400, 500), thumbAspect = 0.8f, createdAt = now - 2 * day,
                ),
                LinkEntity(
                    url = "https://dev.example.com/kotlin-coroutines-guide",
                    title = "초보자를 위한 코틀린 코루틴 완벽 가이드",
                    siteName = "개발 노트", platform = Platform.WEB.name,
                    summary = "코루틴은 가벼운 스레드처럼 동작하는 비동기 처리 방식이다\nlaunch와 async의 차이를 예제로 설명한다\n구조화된 동시성으로 작업 취소를 안전하게 다룬다",
                    summaryType = SummaryType.AI, tags = Tags.join(listOf("공부", "코틀린")),
                    fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.ALIVE, createdAt = now - 4 * day,
                    thumbPath = thumb("4", 0xFF7E57C2.toInt(), 0xFF42A5F5.toInt(), 480, 300), thumbAspect = 1.6f,
                ),
                LinkEntity(
                    url = "https://www.youtube.com/watch?v=shorts00001",
                    title = "10분 전신 홈트 루틴 (층간소음 없음)", author = "매일운동", siteName = "YouTube",
                    platform = Platform.YOUTUBE.name, tags = Tags.join(listOf("운동")),
                    summary = "점프 없이 할 수 있는 전신 운동 8가지를 소개한다\n각 동작 40초, 휴식 20초로 진행한다\n주 3회 이상 하면 효과가 좋다",
                    summaryType = SummaryType.AI, fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.ALIVE,
                    thumbPath = thumb("5", 0xFF43A047.toInt(), 0xFFD4E157.toInt()), thumbAspect = 16f / 9f,
                    createdAt = now - 5 * 60_000,
                ),
                LinkEntity(
                    url = "https://www.instagram.com/p/SAMPLE02/",
                    title = "을지로 노포 골목 투어", author = "seoul.walker", siteName = "Instagram",
                    platform = Platform.INSTAGRAM.name, favorite = true,
                    summary = "을지로 3가 노포 골목 투어 코스 #서울여행 #노포", summaryType = SummaryType.CAPTION,
                    fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.UNVERIFIABLE, tags = Tags.join(listOf("서울")),
                    thumbPath = thumb("6", 0xFFFF7043.toInt(), 0xFF5D4037.toInt(), 400, 500), thumbAspect = 0.8f,
                    createdAt = now - 3 * day,
                ),
                LinkEntity(
                    url = "https://www.facebook.com/events/000000000",
                    title = "동네 플리마켓 12월 일정 안내", siteName = "Facebook", platform = Platform.FACEBOOK.name,
                    fetchStatus = FetchStatus.OK, linkStatus = LinkStatus.DEAD, deadStrikes = 2,
                    createdAt = now - 9 * day,
                ),
                LinkEntity(
                    url = "https://sample.tistory.com/123", title = "", platform = Platform.TISTORY.name,
                    fetchStatus = FetchStatus.PENDING, createdAt = now - 60_000,
                ),
            )
            val ids = links.map { dao.insertLink(it) }
            val travel = dao.insertCollection(CollectionEntity(name = "여행 계획", description = "8월 제주"))
            val recipe = dao.insertCollection(CollectionEntity(name = "레시피"))
            val study = dao.insertCollection(CollectionEntity(name = "공부 자료"))
            dao.insertRefs(listOf(
                LinkCollectionRef(ids[0], travel), LinkCollectionRef(ids[1], travel),
                LinkCollectionRef(ids[2], recipe), LinkCollectionRef(ids[3], study),
                LinkCollectionRef(ids[5], travel), LinkCollectionRef(ids[4], study),
            ))

            // Photos/videos: copies (file:) so the viewer can open the "original".
            val media = ctx.repo.media.dao
            fun photo(n: String, c1: Int, c2: Int, w: Int, h: Int, ago: Long, desc: String, video: Boolean = false,
                      tags: List<String> = emptyList(), memo: String = "", fav: Boolean = false): Long {
                val path = thumb("m$n", c1, c2, w, h)
                return runBlocking {
                    media.insert(
                        app.linkbox.data.MediaEntity(
                            uri = android.net.Uri.fromFile(File(path)).toString(), copied = true,
                            isVideo = video, mime = if (video) "video/mp4" else "image/jpeg",
                            displayName = "IMG_$n.jpg", width = w * 8, height = h * 8, sizeBytes = 3_400_000,
                            durationMs = if (video) 83_000 else 0, takenAt = now - ago, thumbPath = path,
                            aspect = w.toFloat() / h, aiDescription = desc,
                            aiStatus = app.linkbox.data.MediaAi.DONE, tags = Tags.join(tags), memo = memo, favorite = fav,
                        )
                    )
                }
            }
            val p1 = photo("1", 0xFF0277BD.toInt(), 0xFF80DEEA.toInt(), 300, 400, day / 2,
                "협재 해변의 에메랄드빛 바다와 하얀 모래사장\n바다, 해변, 제주, 여름, 맑은 하늘", tags = listOf("여행"),
                memo = "물 색깔 최고였던 날", fav = true)
            val p2 = photo("2", 0xFFFF8F00.toInt(), 0xFFFFE082.toInt(), 400, 300, day / 2 + 3_600_000,
                "노을 지는 바닷가에서 찍은 캠핑 텐트\n캠핑, 텐트, 노을, 바닷가")
            val p3 = photo("3", 0xFF6D4C41.toInt(), 0xFFFFCC80.toInt(), 400, 400, day + 1000,
                "브런치 카페의 팬케이크와 라떼\n카페, 브런치, 팬케이크, 커피")
            val p4 = photo("4", 0xFF2E7D32.toInt(), 0xFFAED581.toInt(), 400, 225, 2 * day,
                "숲길을 걷는 강아지\n강아지, 산책, 숲, 가을", video = true, tags = listOf("우리집"))
            val p5 = photo("5", 0xFF5E35B1.toInt(), 0xFFF48FB1.toInt(), 300, 400, 8 * day,
                "야경이 보이는 도시 전망대\n야경, 도시, 전망대, 밤")
            val p6 = photo("6", 0xFF455A64.toInt(), 0xFFB0BEC5.toInt(), 400, 300, 40 * day,
                "식당 영수증\n영수증, 식당, 가격", tags = listOf("정산"))
            media.insertRefs(listOf(p1, p2, p4).map { app.linkbox.data.MediaCollectionRef(it, travel) })
            media.insertRefs(listOf(app.linkbox.data.MediaCollectionRef(p3, recipe)))
            p5 + p6
        }
    }

    protected fun ComposeTestRule.waitText(text: String, ms: Long = 10_000) {
        try {
            waitUntil(ms) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            runCatching { shot("fail_" + text.take(10)) }
            throw e
        }
        waitUntil(ms) { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(300); waitForIdle()
    }

    protected var current: ActivityScenario<*>? = null

    protected fun shot(name: String) {
        repeat(3) { compose.waitForIdle(); Thread.sleep(500) }
        current!!.onActivity { activity ->
            val view = activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(if (activity is ShareActivity) 0xFF2A2A30.toInt() else 0xFF111114.toInt())
            view.draw(canvas)
            File(outDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

}

class ScreenshotTest : SeededUiTest() {
    @Test fun mainScreens() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            shot("1_home")

            compose.onNodeWithContentDescription("검색").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("캠핑")
            compose.waitText("검색 결과")
            shot("2_search")
        }
    }

    @Test fun collectionsAndSettings() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_모음").performClick()
            compose.waitText("여행 계획")
            shot("3_collections")
            compose.onNodeWithContentDescription("설정").performClick()
            compose.waitText("글자 크기")
            compose.waitText("친구에게 어디있더라 보내기")
            shot("6_settings")
            compose.onNodeWithText("친구에게 어디있더라 보내기").performClick()
            compose.waitText("카카오톡·메신저로")
            compose.waitText("Quick Share·블루투스로")
        }
    }

    @Test fun detail() {
        val id = runBlocking { ctx.repo.dao.getByUrl("https://www.youtube.com/watch?v=abc123XYZ_1")!!.id }
        val intent = Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_LINK_ID, id)
        ActivityScenario.launch<HomeActivity>(intent).also { current = it }.use {
            compose.waitText("AI 3줄 요약")
            shot("4_detail")
        }
    }

    @Test fun shareSheet() {
        val intent = Intent(ctx, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "봄 제주 여행 코스 추천 https://blog.naver.com/sample/223000000099")
        ActivityScenario.launch<ShareActivity>(intent).also { current = it }.use {
            compose.waitText("어디있더라에 저장했어요"); compose.waitText("봄 제주 여행 코스")
            shot("5_share")
        }
    }

    @Test fun photos() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_앨범").performClick()
            compose.waitText("동영상 1개")
            shot("7_photos")
            compose.onNodeWithContentDescription("협재 해변의 에메랄드빛 바다와 하얀 모래사장").performClick()
            compose.waitText("물 색깔 최고였던 날")
            shot("8_photo_viewer")
            compose.onNodeWithText("정보·메모").performClick()
            compose.waitText("AI 설명")
            shot("9_photo_info")
        }
    }

    @Test fun photoSearchAndCollection() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_앨범").performClick()
            compose.waitText("동영상 1개")
            compose.onNodeWithContentDescription("검색").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("바다")
            compose.waitText("검색 결과")
            compose.waitUntil(5000) { compose.onAllNodesWithText("1개").fetchSemanticsNodes().isNotEmpty() }
            shot("10_photo_search")
        }
        val travel = runBlocking { ctx.repo.dao.getCollectionByName("여행 계획")!!.id }
        ActivityScenario.launch<HomeActivity>(Intent(ctx, HomeActivity::class.java)).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_모음").performClick()
            compose.waitText("여행 계획")
            compose.onNodeWithText("여행 계획").performClick()
            compose.waitText("사진·동영상 3")
            compose.onNodeWithText("사진·동영상 3").performClick()
            compose.waitText("동영상 1개")
            shot("11_collection_photos")
        }
        check(travel > 0)
    }

    @Test fun filters() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            // Links: 모음 ▾ → 여행 계획 (single choice closes the sheet)
            compose.onAllNodesWithText("모음").filterToOne(hasTestTag("nav_모음").not()).performClick()
            compose.waitText("모음 찾기")
            compose.onAllNodesWithText("여행 계획")[0].performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithText("모음 찾기").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("즐겨찾기만").performClick()
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("여행 계획 빼기").fetchSemanticsNodes().isNotEmpty() }
            shot("12_link_filters")
            // Album: 태그 ▾ → #우리집 → apply
            compose.onNodeWithTag("nav_앨범").performClick()
            compose.waitText("동영상 1개")
            compose.onNodeWithText("태그").performClick()
            compose.waitText("태그 찾기")
            compose.onNodeWithText("#우리집").performClick()
            compose.onNodeWithText("1개로 보기").performClick()
            compose.waitText("#우리집") // shown on the pill itself
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("협재 해변의 에메랄드빛 바다와 하얀 모래사장").fetchSemanticsNodes().isEmpty() }
            shot("13_album_filters")
        }
    }

    @Test fun dragToSelectLinks() {
        val workout = "10분 전신 홈트 루틴"
        val cafe = "성수동 브런치 카페 5곳"
        val jeju = "제주도 3박4일 캠핑 브이로그"
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText(cafe)
            fun node(t: String) = compose.onAllNodesWithText(t, substring = true)[0]
            fun drag(from: String, to: String) {
                val a = node(from).fetchSemanticsNode().boundsInRoot.center
                val b = node(to).fetchSemanticsNode().boundsInRoot.center
                node(from).performTouchInput {
                    down(center)
                    advanceEventTime(1200)
                    repeat(10) { i -> moveTo(center + (b - a) * ((i + 1) / 10f)); advanceEventTime(30) }
                    up()
                }
                compose.waitForIdle()
            }
            // 홈트 → 성수동: 홈트, 제주, 성수동
            drag(workout, cafe)
            compose.waitText("3개 선택")
            shot("15_drag_select_links")
            // From a selected card: 성수동 → 제주 unselects both, leaving 홈트
            drag(cafe, jeju)
            compose.waitText("1개 선택")
        }
    }

    @Test fun dragToSelectPhotos() {
        val sea = "협재 해변의 에메랄드빛 바다와 하얀 모래사장"
        val cafe = "브런치 카페의 팬케이크와 라떼"
        val tent = "노을 지는 바닷가에서 찍은 캠핑 텐트"
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_앨범").performClick()
            compose.waitText("동영상 1개")
            compose.waitUntil(10000) { compose.onAllNodesWithContentDescription(cafe).fetchSemanticsNodes().isNotEmpty() }
            fun centerOf(desc: String) = compose.onNodeWithContentDescription(desc).fetchSemanticsNode().boundsInRoot.center
            fun drag(from: String, to: String) {
                val a = centerOf(from); val b = centerOf(to)
                compose.onNodeWithContentDescription(from).performTouchInput {
                    down(center)
                    advanceEventTime(1200)
                    repeat(10) { i -> moveTo(center + (b - a) * ((i + 1) / 10f)); advanceEventTime(30) }
                    up()
                }
                compose.waitForIdle()
            }
            // 바다 → 카페: 바다, 텐트, 카페 (all in between)
            drag(sea, cafe)
            compose.waitText("3개 선택")
            shot("14_drag_select")
            // Starting on a selected one unselects: 카페 → 텐트 leaves 바다
            drag(cafe, tent)
            compose.waitText("1개 선택")
        }
    }

    @Test fun accentLemon() {
        ctx.repo.setAccent(app.linkbox.data.Accent.LEMON)
        try {
            ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
                compose.waitText("제주도 3박4일")
                shot("13_accent_lemon_home")
                compose.onNodeWithContentDescription("설정").performClick()
                compose.waitText("강조색")
                compose.onNodeWithText("앱 아이콘도 같은 색으로").performClick() // scrolls into view
                shot("14_accent_settings")
            }
        } finally {
            ctx.repo.setAccent(app.linkbox.data.Accent.MINT)
        }
    }

    @Test fun photoShareSheet() {
        val uris = (1..3).map { i ->
            val bmp = Bitmap.createBitmap(600, 400 + i * 100, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(listOf(0xFF26A69A, 0xFFEF5350, 0xFF5C6BC0)[i - 1].toInt())
            val f = File(ctx.cacheDir, "shared_$i.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            android.net.Uri.fromFile(f)
        }
        val intent = Intent(ctx, ShareActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        ActivityScenario.launch<ShareActivity>(intent).also { current = it }.use {
            compose.waitText("사진 3장 모았어요", 30_000)
            shot("12_photo_share")
        }
    }

    @Test fun htmlShareRoundTrip() = runBlocking {
        val repo = ctx.repo
        val travel = repo.dao.allCollections().first { it.name == "여행 계획" }
        val uri = repo.exportCollectionForShare(travel.id)!!
        val html = ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) }
        File(outDir, "share.html").writeText(html)
        org.junit.Assert.assertTrue(html.startsWith("<!DOCTYPE html>"))
        org.junit.Assert.assertTrue(html.contains("data:image/jpeg;base64,"))
        org.junit.Assert.assertFalse("embedded JSON must not contain a raw '<'",
            app.linkbox.data.HtmlExport.extractJson(html)!!.contains('<'))
        val preview = repo.parseImport(html)!!
        org.junit.Assert.assertFalse(preview.isPlainText)
        org.junit.Assert.assertEquals(3, preview.file.links.size)
        org.junit.Assert.assertEquals(listOf("여행 계획"), preview.file.collections.map { it.name })
        org.junit.Assert.assertTrue(preview.file.links.all { it.collections == listOf("여행 계획") })
        org.junit.Assert.assertEquals(3, preview.existingLinks)

        // The "어디있더라에 저장하기" button carries the same links.
        val href = Regex("id=\"save\" class=\"savebtn\" href=\"([^\"]+)\"").find(html)!!.groupValues[1]
        org.junit.Assert.assertTrue(href.startsWith("intent://import?d="))
        org.junit.Assert.assertTrue(href.endsWith("#Intent;scheme=eodiitdeora;end"))
        val d = href.substringAfter("?d=").substringBefore("#")
        val fromButton = repo.parseImport(app.linkbox.data.HtmlExport.decodePayload(d)!!)!!
        org.junit.Assert.assertEquals(preview.file, fromButton.file)
        org.junit.Assert.assertNull(app.linkbox.data.HtmlExport.decodePayload("not-valid!!"))
        File(outDir, "payload.txt").writeText(d)

        // A title with markup must come out escaped in the page and intact after import.
        val evil = "<script>alert(1)</script> & \"따옴표\""
        val id = repo.dao.getByUrl("https://www.youtube.com/watch?v=abc123XYZ_1")!!.id
        repo.setTitle(id, evil)
        val html2 = ctx.contentResolver.openInputStream(repo.exportLinksForShare(listOf(id), "테스트")!!)!!
            .use { String(it.readBytes()) }
        org.junit.Assert.assertFalse(html2.contains("<script>alert(1)"))
        org.junit.Assert.assertEquals(evil, repo.parseImport(html2)!!.file.links.single().title)

        // Any other web page: its links are offered instead.
        val other = "<!doctype html><html><body><a href=\"https://example.com/a\">a</a><a href=\"/rel\">r</a></body></html>"
        val p = repo.parseImport(other)!!
        org.junit.Assert.assertTrue(p.isPlainText)
        org.junit.Assert.assertEquals(listOf("https://example.com/a"), p.file.links.map { it.url })
    }

    @Test fun largeFontLight() {
        ctx.repo.setFontScale(1.3f)
        ctx.repo.setThemeMode(1)
        try {
            ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
                compose.waitText("제주도 3박4일")
                shot("8_home_large_light")
            }
        } finally {
            ctx.repo.setFontScale(1.0f); ctx.repo.setThemeMode(0)
        }
    }

    @Test @Config(qualifiers = "w884dp-h832dp-xhdpi")
    fun foldUnfolded() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            shot("7_fold_unfolded")
        }
    }
}

// Tests that change a lot of data: one class each, so each gets its own JVM and database.

class LockUiTest : SeededUiTest() {
    /** Lock a collection, see it hidden everywhere, open it, and find it locked again after going home. */
    @Test fun lockCollection() {
        var asked = 0
        var allow = true
        app.linkbox.ui.OwnerChecks.current = object : app.linkbox.ui.OwnerCheck {
            override fun available(context: Context) = true
            override fun ask(activity: android.app.Activity, title: String, onResult: (Boolean) -> Unit) { asked++; onResult(allow) }
        }
        fun goneText(t: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isEmpty() }
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use { sc ->
            fun secure(): Boolean {
                var f = 0
                sc.onActivity { f = it.window.attributes.flags }
                return f and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
            }
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_모음").performClick()
            compose.waitText("여행 계획")
            compose.onNodeWithText("여행 계획").performClick()
            compose.waitText("사진·동영상 3")
            compose.onNodeWithContentDescription("더보기").performClick()
            compose.onNodeWithText("모음 잠그기").performClick()
            compose.waitText("이 모음을 잠글까요?")
            compose.onNodeWithText("잠그기").performClick()
            compose.waitText("잠갔어요")
            check(asked == 1 && secure()) { "asked $asked" }
            compose.waitText("제주도 3박4일") // still open for the owner

            allow = false
            compose.onNodeWithContentDescription("뒤로").performClick()
            compose.waitText("잠금 모음")
            shot("16_locked_collections")
            check(!secure())
            compose.onNodeWithTag("nav_링크").performClick()
            compose.waitText("홈카페 레시피")
            goneText("제주도 3박4일")

            compose.onNodeWithTag("nav_모음").performClick()
            compose.waitText("여행 계획")
            compose.onNodeWithText("여행 계획").performClick()
            compose.waitText("지문·얼굴이나 화면 잠금으로 열 수 있어요")
            shot("17_lock_gate")
            goneText("제주도 3박4일")
            allow = true
            compose.onNodeWithText("잠금 풀기").performClick()
            compose.waitText("제주도 3박4일")
            check(asked == 3) { "asked $asked" }
        }
        // A notification or widget cannot open a locked link either.
        allow = false
        val id = runBlocking { ctx.repo.dao.getByUrl("https://www.youtube.com/watch?v=abc123XYZ_1")!!.id }
        ctx.repo.lock.lock()
        ActivityScenario.launch<HomeActivity>(Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_LINK_ID, id))
            .also { current = it }.use {
                compose.waitText("잠금 모음에 있는 링크")
                goneText("제주도 3박4일")
            }
    }
}

class TrashAndRemindersUiTest : SeededUiTest() {
    @Test fun trashAndReminders() {
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application)
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val (cafe, photo) = runBlocking {
            ctx.repo.dao.getByUrl("https://blog.naver.com/sample/223000000001")!!.id to
                ctx.repo.media.dao.all().first { it.tagList.contains("정산") }.id
        }
        runBlocking {
            ctx.repo.media.dao.setOcr(photo, "을지로 노포식당\n김치찌개 9,000\n합계 18,000원", app.linkbox.data.MediaOcr.DONE)
            ctx.repo.media.setReminder(photo, System.currentTimeMillis() + 3 * 86_400_000L)
        }
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            // Find the receipt by the text in it.
            compose.waitText("제주도 3박4일")
            compose.onNodeWithTag("nav_앨범").performClick()
            compose.waitText("동영상 1개")
            compose.onNodeWithContentDescription("검색").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("김치찌개")
            compose.waitText("검색 결과")
            compose.onNodeWithContentDescription("식당 영수증").performClick()
            compose.waitText("다시 보기")
            shot("18_viewer_actions")
        }
        val detail = Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_LINK_ID, cafe)
        ActivityScenario.launch<HomeActivity>(detail).also { current = it }.use {
            compose.waitText("성수동 브런치 카페")
            compose.onNodeWithContentDescription("다시 보기 알림").performClick()
            compose.waitText("언제 다시 볼까요?")
            compose.onNodeWithText("일주일 뒤").performClick()
            compose.waitUntil(10_000) { runBlocking { ctx.repo.getLink(cafe)!!.remindAt } != null }
            shot("19_detail_reminder")
            compose.onNodeWithContentDescription("더보기").performClick()
            compose.onNodeWithText("삭제").performClick()
            compose.waitText("휴지통으로 옮길까요?")
            compose.onNodeWithText("옮기기").performClick()
            compose.waitUntil(10_000) { runBlocking { ctx.repo.getLink(cafe)!!.deletedAt } != null }

            compose.waitText("제주도 3박4일")
            compose.onNodeWithContentDescription("설정").performClick()
            compose.waitText("1개 기다리는 중")
            shot("20_settings_kept")
            compose.onNodeWithText("다시 보기 알림").performClick()
            compose.waitText("식당 영수증")
            shot("21_reminders")
            compose.onNodeWithContentDescription("뒤로").performClick()
            compose.waitText("1개 · 지운 지")
            compose.onNodeWithText("휴지통").performClick()
            compose.waitText("30일 뒤 완전히 지워져요")
            compose.onNodeWithText("성수동 브런치 카페", substring = true).performClick()
            compose.waitText("1개 선택")
            shot("22_trash")
            compose.onNodeWithText("되살리기").performClick()
            compose.waitText("휴지통이 비어 있어요")
            check(runBlocking { ctx.repo.getLink(cafe)!!.deletedAt } == null)
        }
    }
}

class UndoUiTest : SeededUiTest() {
    @Test fun undoAfterDeletingMany() {
        ActivityScenario.launch(HomeActivity::class.java).also { current = it }.use {
            compose.waitText("제주도 3박4일")
            compose.onAllNodesWithText("10분 전신 홈트 루틴", substring = true)[0].performTouchInput { down(center); advanceEventTime(1200); up() }
            compose.waitText("1개 선택")
            compose.onNodeWithContentDescription("더보기").performClick()
            compose.onNodeWithText("전체 선택").performClick()
            compose.waitText("8개 선택")
            compose.onNodeWithContentDescription("삭제").performClick()
            compose.waitText("휴지통으로 옮길까요?")
            compose.onNodeWithText("옮기기").performClick()
            compose.waitText("8개를 휴지통으로 옮겼어요")
            compose.waitText("아직 저장한 게 없어요")
            shot("23_undo")
            compose.onNodeWithText("되돌리기").performClick()
            compose.waitText("제주도 3박4일")
            check(runBlocking { ctx.repo.dao.allLinks().size } == 8)
        }
    }
}
