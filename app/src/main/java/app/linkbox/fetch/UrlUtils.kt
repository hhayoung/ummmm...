package app.linkbox.fetch

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

object UrlUtils {
    private val URL_REGEX = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private val WWW_REGEX = Regex("""(?<![\w/.])www\.[^\s<>"'`]+""", RegexOption.IGNORE_CASE)

    private val TRACKING_PARAMS = setOf(
        "fbclid", "gclid", "dclid", "igsh", "igshid", "mibextid", "ref_src", "ref_url",
        "si", "feature", "pp", "share_id", "sfnsn", "rdid", "xmt", "slof", "from_view",
        "trackingid", "is_from_webapp", "sender_device", "_r", "_t",
    )

    /** Extracts all URLs from arbitrary shared text, in order, without duplicates. */
    fun extractUrls(text: String): List<String> {
        val found = LinkedHashSet<String>()
        URL_REGEX.findAll(text).forEach { found += trimTrailing(it.value) }
        if (found.isEmpty()) WWW_REGEX.findAll(text).forEach { found += "https://" + trimTrailing(it.value) }
        return found.toList()
    }

    private fun trimTrailing(u: String): String {
        var s = u
        while (s.isNotEmpty() && s.last() in ".,;:!?)]}>'\"…。、") {
            // Keep a closing paren if the URL contains a matching opening one (e.g. wikipedia).
            if (s.last() == ')' && s.count { it == '(' } >= s.count { it == ')' }) break
            s = s.dropLast(1)
        }
        return s
    }

    /** The shared text with URLs removed – often the content title (YouTube, Naver apps). */
    fun textWithoutUrls(text: String): String =
        text.replace(URL_REGEX, " ").replace(Regex("\\s+"), " ").trim().trim('-', '|', ':', '·').trim()

    /** Canonical form used for duplicate detection. */
    fun normalize(raw: String): String {
        val input = raw.trim()
        val uri = try {
            URI(if (input.contains("://")) input else "https://$input")
        } catch (e: Exception) {
            return input
        }
        val scheme = (uri.scheme ?: "https").lowercase()
        var host = uri.host?.lowercase() ?: return input
        var path = uri.rawPath ?: ""
        val params = parseQuery(uri.rawQuery)

        // ---- platform specific ----
        when {
            host == "youtu.be" -> {
                val id = path.trim('/').substringBefore('/')
                host = "www.youtube.com"; path = "/watch"
                params.removeAll { it.first == "v" }
                params.add(0, "v" to id)
            }
            host == "m.youtube.com" || host == "youtube.com" -> host = "www.youtube.com"
            host == "m.blog.naver.com" -> host = "blog.naver.com"
            host == "m.facebook.com" || host == "mobile.facebook.com" || host == "web.facebook.com" -> host = "www.facebook.com"
            host == "mobile.twitter.com" || host == "twitter.com" || host == "www.twitter.com" -> host = "x.com"
            host == "instagram.com" -> host = "www.instagram.com"
        }
        if (host == "blog.naver.com" && (path.equals("/PostView.naver", true) || path.equals("/PostView.nhn", true))) {
            val blogId = params.firstOrNull { it.first == "blogId" }?.second
            val logNo = params.firstOrNull { it.first == "logNo" }?.second
            if (blogId != null && logNo != null) {
                path = "/$blogId/$logNo"
                params.clear()
            }
        }
        if (host == "blog.naver.com" && Regex("^/[^/]+/\\d+$").matches(path)) params.clear()
        if (host.endsWith("instagram.com")) {
            params.retainAll { it.first == "img_index" }
        }

        params.removeAll { (k, _) ->
            val key = k.lowercase()
            key.startsWith("utm_") || key in TRACKING_PARAMS ||
                ((host == "x.com") && (key == "s" || key == "t"))
        }
        if (path.isEmpty()) path = "/"
        if (path.length > 1 && path.endsWith("/") && !host.endsWith("instagram.com")) path = path.trimEnd('/')
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&") { (k, v) ->
            if (v == null) k else "$k=$v"
        }
        val portPart = if (uri.port == -1 || uri.port == 443 || uri.port == 80) "" else ":${uri.port}"
        return "$scheme://$host$portPart$path$query"
    }

    private fun parseQuery(q: String?): MutableList<Pair<String, String?>> {
        if (q.isNullOrEmpty()) return mutableListOf()
        return q.split('&').filter { it.isNotEmpty() }.map {
            val i = it.indexOf('=')
            if (i < 0) it to null else it.substring(0, i) to it.substring(i + 1)
        }.toMutableList()
    }

    fun queryParam(url: String, name: String): String? = try {
        parseQuery(URI(url).rawQuery).firstOrNull { it.first == name }?.second
            ?.let { URLDecoder.decode(it, "UTF-8") }
    } catch (e: Exception) {
        null
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun youtubeVideoId(url: String): String? {
        val uri = try { URI(url) } catch (e: Exception) { return null }
        val host = uri.host ?: return null
        val path = uri.path ?: ""
        return when {
            host.contains("youtu.be") -> path.trim('/').substringBefore('/')
            path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/embed/") ->
                path.split('/').getOrNull(2)
            else -> queryParam(url, "v")
        }?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{6,20}")) }
    }

    /** Naver blog desktop pages wrap the post in an iframe; the mobile page contains it directly. */
    fun naverBlogMobileUrl(url: String): String? {
        val uri = try { URI(url) } catch (e: Exception) { return null }
        val host = uri.host ?: return null
        if (!host.endsWith("blog.naver.com")) return null
        val path = uri.path ?: ""
        val m = Regex("^/([^/]+)/(\\d+)").find(path)
        if (m != null) return "https://m.blog.naver.com/${m.groupValues[1]}/${m.groupValues[2]}"
        val blogId = queryParam(url, "blogId")
        val logNo = queryParam(url, "logNo")
        if (blogId != null && logNo != null) return "https://m.blog.naver.com/$blogId/$logNo"
        return null
    }

    fun fallbackTitle(url: String): String = try {
        val u = URI(url)
        (u.host?.removePrefix("www.") ?: "") + (u.path?.takeIf { it.length > 1 }?.let { URLDecoder.decode(it, "UTF-8") } ?: "")
    } catch (e: Exception) {
        url
    }
}
