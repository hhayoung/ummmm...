package app.linkbox.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.linkbox.fetch.HttpStatusException
import app.linkbox.repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException

class FetchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_ID = "id"
    }

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        if (id <= 0) return Result.failure()
        val repo = applicationContext.repo
        return try {
            repo.performFetch(id)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            if (e.code >= 500 && runAttemptCount < 2) Result.retry()
            else { repo.markFetchFailed(id); Result.success() }
        } catch (e: IOException) {
            if (runAttemptCount < 3) Result.retry() else { repo.markFetchFailed(id); Result.success() }
        } catch (e: Exception) {
            repo.markFetchFailed(id)
            Result.success()
        }
    }
}

/** Checks whether saved links still exist. Runs weekly (Wi‑Fi + charging) or on demand. */
class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    companion object {
        const val KEY_MANUAL = "manual"
    }

    override suspend fun doWork(): Result {
        val repo = applicationContext.repo
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val ids = repo.dao.allIdsByCheckAge()
        var networkFailures = 0
        for (id in ids) {
            if (isStopped) break
            val r = runCatching { repo.checkLink(id, confirmNow = false) }.getOrNull()
            if (r == null) {
                networkFailures++
                if (networkFailures >= 5) return Result.retry()
            } else networkFailures = 0
            delay(if (manual) 300 else 1000)
        }
        repo.prefs.lastFullCheck = System.currentTimeMillis()
        return Result.success()
    }
}

/** Writes AI descriptions for saved photos/videos (on-device, no network needed). */
class MediaAiWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val media = applicationContext.repo.media
        return try {
            media.describePending { isStopped }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.success()
        }
    }
}

/** Reads the text in saved photos (on-device, no network needed). */
class MediaOcrWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        try {
            applicationContext.repo.media.readPendingText { isStopped }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Left pending: tried again the next time the app starts.
        }
        return Result.success()
    }
}
