package app.linkbox

import android.app.Application
import android.content.Context
import app.linkbox.data.AppDatabase
import app.linkbox.data.LinkRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LinkBoxApp : Application(), coil.ImageLoaderFactory {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var repository: LinkRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = LinkRepository(this, AppDatabase.build(this), appScope)
        runCatching { repository.schedulePeriodicCheck() }
        appScope.launch {
            runCatching { repository.purgeOldTrash() }
            runCatching { repository.reminders.sync() }
            runCatching { repository.media.resumeOcr() }
        }
    }

    /** Coil with video-frame decoding, for photos/videos that have no saved thumbnail yet. */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(coil.decode.VideoFrameDecoder.Factory()) }
        .build()
}

val Context.repo: LinkRepository get() = (applicationContext as LinkBoxApp).repository
