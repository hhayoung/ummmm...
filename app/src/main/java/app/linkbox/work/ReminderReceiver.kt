package app.linkbox.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.linkbox.LinkBoxApp
import kotlinx.coroutines.launch

/** The reminder alarm, plus reboot and app update (both clear alarms). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LinkBoxApp ?: return
        val pending = goAsync()
        app.appScope.launch {
            try { runCatching { app.repository.reminders.sync() } } finally { pending?.finish() }
        }
    }
}
