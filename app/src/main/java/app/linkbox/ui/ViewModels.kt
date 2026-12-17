package app.linkbox.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.linkbox.data.AddResult
import app.linkbox.data.LinkEntity
import app.linkbox.data.LinkQuery
import app.linkbox.data.MediaAccess
import app.linkbox.data.MediaEntity
import app.linkbox.data.MediaKind
import app.linkbox.data.MediaQuery
import app.linkbox.data.Tags
import app.linkbox.data.Platform
import app.linkbox.data.SortOrder
import app.linkbox.fetch.AiStatus
import app.linkbox.repo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Link list for home (no "id" argument) or for one collection (nav argument "id"). */
@OptIn(ExperimentalCoroutinesApi::class)
class LinksViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val repo = app.repo
    val collectionId: Long? = handle.get<Long>("id")

    private val _query = MutableStateFlow(LinkQuery(collectionId = collectionId))
    val query: StateFlow<LinkQuery> = _query.asStateFlow()

    val links: StateFlow<List<LinkEntity>?> = _query.flatMapLatest { repo.observeLinks(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val platformCounts = repo.observePlatformCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val collections = repo.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tags = repo.observeTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val deadCount = repo.observeDeadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val tagCounts = repo.observeTagCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val covers = repo.observeCollectionCovers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    fun recentCollections(): List<Long> = repo.prefs.recentFilterCollections
    val collection = (if (collectionId != null) repo.observeCollection(collectionId) else flowOf(null))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _selection = MutableStateFlow<Set<Long>>(emptySet())
    val selection: StateFlow<Set<Long>> = _selection.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setText(t: String) = _query.update { it.copy(text = t) }
    fun setPlatform(p: Platform?) = _query.update { it.copy(platform = p) }
    fun setFavoritesOnly(v: Boolean) = _query.update { it.copy(favoritesOnly = v) }
    fun setDeadOnly(v: Boolean) = _query.update { it.copy(deadOnly = v) }
    fun setSort(s: SortOrder) = _query.update { it.copy(sort = s) }
    fun searchTag(tag: String) = _query.update { it.copy(text = "#$tag") }
    fun setCollection(id: Long?) {
        if (collectionId != null) return
        _query.update { it.copy(collectionId = id) }
        if (id != null) repo.prefs.rememberFilterCollection(id)
    }
    fun setTags(t: List<String>) = _query.update { it.copy(tags = t) }
    fun clearFilters() = _query.update { LinkQuery(text = it.text, sort = it.sort, collectionId = collectionId) }

    fun toggleSelect(id: Long) = _selection.update { if (id in it) it - id else it + id }
    fun setSelection(ids: Set<Long>) { _selection.value = ids }
    fun clearSelection() { _selection.value = emptySet() }
    fun selectAll() { _selection.value = links.value?.map { it.id }?.toSet() ?: emptySet() }

    private fun selected() = _selection.value.toList()

    fun deleteSelected() = viewModelScope.launch {
        val ids = selected(); repo.delete(ids); clearSelection(); _messages.send("${ids.size}개 삭제했어요")
    }

    fun favoriteSelected(fav: Boolean) = viewModelScope.launch {
        repo.setFavorite(selected(), fav); clearSelection()
    }

    fun addSelectedToCollections(ids: Set<Long>, newName: String?) = viewModelScope.launch {
        val all = ids.toMutableSet()
        if (newName != null) repo.createCollection(newName).takeIf { it > 0 }?.let { all += it }
        val links = selected()
        repo.addToCollections(links, all)
        clearSelection()
        if (all.isNotEmpty()) _messages.send("${links.size}개 링크를 모음에 추가했어요")
    }

    fun addTagsToSelected(input: String) = viewModelScope.launch {
        val t = app.linkbox.data.Tags.fromInput(input)
        if (t.isEmpty()) return@launch
        repo.addTags(selected(), t); clearSelection(); _messages.send("태그를 추가했어요")
    }

    fun removeSelectedFromCollection() = viewModelScope.launch {
        val cid = collectionId ?: return@launch
        val ids = selected(); repo.removeFromCollection(cid, ids); clearSelection()
        _messages.send("${ids.size}개를 모음에서 뺐어요")
    }

    fun refetchSelected() = viewModelScope.launch {
        val n = repo.refetchMany(selected()); clearSelection(); _messages.send("${n}개 링크를 다시 분석해요")
    }

    fun addLink(text: String, onDone: (List<AddResult>) -> Unit = {}) = viewModelScope.launch {
        val results = repo.addFromText(text)
        if (results.isEmpty()) {
            _messages.send("링크를 찾지 못했어요"); return@launch
        }
        collectionId?.let { cid -> repo.addToCollections(results.map { it.linkId }, listOf(cid)) }
        val newCount = results.count { !it.existed }
        _messages.send(
            when {
                results.size == 1 && newCount == 0 -> "이미 저장된 링크예요"
                results.size == 1 -> "저장했어요. 분석 중…"
                else -> "${results.size}개 중 새 링크 ${newCount}개를 저장했어요"
            }
        )
        onDone(results)
    }

    fun message(m: String) = viewModelScope.launch { _messages.send(m) }
}

class LinkDetailViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val repo = app.repo
    val id: Long = handle.get<Long>("id") ?: -1

    val link = repo.observeLink(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val collections = repo.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val memberIds = repo.observeCollectionIdsForLink(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setTitle(t: String) = viewModelScope.launch { repo.setTitle(id, t) }
    fun setMemo(m: String) = viewModelScope.launch { repo.setMemo(id, m) }
    fun setTags(t: List<String>) = viewModelScope.launch { repo.setTags(id, t) }
    fun addTags(input: String) = viewModelScope.launch {
        val cur = link.value?.tagList ?: emptyList()
        repo.setTags(id, cur + app.linkbox.data.Tags.fromInput(input))
    }
    fun removeTag(tag: String) = viewModelScope.launch {
        repo.setTags(id, (link.value?.tagList ?: emptyList()) - tag)
    }
    fun toggleFavorite() = viewModelScope.launch { repo.toggleFavorite(id) }
    fun refetch() = viewModelScope.launch { repo.refetch(id); _messages.send("다시 분석해요") }
    fun delete(onDone: () -> Unit) = viewModelScope.launch { repo.delete(listOf(id)); onDone() }

    fun setCollections(ids: Set<Long>, newName: String?) = viewModelScope.launch {
        val all = ids.toMutableSet()
        if (newName != null) repo.createCollection(newName).takeIf { it > 0 }?.let { all += it }
        repo.setLinkCollections(id, all)
    }

    fun resummarize() = viewModelScope.launch {
        _busy.value = "요약 만드는 중…"
        val ai = repo.resummarize(id)
        _busy.value = null
        _messages.send(if (ai) "AI 요약을 만들었어요" else "간단 요약을 만들었어요 (AI 사용 불가)")
    }

    fun check() = viewModelScope.launch {
        _busy.value = "링크 확인 중…"
        val s = repo.checkLink(id, confirmNow = true)
        _busy.value = null
        _messages.send(
            when (s) {
                null -> "인터넷 연결을 확인해 주세요"
                app.linkbox.data.LinkStatus.ALIVE -> "링크가 정상이에요"
                app.linkbox.data.LinkStatus.DEAD -> "링크가 끊겼어요"
                else -> "이 링크는 확인할 수 없어요 (로그인 필요 등)"
            }
        )
    }
}

class CollectionsViewModel(app: Application) : AndroidViewModel(app) {
    val repo = app.repo
    val collections = repo.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val covers = repo.observeCollectionCovers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun create(name: String, desc: String) = viewModelScope.launch { repo.createCollection(name, desc) }
}

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    val repo = app.repo
    val count = repo.observeCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val deadCount = repo.observeDeadCount().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    val checking = repo.observeCheckAllRunning().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _ai = MutableStateFlow<AiStatus?>(null)
    val aiStatus: StateFlow<AiStatus?> = _ai.asStateFlow()
    private val _aiProgress = MutableStateFlow<String?>(null)
    val aiProgress: StateFlow<String?> = _aiProgress.asStateFlow()

    private val _aiEnabled = MutableStateFlow(repo.prefs.aiSummary)
    val aiEnabled: StateFlow<Boolean> = _aiEnabled.asStateFlow()
    private val _autoCheck = MutableStateFlow(repo.prefs.autoCheck)
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val _iconFollows = MutableStateFlow(repo.prefs.iconFollowsAccent)
    val iconFollows: StateFlow<Boolean> = _iconFollows.asStateFlow()

    fun setAccent(a: app.linkbox.data.Accent) {
        if (repo.setAccent(a)) viewModelScope.launch { _messages.send("아이콘도 ${a.label}(으)로 바꿨어요") }
    }

    fun setIconFollows(on: Boolean) {
        _iconFollows.value = on
        val changed = repo.setIconFollowsAccent(on)
        if (changed) viewModelScope.launch {
            _messages.send(if (on) "아이콘 색을 바꿨어요" else "아이콘을 기본(민트)으로 되돌렸어요")
        }
    }

    private val _photoAi = MutableStateFlow<AiStatus?>(null)
    val photoAiStatus: StateFlow<AiStatus?> = _photoAi.asStateFlow()

    init { refreshAi() }

    fun refreshAi() = viewModelScope.launch {
        _ai.value = repo.summarizer.status()
        _photoAi.value = repo.media.describer.status()
    }

    fun retryPhotoAi() = viewModelScope.launch {
        repo.media.retryUnavailableAi()
        _messages.send("설명이 없는 사진을 다시 시도해요")
    }

    fun downloadAi() = viewModelScope.launch {
        _aiProgress.value = "다운로드 준비 중…"
        val ok = repo.summarizer.download { _aiProgress.value = it }
        _aiProgress.value = if (ok) null else "다운로드하지 못했어요"
        refreshAi()
    }

    fun setAiEnabled(v: Boolean) { repo.prefs.aiSummary = v; _aiEnabled.value = v }
    fun setAutoCheck(v: Boolean) { repo.prefs.autoCheck = v; _autoCheck.value = v; repo.schedulePeriodicCheck() }

    fun checkAllNow() { repo.startCheckAllNow(); viewModelScope.launch { _messages.send("전체 링크 확인을 시작했어요") } }
    fun retryFailed() = viewModelScope.launch { _messages.send("${repo.retryFailed()}개 링크를 다시 분석해요") }
    fun refetchAll() = viewModelScope.launch { _messages.send("${repo.refetchAll()}개 링크를 다시 분석해요") }
    fun message(m: String) = viewModelScope.launch { _messages.send(m) }
}

/** Photos/videos, for the home 사진 tab (no "id") or one collection (nav argument "id"). */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val repo = app.repo
    val media = repo.media
    /** Fixed collection when shown inside a collection screen. */
    val collectionId: Long? = handle.get<Long>("id")

    private val _query = MutableStateFlow(MediaQuery(collectionId = collectionId))
    val query: StateFlow<MediaQuery> = _query.asStateFlow()

    val items: StateFlow<List<MediaEntity>?> = _query.flatMapLatest { media.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val collections = repo.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tags = media.observeTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val tagCounts = media.observeTagCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val covers = repo.observeCollectionCovers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    fun recentCollections(): List<Long> = repo.prefs.recentFilterCollections

    private val _access = MutableStateFlow(media.access())
    val access: StateFlow<MediaAccess> = _access.asStateFlow()

    private val _selection = MutableStateFlow<Set<Long>>(emptySet())
    val selection: StateFlow<Set<Long>> = _selection.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setText(t: String) = _query.update { it.copy(text = t) }
    fun searchTag(tag: String) = _query.update { it.copy(text = "#$tag") }
    fun setKind(k: MediaKind) = _query.update { it.copy(kind = k) }
    fun setFavoritesOnly(v: Boolean) = _query.update { it.copy(favoritesOnly = v) }
    fun setCollection(id: Long?) {
        if (collectionId != null) return
        _query.update { it.copy(collectionId = id) }
        if (id != null) repo.prefs.rememberFilterCollection(id)
    }
    fun setTags(t: List<String>) = _query.update { it.copy(tags = t) }
    fun clearFilters() = _query.update { MediaQuery(text = it.text, collectionId = collectionId) }

    /** Called when the screen is shown: permission may have changed in Settings; originals may be gone. */
    fun refresh() = viewModelScope.launch {
        _access.value = media.access()
        media.refreshMissing()
    }

    fun toggleSelect(id: Long) = _selection.update { if (id in it) it - id else it + id }
    fun setSelection(ids: Set<Long>) { _selection.value = ids }
    fun clearSelection() { _selection.value = emptySet() }
    fun selectAll() { _selection.value = items.value?.map { it.id }?.toSet() ?: emptySet() }
    private fun selected() = _selection.value.toList()

    fun deleteSelected() = viewModelScope.launch {
        val ids = selected(); media.delete(ids); clearSelection()
        _messages.send("${ids.size}개를 어디있더라에서 뺐어요 (갤러리 원본은 그대로예요)")
    }

    fun addSelectedToCollections(ids: Set<Long>, newName: String?) = viewModelScope.launch {
        val all = ids.toMutableSet()
        if (newName != null) repo.createCollection(newName).takeIf { it > 0 }?.let { all += it }
        val sel = selected()
        media.addToCollections(sel, all)
        clearSelection()
        if (all.isNotEmpty()) _messages.send("${sel.size}개를 모음에 넣었어요")
    }

    fun addTagsToSelected(input: String) = viewModelScope.launch {
        val t = Tags.fromInput(input)
        if (t.isEmpty()) return@launch
        media.addTags(selected(), t); clearSelection(); _messages.send("태그를 추가했어요")
    }

    fun removeSelectedFromCollection() = viewModelScope.launch {
        val cid = collectionId ?: _query.value.collectionId ?: return@launch
        val ids = selected(); media.removeFromCollection(cid, ids); clearSelection()
        _messages.send("${ids.size}개를 모음에서 뺐어요")
    }

    fun redescribeSelected() = viewModelScope.launch {
        val ids = selected(); media.redescribe(ids); clearSelection(); _messages.send("AI 설명을 다시 만들어요")
    }

    suspend fun selectedForShare(): List<MediaEntity> = media.getMany(selected()).also { clearSelection() }

    /** Photos picked with the system photo picker (+ button). */
    fun addPicked(uris: List<android.net.Uri>) = viewModelScope.launch {
        if (uris.isEmpty()) return@launch
        _messages.send("저장하는 중…")
        val target = collectionId ?: _query.value.collectionId
        val r = media.add(uris, collectionIds = listOfNotNull(target), persistable = true)
        _messages.send(
            when {
                r.added == 0 && r.existed > 0 -> "이미 저장된 사진이에요"
                r.failed > 0 && r.added == 0 -> "저장하지 못했어요"
                else -> "사진·동영상 ${r.added}개를 저장했어요"
            }
        )
    }

    fun message(m: String) = viewModelScope.launch { _messages.send(m) }
}

/** Full-screen viewer that pages through the same list the user came from. */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaViewerViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val repo = app.repo
    val media = repo.media
    val startId: Long = handle.get<Long>("mid") ?: -1
    private val cid: Long = handle.get<Long>("cid") ?: -1
    private val q: String = handle.get<String>("q").orEmpty()

    val items: StateFlow<List<MediaEntity>?> =
        media.observe(MediaQuery(text = q, collectionId = cid.takeIf { it > 0 }))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val collections = repo.observeCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun access() = media.access()
    fun observeCollectionIds(id: Long) = media.observeCollectionIds(id)

    fun toggleFavorite(id: Long) = viewModelScope.launch { media.toggleFavorite(id) }
    fun setMemo(id: Long, m: String) = viewModelScope.launch { media.setMemo(id, m) }
    fun setTags(id: Long, t: List<String>) = viewModelScope.launch { media.setTags(id, t) }
    fun redescribe(id: Long) = viewModelScope.launch { media.redescribe(listOf(id)); _messages.send("AI 설명을 다시 만들어요") }
    fun delete(id: Long) = viewModelScope.launch {
        media.delete(listOf(id)); _messages.send("어디있더라에서 뺐어요 (갤러리 원본은 그대로예요)")
    }
    fun setCollections(id: Long, ids: Set<Long>, newName: String?) = viewModelScope.launch {
        val all = ids.toMutableSet()
        if (newName != null) repo.createCollection(newName).takeIf { it > 0 }?.let { all += it }
        media.setCollections(id, all)
    }
    fun markChecked(id: Long) = viewModelScope.launch {
        val m = media.get(id) ?: return@launch
        val exists = media.exists(m) ?: return@launch
        if (exists == m.missing) media.update(m.copy(missing = !exists))
    }
    fun message(m: String) = viewModelScope.launch { _messages.send(m) }
}
