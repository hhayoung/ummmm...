package app.linkbox.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linkbox.data.MediaAccess
import app.linkbox.data.MediaAi
import app.linkbox.data.MediaEntity
import coil.compose.AsyncImage
import coil.request.ImageRequest

private val Scrim = Color(0x99000000)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaViewerScreen(onBack: () -> Unit, vm: MediaViewerViewModel = viewModel()) {
    val context = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val lockState by vm.lockState.collectAsStateWithLifecycle()
    if (lockState?.gated == true) {
        LockGate("잠금 모음에 있는 사진", onUnlocked = { vm.repo.lock.unlock() }, onBack = onBack)
        return
    }
    val list = items ?: return
    // The photo to open is gone or hidden: never show a different one instead.
    val missing = rememberSaveable { list.none { it.id == vm.startId } }
    if (list.isEmpty() || missing) { LaunchedEffect(Unit) { onBack() }; return }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.trashed.collect { ids ->
            if (snackbar.askUndo(ids.size)) vm.restore(ids)
        }
    }

    val start = remember { list.indexOfFirst { it.id == vm.startId }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { list.size }
    var chrome by rememberSaveable { mutableStateOf(true) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var sharing by remember { mutableStateOf<MediaEntity?>(null) }
    var pickReminder by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val failed = remember { mutableStateMapOf<Long, Boolean>() }
    val current = list[pager.currentPage.coerceIn(0, list.lastIndex)]

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, key = { list[it].id }, modifier = Modifier.fillMaxSize()) { page ->
            val m = list[page]
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                ) { chrome = !chrome },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = m.thumbModel(), contentDescription = null,
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                )
                if (!m.isVideo && !m.missing) AsyncImage(
                    model = ImageRequest.Builder(context).data(Uri.parse(m.uri)).size(2048).build(),
                    contentDescription = m.aiDescription.lineSequence().firstOrNull() ?: m.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    onError = { failed[m.id] = true; vm.markChecked(m.id) },
                    onSuccess = { failed.remove(m.id) },
                )
                if (m.isVideo) Box(
                    Modifier.size(72.dp).clip(CircleShape).background(Scrim).clickable { openInGallery(context, m) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.PlayArrow, "재생", Modifier.size(44.dp), tint = Color.White) }
            }
        }

        if (current.missing || failed[current.id] == true) {
            val access = remember(current.id) { vm.access() }
            Column(
                Modifier.align(Alignment.Center).padding(32.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xCC1C1C21))
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.BrokenImage, null, Modifier.size(32.dp), tint = Color(0xFFFF8A80))
                Spacer(Modifier.height(8.dp))
                Text(
                    if (access == MediaAccess.FULL || current.missing) "원본이 삭제됐어요" else "원본을 열 수 없어요",
                    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (access == MediaAccess.FULL || current.missing) "갤러리에서 지워졌거나 옮겨졌어요. 어디있더라에 남은 작은 사진만 보여요."
                    else "사진 접근을 '모두 허용'으로 바꾸면 원본을 볼 수 있어요.",
                    color = Color(0xFFB8B8C2), fontSize = 13.sp, lineHeight = 18.sp,
                )
                if (access != MediaAccess.FULL && !current.missing) {
                    Spacer(Modifier.height(12.dp))
                    MediaAccessBanner(access, onChanged = { failed.remove(current.id) })
                }
            }
        }

        if (chrome) {
            Row(
                Modifier.fillMaxWidth().background(Scrim).statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ViewerButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("${pager.currentPage + 1} / ${list.size}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(formatDateTime(current.takenAt), color = Color(0xFFB8B8C2), fontSize = 12.sp)
                }
                ViewerButton(
                    if (current.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "즐겨찾기",
                    { vm.toggleFavorite(current.id) }, tint = if (current.favorite) StarYellow else Color.White,
                )
                Box {
                    ViewerButton(Icons.Rounded.MoreVert, "더보기", { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("AI 설명 다시 만들기") },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                            onClick = { menu = false; vm.redescribe(current.id) },
                        )
                        DropdownMenuItem(
                            text = { Text("휴지통으로 옮기기") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menu = false; confirmDelete = true },
                        )
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Scrim).navigationBarsPadding()) {
                val caption = current.memo.ifBlank { current.aiDescription.lineSequence().firstOrNull().orEmpty() }
                if (caption.isNotBlank()) Text(
                    caption, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp),
                )
                if (current.tagList.isNotEmpty()) Text(
                    current.tagList.joinToString("  ") { "#$it" }, color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BarAction(Icons.Rounded.Share, "공유") { sharing = current }
                    BarAction(Icons.AutoMirrored.Rounded.OpenInNew, if (current.isVideo) "재생" else "갤러리") {
                        openInGallery(context, current)
                    }
                    BarAction(
                        if (current.remindAt != null) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone, "다시 보기",
                    ) { pickReminder = true }
                    BarAction(Icons.Rounded.Info, "정보·메모") { showInfo = true }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 120.dp)) {
            Snackbar(it, shape = RoundedCornerShape(14.dp))
        }
    }

    sharing?.let { PhotoShareDialog(listOf(it)) { sharing = null } }
    if (showInfo) MediaInfoSheet(current, vm, onDismiss = { showInfo = false })
    if (confirmDelete) ConfirmDialog(
        title = "휴지통으로 옮길까요?",
        body = "30일 안에는 되살릴 수 있어요. 갤러리에 있는 원본은 지워지지 않아요.",
        confirmText = "옮기기",
        onDismiss = { confirmDelete = false },
        onConfirm = { confirmDelete = false; vm.delete(current.id) },
    )
    if (pickReminder) ReminderDialog(
        current = current.remindAt,
        onDismiss = { pickReminder = false },
        onPick = { pickReminder = false; vm.setReminder(current.id, it) },
    )
}

@Composable
private fun ViewerButton(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = Color.White) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, Modifier.size(24.dp), tint = tint) }
}

@Composable
private fun BarAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, Modifier.size(24.dp), tint = Color.White)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MediaInfoSheet(m: MediaEntity, vm: MediaViewerViewModel, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val collections by vm.collections.collectAsStateWithLifecycle()
    val memberIds by remember(m.id) { vm.observeCollectionIds(m.id) }.collectAsStateWithLifecycle(emptyList())
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var editMemo by remember { mutableStateOf(false) }
    var addTag by remember { mutableStateOf(false) }
    var pickCollections by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(formatDateTime(m.takenAt), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
            val facts = listOfNotNull(
                if (m.isVideo) "동영상" + (if (m.durationMs > 0) " " + formatDuration(m.durationMs) else "") else "사진",
                if (m.width > 0) "${m.width}×${m.height}" else null,
                formatBytes(m.sizeBytes).ifBlank { null },
                m.displayName.ifBlank { null },
            )
            Text(facts.joinToString(" · "), fontSize = 12.sp, color = cs.onSurfaceVariant)

            Spacer(Modifier.height(18.dp))
            SheetLabel("AI 설명", Icons.Rounded.AutoAwesome)
            Text(
                when {
                    m.aiDescription.isNotBlank() -> m.aiDescription
                    m.aiStatus == MediaAi.PENDING -> "AI가 사진을 보고 설명을 쓰는 중이에요…"
                    m.aiStatus == MediaAi.UNAVAILABLE -> "이 기기에서는 AI 설명(Gemini Nano)을 쓸 수 없어요. 메모와 태그로 찾을 수 있어요."
                    m.aiStatus == MediaAi.OFF -> "설정에서 AI가 꺼져 있어요."
                    else -> "설명을 만들지 못했어요. 메뉴에서 다시 시도할 수 있어요."
                },
                fontSize = 14.sp, lineHeight = 20.sp,
                color = if (m.aiDescription.isNotBlank()) cs.onSurface else cs.onSurfaceVariant,
            )

            m.remindAt?.let { at ->
                Spacer(Modifier.height(18.dp))
                SheetLabel("다시 보기 알림", Icons.Rounded.NotificationsActive)
                ReminderChip(at, onClick = null, onClear = { vm.setReminder(m.id, null) })
            }

            if (!m.isVideo) {
                Spacer(Modifier.height(18.dp))
                SheetLabel("사진 속 글자", Icons.Rounded.TextFields)
                if (m.ocrText.isNotBlank()) {
                    var whole by remember(m.id) { mutableStateOf(false) }
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            m.ocrText, fontSize = 14.sp, lineHeight = 20.sp, color = cs.onSurface,
                            maxLines = if (whole) Int.MAX_VALUE else 5,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MintChip("글자 복사") { clipboard.setText(androidx.compose.ui.text.AnnotatedString(m.ocrText)) }
                        if (m.ocrText.count { it == '\n' } >= 5 || m.ocrText.length > 150) MintChip(if (whole) "접기" else "모두 보기") { whole = !whole }
                    }
                } else Text(
                    when (m.ocrStatus) {
                        app.linkbox.data.MediaOcr.PENDING -> "글자를 읽는 중이에요…"
                        app.linkbox.data.MediaOcr.FAILED -> "글자를 읽지 못했어요."
                        else -> "글자가 없는 사진이에요."
                    },
                    fontSize = 14.sp, color = cs.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(18.dp))
            SheetLabel("메모")
            Text(
                m.memo.ifBlank { "눌러서 메모 쓰기 (왜 저장했는지 적어 두면 찾기 쉬워요)" },
                fontSize = 14.sp, lineHeight = 20.sp,
                color = if (m.memo.isBlank()) cs.onSurfaceVariant else cs.onSurface,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)
                    .clickable { editMemo = true }.padding(12.dp),
            )

            Spacer(Modifier.height(18.dp))
            SheetLabel("태그")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                m.tagList.forEach { t ->
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer.copy(alpha = 0.6f))
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("#$t", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                        Icon(
                            Icons.Rounded.Close, "태그 지우기",
                            Modifier.padding(start = 4.dp).size(16.dp).clip(CircleShape)
                                .clickable { vm.setTags(m.id, m.tagList - t) },
                            tint = cs.primary,
                        )
                    }
                }
                MintChip("+ 태그") { addTag = true }
            }

            Spacer(Modifier.height(18.dp))
            SheetLabel("모음")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                collections.filter { it.collection.id in memberIds }.forEach { c ->
                    MintChip(c.collection.name, selected = true) { pickCollections = true }
                }
                MintChip(if (memberIds.isEmpty()) "+ 모음에 넣기" else "+ 바꾸기") { pickCollections = true }
            }
        }
    }
    if (editMemo) TextInputDialog(
        title = "메모", initial = m.memo, label = "메모", singleLine = false,
        onDismiss = { editMemo = false },
        onConfirm = { t, _ -> editMemo = false; vm.setMemo(m.id, t) },
    )
    if (addTag) TextInputDialog(
        title = "태그 추가", label = "쉼표나 띄어쓰기로 구분",
        onDismiss = { addTag = false },
        onConfirm = { t, _ -> addTag = false; vm.setTags(m.id, m.tagList + app.linkbox.data.Tags.fromInput(t)) },
    )
    if (pickCollections) CollectionPickerDialog(
        title = "모음", collections = collections, initial = memberIds.toSet(),
        onDismiss = { pickCollections = false },
        onConfirm = { ids, newName -> pickCollections = false; vm.setCollections(m.id, ids, newName) },
    )
}

@Composable
private fun SheetLabel(text: String, icon: ImageVector? = null) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(15.dp), tint = cs.primary)
            Spacer(Modifier.width(5.dp))
        }
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.primary)
    }
}
