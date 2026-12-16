package app.linkbox.fetch

import android.content.Context
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.summarization.Summarization
import com.google.mlkit.genai.summarization.SummarizationRequest
import com.google.mlkit.genai.summarization.Summarizer
import com.google.mlkit.genai.summarization.SummarizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Status of the on-device model, shown in Settings. */
enum class AiStatus(val label: String) {
    AVAILABLE("사용 가능"),
    DOWNLOADABLE("모델 다운로드 필요"),
    DOWNLOADING("모델 다운로드 중"),
    UNAVAILABLE("이 기기에서 지원하지 않음"),
    ERROR("확인 실패"),
}

data class SummaryResult(val text: String, val isAi: Boolean)

/**
 * Three-line summaries. Uses Gemini Nano through ML Kit GenAI (AICore) when the device
 * supports it, otherwise falls back to picking key sentences from the text.
 */
class LinkSummarizer(private val context: Context) {
    private val mutex = Mutex()
    private var client: Summarizer? = null

    private fun client(): Summarizer = client ?: Summarization.getClient(
        SummarizerOptions.builder(context)
            .setInputType(SummarizerOptions.InputType.ARTICLE)
            .setOutputType(SummarizerOptions.OutputType.THREE_BULLETS)
            .setLanguage(SummarizerOptions.Language.KOREAN)
            .setLongInputAutoTruncationEnabled(true)
            .build()
    ).also { client = it }

    suspend fun status(): AiStatus = try {
        when (client().checkFeatureStatus().await()) {
            FeatureStatus.AVAILABLE -> AiStatus.AVAILABLE
            FeatureStatus.DOWNLOADABLE -> AiStatus.DOWNLOADABLE
            FeatureStatus.DOWNLOADING -> AiStatus.DOWNLOADING
            else -> AiStatus.UNAVAILABLE
        }
    } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        AiStatus.UNAVAILABLE
    }

    /** Starts the model download; returns true when the model is ready. */
    suspend fun download(onProgress: (String) -> Unit = {}): Boolean = try {
        var total = 0L
        client().downloadFeature(object : DownloadCallback {
            override fun onDownloadStarted(bytesToDownload: Long) {
                total = bytesToDownload
                onProgress("다운로드 시작 (${bytesToDownload / 1_048_576}MB)")
            }
            override fun onDownloadProgress(totalBytesDownloaded: Long) {
                if (total > 0) onProgress("다운로드 중 ${totalBytesDownloaded * 100 / total}%")
            }
            override fun onDownloadFailed(e: GenAiException) {
                onProgress("다운로드 실패: ${e.message}")
            }
            override fun onDownloadCompleted() {
                onProgress("다운로드 완료")
            }
        }).await()
        true
    } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        false
    }

    /**
     * @param useAi when false (setting off) only the simple extractive summary is produced.
     */
    suspend fun summarize(title: String, text: String, useAi: Boolean): SummaryResult? {
        val input = text.trim()
        if (input.length < 120) return null
        if (useAi) {
            val ai = runCatching { summarizeWithAi(title, input) }.getOrNull()
            if (!ai.isNullOrBlank()) return SummaryResult(cleanBullets(ai), true)
        }
        return extractive(input)?.let { SummaryResult(it, false) }
    }

    private suspend fun summarizeWithAi(title: String, text: String): String? = mutex.withLock {
        val c = client()
        val status = c.checkFeatureStatus().await()
        if (status == FeatureStatus.DOWNLOADABLE) {
            // Trigger the download once; this summary falls back, later ones will use the model.
            runCatching { c.downloadFeature(NoopDownload).await() }
            return null
        }
        if (status != FeatureStatus.AVAILABLE) return null
        val article = if (title.isNotBlank()) "$title\n\n$text" else text
        withTimeout(60_000) {
            c.runInference(SummarizationRequest.builder(article.take(8000)).build()).await().summary
        }
    }

    private object NoopDownload : DownloadCallback {
        override fun onDownloadStarted(bytesToDownload: Long) {}
        override fun onDownloadProgress(totalBytesDownloaded: Long) {}
        override fun onDownloadFailed(e: GenAiException) {}
        override fun onDownloadCompleted() {}
    }

    private fun cleanBullets(s: String): String = s.lines()
        .map { it.trim().trimStart('*', '-', '•', '·').trim() }
        .filter { it.isNotEmpty() }
        .take(3)
        .joinToString("\n")

    /** Picks up to three informative sentences, keeping their original order. */
    private fun extractive(text: String): String? {
        val sentences = text.split(Regex("(?<=[.!?。])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.length in 15..220 }
            .distinct()
        if (sentences.isEmpty()) return null
        if (sentences.size <= 3) return sentences.joinToString("\n")
        // Word-frequency scoring.
        val words = sentences.flatMap { tokens(it) }
        val freq = words.groupingBy { it }.eachCount()
        val scored = sentences.take(60).mapIndexed { i, s ->
            val t = tokens(s)
            val score = if (t.isEmpty()) 0.0 else t.sumOf { (freq[it] ?: 0).toDouble() } / t.size
            val positionBonus = if (i < 3) 1.2 else 1.0
            Triple(i, s, score * positionBonus)
        }
        return scored.sortedByDescending { it.third }.take(3).sortedBy { it.first }.joinToString("\n") { it.second }
    }

    private fun tokens(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }

    fun close() {
        client?.close(); client = null
    }
}

/** Minimal ListenableFuture → coroutine bridge (avoids pulling in Guava). */
suspend fun <T> ListenableFuture<T>.await(): T {
    if (isDone) return unwrap { get() }
    return suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resume(unwrap { get() })
            } catch (e: Throwable) {
                cont.resumeWithException(e)
            }
        }, DirectExecutor)
        cont.invokeOnCancellation { cancel(false) }
    }
}

private inline fun <T> unwrap(block: () -> T): T = try {
    block()
} catch (e: ExecutionException) {
    throw e.cause ?: e
}

private object DirectExecutor : Executor {
    override fun execute(command: Runnable) = command.run()
}
