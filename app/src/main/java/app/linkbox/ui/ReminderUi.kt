package app.linkbox.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linkbox.data.ReminderTimes
import app.linkbox.repo
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale

/** "12월 26일 (토) 오전 10:00" */
fun formatReminder(ms: Long): String = SimpleDateFormat("M월 d일 (E) a h:mm", Locale.KOREA).format(Date(ms))

/** The date picker works in UTC days; turn its day and a clock time into this phone's time. */
internal fun pickedTime(utcDayMs: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(utcDayMs).atZone(ZoneOffset.UTC).toLocalDate()
        .atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    }
}

/** 오늘 저녁 / 내일 아침 / 토요일 / 일주일 뒤 / 직접 고르기. Asks for the notification permission when needed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(current: Long?, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val choices = remember { ReminderTimes.choices() }
    // "", "date", "time"
    var step by rememberSaveable { mutableStateOf("") }
    var pending by rememberSaveable { mutableLongStateOf(0L) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast(context, "알림이 꺼져 있어서 울리지 않아요. 휴대폰 설정에서 어디있더라 알림을 켜 주세요")
        onPick(pending)
    }
    fun choose(at: Long) {
        if (context.repo.reminders.canNotify()) { onPick(at); return }
        pending = at
        if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else { toast(context, "알림이 꺼져 있어요. 켜 주세요"); openNotificationSettings(context); onPick(at) }
    }

    val date = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.now().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = LocalDate.now().year..LocalDate.now().year + 5,
    )
    val time = rememberTimePickerState(initialHour = 9, initialMinute = 0, is24Hour = false)
    when (step) {
        "date" -> DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { if (date.selectedDateMillis != null) step = "time" }) { Text("다음") } },
            dismissButton = { TextButton(onClick = { step = "" }) { Text("뒤로") } },
        ) { DatePicker(date) }
        "time" -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("몇 시에 알려 드릴까요?") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(time) } },
            confirmButton = {
                TextButton(onClick = {
                    val at = pickedTime(date.selectedDateMillis ?: return@TextButton, time.hour, time.minute)
                    if (at <= System.currentTimeMillis()) toast(context, "이미 지난 시간이에요") else choose(at)
                }) { Text("알림 받기") }
            },
            dismissButton = { TextButton(onClick = { step = "date" }) { Text("뒤로") } },
        )
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("언제 다시 볼까요?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (current != null) Text(
                        "지금은 ${formatReminder(current)}", fontSize = 13.sp, color = cs.primary, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    choices.forEach { c -> Choice(c.label, formatReminder(c.at)) { choose(c.at) } }
                    Choice("직접 고르기", "날짜와 시간") { step = "date" }
                    Text(
                        "휴대폰 상태에 따라 몇 분 늦게 울릴 수 있어요.", fontSize = 12.sp, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
            dismissButton = if (current != null) ({ TextButton(onClick = { onPick(null) }) { Text("알림 지우기") } }) else null,
        )
    }
}

@Composable
private fun Choice(label: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHighest)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, modifier = Modifier.weight(1f))
        Text(sub, fontSize = 12.sp, color = cs.onSurfaceVariant)
    }
}

/** The time that is set, with an x to remove it. */
@Composable
fun ReminderChip(at: Long, onClick: (() -> Unit)?, onClear: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer.copy(alpha = 0.6f))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(16.dp), tint = cs.primary)
        Spacer(Modifier.width(6.dp))
        Text(formatReminder(at), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
        Spacer(Modifier.width(6.dp))
        Icon(
            Icons.Rounded.Close, "알림 지우기",
            Modifier.size(20.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClear), tint = cs.primary,
        )
    }
}
