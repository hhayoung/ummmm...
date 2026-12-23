package app.linkbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linkbox.data.TRASH_DAYS
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** 설정 → 휴지통. Tap to choose, then bring back or delete for good. */
@Composable
fun TrashScreen(onBack: () -> Unit, vm: TrashViewModel = viewModel()) {
    val all by vm.items.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val auth = rememberAuth()
    val cs = MaterialTheme.colorScheme
    var selected by remember { mutableStateOf(setOf<String>()) }
    // "" / "selected" / "all"
    var confirm by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }
    LaunchedEffect(unlocked) { if (!unlocked) selected = emptySet() }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    val list = all ?: return
    val hidden = if (unlocked) 0 else list.count { it.hidden }
    val shown = if (unlocked) list else list.filter { !it.hidden }
    val chosen = shown.filter { it.key in selected }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0),
        containerColor = cs.background,
        bottomBar = {
            if (chosen.isNotEmpty()) Row(
                Modifier.fillMaxWidth().background(cs.surfaceContainerLow).navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(onClick = { confirm = "selected" }, modifier = Modifier.weight(1f).height(48.dp)) { Text("완전히 지우기") }
                Button(onClick = { vm.restore(chosen); selected = emptySet() }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("되살리기", fontWeight = FontWeight.Bold)
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().statusBarsPadding()) {
            TopRow(
                "휴지통",
                if (chosen.isNotEmpty()) "${chosen.size}개 선택" else "지운 지 ${TRASH_DAYS}일이 지나면 완전히 지워져요",
                onBack,
            ) {
                if (shown.isNotEmpty()) {
                    if (chosen.size == shown.size) TextButton(onClick = { selected = emptySet() }) { Text("선택 풀기") }
                    else TextButton(onClick = { selected = shown.map { it.key }.toSet() }) { Text("전체 선택") }
                }
                if (shown.isNotEmpty() && chosen.isEmpty()) TextButton(onClick = { confirm = "all" }) { Text("비우기") }
            }
            if (list.isEmpty()) EmptyState(
                "휴지통이 비어 있어요", "지운 링크와 사진은 ${TRASH_DAYS}일 동안 여기에 있어요.", icon = Icons.Rounded.Delete,
            ) else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                items(shown, key = { it.key }) { item ->
                    val on = item.key in selected
                    KeptRow(
                        item,
                        sub = if (item.daysLeft() <= 0) "곧 지워져요" else "${item.daysLeft()}일 뒤 완전히 지워져요",
                        onClick = { selected = if (on) selected - item.key else selected + item.key },
                    ) {
                        Icon(
                            if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            if (on) "선택됨" else "선택 안 됨", Modifier.padding(8.dp).size(24.dp),
                            tint = if (on) cs.primary else cs.outline,
                        )
                    }
                }
                if (hidden > 0) item(key = "hidden") {
                    LockedRow("잠금 모음에 있던 ${hidden}개", "눌러서 잠금을 풀고 보기") { auth("잠금 모음 열기") { vm.repo.lock.unlock() } }
                }
            }
        }
    }

    if (confirm.isNotEmpty()) {
        val target = if (confirm == "all") shown else chosen
        ConfirmDialog(
            title = "${target.size}개를 완전히 지울까요?",
            body = "되살릴 수 없어요." +
                (if (target.any { !it.isLink }) " 갤러리에 있는 원본은 그대로 남아요." else "") +
                (if (target.any { it.copied }) "\n\n${target.count { it.copied }}개는 메신저 등에서 받아 앱 안에만 있는 파일이라 원본까지 지워져요." else ""),
            confirmText = "완전히 지우기",
            onDismiss = { confirm = "" },
            onConfirm = { confirm = ""; vm.purge(target); selected = emptySet() },
        )
    }
}

private fun KeptItem.daysLeft(now: Long = System.currentTimeMillis()): Int =
    kotlin.math.ceil((at + TRASH_DAYS * 86_400_000L - now) / 86_400_000.0).toInt()

/** 설정 → 다시 보기 알림. What is still to come, soonest first. */
@Composable
fun RemindersScreen(
    onBack: () -> Unit,
    onOpenLink: (Long) -> Unit,
    onOpenMedia: (id: Long, collectionId: Long) -> Unit,
    vm: RemindersViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by vm.items.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    var canNotify by remember { mutableStateOf(vm.repo.reminders.canNotify()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canNotify = vm.repo.reminders.canNotify()
        if (canNotify) scope.launch { vm.repo.reminders.sync() }
    }
    Column(Modifier.fillMaxSize().background(cs.background).statusBarsPadding()) {
        TopRow("다시 보기 알림", null, onBack) {}
        val list = items ?: return@Column
        if (!canNotify && list.isNotEmpty()) Row(
            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(cs.primaryContainer.copy(alpha = 0.55f)).clickable { openNotificationSettings(context) }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "알림이 꺼져 있어서 울리지 않아요", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text("켜기", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.primary)
        }
        if (list.isEmpty()) EmptyState(
            "기다리는 알림이 없어요", "링크나 사진을 열고 종 모양을 누르면\n정한 시간에 다시 알려 드려요.", icon = Icons.Rounded.NotificationsNone,
        ) else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(list, key = { it.key }) { item ->
                val passed = if (item.at < System.currentTimeMillis()) " · 지난 알림" else ""
                val open: () -> Unit = {
                    if (item.isLink) onOpenLink(item.id) else scope.launch { onOpenMedia(item.id, vm.collectionFor(item)) }
                }
                if (item.hidden) LockedRow("잠금 모음에 있는 항목", formatReminder(item.at) + passed, open)
                else KeptRow(item, formatReminder(item.at) + passed, open) {
                    Icon(
                        Icons.Rounded.Close, "알림 지우기",
                        Modifier.clip(RoundedCornerShape(50)).clickable { vm.set(item, null) }.padding(8.dp).size(22.dp),
                        tint = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopRow(title: String, sub: String?, onBack: () -> Unit, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ScreenTitle(title)
            if (sub != null) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

@Composable
private fun KeptRow(item: KeptItem, sub: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item.isLink) Icon(Icons.Rounded.Link, null, Modifier.size(24.dp), tint = cs.onSurfaceVariant)
            if (item.thumb != null) AsyncImage(item.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(sub, fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
private fun LockedRow(title: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Lock, null, Modifier.size(24.dp), tint = cs.primary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
            Text(sub, fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
    }
}
