package app.linkbox.fetch

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Reads the text in a photo. "" = no text, null = could not read. */
interface PhotoTextReader {
    suspend fun read(image: Bitmap): String?
    fun close() {}
}

/** Korean + Latin letters. The model ships inside the app, so it works offline and nothing is uploaded. */
class MlKitTextReader : PhotoTextReader {
    private var client: TextRecognizer? = null

    override suspend fun read(image: Bitmap): String? = try {
        val c = client ?: TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()).also { client = it }
        suspendCancellableCoroutine { cont ->
            c.process(InputImage.fromBitmap(image, 0)).addOnCompleteListener { t ->
                cont.resume(if (t.isSuccessful) t.result.text else null)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { // also UnsatisfiedLinkError on an unsupported CPU
        null
    }

    override fun close() { client?.close(); client = null }
}
