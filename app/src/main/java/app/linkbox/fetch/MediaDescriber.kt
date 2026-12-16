package app.linkbox.fetch

import android.graphics.Bitmap
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Describes a photo in Korean with Gemini Nano (ML Kit Prompt API) so it can be found by words later
 * ("바다", "강아지", "영수증"). Runs fully on the device; does nothing where the model is not offered.
 */
class MediaDescriber {
    sealed interface Result {
        data class Text(val text: String) : Result
        /** Model not on this device, or not ready yet (downloading). */
        data class NotReady(val permanent: Boolean) : Result
        data object Failed : Result
    }

    private val mutex = Mutex()
    private var model: GenerativeModel? = null
    private fun model() = model ?: Generation.getClient().also { model = it }

    suspend fun status(): AiStatus = try {
        when (model().checkStatus()) {
            FeatureStatus.AVAILABLE -> AiStatus.AVAILABLE
            FeatureStatus.DOWNLOADABLE -> AiStatus.DOWNLOADABLE
            FeatureStatus.DOWNLOADING -> AiStatus.DOWNLOADING
            else -> AiStatus.UNAVAILABLE
        }
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        AiStatus.UNAVAILABLE
    }

    /** Waits for the model download to finish (or fail). */
    suspend fun download(): Boolean = try {
        val end = model().download().first {
            it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
        }
        end is DownloadStatus.DownloadCompleted
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        false
    }

    suspend fun describe(image: Bitmap, isVideo: Boolean): Result = mutex.withLock {
        try {
            when (model().checkStatus()) {
                FeatureStatus.AVAILABLE -> Unit
                FeatureStatus.DOWNLOADABLE, FeatureStatus.DOWNLOADING ->
                    return@withLock Result.NotReady(permanent = !download())
                else -> return@withLock Result.NotReady(permanent = true)
            }
            val what = if (isVideo) "동영상의 한 장면" else "사진"
            val prompt = "이 $what 을 한국어로 설명해 줘. 첫 줄에는 무엇이 보이는지 한 문장으로 쓰고, " +
                "둘째 줄에는 나중에 검색할 때 쓸 핵심 낱말 5~8개를 쉼표로 이어서 써. " +
                "장소, 사물, 사람 수, 음식, 동물, 글자(간판·영수증 등), 분위기, 계절을 포함해. 다른 말은 쓰지 마."
            val response = withTimeout(90_000) {
                model().generateContent(
                    generateContentRequest(ImagePart(image), TextPart(prompt)) {
                        temperature = 0.2f
                        topK = 16
                        maxOutputTokens = 160
                    }
                )
            }
            val text = clean(response.candidates.firstOrNull()?.text.orEmpty())
            if (text.isBlank()) Result.Failed else Result.Text(text)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            Result.Failed
        }
    }

    fun close() {
        runCatching { model?.close() }
        model = null
    }

    companion object {
        fun clean(raw: String): String = raw.lines()
            .map { it.trim().trimStart('-', '*', '•', ' ').replace(Regex("^(설명|핵심 ?낱말|키워드|검색어)\\s*[:：]\\s*"), "") }
            .filter { it.isNotBlank() }
            .take(3)
            .joinToString("\n")
            .take(400)
    }
}
