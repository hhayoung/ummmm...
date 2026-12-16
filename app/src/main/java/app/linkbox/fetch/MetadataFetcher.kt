package app.linkbox.fetch

import app.linkbox.data.LinkStatus
import app.linkbox.data.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class PageMeta(
    val finalUrl: String,
    val title: String? = null,
    val description: String? = null,
    val imageUrl: String? = null,
    val siteName: String? = null,
    val author: String? = null,
    val keywords: List<String> = emptyList(),
    val contentText: String? = null,
)

class HttpStatusException(val code: Int) : IOException("HTTP $code")

class MetadataFetcher(
    val client: OkHttpClient = defaultClient(),
) {
    companion object {
        const val UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 15; SM-S938N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val UA_BOT = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
        private const val MAX_BYTES = 3L * 1024 * 1024
        private const val MAX_CONTENT_CHARS = 6000
        private val HASHTAG = Regex("""#([\p{L}\p{N}_]{1,40})""")
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private class Page(val finalUrl: String, val code: Int, val contentType: String?, val bytes: ByteArray) {
        val isHtml get() = contentType == null || contentType.contains("html") || contentType.contains("xml")
        private val charsetName: String? = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
            .find(contentType ?: "")?.groupValues?.get(1)
            ?.takeIf { runCatching { java.nio.charset.Charset.isSupported(it) }.getOrDefault(false) }

        fun doc(): Document = Jsoup.parse(ByteArrayInputStream(bytes), charsetName, finalUrl)
        fun text(): String = String(bytes, charsetName?.let { java.nio.charset.Charset.forName(it) } ?: Charsets.UTF_8)
    }

    private fun get(url: String, ua: String, referer: String? = null): Page {
        val req = Request.Builder().url(url)
            .header("User-Agent", ua)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.7,en;q=0.6")
            .apply { if (referer != null) header("Referer", referer) }
            .build()
        client.newCall(req).execute().use { resp -> return readPage(resp) }
    }

    private fun readPage(resp: Response): Page {
        val body = resp.body
        val bytes = if (body == null) ByteArray(0) else {
            val src = body.source()
            src.request(MAX_BYTES)
            val n = minOf(src.buffer.size, MAX_BYTES)
            src.buffer.readByteArray(n)
        }
        val type = resp.header("Content-Type") ?: body?.contentType()?.toString()
        return Page(resp.request.url.toString(), resp.code, type, bytes)
    }

    // ------------------------------------------------------------------ analysis

    suspend fun fetch(url: String): PageMeta = withContext(Dispatchers.IO) {
        when (Platform.fromUrl(url)) {
            Platform.YOUTUBE -> fetchYoutube(url)
            Platform.NAVER_BLOG -> fetchNaverBlog(url)
            Platform.INSTAGRAM, Platform.FACEBOOK, Platform.THREADS, Platform.X, Platform.TIKTOK ->
                fetchSocial(url)
            else -> fetchGeneric(url)
        }
    }

    private fun fetchGeneric(url: String): PageMeta {
        val page = get(url, UA_MOBILE)
        val finalPlatform = Platform.fromUrl(page.finalUrl)
        // Short links (naver.me, fb.watch, vt.tiktok.com...) resolve to a platform page.
        if (finalPlatform != Platform.WEB && finalPlatform != Platform.NAVER && finalPlatform != Platform.TISTORY &&
            Platform.fromUrl(url) != finalPlatform
        ) {
            return when (finalPlatform) {
                Platform.YOUTUBE -> fetchYoutube(page.finalUrl)
                Platform.NAVER_BLOG -> fetchNaverBlog(page.finalUrl)
                else -> fetchSocial(page.finalUrl)
            }
        }
        if (finalPlatform == Platform.NAVER_BLOG) return fetchNaverBlog(page.finalUrl)
        if (page.code >= 400) throw HttpStatusException(page.code)
        if (!page.isHtml) {
            return PageMeta(
                finalUrl = page.finalUrl,
                title = UrlUtils.fallbackTitle(page.finalUrl),
                description = page.contentType?.substringBefore(';'),
            )
        }
        val meta = parseDocument(page.doc(), page.finalUrl)
        if (meta.title.isNullOrBlank() && meta.description.isNullOrBlank()) {
            // Some sites only serve metadata to link-preview crawlers.
            runCatching {
                val bot = get(url, UA_BOT)
                if (bot.code < 400 && bot.isHtml) return parseDocument(bot.doc(), bot.finalUrl)
            }
        }
        return meta
    }

    private fun fetchSocial(url: String): PageMeta {
        var page = get(url, UA_BOT)
        var meta = if (page.code < 400 && page.isHtml) parseDocument(page.doc(), page.finalUrl) else null
        if (meta == null || meta.title.isNullOrBlank()) {
            val second = get(url, UA_MOBILE)
            if (second.code < 400 && second.isHtml) {
                val m2 = parseDocument(second.doc(), second.finalUrl)
                if (!m2.title.isNullOrBlank()) {
                    meta = m2; page = second
                }
            }
        }
        if (meta == null) throw HttpStatusException(page.code)
        // Social pages are mostly UI chrome; the caption lives in description/title.
        val caption = cleanSocialCaption(meta.description ?: meta.title ?: "")
        val keywords = (meta.keywords + hashtags(caption)).distinct()
        return meta.copy(
            finalUrl = if (Platform.fromUrl(page.finalUrl) == Platform.fromUrl(url)) page.finalUrl else url,
            description = caption.ifBlank { meta.description },
            keywords = keywords,
            contentText = caption,
        )
    }

    /** Instagram descriptions look like: 123 likes, 4 comments - user on May 1, 2025: "caption" */
    private fun cleanSocialCaption(s: String): String {
        val m = Regex("""^[^:]{0,160}?:\s*["“](.*)["”]\.?\s*$""", RegexOption.DOT_MATCHES_ALL).find(s.trim())
        return (m?.groupValues?.get(1) ?: s).trim()
    }

    private fun fetchNaverBlog(url: String): PageMeta {
        val mobile = UrlUtils.naverBlogMobileUrl(url) ?: url
        val page = get(mobile, UA_MOBILE, referer = "https://m.blog.naver.com/")
        if (page.code >= 400) throw HttpStatusException(page.code)
        val doc = page.doc()
        val base = parseDocument(doc, page.finalUrl)
        val body = doc.selectFirst(".se-main-container, #viewTypeSelector, .post_ct, #postViewArea")
        val content = body?.let { normalizeSpace(it.text()) }?.take(MAX_CONTENT_CHARS)
        val author = doc.selectFirst(".blog_author strong, .nick, .user_name")?.text()?.trim()
        val tags = doc.select(".post_tag a, .tag_area a, .wrap_tag a").map { it.text().trim().trimStart('#') }
            .filter { it.isNotBlank() }
        val title = base.title?.removeSuffix(" : 네이버 블로그")?.trim()
        return base.copy(
            finalUrl = UrlUtils.normalize(page.finalUrl),
            title = title,
            siteName = base.siteName ?: "네이버 블로그",
            author = author ?: base.author,
            keywords = (base.keywords + tags + hashtags(content ?: "")).distinct(),
            contentText = content ?: base.contentText,
        )
    }

    private fun fetchYoutube(url: String): PageMeta {
        val videoId = UrlUtils.youtubeVideoId(url)
        var title: String? = null
        var author: String? = null
        var thumb: String? = null
        runCatching {
            val o = get("https://www.youtube.com/oembed?format=json&url=" + UrlUtils.encode(url), UA_DESKTOP)
            if (o.code == 200) {
                val obj = json.parseToJsonElement(o.text()) as JsonObject
                title = obj["title"]?.jsonPrimitive?.content
                author = obj["author_name"]?.jsonPrimitive?.content
                thumb = obj["thumbnail_url"]?.jsonPrimitive?.content
            }
        }
        val page = get(url, UA_DESKTOP)
        if (page.code >= 400 && title == null) throw HttpStatusException(page.code)
        val html = page.text()
        val doc = Jsoup.parse(html, page.finalUrl)
        val base = parseDocument(doc, page.finalUrl)
        val fullDescription = jsonStringField(html, "shortDescription")
        val ytKeywords = Regex(""""keywords":(\[[^\]]*\])""").find(html)?.groupValues?.get(1)?.let { arr ->
            runCatching { (json.parseToJsonElement(arr) as JsonArray).map { it.jsonPrimitive.content } }.getOrNull()
        } ?: emptyList()
        val channel = author ?: jsonStringField(html, "ownerChannelName") ?: jsonStringField(html, "author")
        val desc = fullDescription ?: base.description
        return PageMeta(
            finalUrl = page.finalUrl,
            title = title ?: base.title?.removeSuffix(" - YouTube"),
            description = desc,
            imageUrl = thumb ?: videoId?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" } ?: base.imageUrl,
            siteName = "YouTube",
            author = channel,
            keywords = (ytKeywords + base.keywords + hashtags(desc ?: "")).distinct(),
            contentText = desc,
        )
    }

    private fun jsonStringField(html: String, field: String): String? {
        val m = Regex("\"" + field + "\":\"((?:\\\\.|[^\"\\\\])*)\"").find(html) ?: return null
        return runCatching { json.decodeFromString<String>("\"" + m.groupValues[1] + "\"") }.getOrNull()
    }

    private fun parseDocument(doc: Document, url: String): PageMeta {
        fun meta(vararg keys: String): String? {
            for (k in keys) {
                val e = doc.selectFirst("meta[property=$k], meta[name=$k], meta[itemprop=$k]")
                val v = e?.attr("content")?.trim()
                if (!v.isNullOrEmpty()) return v
            }
            return null
        }
        fun metaAbs(vararg keys: String): String? {
            for (k in keys) {
                val e = doc.selectFirst("meta[property=$k], meta[name=$k], meta[itemprop=$k]") ?: continue
                val v = e.absUrl("content").ifBlank { e.attr("content") }.trim()
                if (v.isNotEmpty()) return v
            }
            return null
        }
        val title = meta("og:title", "twitter:title") ?: doc.title().takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1")?.text()
        val description = meta("og:description", "twitter:description", "description")
        val image = metaAbs("og:image", "og:image:url", "twitter:image", "twitter:image:src", "image")
            ?: doc.selectFirst("link[rel=image_src]")?.absUrl("href")?.takeIf { it.isNotBlank() }
        val siteName = meta("og:site_name", "application-name", "al:android:app_name")
        val author = meta("author", "article:author", "byl", "dable:author")
        val keywords = buildList {
            meta("keywords", "news_keywords")?.split(',', '，')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?.let { addAll(it) }
            doc.select("meta[property=article:tag]").forEach { add(it.attr("content").trim()) }
        }.filter { it.isNotEmpty() }
        val content = extractMainText(doc)
        return PageMeta(
            finalUrl = url,
            title = title?.let(::normalizeSpace),
            description = description?.let(::normalizeSpace),
            imageUrl = image,
            siteName = siteName,
            author = author,
            keywords = (keywords + hashtags(description ?: "")).distinct(),
            contentText = content,
        )
    }

    private fun extractMainText(doc: Document): String? {
        val d = doc.clone()
        d.select("script, style, noscript, nav, header, footer, aside, form, iframe, svg, button, [role=navigation], .comment, #comments").remove()
        val main = d.selectFirst("article, [itemprop=articleBody], .se-main-container, #articleBodyContents, #dic_area, .article_view, .tt_article_useless_p_margin, .entry-content, main, #content")
            ?: d.body() ?: return null
        val text = normalizeSpace(main.text())
        return text.take(MAX_CONTENT_CHARS).takeIf { it.length > 20 }
    }

    private fun normalizeSpace(s: String) = s.replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    private fun hashtags(s: String): List<String> = HASHTAG.findAll(s).map { "#" + it.groupValues[1] }.toList()

    // ------------------------------------------------------------------ thumbnails

    suspend fun downloadBytes(url: String, referer: String?): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", UA_MOBILE)
                .apply { if (referer != null) header("Referer", referer) }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                if (body.contentLength() > 8L * 1024 * 1024) return@use null
                body.bytes()
            }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ liveness

    /**
     * Returns a LinkStatus value. Throws IOException when the network itself failed,
     * so that the caller does not count it as a dead link.
     */
    suspend fun check(url: String): Int = withContext(Dispatchers.IO) {
        when (Platform.fromUrl(url)) {
            Platform.YOUTUBE -> checkYoutube(url)
            Platform.NAVER_BLOG -> checkNaverBlog(url)
            Platform.INSTAGRAM, Platform.FACEBOOK, Platform.THREADS, Platform.X, Platform.TIKTOK -> checkSocial(url)
            else -> checkGeneric(url)
        }
    }

    private fun statusFromCode(code: Int): Int? = when (code) {
        404, 410 -> LinkStatus.DEAD
        in 200..299 -> LinkStatus.ALIVE
        401, 403, 429, 999 -> LinkStatus.UNVERIFIABLE
        in 500..599 -> throw HttpStatusException(code) // temporary – do not judge
        else -> null
    }

    private fun checkGeneric(url: String): Int {
        val page = get(url, UA_MOBILE)
        return statusFromCode(page.code) ?: LinkStatus.UNVERIFIABLE
    }

    private fun checkYoutube(url: String): Int {
        val page = get(url, UA_DESKTOP)
        statusFromCode(page.code)?.let { if (it != LinkStatus.ALIVE) return it }
        val html = page.text()
        val status = Regex(""""playabilityStatus":\{"status":"([A-Z_]+)"""").find(html)?.groupValues?.get(1)
        return when (status) {
            "OK", "UNPLAYABLE", "LIVE_STREAM_OFFLINE", "CONTENT_CHECK_REQUIRED", "AGE_CHECK_REQUIRED" -> LinkStatus.ALIVE
            "ERROR" -> LinkStatus.DEAD
            "LOGIN_REQUIRED" -> if (html.contains("\"private\"") || html.contains("비공개")) LinkStatus.DEAD else LinkStatus.UNVERIFIABLE
            null -> if (UrlUtils.youtubeVideoId(url) == null) LinkStatus.ALIVE else LinkStatus.UNVERIFIABLE
            else -> LinkStatus.UNVERIFIABLE
        }
    }

    private fun checkNaverBlog(url: String): Int {
        val page = get(UrlUtils.naverBlogMobileUrl(url) ?: url, UA_MOBILE, referer = "https://m.blog.naver.com/")
        statusFromCode(page.code)?.let { if (it != LinkStatus.ALIVE) return it }
        val text = page.text()
        val gone = listOf("존재하지 않는 게시물", "삭제되었거나", "비공개 글", "접근 권한이 없는", "게시물이 삭제")
        if (gone.any { text.contains(it) } && !text.contains("se-main-container")) return LinkStatus.DEAD
        return LinkStatus.ALIVE
    }

    private fun checkSocial(url: String): Int {
        val page = get(url, UA_BOT)
        val s = statusFromCode(page.code) ?: return LinkStatus.UNVERIFIABLE
        if (s != LinkStatus.ALIVE) return s
        if (page.finalUrl.contains("/login") || page.finalUrl.contains("/accounts/")) return LinkStatus.UNVERIFIABLE
        val doc = page.doc()
        val hasOg = doc.selectFirst("meta[property=og:title], meta[property=og:description]") != null
        return if (hasOg) LinkStatus.ALIVE else LinkStatus.UNVERIFIABLE
    }
}
