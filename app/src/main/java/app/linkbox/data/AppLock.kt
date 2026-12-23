package app.linkbox.data

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether locked collections (잠금 모음) are open right now. Lives in memory only, so a restart of the
 * app always starts locked. Closed again on the home screen, when the screen turns off, and when the
 * app was left for more than [GRACE_MS] (short enough to be safe, long enough to open a link and return).
 */
class AppLock(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked
    private var leftAt = 0L

    fun unlock() { leftAt = 0; _unlocked.value = true }
    fun lock() { _unlocked.value = false }

    fun onLeave(screenOn: Boolean) {
        if (screenOn) leftAt = clock() else lock()
    }

    fun onReturn() {
        if (leftAt != 0L && clock() - leftAt > GRACE_MS) lock()
        leftAt = 0
    }

    companion object { const val GRACE_MS = 30_000L }
}
