package app.linkbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linkbox.data.FetchStatus
import app.linkbox.data.LinkStatus
import app.linkbox.data.SummaryType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LinkDetailScreen(
    onBack: () -> Unit,
    onOpenCollection: (Long) -> Unit,
    vm: LinkDetailViewModel = viewModel(),
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val link by vm.link.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val memberIds by vm.memberIds.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var editTitle by rememberSaveable { mutableStateOf(false) }
    var editMemo by rememberSaveable { mutableStateOf(false) }
    var addTag by rememberSaveable { mutableStateOf(false) }
    var pickCollections by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showContent by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val gated by vm.gated.collectAsStateWithLifecycle()
    var pickReminder by rememberSaveable { mutableStateOf(false) }
    if (gated != false) {
        if (gated == true) LockGate("잠금 모음에 있는 링크", onUnlocked = { vm.repo.lock.unlock() }, onBack = onBack)
        return
    }
    val cs = MaterialTheme.colorScheme

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0),
        containerColor = cs.background,
    ) { padding ->
        val l = link ?: return@Scaffold
        Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .navigationBarsPadding().padding(bottom = 32.dp)
            ) {
                // ---- hero
                val hasImage = l.thumbPath != null || l.imageUrl != null
                Box(
                    Modifier.fillMaxWidth()
                        .aspectRatio(if (hasImage) l.galleryAspect().coerceIn(1.0f, 1.9f) else 2.4f)
                ) {
                    Thumbnail(
                        l, Modifier.fillMaxSize().clickable { openUrl(context, l.url) },
                        shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                    )
                    Box(
                        Modifier.fillMaxWidth().height(110.dp).background(
                            Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))
                        )
                    )
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ScrimButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack)
                        Spacer(Modifier.weight(1f))
                        ScrimButton(
                            if (l.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            if (l.favorite) "즐겨찾기 해제" else "즐겨찾기",
                            vm::toggleFavorite,
                            tint = if (l.favorite) StarYellow else Color.White,
                        )
                        ScrimButton(Icons.Rounded.Share, "공유", { shareText(context, "${l.displayTitle}\n${l.url}") })
                        Box {
                            ScrimButton(Icons.Rounded.MoreVert, "더보기", { menu = true })
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("주소 복사") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                    onClick = { menu = false; clipboard.setText(AnnotatedString(l.url)) },
                                )
                                DropdownMenuItem(
                                    text = { Text("제목 수정") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                    onClick = { menu = false; editTitle = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("다시 분석") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                    onClick = { menu = false; vm.refetch() },
                                )
                                DropdownMenuItem(
                                    text = { Text("링크 살아있는지 확인") }, leadingIcon = { Icon(Icons.Rounded.Verified, null) },
                                    onClick = { menu = false; vm.check() },
                                )
                                DropdownMenuItem(
                                    text = { Text("삭제") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                    onClick = { menu = false; confirmDelete = true },
                                )
                            }
                        }
                    }
                }

                Column(Modifier.padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(16.dp))
                    if (busy != null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = cs.primary, trackColor = cs.surfaceContainerHigh)
                        Text(busy ?: "", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlatformBadge(l.platformEnum)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            listOf(l.author, l.siteName).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                                .ifBlank { l.host },
                            fontSize = 13.sp, color = cs.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SelectionContainer {
                        Text(
                            l.displayTitle, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold,
                            color = cs.onSurface, modifier = Modifier.clickable { editTitle = true },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    StatusLine(l)
                    Text(
                        l.url, fontSize = 12.sp, color = cs.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { openUrl(context, l.url) },
                            colors = ButtonDefaults.buttonColors(containerColor = cs.primary, contentColor = cs.onPrimary),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${l.platformEnum.shortLabel}에서 열기", fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        RoundIconButton(Icons.Rounded.FolderCopy, "모음", { pickCollections = true }, size = 50.dp)
                        RoundIconButton(
                            Icons.Rounded.NotificationsNone, "다시 보기 알림", { pickReminder = true },
                            active = l.remindAt != null, size = 50.dp,
                        )
                        if (l.fetchStatus == FetchStatus.FAILED) {
                            RoundIconButton(Icons.Rounded.Refresh, "다시 분석", vm::refetch, size = 50.dp)
                        }
                    }

                    l.remindAt?.let { at ->
                        Spacer(Modifier.height(12.dp))
                        ReminderChip(at, onClick = { pickReminder = true }, onClear = { vm.setReminder(null) })
                    }

                    // ---- summary
                    Spacer(Modifier.height(22.dp))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer)
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (l.summaryType == SummaryType.AI) {
                                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp), tint = cs.primary)
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(
                                when (l.summaryType) {
                                    SummaryType.AI -> "AI 3줄 요약"
                                    SummaryType.EXTRACT -> "핵심 문장 요약"
                                    SummaryType.CAPTION -> "게시물 글"
                                    else -> "요약"
                                },
                                fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = cs.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "다시 만들기",
                                fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                color = if (busy == null && l.fetchStatus != FetchStatus.PENDING) cs.onSurfaceVariant
                                else cs.onSurfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = busy == null && l.fetchStatus != FetchStatus.PENDING) { vm.resummarize() }
                                    .padding(4.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        if (l.summary.isNotBlank()) {
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    l.summary.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
                                        val text = line.trim().removePrefix("•").removePrefix("-").trim()
                                        if (l.summaryType == SummaryType.CAPTION) {
                                            Text(text, fontSize = 15.sp, lineHeight = 23.sp, color = cs.onSurface)
                                        } else Row {
                                            Text(
                                                "${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = cs.primary,
                                                modifier = Modifier.width(18.dp).padding(top = 2.dp),
                                            )
                                            Text(text, fontSize = 15.sp, lineHeight = 23.sp, color = cs.onSurface)
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                if (l.fetchStatus == FetchStatus.PENDING) "분석이 끝나면 요약이 만들어져요." else "요약할 내용이 부족해요.",
                                fontSize = 14.sp, color = cs.onSurfaceVariant,
                            )
                        }
                    }

                    // ---- tags
                    Section("태그")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        l.tagList.forEach { t ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(cs.primaryContainer.copy(alpha = 0.6f))
                                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("#$t", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Rounded.Close, "삭제", tint = cs.primary.copy(alpha = 0.7f),
                                    modifier = Modifier.size(16.dp).clip(RoundedCornerShape(50)).clickable { vm.removeTag(t) },
                                )
                            }
                        }
                        OutlinePill("태그 추가", Icons.Rounded.Add) { addTag = true }
                    }

                    // ---- collections
                    Section("모음")
                    val mine = collections.filter { it.collection.id in memberIds }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        mine.forEach { c ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh)
                                    .clickable { onOpenCollection(c.collection.id) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.FolderCopy, null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
                                Spacer(Modifier.width(5.dp))
                                Text(c.collection.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                            }
                        }
                        OutlinePill(if (mine.isEmpty()) "모음에 넣기" else "변경", Icons.Rounded.Edit) { pickCollections = true }
                    }

                    // ---- memo
                    Section("메모")
                    Text(
                        l.memo.ifBlank { "눌러서 메모 쓰기" },
                        fontSize = 15.sp, lineHeight = 22.sp,
                        color = if (l.memo.isBlank()) cs.onSurfaceVariant else cs.onSurface,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainer)
                            .clickable { editMemo = true }.padding(14.dp),
                    )

                    // ---- description / content
                    if (l.description.isNotBlank() && l.summaryType != SummaryType.CAPTION) {
                        Section("설명")
                        SelectionContainer {
                            Text(
                                l.description, fontSize = 14.sp, lineHeight = 21.sp, color = cs.onSurface,
                                maxLines = if (showContent) Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (l.contentText.isNotBlank() && l.contentText != l.description) {
                        Section("본문 발췌")
                        SelectionContainer {
                            Text(
                                l.contentText, fontSize = 13.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant,
                                maxLines = if (showContent) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (l.description.length > 300 || l.contentText.isNotBlank()) {
                        TextButton(onClick = { showContent = !showContent }) {
                            Text(if (showContent) "접기" else "더 보기", color = cs.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (l.keywords.isNotBlank()) {
                        Section("키워드")
                        Text(l.keywords, fontSize = 13.sp, color = cs.onSurfaceVariant)
                    }

                    HorizontalDivider(Modifier.padding(vertical = 18.dp), color = cs.outlineVariant)
                    val statusText = when (l.linkStatus) {
                        LinkStatus.ALIVE -> "정상"
                        LinkStatus.DEAD -> "끊김"
                        LinkStatus.UNVERIFIABLE -> "확인 불가 (로그인 필요 등)"
                        else -> "확인 전"
                    }
                    InfoLine("저장", formatDateTime(l.createdAt))
                    InfoLine("수정", formatDateTime(l.updatedAt))
                    InfoLine("링크 상태", statusText + (l.lastCheckedAt?.let { " · ${formatDate(it)} 확인" } ?: ""))
                }
            }
        }
    }

    val l = link ?: return
    if (editTitle) TextInputDialog(
        title = "제목 수정", initial = l.title, singleLine = false,
        onDismiss = { editTitle = false },
        onConfirm = { t, _ -> editTitle = false; vm.setTitle(t) },
    )
    if (editMemo) TextInputDialog(
        title = "메모", initial = l.memo, singleLine = false, confirmText = "저장",
        onDismiss = { editMemo = false },
        onConfirm = { t, _ -> editMemo = false; vm.setMemo(t) },
    )
    if (addTag) TextInputDialog(
        title = "태그 추가", label = "쉼표나 띄어쓰기로 구분",
        onDismiss = { addTag = false },
        onConfirm = { t, _ -> addTag = false; vm.addTags(t) },
    )
    if (pickCollections) CollectionPickerDialog(
        title = "모음 선택",
        collections = collections,
        initial = memberIds.toSet(),
        onDismiss = { pickCollections = false },
        onConfirm = { ids, newName -> pickCollections = false; vm.setCollections(ids, newName, onHidden = onBack) },
    )
    if (confirmDelete) ConfirmDialog(
        title = "휴지통으로 옮길까요?", body = "30일 안에는 설정 → 휴지통에서 되살릴 수 있어요.", confirmText = "옮기기",
        onDismiss = { confirmDelete = false },
        onConfirm = { confirmDelete = false; vm.delete { toast(context, "휴지통으로 옮겼어요"); onBack() } },
    )
    if (pickReminder) ReminderDialog(
        current = l.remindAt,
        onDismiss = { pickReminder = false },
        onPick = { pickReminder = false; vm.setReminder(it) },
    )
}

@Composable
private fun Section(title: String) {
    Text(
        title, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
    )
}

@Composable
private fun ScrimButton(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = Color.White) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color(0x73000000)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(21.dp), tint = tint) }
}

@Composable
private fun OutlinePill(text: String, icon: ImageVector, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, cs.outline, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
