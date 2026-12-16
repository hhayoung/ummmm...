package app.linkbox

import app.linkbox.data.LinkStatus
import app.linkbox.fetch.MetadataFetcher
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FetcherTest {
    private data class Fixture(val code: Int, val body: ByteArray, val type: String = "text/html; charset=utf-8")

    private fun fetcher(routes: Map<String, Fixture>, log: MutableList<String> = mutableListOf()): MetadataFetcher {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            log += url + " UA=" + chain.request().header("User-Agent")!!.take(20)
            val f = routes.entries.firstOrNull { url.startsWith(it.key) }?.value ?: Fixture(404, "nf".toByteArray())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(f.code).message("x")
                .body(f.body.toResponseBody(f.type.toMediaType())).build()
        }).build()
        return MetadataFetcher(client)
    }

    private fun html(s: String) = Fixture(200, s.toByteArray())

    @Test fun youtube() = runBlocking {
        val page = """<html><head><meta property="og:title" content="og title"><meta name="keywords" content="캠핑, 장비">
            <script>var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"abc123XYZ_-","keywords":["캠핑","제주"],"shortDescription":"제주 캠핑장 소개\n#캠핑 #제주\n\"따옴표\" 포함","author":"캠핑채널"}};</script></head></html>"""
        val f = fetcher(mapOf(
            "https://www.youtube.com/oembed" to html("""{"title":"제주 캠핑 브이로그","author_name":"캠핑채널","thumbnail_url":"https://i.ytimg.com/vi/abc/hq.jpg"}"""),
            "https://www.youtube.com/watch" to html(page),
        ))
        val m = f.fetch("https://www.youtube.com/watch?v=abc123XYZ_-")
        println(m)
        assertEquals("제주 캠핑 브이로그", m.title)
        assertEquals("캠핑채널", m.author)
        assertTrue(m.description!!.contains("\"따옴표\""))
        assertTrue(m.keywords.containsAll(listOf("캠핑", "제주", "#캠핑", "#제주")))
        assertEquals(LinkStatus.ALIVE, f.check("https://www.youtube.com/watch?v=abc123XYZ_-"))
        val dead = fetcher(mapOf("https://www.youtube.com/watch" to html("""{"playabilityStatus":{"status":"ERROR","reason":"동영상을 재생할 수 없음"}}""")))
        assertEquals(LinkStatus.DEAD, dead.check("https://www.youtube.com/watch?v=abc123XYZ_-"))
    }

    @Test fun naverBlog() = runBlocking {
        val log = mutableListOf<String>()
        val page = """<html><head><meta property="og:title" content="제주 맛집 정리 : 네이버 블로그">
            <meta property="og:description" content="짧은 설명"><meta property="og:image" content="https://blogthumb.pstatic.net/a.jpg"></head>
            <body><div class="blog_author"><strong>여행자</strong></div><div class="se-main-container"><p>첫 번째 식당은 흑돼지 집입니다.</p><p>두 번째는 고기국수.</p></div></body></html>"""
        val f = fetcher(mapOf("https://m.blog.naver.com/myid/223" to html(page)), log)
        val m = f.fetch("https://blog.naver.com/myid/223")
        println(m); println(log)
        assertEquals("제주 맛집 정리", m.title)
        assertEquals("여행자", m.author)
        assertTrue(m.contentText!!.contains("흑돼지"))
        val gone = fetcher(mapOf("https://m.blog.naver.com/" to html("<html><body>삭제되었거나 존재하지 않는 게시물입니다.</body></html>")))
        assertEquals(LinkStatus.DEAD, gone.check("https://blog.naver.com/myid/223"))
    }

    @Test fun instagram() = runBlocking {
        val log = mutableListOf<String>()
        val page = """<html><head><meta property="og:title" content="여행자 on Instagram: &quot;오늘의 카페 #카페 #성수&quot;">
            <meta property="og:description" content="120 likes, 4 comments - traveler on May 1, 2025: &quot;오늘의 카페 추천 #카페 #성수&quot;. ">
            <meta property="og:image" content="https://scontent.cdninstagram.com/x.jpg"></head></html>"""
        val f = fetcher(mapOf("https://www.instagram.com/p/" to html(page)), log)
        val m = f.fetch("https://www.instagram.com/p/C1abc/")
        println(m); println(log)
        assertEquals("오늘의 카페 추천 #카페 #성수", m.description)
        assertTrue(m.keywords.containsAll(listOf("#카페", "#성수")))
        assertTrue(log.first().contains("facebookexternal"))
    }

    @Test fun eucKrGenericAndStatus() = runBlocking {
        val body = "<html><head><title>한글 제목</title><meta name=\"description\" content=\"설명입니다\"></head><body><article>본문 내용이 충분히 길게 들어갑니다. 본문 내용이 충분히 길게.</article></body></html>"
            .toByteArray(charset("EUC-KR"))
        val f = fetcher(mapOf(
            "https://old.example.kr/" to Fixture(200, body, "text/html; charset=EUC-KR"),
            "https://gone.example.com/" to Fixture(404, "x".toByteArray()),
        ))
        val m = f.fetch("https://old.example.kr/page")
        println(m)
        assertEquals("한글 제목", m.title)
        assertEquals("설명입니다", m.description)
        assertTrue(m.contentText!!.startsWith("본문"))
        assertEquals(LinkStatus.DEAD, f.check("https://gone.example.com/x"))
        assertEquals(LinkStatus.ALIVE, f.check("https://old.example.kr/page"))
    }
}
