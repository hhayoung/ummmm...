package app.linkbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.linkbox.data.MediaKind
import app.linkbox.data.MediaQuery
import kotlinx.coroutines.launch

/**
 * The 사진 tab (home) or the photo half of a collection. Photos stay in the gallery; this shows
 * thumbnails grouped by when they were taken and lets the user search what AI and they wrote.
 */
@Composable
fun MediaScreen(
    vm: MediaViewModel,
    onOpenMedia: (id: Long, collectionId: Long?, query: String) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "앨범",
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onAdd: (() -> Unit)? = null,
    menu: @Composable RowScope.() -> Unit = {},
    headerExtra: @Composable () -> Unit = {},
    bottomPadding: Int = 120,
    snackbarLift: Int = 100,
    searchOpen: Boolean,
    onSearchOpenChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val access by vm.access.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }

    var sharing by remember { mutableStateOf<List<app.linkbox.data.MediaEntity>>(emptyList()) }
    if (sharing.isNotEmpty()) PhotoShareDialog(sharing) { sharing = emptyList() }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showTagInput by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.trashed.collect { ids ->
            if (snackbar.askUndo(ids.size)) vm.restore(ids)
        }
    }
    LaunchedEffect(searchOpen) { if (searchOpen) runCatching { searchFocus.requestFocus() } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    val selecting = selection.isNotEmpty()
    val gridState = rememberLazyStaggeredGridState()
    val tileBounds = remember { TileBounds() }
    BackHandler(enabled = selecting) { vm.clearSelection() }
    BackHandler(enabled = !selecting && (searchOpen || query.text.isNotEmpty())) {
        vm.setText(""); focusManager.clearFocus(); onSearchOpenChange(false)
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(bottom = snackbarLift.dp)) { data ->
                Snackbar(
                    data, shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
        floatingActionButton = {
            if (onAdd != null && !selecting) RoundIconButton(
                Icons.Rounded.AddPhotoAlternate, "사진 추가", onAdd, active = true, size = 56.dp,
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().statusBarsPadding()) {
            when {
                selecting -> SelectionBar(
                    count = selection.size,
                    onClose = vm::clearSelection,
                    onCollect = { showPicker = true },
                    onShare = { scope.launch { sharing = vm.selectedForShare() } },
                    onDelete = { showDelete = true },
                ) { close ->
                    DropdownMenuItem(text = { Text("전체 선택") }, onClick = { close(); vm.selectAll() })
                    DropdownMenuItem(text = { Text("태그 추가") }, onClick = { close(); showTagInput = true })
                    DropdownMenuItem(text = { Text("AI 설명 다시 만들기") }, onClick = { close(); vm.redescribeSelected() })
                    if (vm.collectionId != null || query.collectionId != null) DropdownMenuItem(
                        text = { Text("이 모음에서 빼기") },
                        onClick = { close(); vm.removeSelectedFromCollection() },
                    )
                }
                searchOpen -> SearchBar(
                    text = query.text,
                    onText = vm::setText,
                    focus = searchFocus,
                    onClose = { vm.setText(""); focusManager.clearFocus(); onSearchOpenChange(false) },
                    onDone = { focusManager.clearFocus() },
                    placeholder = "바다·8월·#태그·사진 속 글자",
                )
                else -> Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "뒤로", onBack)
                        Spacer(Modifier.width(12.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        ScreenTitle(title)
                        val counts = items?.takeIf { it.isNotEmpty() }?.let { list ->
                            val v = list.count { it.isVideo }
                            listOfNotNull(
                                (list.size - v).takeIf { it > 0 }?.let { "사진 ${it}장" },
                                v.takeIf { it > 0 }?.let { "동영상 ${it}개" },
                            ).joinToString(" · ")
                        }
                        val sub = listOfNotNull(counts, subtitle?.ifBlank { null }).joinToString(" · ")
                        if (!sub.isNullOrBlank()) Text(
                            sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    RoundIconButton(Icons.Rounded.Search, "검색", { onSearchOpenChange(true) })
                    if (onOpenSettings != null) {
                        Spacer(Modifier.width(8.dp))
                        RoundIconButton(Icons.Rounded.Settings, "설정", onOpenSettings)
                    }
                    menu()
                }
            }
            headerExtra()

            // ---------------------------------------------------------- filters
            MediaFilters(vm, query)

            if (query.text.startsWith("#") && !query.text.contains(' ')) {
                val prefix = query.text.drop(1)
                val matches = tags.filter { it.contains(prefix, ignoreCase = true) && it != prefix }.take(12)
                if (matches.isNotEmpty()) LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) { items(matches) { t -> MintChip("#$t") { vm.searchTag(t) } } }
            }

            val list = items
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    if (query.text.isNotEmpty() || query.tags.isNotEmpty() || query.favoritesOnly || query.kind != MediaKind.ALL || (vm.collectionId == null && query.collectionId != null)) "찾는 사진이 없어요" else "아직 모은 사진이 없어요",
                    if (query.text.isNotEmpty()) "다른 단어나 날짜(예: 8월, 2025년)로 찾아보세요."
                    else "갤러리에서 사진·동영상을 여러 장 고르고\n'공유' → '어디있더라'를 누르거나\n+ 버튼으로 골라 넣어 보세요.\n\n원본은 갤러리에 그대로 있고, 어디있더라는 모아 보기만 해요.",
                    icon = Icons.Rounded.PhotoLibrary,
                )
                else -> LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Adaptive(112.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = bottomPadding.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalItemSpacing = 5.dp,
                    state = gridState,
                    modifier = Modifier.fillMaxSize().dragToSelect(
                        gridState, tileBounds,
                        order = { list.map { it.id } },
                        selection = { vm.selection.value },
                        onSelection = vm::setSelection,
                    ),
                ) {
                    item(span = StaggeredGridItemSpan.FullLine, key = "banner") {
                        MediaAccessBanner(access, onChanged = { vm.refresh() }, Modifier.padding(bottom = 6.dp))
                    }
                    val cid = vm.collectionId ?: query.collectionId
                    fun open(id: Long) = onOpenMedia(id, cid, query.text)
                    if (query.text.isNotEmpty()) {
                        item(span = StaggeredGridItemSpan.FullLine, key = "result") {
                            SectionLabel("검색 결과", Modifier.padding(horizontal = 4.dp), trailing = "${list.size}개")
                        }
                        items(list, key = { it.id }, contentType = { "m" }) { m ->
                            MediaTile(m, m.id in selection, selecting,
                                onClick = { if (selecting) vm.toggleSelect(m.id) else open(m.id) },
                                onLongClick = { vm.toggleSelect(m.id) }, modifier = Modifier.trackTile(tileBounds, m.id))
                        }
                    } else {
                        var last: String? = null
                        list.forEach { m ->
                            val b = dateBucket(m.takenAt)
                            if (b != last) {
                                last = b
                                item(key = "h-$b-${m.id}", span = StaggeredGridItemSpan.FullLine, contentType = "h") {
                                    SectionLabel(b, Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
                                }
                            }
                            item(key = m.id, contentType = "m") {
                                MediaTile(m, m.id in selection, selecting,
                                    onClick = { if (selecting) vm.toggleSelect(m.id) else open(m.id) },
                                    onLongClick = { vm.toggleSelect(m.id) }, modifier = Modifier.trackTile(tileBounds, m.id))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPicker) CollectionPickerDialog(
        title = "모음에 넣기",
        collections = collections,
        initial = emptySet(),
        onDismiss = { showPicker = false },
        onConfirm = { ids, newName -> showPicker = false; vm.addSelectedToCollections(ids, newName) },
    )
    if (showTagInput) TextInputDialog(
        title = "태그 추가",
        label = "쉼표나 띄어쓰기로 구분",
        onDismiss = { showTagInput = false },
        onConfirm = { text, _ -> showTagInput = false; vm.addTagsToSelected(text) },
    )
    if (showDelete) ConfirmDialog(
        title = "휴지통으로 옮길까요?",
        body = "선택한 ${selection.size}개를 어디있더라 휴지통으로 옮겨요. 30일 안에는 되살릴 수 있어요.\n갤러리에 있는 원본 사진·동영상은 지워지지 않아요.",
        confirmText = "옮기기",
        onDismiss = { showDelete = false },
        onConfirm = { showDelete = false; vm.deleteSelected() },
    )
}


/** [전체|사진|동영상] [★] [모음 ▾] [태그 ▾] + chosen chips. */
@Composable
private fun MediaFilters(vm: MediaViewModel, query: MediaQuery) {
    val collections by vm.collections.collectAsStateWithLifecycle()
    val covers by vm.covers.collectAsStateWithLifecycle()
    val tagCounts by vm.tagCounts.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf("") }
    val freeCollection = vm.collectionId == null
    val chosenCollection = if (freeCollection) collections.firstOrNull { it.collection.id == query.collectionId } else null

    FilterRow {
        Segmented(listOf("전체", "사진", "동영상"), query.kind.ordinal) { vm.setKind(MediaKind.entries[it]) }
        FavoritePill(query.favoritesOnly) { vm.setFavoritesOnly(!query.favoritesOnly) }
        if (freeCollection) FilterPill(chosenCollection?.collection?.name ?: "모음", chosenCollection != null, { sheet = "collection" })
        FilterPill(
            when (query.tags.size) { 0 -> "태그"; 1 -> "#" + query.tags[0]; else -> "태그 ${query.tags.size}" },
            query.tags.isNotEmpty(), { sheet = "tag" },
        )
    }
    val chips = buildList<Pair<String, () -> Unit>> {
        if (query.favoritesOnly) add("즐겨찾기" to { vm.setFavoritesOnly(false) })
        chosenCollection?.let { add(it.collection.name to { vm.setCollection(null) }) }
        query.tags.forEach { t -> add("#$t" to { vm.setTags(query.tags - t) }) }
    }
    ActiveFilters(chips, onClearAll = vm::clearFilters)

    when (sheet) {
        "collection" -> {
            val items = collectionPickItems(collections, covers) { it.mediaCount }
            PickerSheet(
                title = "모음",
                items = items,
                selected = setOfNotNull(query.collectionId?.toString()),
                multi = false,
                onDismiss = { sheet = "" },
                onApply = { keys -> vm.setCollection(keys.firstOrNull()?.toLongOrNull()) },
                recent = remember { vm.recentCollections() }.mapNotNull { id -> items.firstOrNull { it.key == id.toString() } },
                emptyText = "사진이 든 모음이 아직 없어요",
            )
        }
        "tag" -> PickerSheet(
            title = "태그",
            items = tagPickItems(tagCounts),
            selected = query.tags.toSet(),
            multi = true,
            onDismiss = { sheet = "" },
            onApply = { vm.setTags(it.toList()) },
            emptyText = "아직 태그가 없어요",
            hint = "여러 개 고르면 그중 하나라도 붙은 걸 모두 보여 줘요",
            icon = TagIcon,
            prefix = "#",
        )
    }
}
