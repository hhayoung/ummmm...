package app.linkbox.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.linkbox.data.AddResult
import app.linkbox.data.LinkEntity
import app.linkbox.data.LinkQuery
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

    fun toggleSelect(id: Long) = _selection.update { if (id in it) it - id else it + id }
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

    init { refreshAi() }

    fun refreshAi() = viewModelScope.launch { _ai.value = repo.summarizer.status() }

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
