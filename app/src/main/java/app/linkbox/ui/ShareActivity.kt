package app.linkbox.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import android.app.Application
import app.linkbox.data.HtmlExport
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.linkbox.data.AddResult
import app.linkbox.data.FetchStatus
import app.linkbox.data.ImportPreview
import app.linkbox.data.ImportResult
import app.linkbox.data.Tags
import app.linkbox.repo
import app.linkbox.ui.theme.LinkBoxTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

sealed interface ShareState {
    data object Loading : ShareState
    data object WaitingClipboard : ShareState
    data object NoUrl : ShareState
    data class Saved(val results: List<AddResult>) : ShareState
    data class Import(val preview: ImportPreview) : ShareState
    data class Importing(val done: Int, val total: Int) : ShareState
    /** A zip that is not a share pack. */
    data object UnknownFile : ShareState
    data class Imported(val result: ImportResult) : ShareState
    data class MediaSaved(val result: app.linkbox.data.MediaAddResult) : ShareState
}

class ShareViewModel(app: Application) : AndroidViewModel(app) {
    val repo = app.repo
    private val _state = MutableStateFlow<ShareState>(ShareState.Loading)
    val state = _state.asStateFlow()
    private var started = false

    /** A new share arrived while this sheet was still open (or left in the background). */
    fun reset() {
        (_state.value as? ShareState.Import)?.preview?.pack?.delete()
        started = false
        _state.value = ShareState.Loading
    }

    fun startText(text: String, subject: String?) {
        if (started) return
        started = true
        viewModelScope.launch {
            val results = repo.addFromText(text, subject)
            _state.value = if (results.isEmpty()) ShareState.NoUrl else ShareState.Saved(results)
        }
    }

    /** Photos/videos shared from the gallery. Saved right away, while the read grant is valid. */
    fun startMedia(uris: List<Uri>, mime: String?) {
        if (started) return
        started = true
        (getApplication<Application>() as app.linkbox.LinkBoxApp).appScope.launch {
            val r = repo.media.add(uris, mime)
            _state.value = if (r.ids.isEmpty()) ShareState.NoUrl else ShareState.MediaSaved(r)
        }
    }

    fun toggleMediaCollection(ids: List<Long>, collectionId: Long, on: Boolean) = viewModelScope.launch {
        if (on) repo.media.addToCollections(ids, listOf(collectionId))
        else repo.media.removeFromCollection(collectionId, ids)
    }

    fun createCollectionAndAddMedia(ids: List<Long>, name: String, onId: (Long) -> Unit) = viewModelScope.launch {
        val id = repo.createCollection(name)
        if (id > 0) { repo.media.addToCollections(ids, listOf(id)); onId(id) }
    }

    fun saveMediaDetails(ids: List<Long>, tagsInput: String, memo: String) {
        val media = repo.media
        (getApplication<Application>() as app.linkbox.LinkBoxApp).appScope.launch {
            val tags = Tags.fromInput(tagsInput)
            if (tags.isNotEmpty()) media.addTags(ids, tags)
            if (memo.isNotBlank()) ids.forEach { id -> media.get(id)?.let { if (it.memo.isBlank()) media.setMemo(id, memo) } }
        }
    }

    fun waitClipboard() {
        if (!started) _state.value = ShareState.WaitingClipboard
    }

    fun startFile(uri: Uri) {
        if (started) return
        started = true
        viewModelScope.launch {
            if (kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.packs.looksLikeZip(uri) }) {
                _state.value = repo.packs.open(uri)?.let { ShareState.Import(it) } ?: ShareState.UnknownFile
                return@launch
            }
            val p = runCatching { repo.readImport(uri) }.getOrNull()
            _state.value = if (p == null) ShareState.NoUrl else ShareState.Import(p)
        }
    }

    /** Links handed over by the "어디있더라에 저장하기" button of a shared page; always confirmed first. */
    fun startPayload(d: String?) {
        if (started) return
        started = true
        viewModelScope.launch {
            val json = d?.let { HtmlExport.decodePayload(it) }
            val p = json?.let { runCatching { repo.parseImport(it) }.getOrNull() }
            _state.value = if (p == null) ShareState.NoUrl else ShareState.Import(p)
        }
    }

    fun confirmImport(p: ImportPreview, edit: app.linkbox.data.ReceiveEdit) {
        val file = edit.apply(p.file)
        val pack = p.pack
        if (pack == null) {
            _state.value = ShareState.Loading
            viewModelScope.launch { _state.value = ShareState.Imported(repo.applyImport(file)) }
            return
        }
        val first = ShareState.Importing(0, file.media.size)
        var mine: ShareState = first
        // A newer share may have replaced this one in the sheet: then only save, do not show.
        fun show(s: ShareState) { if (_state.compareAndSet(mine, s)) mine = s }
        _state.value = first
        // Goes on if the sheet is closed.
        (getApplication<Application>() as app.linkbox.LinkBoxApp).appScope.launch {
            val r = runCatching { repo.packs.receive(pack, file) { show(ShareState.Importing(it, file.media.size)) } }.getOrNull()
            show(if (r == null) ShareState.UnknownFile else ShareState.Imported(r))
        }
    }

    override fun onCleared() { (_state.value as? ShareState.Import)?.preview?.pack?.delete() }

    fun toggleCollection(linkIds: List<Long>, collectionId: Long, on: Boolean) = viewModelScope.launch {
        if (on) repo.addToCollections(linkIds, listOf(collectionId))
        else repo.removeFromCollection(collectionId, linkIds)
    }

    fun createCollectionAndAdd(linkIds: List<Long>, name: String) = viewModelScope.launch {
        val id = repo.createCollection(name)
        if (id > 0) repo.addToCollections(linkIds, listOf(id))
    }

    fun saveDetails(linkIds: List<Long>, tagsInput: String, memo: String?, originalTags: List<String>) {
        // Runs on the app scope so it completes after the activity closes.
        val repo = repo
        (getApplication<Application>() as app.linkbox.LinkBoxApp).appScope.launch {
            val tags = Tags.fromInput(tagsInput)
            if (linkIds.size == 1) {
                val id = linkIds.first()
                if (tags != originalTags) repo.setTags(id, tags)
                if (memo != null) repo.setMemo(id, memo)
            } else if (tags.isNotEmpty()) {
                repo.addTags(linkIds, tags)
            }
        }
    }
}

class ShareActivity : ComponentActivity() {
    companion object {
        const val ACTION_PASTE = "app.linkbox.action.PASTE"
    }

    private val vm: ShareViewModel by viewModels()
    /** Tags/memo typed in the sheet, saved on close or when the sheet is replaced or left. */
    private val saver = SaveHolder()
    private var generation by androidx.compose.runtime.mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent {
            LinkBoxTheme {
                androidx.compose.runtime.key(generation) { ShareSheet(
                    vm = vm,
                    saver = saver,
                    onClose = { toastSaved(); finish() },
                    onOpenInApp = { id ->
                        startActivity(
                            Intent(this, HomeActivity::class.java)
                                .putExtra(HomeActivity.EXTRA_LINK_ID, id)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                        finish()
                    },
                ) }
            }
        }
    }

    /**
     * singleTask: sharing again while an earlier sheet is still around (e.g. left with the home
     * gesture) comes here. Before, Android brought the old sheet back and the new link was not saved.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        saver.fn?.invoke(); saver.fn = null
        setIntent(intent)
        vm.reset()
        generation++
        handle(intent)
    }

    /** Leaving without closing (home gesture, another app): keep what was typed. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) saver.fn?.invoke()
    }

    /** A short note at the bottom of whatever is behind, once the sheet closes. */
    private fun toastSaved() {
        (vm.state.value as? ShareState.MediaSaved)?.let { m ->
            val r = m.result
            val msg = if (r.added == 0) "이미 모아 둔 사진이에요" else "사진·동영상 ${r.added}개를 모았어요"
            android.widget.Toast.makeText(applicationContext, msg, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val s = vm.state.value as? ShareState.Saved ?: return
        val r = s.results
        val msg = when {
            r.size == 1 && r[0].existed -> "이미 저장된 링크예요"
            r.size == 1 -> "어디있더라에 저장했어요"
            else -> "링크 ${r.size}개를 저장했어요"
        }
        android.widget.Toast.makeText(applicationContext, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun handle(intent: Intent) {
        val type = intent.type.orEmpty()
        val isMedia = type.startsWith("image/") || type.startsWith("video/")
        when (intent.action) {
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                if (list.isNotEmpty()) vm.startMedia(list, type) else vm.startText("", null)
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                when {
                    isMedia && stream != null -> vm.startMedia(listOf(stream), type)
                    !text.isNullOrBlank() -> vm.startText(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
                    stream != null -> vm.startFile(stream)
                    else -> vm.startText("", null)
                }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                when {
                    data == null -> vm.startText("", null)
                    data.scheme == HtmlExport.SCHEME -> vm.startPayload(data.getQueryParameter("d"))
                    else -> vm.startFile(data)
                }
            }
            ACTION_PASTE -> vm.waitClipboard()
            else -> vm.startText("", null)
        }
    }

    // The clipboard can only be read once this window has focus (Android 10+).
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && vm.state.value == ShareState.WaitingClipboard) {
            val cm = getSystemService(ClipboardManager::class.java)
            val clip = cm?.primaryClip
            val text = buildString {
                for (i in 0 until (clip?.itemCount ?: 0)) {
                    append(clip!!.getItemAt(i).coerceToText(this@ShareActivity)).append('\n')
                }
            }
            vm.startText(text, null)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareSheet(vm: ShareViewModel, saver: SaveHolder, onClose: () -> Unit, onOpenInApp: (Long) -> Unit) {
    val state by vm.state.collectAsState()
    // Pending details to persist when the sheet closes (plain holder, not state, to avoid recomposition loops).
    val close = { saver.fn?.invoke(); saver.fn = null; onClose() }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .imePadding(),
        ) {
            Column(
                Modifier.navigationBarsPadding().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp)
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp).width(40.dp).height(4.dp)
                        .clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outline)
                )
                when (val s = state) {
                    ShareState.Loading, ShareState.WaitingClipboard -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 24.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("저장하는 중…")
                    }
                    ShareState.NoUrl -> {
                        Header(Icons.Default.Info, "링크를 찾지 못했어요")
                        Text(
                            "공유된 내용이나 클립보드에 링크(http…)가 없어요.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(onClick = onClose) { Text("닫기") }
                        }
                    }
                    is ShareState.Saved -> SavedContent(
                        vm, s.results,
                        registerSave = { saver.fn = it },
                        onDone = close,
                        onOpenInApp = { id -> saver.fn?.invoke(); saver.fn = null; onOpenInApp(id) },
                    )
                    is ShareState.MediaSaved -> MediaSavedContent(
                        vm, s.result,
                        registerSave = { saver.fn = it },
                        onDone = close,
                    )
                    is ShareState.Importing -> Column(Modifier.fillMaxWidth().padding(vertical = 20.dp)) {
                        Text("갤러리에 저장하는 중… ${s.done} / ${s.total}", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { if (s.total == 0) 1f else s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("창을 닫아도 계속 저장돼요.", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ShareState.UnknownFile -> {
                        Header(Icons.Default.Info, "받을 수 없는 파일이에요")
                        Text(
                            "어디있더라에서 보낸 묶음이 아니거나, 파일이 덜 받아졌거나, 저장 공간이 부족해요.",
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Button(onClick = onClose) { Text("닫기") } }
                    }
                    is ShareState.Import -> if (s.preview.pack != null || s.preview.file.media.isEmpty()) {
                        ReceiveEditor(vm.repo, s.preview, onCancel = onClose) { vm.confirmImport(s.preview, it) }
                    } else {
                        val f = s.preview.file
                        Header(Icons.Default.Add, "링크 가져오기")
                        Text(
                            buildString {
                                if (!f.title.isNullOrBlank()) append("「${f.title}」\n")
                                append("링크 ${f.links.size}개 (새 링크 ${s.preview.newLinks}개)")
                                if (f.collections.isNotEmpty()) append("\n모음: " + f.collections.joinToString(", ") { it.name })
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = onClose) { Text("취소") }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = { vm.confirmImport(s.preview, app.linkbox.data.ReceiveEdit()) }) { Text("가져오기") }
                        }
                    }
                    is ShareState.Imported -> {
                        Header(Icons.Default.CheckCircle, "가져왔어요")
                        Text(
                            listOfNotNull(
                                "사진·동영상 ${s.result.media}개".takeIf { s.result.media > 0 },
                                "이미 있던 사진 ${s.result.mediaExisting}개".takeIf { s.result.mediaExisting > 0 },
                                "새 링크 ${s.result.added}개".takeIf { s.result.added > 0 || s.result.media + s.result.mediaExisting + s.result.mediaFailed == 0 },
                                "기존 링크 ${s.result.merged}개 합침".takeIf { s.result.merged > 0 },
                                "모음 ${s.result.collections}개 생성".takeIf { s.result.collections > 0 },
                                "저장하지 못한 사진 ${s.result.mediaFailed}개".takeIf { s.result.mediaFailed > 0 },
                            ).joinToString(", "),
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(onClick = onClose) { Text("완료") }
                        }
                    }
                }
            }
        }
    }
}

private class SaveHolder {
    var fn: (() -> Unit)? = null
}

@Composable
private fun Header(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedContent(
    vm: ShareViewModel,
    results: List<AddResult>,
    registerSave: (() -> Unit) -> Unit,
    onDone: () -> Unit,
    onOpenInApp: (Long) -> Unit,
) {
    if (results.size == 1 && results[0].hidden) {
        // Says nothing about the link: anyone holding the phone can open this sheet.
        Header(Icons.Default.Lock, "잠금 모음에 있는 링크예요")
        Text("자세한 내용은 앱에서 잠금을 풀고 볼 수 있어요.", modifier = Modifier.padding(vertical = 10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { onOpenInApp(results[0].linkId) }) { Text("앱에서 보기") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onDone) { Text("완료") }
        }
        return
    }
    val ids = remember(results) { results.map { it.linkId }.filter { it > 0 } }
    val single = ids.size == 1
    val linkFlow = remember(ids) { if (single) vm.repo.observeLink(ids.first()) else flowOf(null) }
    val link by linkFlow.collectAsState(initial = null)
    val collections by vm.repo.observeCollections().collectAsState(initial = emptyList())
    val memberFlow = remember(ids) { if (single) vm.repo.observeCollectionIdsForLink(ids.first()) else flowOf(emptyList()) }
    val members by memberFlow.collectAsState(initial = emptyList())
    var multiChosen by remember { mutableStateOf(setOf<Long>()) }

    var tagsInput by rememberSaveable { mutableStateOf("") }
    var memo by rememberSaveable { mutableStateOf("") }
    var initialized by rememberSaveable { mutableStateOf(false) }
    var originalTags by remember { mutableStateOf(emptyList<String>()) }
    var newCollection by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(link?.id) {
        val l = link
        if (l != null && !initialized) {
            tagsInput = l.tagList.joinToString(", ")
            memo = l.memo
            originalTags = l.tagList
            initialized = true
        }
    }
    registerSave {
        vm.saveDetails(ids, tagsInput, if (single && initialized) memo else null, originalTags)
    }

    val existed = results.all { it.existed }
    Header(
        Icons.Default.CheckCircle,
        when {
            !single -> "링크 ${results.size}개 저장 (새 링크 ${results.count { !it.existed }}개)"
            existed -> "이미 저장된 링크예요"
            else -> "어디있더라에 저장했어요"
        },
    )
    if (single && existed) link?.let { l ->
        Text(
            java.text.SimpleDateFormat("yyyy년 M월 d일 a h:mm", java.util.Locale.KOREA).format(java.util.Date(l.createdAt)) + "에 저장한 링크예요",
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 32.dp, top = 2.dp),
        )
    }
    if (results.any { it.restored }) Text(
        "휴지통에 있던 링크라 메모와 태그도 함께 돌아왔어요",
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, top = 2.dp),
    )
    Spacer(Modifier.height(12.dp))

    if (single) {
        val l = link
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (l != null) Thumbnail(l, Modifier.size(76.dp), shape = RoundedCornerShape(14.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (l != null) PlatformBadge(l.platformEnum)
                Spacer(Modifier.height(4.dp))
                Text(
                    l?.title?.takeIf { it.isNotBlank() } ?: l?.url ?: "",
                    fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (l?.fetchStatus == FetchStatus.PENDING) Text(
                    "내용 분석 중… 닫아도 계속 진행돼요",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }

    Text("모음에 넣기", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        collections.forEach { c ->
            val id = c.collection.id
            val on = if (single) id in members else id in multiChosen
            FilterChip(
                selected = on,
                onClick = {
                    if (!single) multiChosen = if (on) multiChosen - id else multiChosen + id
                    vm.toggleCollection(ids, id, !on)
                },
                label = { Text(c.collection.name) },
                leadingIcon = if (c.collection.locked) ({ Icon(Icons.Default.Lock, "잠금 모음", Modifier.size(16.dp)) }) else null,
            )
        }
        AssistChip(
            onClick = { newCollection = "" },
            label = { Text("새 모음") },
            leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) },
        )
    }
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = tagsInput, onValueChange = { tagsInput = it },
        label = { Text("태그 (쉼표나 띄어쓰기로 구분)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (single) {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = memo, onValueChange = { memo = it },
            label = { Text("메모") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (single) TextButton(onClick = { onOpenInApp(ids.first()) }) {
            Text("앱에서 보기", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = onDone, modifier = Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 32.dp)) {
            Text("완료", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }

    newCollection?.let { _ ->
        TextInputDialog(
            title = "새 모음",
            label = "이름",
            confirmText = "만들고 넣기",
            onDismiss = { newCollection = null },
            onConfirm = { name, _ ->
                newCollection = null
                if (name.isNotBlank()) vm.createCollectionAndAdd(ids, name)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaSavedContent(
    vm: ShareViewModel,
    result: app.linkbox.data.MediaAddResult,
    registerSave: (() -> Unit) -> Unit,
    onDone: () -> Unit,
) {
    val ids = result.ids
    val itemsFlow = remember(ids) { kotlinx.coroutines.flow.flow { emit(vm.repo.media.getMany(ids)) } }
    val items by itemsFlow.collectAsState(initial = emptyList())
    val collections by vm.repo.observeCollections().collectAsState(initial = emptyList())
    var chosen by remember { mutableStateOf(setOf<Long>()) }
    var tagsInput by rememberSaveable { mutableStateOf("") }
    var memo by rememberSaveable { mutableStateOf("") }
    var newCollection by rememberSaveable { mutableStateOf<String?>(null) }
    registerSave { vm.saveMediaDetails(ids, tagsInput, memo) }

    val videos = items.count { it.isVideo }
    val photos = items.size - videos
    val what = listOfNotNull(
        photos.takeIf { it > 0 }?.let { "사진 ${it}장" }, videos.takeIf { it > 0 }?.let { "동영상 ${it}개" },
    ).joinToString(" · ").ifBlank { "${ids.size}개" }
    Header(
        Icons.Default.CheckCircle,
        if (result.added == 0) "이미 모아 둔 $what" else "$what 모았어요",
    )
    Text(
        "원본은 갤러리에 그대로 두고, 어디있더라에서 모아 보고 찾을 수 있어요." +
            (if (result.failed > 0) "\n${result.failed}개는 열 수 없어 건너뛰었어요." else ""),
        fontSize = 12.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    Spacer(Modifier.height(12.dp))
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(items.size) { i ->
            val m = items[i]
            Box(Modifier.size(76.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                coil.compose.AsyncImage(
                    model = m.thumbModel(), contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                if (m.isVideo) ImagePill(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(11.dp), tint = Color.White)
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Text("모음에 넣기", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        collections.forEach { c ->
            val id = c.collection.id
            val on = id in chosen
            FilterChip(
                selected = on,
                onClick = { chosen = if (on) chosen - id else chosen + id; vm.toggleMediaCollection(ids, id, !on) },
                label = { Text(c.collection.name) },
                leadingIcon = if (c.collection.locked) ({ Icon(Icons.Default.Lock, "잠금 모음", Modifier.size(16.dp)) }) else null,
            )
        }
        AssistChip(
            onClick = { newCollection = "" },
            label = { Text("새 모음") },
            leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) },
        )
    }
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = tagsInput, onValueChange = { tagsInput = it },
        label = { Text("태그 (쉼표나 띄어쓰기로 구분)") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = memo, onValueChange = { memo = it },
        label = { Text(if (ids.size > 1) "메모 (모두에 적용)" else "메모") },
        minLines = 2, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Button(onClick = onDone, modifier = Modifier.height(48.dp), contentPadding = PaddingValues(horizontal = 32.dp)) {
            Text("완료", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
    newCollection?.let { _ ->
        TextInputDialog(
            title = "새 모음",
            label = "이름",
            confirmText = "만들고 넣기",
            onDismiss = { newCollection = null },
            onConfirm = { name, _ ->
                newCollection = null
                if (name.isNotBlank()) vm.createCollectionAndAddMedia(ids, name) { chosen = chosen + it }
            },
        )
    }
}
