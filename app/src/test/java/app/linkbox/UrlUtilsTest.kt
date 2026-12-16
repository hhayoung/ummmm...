package app.linkbox

import app.linkbox.data.LinkQuery
import app.linkbox.data.Platform
import app.linkbox.data.Tags
import app.linkbox.fetch.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class UrlUtilsTest {
    @Test fun extractsFromShareText() {
        assertEquals(listOf("https://youtu.be/abc123XYZ_-?si=xyz"),
            UrlUtils.extractUrls("재밌는 영상 https://youtu.be/abc123XYZ_-?si=xyz"))
        assertEquals(listOf("https://naver.me/abc"), UrlUtils.extractUrls("[네이버 블로그] 제목 (https://naver.me/abc)"))
        assertEquals(2, UrlUtils.extractUrls("a https://a.com/1\nb https://b.com/2.").size)
        assertEquals("재밌는 영상", UrlUtils.textWithoutUrls("재밌는 영상 https://youtu.be/abc"))
    }

    @Test fun normalizesPlatforms() {
        assertEquals("https://www.youtube.com/watch?v=abc123XYZ_-",
            UrlUtils.normalize("https://youtu.be/abc123XYZ_-?si=xyz"))
        assertEquals("https://www.youtube.com/watch?v=abc123XYZ_-&t=30",
            UrlUtils.normalize("https://youtu.be/abc123XYZ_-?si=xyz&t=30"))
        assertEquals("https://www.youtube.com/watch?v=abc123XYZ_-",
            UrlUtils.normalize("https://m.youtube.com/watch?v=abc123XYZ_-&feature=share"))
        assertEquals("https://www.youtube.com/shorts/abcdefghijk",
            UrlUtils.normalize("https://youtube.com/shorts/abcdefghijk?si=1"))
        assertEquals("https://www.instagram.com/p/C1abc/",
            UrlUtils.normalize("https://www.instagram.com/p/C1abc/?igsh=MWQ1ZGUxMzBkMA=="))
        assertEquals("https://www.instagram.com/reel/XYZ/",
            UrlUtils.normalize("https://instagram.com/reel/XYZ/?utm_source=ig_web_copy_link"))
        assertEquals("https://blog.naver.com/myid/223456789",
            UrlUtils.normalize("https://m.blog.naver.com/myid/223456789?referrerCode=1"))
        assertEquals("https://blog.naver.com/myid/223456789",
            UrlUtils.normalize("https://blog.naver.com/PostView.naver?blogId=myid&logNo=223456789&redirect=Dlog"))
        assertEquals("https://x.com/user/status/1", UrlUtils.normalize("https://twitter.com/user/status/1?s=20&t=abc"))
        assertEquals("https://www.facebook.com/share/p/abc", UrlUtils.normalize("https://m.facebook.com/share/p/abc/?mibextid=xyz"))
        assertEquals("https://example.com/a?id=3", UrlUtils.normalize("https://Example.com/a/?id=3&utm_source=x&fbclid=y"))
    }

    @Test fun ids() {
        assertEquals("abc123XYZ_-", UrlUtils.youtubeVideoId("https://www.youtube.com/watch?v=abc123XYZ_-"))
        assertEquals("abcdefghijk", UrlUtils.youtubeVideoId("https://www.youtube.com/shorts/abcdefghijk"))
        assertEquals("https://m.blog.naver.com/myid/223456789", UrlUtils.naverBlogMobileUrl("https://blog.naver.com/myid/223456789"))
        assertEquals(Platform.NAVER_BLOG, Platform.fromUrl("https://m.blog.naver.com/a/1"))
        assertEquals(Platform.YOUTUBE, Platform.fromUrl("https://youtu.be/x"))
        assertEquals(Platform.NAVER, Platform.fromUrl("https://naver.me/x"))
        assertEquals(Platform.TISTORY, Platform.fromUrl("https://abc.tistory.com/12"))
    }

    @Test fun tags() {
        assertEquals(listOf("여행", "제주", "맛집"), Tags.fromInput("#여행, 제주 #맛집 여행"))
        assertEquals(",a,b,", Tags.join(listOf("a", "#b", "a")))
    }

    @Test fun queryTokens() {
        assertEquals(listOf("캠핑", "제주 여행", "#맛집", "-광고"), LinkQuery.tokenize("캠핑 \"제주 여행\" #맛집 -광고"))
        val q = LinkQuery(text = "캠핑 #맛집 -광고", collectionId = 3, favoritesOnly = true).toSql()
        println(q.sql)
        assertEquals(5, q.argCount)
    }
}
