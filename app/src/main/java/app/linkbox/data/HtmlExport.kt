package app.linkbox.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Share file as one self-contained web page.
 *
 * Someone without the app opens it in any browser and sees the links as gallery cards.
 * The app reads the same file back: the [LinkBoxFile] JSON sits inside
 * `<script type="application/json" id="linkbox-data">`.
 */
object HtmlExport {
    const val EXTENSION = ".html"
    const val MIME = "text/html"
    private const val DATA_ID = "linkbox-data"

    /** Returns the embedded JSON when [html] is a 어디있더라 page, else null. */
    fun extractJson(html: String): String? {
        val marker = html.indexOf("id=\"$DATA_ID\"")
        if (marker < 0) return null
        val start = html.indexOf('>', marker)
        val end = html.indexOf("</script>", start)
        if (start < 0 || end < 0) return null
        return html.substring(start + 1, end).trim()
    }

    const val SCHEME = "eodiitdeora"
    const val HOST = "import"
    private const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024

    /** JSON → raw deflate → base64url, small enough to ride in a link the browser hands to the app. */
    fun encodePayload(json: String): String {
        val deflater = java.util.zip.Deflater(java.util.zip.Deflater.BEST_COMPRESSION, true)
        val bytes = java.io.ByteArrayOutputStream().use { bos ->
            java.util.zip.DeflaterOutputStream(bos, deflater).use { it.write(json.toByteArray()) }
            bos.toByteArray()
        }
        deflater.end()
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** Inverse of [encodePayload]; null for anything malformed or unreasonably large. */
    fun decodePayload(d: String): String? = runCatching {
        val raw = java.util.Base64.getUrlDecoder().decode(d.trim())
        val inflater = java.util.zip.Inflater(true)
        try {
            java.util.zip.InflaterInputStream(raw.inputStream(), inflater).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_PAYLOAD_BYTES) return null
                }
                out.toString(Charsets.UTF_8.name())
            }
        } finally {
            inflater.end()
        }
    }.getOrNull()

    /** Android intent: link (Chrome, Samsung Internet, in-app browsers) and the plain scheme link. */
    fun importLinks(payload: String): Pair<String, String> =
        "intent://$HOST?d=$payload#Intent;scheme=$SCHEME;end" to "$SCHEME://$HOST?d=$payload"

    fun looksLikeHtml(text: String): Boolean {
        val head = text.take(512).trimStart().lowercase()
        return head.startsWith("<!doctype html") || head.startsWith("<html")
    }

    /**
     * @param json the [file] already encoded as JSON
     * @param images one entry per link: a data: URI, an https image URL, or null
     */
    fun build(file: LinkBoxFile, json: String, images: List<String?>): String {
        val (intentLink, schemeLink) = importLinks(encodePayload(json))
        val title = file.title?.takeIf { it.isNotBlank() } ?: "링크 모음"
        val date = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).format(Date(file.exportedAt))
        val description = file.collections.singleOrNull()?.description.orEmpty()
        val chips = file.collections.map { it.name }.distinct()

        return buildString {
            append("<!DOCTYPE html>\n<html lang=\"ko\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">\n")
            append("<meta name=\"color-scheme\" content=\"dark\">\n<meta name=\"theme-color\" content=\"#111114\">\n")
            append("<meta name=\"generator\" content=\"어디있더라\">\n")
            append("<title>").append(esc(title)).append(" · 어디있더라</title>\n")
            append("<style>").append(CSS).append("</style>\n</head>\n<body>\n<main>\n")

            // ---- header
            append("<header>\n<div class=\"brand\">어디있더라<b>?</b></div>\n")
            append("<h1>").append(esc(title)).append("</h1>\n")
            if (description.isNotBlank()) append("<p class=\"desc\">").append(esc(description)).append("</p>\n")
            append("<p class=\"meta\">링크 ").append(file.links.size).append("개 · ").append(date).append(" 공유</p>\n")
            append("</header>\n")

            // ---- open in the app
            append("<div class=\"save\">\n<a id=\"save\" class=\"savebtn\" href=\"").append(esc(intentLink))
            append("\" data-scheme=\"").append(esc(schemeLink)).append("\">어디있더라에 저장하기</a>\n")
            append("<p class=\"savesub\">앱이 있으면 링크 ").append(file.links.size).append("개가 모음·태그·요약과 함께 바로 저장돼요.</p>\n")
            append("<p id=\"noapp\" class=\"noapp\" hidden>앱이 열리지 않았나요? 맨 아래 '앱이 없다면'을 보세요. ")
            append("카카오톡에서 안 되면 오른쪽 위 메뉴에서 '다른 브라우저로 열기'를 누른 뒤 다시 눌러 보세요.</p>\n</div>\n")

            // ---- search + chips
            append("<div class=\"tools\">\n<label class=\"search\"><svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14\"/></svg>")
            append("<input id=\"q\" type=\"search\" placeholder=\"제목·요약·#태그로 찾기\" autocomplete=\"off\"></label>\n")
            if (chips.size > 1) {
                append("<nav class=\"chips\"><button class=\"chip on\" data-c=\"\">전체</button>")
                chips.forEach { append("<button class=\"chip\" data-c=\"").append(esc(it)).append("\">").append(esc(it)).append("</button>") }
                append("</nav>\n")
            }
            append("<p id=\"count\" class=\"count\"></p>\n</div>\n")

            // ---- cards
            append("<section id=\"grid\" class=\"grid\">\n")
            file.links.forEachIndexed { i, l -> card(l, images.getOrNull(i)) }
            append("</section>\n<p id=\"none\" class=\"none\" hidden>찾는 링크가 없어요</p>\n")

            // ---- footer
            append("<footer>\n<div class=\"tip\"><b>어디있더라 앱이 있다면</b>")
            append("위의 '어디있더라에 저장하기'를 누르거나, 이 파일을 '어디있더라'로 열면 링크 ").append(file.links.size)
            append("개가 모음·태그·요약과 함께 한 번에 저장돼요.</div>\n")
            append("<div class=\"tip\"><b>앱이 없다면</b>")
            append("보낸 사람에게 '어디있더라-설치파일' zip을 받아 풀고, 안의 apk를 누르면 설치돼요. 함께 받았다면 그 파일이에요. (안드로이드 전용, 설치 중 '출처를 알 수 없는 앱' 허용 필요)</div>\n")
            append("<p class=\"made\">어디있더라 · 봤던 거, 다시 찾느라 고생하지 않게</p>\n</footer>\n</main>\n")

            // ---- data for the app (every '<' escaped so the JSON cannot end the script early)
            append("<script type=\"application/json\" id=\"").append(DATA_ID).append("\">")
            append(json.replace("<", "\\u003c"))
            append("</script>\n<script>").append(JS).append("</script>\n</body>\n</html>\n")
        }
    }

    private fun StringBuilder.card(l: ExportLink, image: String?) {
        val p = Platform.of(l.platform)
        val color = String.format("#%06X", p.color and 0xFFFFFF)
        val href = l.url.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: "#"
        val title = l.title.ifBlank { l.url }
        val by = l.author.ifBlank { l.siteName.ifBlank { host(l.url) } }
        val lines = l.summary.lines().map { it.trim().removePrefix("•").removePrefix("-").trim() }.filter { it.isNotBlank() }
        val search = listOf(title, l.summary, l.description, l.author, l.siteName, l.tags.joinToString(" ") { "#$it" }, l.keywords)
            .joinToString(" ").lowercase()

        append("<a class=\"card\" href=\"").append(esc(href)).append("\" target=\"_blank\" rel=\"noopener noreferrer\"")
        append(" data-s=\"").append(esc(search)).append("\" data-c=\"").append(esc(l.collections.joinToString("\t"))).append("\">")
        append("<div class=\"img\" style=\"--pc:").append(color).append("\">")
        append("<span class=\"ph\">").append(esc(p.label)).append("</span>")
        if (image != null) {
            append("<img src=\"").append(esc(image)).append("\" alt=\"\" loading=\"lazy\" referrerpolicy=\"no-referrer\" onerror=\"this.remove()\">")
        }
        append("<span class=\"pill\">").append(esc(p.label)).append("</span>")
        if (l.summaryType == SummaryType.AI) append("<span class=\"ai\">AI 요약</span>")
        append("</div><div class=\"body\">")
        append("<h2>").append(esc(title)).append("</h2>")
        when {
            lines.isEmpty() -> if (l.description.isNotBlank()) append("<p class=\"cap\">").append(esc(l.description)).append("</p>")
            l.summaryType == SummaryType.CAPTION -> append("<p class=\"cap\">").append(esc(lines.joinToString(" "))).append("</p>")
            else -> {
                append("<ol>")
                lines.take(3).forEach { append("<li>").append(esc(it)).append("</li>") }
                append("</ol>")
            }
        }
        if (l.tags.isNotEmpty()) append("<p class=\"tags\">").append(esc(l.tags.take(5).joinToString("  ") { "#$it" })).append("</p>")
        append("<p class=\"by\">").append(esc(by)).append("</p>")
        append("</div></a>\n")
    }

    private fun host(url: String) = runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull() ?: ""

    fun esc(s: String): String = buildString(s.length) {
        s.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private val CSS = """
*{box-sizing:border-box;margin:0;padding:0}
html{-webkit-text-size-adjust:100%}
body{background:#111114;color:#F2F2F5;font-family:Pretendard,"Pretendard Variable",-apple-system,BlinkMacSystemFont,"Apple SD Gothic Neo","Noto Sans KR","Malgun Gothic",system-ui,sans-serif;letter-spacing:-.01em;line-height:1.45}
main{max-width:1120px;margin:0 auto;padding:max(20px,env(safe-area-inset-top)) 14px 40px}
header{padding:8px 6px 14px}
.brand{font-size:15px;font-weight:900;color:#9A9AA6}
.brand b{color:#7CF0C3}
h1{font-size:28px;font-weight:900;letter-spacing:-.03em;margin-top:6px;word-break:keep-all}
.desc{color:#C9C9D2;font-size:15px;margin-top:6px}
.meta{color:#8E8E99;font-size:13px;margin-top:6px}
.save{padding:4px 0 14px}
.savebtn{display:flex;align-items:center;justify-content:center;height:54px;border-radius:27px;background:#7CF0C3;color:#0B1F18;font-size:17px;font-weight:900;text-decoration:none;box-shadow:0 6px 24px rgba(124,240,195,.25)}
.savebtn:active{transform:scale(.98)}
.savesub{color:#9A9AA6;font-size:12.5px;text-align:center;margin-top:8px}
.noapp{background:#2A2A33;color:#F2F2F5;border-radius:12px;padding:12px 14px;font-size:13px;margin-top:10px;line-height:1.5}
.tools{position:sticky;top:0;z-index:2;background:linear-gradient(#111114 80%,rgba(17,17,20,0));padding:6px 0 10px}
.search{display:flex;align-items:center;gap:10px;height:46px;border-radius:23px;background:#24242A;padding:0 16px}
.search svg{width:20px;height:20px;fill:#7CF0C3;flex:none}
.search input{flex:1;min-width:0;background:none;border:0;outline:0;color:#F2F2F5;font:inherit;font-size:15px}
.search input::placeholder{color:#8E8E99}
.chips{display:flex;gap:8px;overflow-x:auto;padding-top:10px;scrollbar-width:none}
.chip{flex:none;border:0;border-radius:999px;background:#24242A;color:#C9C9D2;font:inherit;font-size:13px;font-weight:600;padding:7px 14px}
.chip.on{background:#7CF0C3;color:#0B1F18;font-weight:800}
.count{color:#8E8E99;font-size:12px;padding:8px 6px 0;min-height:1em}
.grid{column-width:140px;column-gap:10px}
.card{display:block;break-inside:avoid;margin-bottom:10px;border-radius:16px;overflow:hidden;background:#1C1C21;color:inherit;text-decoration:none;-webkit-tap-highlight-color:transparent}
.card:active{transform:scale(.985)}
.img{position:relative;min-height:96px;background:linear-gradient(135deg,var(--pc),#16161a 140%)}
.img img{display:block;width:100%;height:auto;position:relative}
.ph{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;font-weight:800;font-size:15px;color:rgba(255,255,255,.85)}
.pill,.ai{position:absolute;font-size:10.5px;font-weight:800;color:#fff;background:rgba(0,0,0,.55);border-radius:999px;padding:3px 8px}
.pill{left:8px;bottom:8px}
.ai{right:8px;top:8px;color:#7CF0C3}
.body{padding:10px 11px 12px}
h2{font-size:14px;font-weight:800;line-height:1.35;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;word-break:break-all}
ol{list-style:none;counter-reset:n;margin-top:6px}
ol li{counter-increment:n;position:relative;padding-left:15px;font-size:12px;color:#B4B4BF;line-height:1.45;margin-top:3px}
ol li:before{content:counter(n);position:absolute;left:0;color:#7CF0C3;font-weight:800}
.cap{margin-top:5px;font-size:12px;color:#B4B4BF;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.tags{margin-top:6px;font-size:11.5px;font-weight:700;color:#7CF0C3;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.by{margin-top:6px;font-size:11px;color:#8E8E99;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.none{text-align:center;color:#8E8E99;padding:48px 0}
footer{margin-top:22px}
.tip+.tip{margin-top:10px}
.tip{background:#1C1C21;border-radius:16px;padding:14px 16px;font-size:13.5px;color:#C9C9D2;line-height:1.55}
.tip b{display:block;color:#7CF0C3;font-size:14px;margin-bottom:3px}
.made{text-align:center;color:#5E5E6A;font-size:12px;margin-top:18px}
@media(min-width:700px){h1{font-size:34px}.grid{column-width:200px}}
""".trimIndent().replace("\n", "")

    private val JS = """
(function(){
var save=document.getElementById('save'),noapp=document.getElementById('noapp');
if(save){
if(!/Android/i.test(navigator.userAgent)){save.href=save.getAttribute('data-scheme');}
save.addEventListener('click',function(){setTimeout(function(){if(!document.hidden){noapp.hidden=false;}},2200);});
}
var q=document.getElementById('q'),cards=[].slice.call(document.querySelectorAll('.card')),
count=document.getElementById('count'),none=document.getElementById('none'),col='';
function run(){var words=q.value.toLowerCase().split(/\s+/).filter(Boolean),n=0;
cards.forEach(function(c){var s=c.getAttribute('data-s'),ok=words.every(function(w){return s.indexOf(w)>=0;});
if(ok&&col){ok=c.getAttribute('data-c').split('\t').indexOf(col)>=0;}
c.style.display=ok?'':'none';if(ok)n++;});
count.textContent=(words.length||col)?n+'개 보임':'';none.hidden=n>0;}
q.addEventListener('input',run);
[].forEach.call(document.querySelectorAll('.chip'),function(b){b.addEventListener('click',function(){
col=b.getAttribute('data-c');[].forEach.call(document.querySelectorAll('.chip'),function(x){x.classList.toggle('on',x===b);});run();});});
})();
""".trimIndent()
}
