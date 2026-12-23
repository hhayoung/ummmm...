package app.linkbox.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.linkbox.R
import app.linkbox.ui.HomeActivity
import app.linkbox.work.ReminderReceiver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/**
 * "다시 보기" reminders. The times live in the database; only one alarm is set, for the earliest.
 * [sync] shows what is due and sets the next alarm, so calling it at any time (app start, reboot,
 * after an edit) is safe. Inexact alarms: they may come some minutes late but need no extra permission.
 */
class Reminders(private val context: Context, private val links: LinkDao, private val media: MediaDao) {
    private val mutex = Mutex()

    fun canNotify(): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    suspend fun sync(now: Long = System.currentTimeMillis()) = mutex.withLock {
        // Without the permission the reminder stays in the list (설정 → 다시 보기 알림) as passed.
        if (canNotify()) showDue(now)
        val next = listOfNotNull(links.nextReminder(now), media.nextReminder(now)).minOrNull()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (next == null) alarms.cancel(pi) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
    }

    private suspend fun showDue(now: Long) {
        val dueLinks = links.dueReminders(now)
        val dueMedia = media.dueReminders(now)
        if (dueLinks.isEmpty() && dueMedia.isEmpty()) return
        val hiddenLinks = links.observeHiddenIds().first().toSet()
        val hiddenMedia = media.observeHiddenIds().first().toSet()
        for (l in dueLinks) {
            show("link", l.id, HomeActivity.EXTRA_LINK_ID, l.displayTitle, l.thumbPath, l.id in hiddenLinks)
            links.setRemindAt(l.id, null)
        }
        for (m in dueMedia) {
            show("media", m.id, HomeActivity.EXTRA_MEDIA_ID, m.reminderTitle(), m.thumbPath, m.id in hiddenMedia)
            media.setRemindAt(m.id, null)
        }
    }

    @SuppressLint("MissingPermission") // sync() checked canNotify()
    private fun show(tag: String, id: Long, extra: String, title: String, thumb: String?, hidden: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "다시 보기 알림", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context, (tag + id).hashCode(),
            Intent(context, HomeActivity::class.java).setAction("$ACTION_DUE.$tag.$id").putExtra(extra, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun base(text: String) = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("다시 볼 시간이에요")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
        val n: Notification = if (hidden) base("잠금 모음에 있는 항목이에요").build() else base(title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(title))
            .setLargeIcon(thumb?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() })
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(base("눌러서 확인해 보세요").build())
            .build()
        NotificationManagerCompat.from(context).notify("$tag-$id", 1, n)
    }

    companion object {
        const val ACTION_DUE = "app.linkbox.action.REMINDER"
        const val CHANNEL = "reminders"
    }
}

/** What to call a photo in a reminder: the memo, else what AI saw, else photo/video. */
fun MediaEntity.reminderTitle(): String =
    memo.lineSequence().firstOrNull { it.isNotBlank() }
        ?: aiDescription.lineSequence().firstOrNull { it.isNotBlank() }
        ?: if (isVideo) "모아 둔 동영상" else "모아 둔 사진"

data class ReminderChoice(val label: String, val at: Long)

object ReminderTimes {
    /** Quick choices, soonest first; only times that are at least 30 minutes away. */
    fun choices(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<ReminderChoice> {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        fun at(d: ZonedDateTime, hour: Int) = d.with(LocalTime.of(hour, 0)).toInstant().toEpochMilli()
        val saturday = t.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
        val weekend = t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY
        return listOf(
            ReminderChoice("오늘 저녁", at(t, 20)),
            ReminderChoice("내일 아침", at(t.plusDays(1), 9)),
            ReminderChoice(if (weekend) "다음 토요일" else "이번 토요일", at(saturday, 10)),
            ReminderChoice("일주일 뒤", at(t.plusDays(7), 9)),
        ).filter { it.at >= now + 30 * 60_000 }.sortedBy { it.at }
    }
}
