package app.linkbox.ui

import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.linkbox.data.FontSizes
import kotlin.math.roundToInt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linkbox.data.ImportPreview
import app.linkbox.fetch.AiStatus
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenTrash: () -> Unit, onOpenReminders: () -> Unit, vm: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val count by vm.count.collectAsStateWithLifecycle()
    val deadCount by vm.deadCount.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val aiStatus by vm.aiStatus.collectAsStateWithLifecycle()
    val photoAi by vm.photoAiStatus.collectAsStateWithLifecycle()
    val iconFollows by vm.iconFollows.collectAsStateWithLifecycle()
    val aiProgress by vm.aiProgress.collectAsStateWithLifecycle()
    val aiEnabled by vm.aiEnabled.collectAsStateWithLifecycle()
    val autoCheck by vm.autoCheck.collectAsStateWithLifecycle()
    val ui by vm.repo.uiSettings.collectAsStateWithLifecycle()
    val trashCount by vm.trashCount.collectAsStateWithLifecycle()
    val reminderCount by vm.reminderCount.collectAsStateWithLifecycle()
    val ocrLeft by vm.ocrLeft.collectAsStateWithLifecycle()
    val auth = rememberAuth()
    var preview by remember { mutableStateOf<ImportPreview?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { vm.repo.exportBackup(it) }
            }.onSuccess { vm.message("백업 파일을 저장했어요") }.onFailure { vm.message("백업하지 못했어요") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val zip = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.packs.looksLikeZip(uri) }
            if (zip) {
                // Photos from a friend: the same screen as when opened from a messenger.
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setClass(context, ShareActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
                return@launch
            }
            val p = runCatching { vm.repo.readImport(uri) }.getOrNull()
            if (p == null) vm.message("가져올 링크를 찾지 못했어요") else preview = p
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .navigationBarsPadding().padding(bottom = 24.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack)
                    Spacer(Modifier.width(12.dp))
                    ScreenTitle("설정")
                }

                InviteCard(vm)

                Header("보관함")
                ListItem(
                    headlineContent = { Text("휴지통") },
                    supportingContent = { Text(if (trashCount > 0) "${trashCount}개 · 지운 지 30일이 지나면 완전히 지워져요" else "비어 있어요") },
                    leadingContent = { Icon(Icons.Rounded.Delete, null) },
                    modifier = Modifier.clickable(onClick = onOpenTrash),
                )
                ListItem(
                    headlineContent = { Text("다시 보기 알림") },
                    supportingContent = { Text(if (reminderCount > 0) "${reminderCount}개 기다리는 중" else "링크나 사진에서 '다시 보기'를 눌러 시간을 정해요") },
                    leadingContent = { Icon(Icons.Rounded.NotificationsNone, null) },
                    modifier = Modifier.clickable(onClick = onOpenReminders),
                )

                Header("화면")
                DisplaySettings(ui.fontScale, ui.themeMode, vm.repo::setFontScale, vm.repo::setThemeMode)
                AccentSettings(ui.accent, iconFollows, onAccent = vm::setAccent, onIconFollows = vm::setIconFollows)

                Header("AI 요약·사진 설명")
                ListItem(
                    headlineContent = { Text("기기 내장 AI로 3줄 요약") },
                    supportingContent = {
                        Text(
                            "상태: " + (aiStatus?.label ?: "확인 중…") +
                                "\nGemini Nano가 휴대폰 안에서 요약합니다. 내용이 외부로 나가지 않아요. " +
                                "AI를 쓸 수 없으면 핵심 문장을 골라 간단 요약을 만듭니다."
                        )
                    },
                    trailingContent = { Switch(checked = aiEnabled, onCheckedChange = vm::setAiEnabled) },
                )
                if (aiStatus == AiStatus.DOWNLOADABLE || aiProgress != null) {
                    ListItem(
                        headlineContent = { Text("AI 모델 내려받기") },
                        supportingContent = { Text(aiProgress ?: "처음 한 번 필요해요. 와이파이에서 받는 걸 권장해요.") },
                        modifier = Modifier.clickable(enabled = aiProgress == null) { vm.downloadAi() },
                    )
                }
                ListItem(
                    headlineContent = { Text("사진·동영상 AI 설명") },
                    supportingContent = {
                        Text(
                            "상태: " + (photoAi?.label ?: "확인 중…") +
                                "\n모은 사진을 AI가 보고 '바다, 강아지, 영수증'처럼 설명을 적어 둬서 낱말로 찾을 수 있어요. " +
                                "위 스위치로 함께 켜고 꺼요. 누르면 설명이 없는 사진을 다시 시도해요."
                        )
                    },
                    modifier = Modifier.clickable { vm.retryPhotoAi() },
                )
                ListItem(
                    headlineContent = { Text("사진 속 글자 읽기") },
                    supportingContent = {
                        Text(
                            (if (ocrLeft > 0) "${ocrLeft}장 읽는 중" else "모두 읽었어요") +
                                "\n영수증·캡처·메뉴판 속 글자로 사진을 찾을 수 있어요. 휴대폰 안에서만 읽고 사진을 어디에도 보내지 않아요. " +
                                "누르면 처음부터 다시 읽어요."
                        )
                    },
                    modifier = Modifier.clickable { vm.rereadText() },
                )
                ListItem(
                    headlineContent = { Text("AI 상태 다시 확인") },
                    modifier = Modifier.clickable { vm.refreshAi() },
                )

                Header("링크 상태 확인")
                ListItem(
                    headlineContent = { Text("매주 자동 확인") },
                    supportingContent = { Text("와이파이 연결 + 충전 중일 때 저장된 링크가 아직 열리는지 확인해요.") },
                    trailingContent = { Switch(checked = autoCheck, onCheckedChange = vm::setAutoCheck) },
                )
                ListItem(
                    headlineContent = { Text(if (checking) "확인하는 중…" else "지금 전체 확인") },
                    supportingContent = {
                        val last = vm.repo.prefs.lastFullCheck
                        Text(
                            "끊긴 링크 ${deadCount}개" + if (last > 0) " · 마지막 확인 ${formatDateTime(last)}" else ""
                        )
                    },
                    modifier = Modifier.clickable(enabled = !checking) { vm.checkAllNow() },
                )

                Header("분석")
                ListItem(
                    headlineContent = { Text("분석 실패한 링크 다시 분석") },
                    modifier = Modifier.clickable { vm.retryFailed() },
                )
                ListItem(
                    headlineContent = { Text("모든 링크 다시 분석") },
                    supportingContent = { Text("제목·썸네일·요약을 새로 가져옵니다. 직접 고친 제목은 유지돼요.") },
                    modifier = Modifier.clickable { vm.refetchAll() },
                )

                Header("백업 · 가져오기")
                ListItem(
                    headlineContent = { Text("전체 백업 파일 만들기") },
                    supportingContent = { Text("링크 ${count}개와 모음·태그·메모를 .linkbox.json 파일로 저장해요. 잠금 모음의 내용도 들어가고 파일 자체는 잠기지 않으니 안전한 곳에 두세요.") },
                    modifier = Modifier.clickable {
                        scope.launch {
                            // The backup holds everything in plain text, so locked collections need the owner here too.
                            if (vm.repo.dao.lockedCount() > 0) auth("잠금 모음까지 백업하기") { backupLauncher.launch(vm.repo.backupFileName()) }
                            else backupLauncher.launch(vm.repo.backupFileName())
                        }
                    },
                )
                ListItem(
                    headlineContent = { Text("파일에서 가져오기") },
                    supportingContent = { Text("친구가 보낸 사진 묶음(.zip), 웹페이지(.html), 백업 파일 또는 링크가 적힌 텍스트 파일") },
                    modifier = Modifier.clickable { importLauncher.launch(arrayOf("*/*")) },
                )

                Header("사용법")
                Text(
                    "• 유튜브·인스타·블로그 등에서 '공유' → '어디있더라'를 누르면 저장돼요.\n" +
                        "• 검색: 여러 단어는 모두 포함, #태그는 태그만, -단어는 제외, \"따옴표\"는 문구 그대로.\n" +
                        "• 사진은 영수증·캡처 속 글자로도 찾을 수 있어요.\n" +
                        "• 링크나 사진을 길게 누르면 여러 개를 골라 모음에 넣거나 공유할 수 있어요.\n" +
                        "• 모음을 열고 ⋮ → '모음 잠그기'를 누르면 지문·얼굴로만 열려요.\n" +
                        "• 링크나 사진에서 종 모양을 누르면 정한 시간에 다시 알려 드려요.\n" +
                        "• 홈 화면을 길게 눌러 '위젯'에서 어디있더라 위젯을 추가할 수 있어요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Text(
                    "어디있더라 ${app.linkbox.BuildConfig.VERSION_NAME} · 봤던 거, 다시 찾느라 고생하지 않게",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    preview?.let { p ->
        ImportConfirmDialog(
            preview = p,
            onDismiss = { preview = null },
            onConfirm = {
                preview = null
                scope.launch {
                    val r = vm.repo.applyImport(p.file)
                    vm.message("새 링크 ${r.added}개 추가" + if (r.merged > 0) ", ${r.merged}개 합침" else "")
                }
            },
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 26.dp, bottom = 4.dp),
    )
}

/** 글자 크기 (5 steps, with a live preview) and 테마 (다크 / 라이트 / 시스템). */
@Composable
private fun DisplaySettings(
    fontScale: Float,
    themeMode: Int,
    onFontScale: (Float) -> Unit,
    onTheme: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val steps = FontSizes.steps
    val index = steps.indexOfFirst { kotlin.math.abs(it.first - fontScale) < 0.01f }.coerceAtLeast(0)
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
            .clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("글자 크기", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, modifier = Modifier.weight(1f))
            Text(steps[index].second, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.primary)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("가", fontSize = 13.sp, color = cs.onSurfaceVariant)
            Slider(
                value = index.toFloat(),
                onValueChange = { v -> onFontScale(steps[v.roundToInt().coerceIn(0, steps.lastIndex)].first) },
                valueRange = 0f..steps.lastIndex.toFloat(),
                steps = steps.size - 2,
                colors = SliderDefaults.colors(
                    thumbColor = cs.primary, activeTrackColor = cs.primary,
                    inactiveTrackColor = cs.surfaceContainerHighest,
                    activeTickColor = cs.onPrimary, inactiveTickColor = cs.outline,
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Text("가", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(cs.background).padding(14.dp)
        ) {
            Text("미리보기", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cs.primary)
            Spacer(Modifier.height(4.dp))
            Text("제주 3박 4일 코스 총정리", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
            Text("글자 크기는 앱 전체와 위젯에 함께 적용돼요.", fontSize = 13.sp, color = cs.onSurfaceVariant)
        }

        Spacer(Modifier.height(20.dp))
        Text("테마", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "다크", 1 to "라이트", 2 to "시스템 설정").forEach { (mode, label) ->
                val sel = themeMode == mode
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (sel) cs.primary else cs.surfaceContainerHighest)
                        .clickable { onTheme(mode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, fontSize = 14.sp, fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (sel) cs.onPrimary else cs.onSurface,
                    )
                }
            }
        }
    }
}

/** 강조색: six swatches, plus whether the app icon follows. Mint is the default. */
@Composable
private fun AccentSettings(
    accent: app.linkbox.data.Accent,
    iconFollows: Boolean,
    onAccent: (app.linkbox.data.Accent) -> Unit,
    onIconFollows: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = app.linkbox.ui.theme.LocalIsDark.current
    var confirm by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
            .clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainer).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("강조색", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, modifier = Modifier.weight(1f))
            Text(accent.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.primary)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            app.linkbox.data.Accent.entries.forEach { a ->
                val sel = a == accent
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(androidx.compose.ui.graphics.Color(if (dark) a.dark else a.light))
                            .then(
                                if (sel) Modifier.border(3.dp, cs.onSurface, androidx.compose.foundation.shape.CircleShape)
                                else Modifier
                            )
                            .clickable { onAccent(a) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sel) Icon(
                            Icons.Rounded.Check, "선택됨", Modifier.size(22.dp),
                            tint = androidx.compose.ui.graphics.Color(if (dark) a.onDark else 0xFFFFFFFF),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        a.label, fontSize = 11.sp, color = if (sel) cs.onSurface else cs.onSurfaceVariant,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("앱 아이콘도 같은 색으로", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
                Text(
                    "홈 화면 아이콘 색도 함께 바뀌어요.",
                    fontSize = 12.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(checked = iconFollows, onCheckedChange = { on -> if (on) confirm = true else onIconFollows(false) })
        }
    }
    if (confirm) ConfirmDialog(
        title = "아이콘 색도 바꿀까요?",
        body = "아이콘이 '${accent.label}'(으)로 바로 바뀌어요. 이후 강조색을 고르면 아이콘도 같이 바뀌어요.\n\n" +
            "갤럭시 '테마 아이콘'을 켜 두었다면 그 색이 먼저 적용돼요.",
        confirmText = "바꾸기",
        onDismiss = { confirm = false },
        onConfirm = { confirm = false; onIconFollows(true) },
    )
}


/** Invite card on top of Settings: the app is not in a store, so friends get it from us. */
@Composable
private fun InviteCard(vm: SettingsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth()
            .clip(RoundedCornerShape(20.dp)).background(cs.primaryContainer)
            .clickable { open = true }.padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.InstallMobile, null, Modifier.size(30.dp), tint = cs.onPrimaryContainer)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("친구에게 어디있더라 보내기", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = cs.onPrimaryContainer)
            Text(
                "스토어에 없는 앱이라 설치 파일을 직접 보내 줘요",
                fontSize = 13.sp, color = cs.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
        Icon(Icons.AutoMirrored.Rounded.Send, null, Modifier.size(22.dp), tint = cs.onPrimaryContainer)
    }

    if (open) AlertDialog(
        onDismissRequest = { open = false },
        icon = { Icon(Icons.Rounded.InstallMobile, null) },
        title = { Text("어떻게 보낼까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SendWay(
                    Icons.Rounded.FolderZip, "카카오톡·메신저로",
                    "zip 파일로 보내요. 메신저는 apk를 막는 경우가 많아요. 설치 방법도 함께 들어 있어요.",
                ) {
                    open = false
                    scope.launch {
                        val zip = vm.repo.exportAppZip()
                        if (zip != null) shareFile(context, zip, "어디있더라 설치 파일", "application/zip", INVITE_TEXT_ZIP)
                        else vm.message("설치 파일을 만들지 못했어요")
                    }
                }
                SendWay(
                    Icons.Rounded.Bluetooth, "Quick Share·블루투스로",
                    "옆에 있는 친구에게 apk를 바로 보내요. 받은 파일을 누르면 바로 설치돼요.",
                ) {
                    open = false
                    scope.launch {
                        val apk = vm.repo.exportAppApk()
                        if (apk != null) shareFile(context, apk, "어디있더라 설치 파일", APK_MIME, INVITE_TEXT_APK)
                        else vm.message("설치 파일을 만들지 못했어요")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("닫기") } },
    )
}

@Composable
private fun SendWay(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(26.dp), tint = cs.primary)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(body, fontSize = 12.5.sp, color = cs.onSurfaceVariant)
        }
    }
}

private const val APK_MIME = "application/vnd.android.package-archive"
private const val INVITE_TEXT_ZIP =
    "링크랑 사진 모아 두고 '그거 어디 있더라?' 할 때 바로 찾는 앱이에요.\n" +
        "zip을 풀고 안의 apk를 누르면 설치돼요. (안드로이드 전용, 자세한 건 설치방법.txt)"
private const val INVITE_TEXT_APK =
    "링크랑 사진 모아 두고 '그거 어디 있더라?' 할 때 바로 찾는 앱이에요.\n" +
        "받은 파일을 누르면 설치돼요. (안드로이드 전용)"
