package app.linkbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.linkbox.data.LinkEntity
import app.linkbox.data.Platform
import app.linkbox.data.SortOrder
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.LinkOff
import app.linkbox.fetch.UrlUtils
import app.linkbox.ui.theme.Pretendard
import kotlinx.coroutines.launch

/**
 * The masonry gallery of links. Used for home (with the wordmark) and for one collection
 * (with [onBack] and the collection name as [title]).
 */
@Composable
fun LinksScreen(
    vm: LinksViewModel,
    title: String,
    onOpenLink: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    subtitle: String? = null,
    menu: @Composable RowScope.() -> Unit = {},
    headerExtra: @Composable () -> Unit = {},
    showAddButton: Boolean = false,
    bottomPadding: Int = 120,
    snackbarLift: Int = 100,
    searchOpen: Boolean,
    onSearchOpenChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val links by vm.links.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val platformCounts by vm.platformCounts.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val deadCount by vm.deadCount.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyStaggeredGridState()
    val tileBounds = remember { TileBounds() }
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }

    var showAdd by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showShare by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showTagInput by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.trashed.collect { ids ->
            if (snackbar.askUndo(ids.size)) vm.restore(ids)
        }
    }
    LaunchedEffect(searchOpen) {
        if (searchOpen) runCatching { searchFocus.requestFocus() }
    }
    val selecting = selection.isNotEmpty()
    BackHandler(enabled = selecting) { vm.clearSelection() }
    BackHandler(enabled = !selecting && (searchOpen || query.text.isNotEmpty())) {
        vm.setText(""); focusManager.clearFocus(); onSearchOpenChange(false)
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        // Lifted above the home bottom bar (링크 | + | 모음), which is drawn on top of this screen.
        snackbarHost = {
            SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(bottom = snackbarLift.dp)) { data ->
                Snackbar(
                    data,
                    shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                )
            }
        },
        floatingActionButton = {
            if (showAddButton && !selecting) RoundIconButton(
                Icons.Rounded.Add, "링크 추가", { showAdd = true }, active = true, size = 56.dp,
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().statusBarsPadding()) {
            // ---------------------------------------------------------- header
            when {
                selecting -> SelectionBar(
                    count = selection.size,
                    onClose = vm::clearSelection,
                    onCollect = { showPicker = true },
                    onShare = { showShare = true },
                    onDelete = { showDelete = true },
                ) { close ->
                    DropdownMenuItem(text = { Text("전체 선택") }, onClick = { close(); vm.selectAll() })
                    DropdownMenuItem(text = { Text("태그 추가") }, onClick = { close(); showTagInput = true })
                    DropdownMenuItem(text = { Text("즐겨찾기 추가") }, onClick = { close(); vm.favoriteSelected(true) })
                    DropdownMenuItem(text = { Text("즐겨찾기 해제") }, onClick = { close(); vm.favoriteSelected(false) })
                    DropdownMenuItem(text = { Text("다시 분석") }, onClick = { close(); vm.refetchSelected() })
                    if (vm.collectionId != null) DropdownMenuItem(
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
                        if (onBack == null) Wordmark() else ScreenTitle(title)
                        if (subtitle != null) Text(
                            subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    RoundIconButton(Icons.Rounded.Search, "검색", { onSearchOpenChange(true) })
                    Spacer(Modifier.width(8.dp))
                    SortButton(query.sort, vm::setSort)
                    if (onOpenSettings != null) {
                        Spacer(Modifier.width(8.dp))
                        RoundIconButton(Icons.Rounded.Settings, "설정", onOpenSettings)
                    }
                    menu()
                }
            }

            headerExtra()

            // ---------------------------------------------------------- filters
            LinkFilters(vm, query, platformCounts, deadCount)

            // ---------------------------------------------------------- # suggestions
            if (query.text.startsWith("#") && !query.text.contains(' ')) {
                val prefix = query.text.drop(1)
                val matches = tags.filter { it.contains(prefix, ignoreCase = true) && it != prefix }.take(12)
                if (matches.isNotEmpty()) LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    items(matches) { t -> MintChip("#$t") { vm.searchTag(t) } }
                }
            }

            // ---------------------------------------------------------- gallery
            val noFilter = query.platform == null && !query.favoritesOnly && !query.deadOnly && query.tags.isEmpty() &&
                (vm.collectionId != null || query.collectionId == null)
            val list = links
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    if (query.text.isNotEmpty() || !noFilter) "찾는 게 없어요" else "아직 저장한 게 없어요",
                    if (query.text.isNotEmpty() || !noFilter) "다른 단어로 찾아보거나 위 필터를 지워 보세요."
                    else "유튜브·인스타·블로그에서 '공유' → '어디있더라'를 누르거나\n가운데 + 버튼으로 링크를 넣어 보세요.",
                )
                else -> {
                    val grouped = query.text.isEmpty() && (query.sort == SortOrder.NEWEST || query.sort == SortOrder.OLDEST)
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Adaptive(160.dp),
                        state = gridState,
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = bottomPadding.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp,
                        modifier = Modifier.fillMaxSize().dragToSelect(
                            gridState, tileBounds,
                            order = { list.map { it.id } },
                            selection = { vm.selection.value },
                            onSelection = vm::setSelection,
                        ),
                    ) {
                        if (query.text.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
                            SectionLabel("검색 결과", Modifier.padding(horizontal = 4.dp), trailing = "${list.size}개")
                        }
                        if (grouped) {
                            var last: String? = null
                            list.forEach { link ->
                                val b = dateBucket(link.createdAt)
                                if (b != last) {
                                    last = b
                                    item(key = "h-$b", span = StaggeredGridItemSpan.FullLine, contentType = "h") {
                                        SectionLabel(b, Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp))
                                    }
                                }
                                item(key = link.id, contentType = "card") { Card(link, selection, selecting, vm, onOpenLink, tileBounds) }
                            }
                        } else {
                            items(list, key = { it.id }, contentType = { "card" }) { link ->
                                Card(link, selection, selecting, vm, onOpenLink, tileBounds)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------- dialogs
    if (showAdd) AddLinkDialog(onDismiss = { showAdd = false }) { showAdd = false; vm.addLink(it) }
    if (showPicker) {
        CollectionPickerDialog(
            title = "모음에 추가",
            collections = collections,
            initial = emptySet(),
            onDismiss = { showPicker = false },
            onConfirm = { ids, newName -> showPicker = false; vm.addSelectedToCollections(ids, newName) },
        )
    }
    if (showTagInput) {
        TextInputDialog(
            title = "태그 추가",
            label = "쉼표나 띄어쓰기로 구분",
            onDismiss = { showTagInput = false },
            onConfirm = { text, _ -> showTagInput = false; vm.addTagsToSelected(text) },
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = "휴지통으로 옮길까요?",
            body = "선택한 링크 ${selection.size}개를 휴지통으로 옮겨요. 30일 안에는 되살릴 수 있어요.",
            confirmText = "옮기기",
            onDismiss = { showDelete = false },
            onConfirm = { showDelete = false; vm.deleteSelected() },
        )
    }
    if (showShare) {
        val ids = selection.toList()
        val name = "링크 ${ids.size}개"
        fun sharePage(withApp: Boolean) {
            showShare = false
            scope.launch {
                val page = vm.repo.exportLinksForShare(ids, name)
                val app = if (withApp) vm.repo.exportAppZip() else null
                shareFiles(context, listOfNotNull(page, app), name)
                vm.clearSelection()
            }
        }
        ShareChoiceDialog(
            title = "${ids.size}개 링크 공유",
            onDismiss = { showShare = false },
            onPage = { sharePage(false) },
            onPageWithApp = { sharePage(true) },
            onText = {
                showShare = false
                val chosen = links.orEmpty().filter { it.id in selection }
                scope.launch { shareText(context, vm.repo.textList(chosen, null)); vm.clearSelection() }
            },
        )
    }
}

@Composable
private fun Card(
    link: LinkEntity,
    selection: Set<Long>,
    selecting: Boolean,
    vm: LinksViewModel,
    onOpenLink: (Long) -> Unit,
    tileBounds: TileBounds,
) {
    GalleryCard(
        link = link,
        selected = link.id in selection,
        selecting = selecting,
        onClick = { if (selecting) vm.toggleSelect(link.id) else onOpenLink(link.id) },
        onLongClick = { vm.toggleSelect(link.id) },
        modifier = Modifier.trackTile(tileBounds, link.id),
    )
}

@Composable
private fun SortButton(current: SortOrder, onSort: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundIconButton(Icons.AutoMirrored.Rounded.Sort, "정렬", { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOrder.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label, fontWeight = if (current == s) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = {
                        if (current == s) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.size(24.dp))
                    },
                    onClick = { open = false; onSort(s) },
                )
            }
        }
    }
}

@Composable
internal fun SearchBar(
    text: String,
    onText: (String) -> Unit,
    focus: FocusRequester,
    onClose: () -> Unit,
    onDone: () -> Unit,
    placeholder: String = "그 뭐였지? 제목·요약·#태그·메모",
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = cs.primary)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text(
                    placeholder,
                    fontSize = 15.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = Pretendard, fontSize = 15.sp, color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onDone() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (text.isNotEmpty()) Icon(
                Icons.Rounded.Close, "지우기",
                Modifier.size(20.dp).clip(CircleShape).clickable { onText("") },
                tint = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onClose) { Text("닫기", color = cs.onSurface, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
internal fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onCollect: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    more: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundIconButton(Icons.Rounded.Close, "선택 해제", onClose)
        Text(
            "${count}개 선택", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).padding(start = 4.dp),
        )
        RoundIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, "모음에 추가", onCollect)
        RoundIconButton(Icons.Rounded.Share, "공유", onShare)
        RoundIconButton(Icons.Rounded.Delete, "삭제", onDelete)
        Box {
            RoundIconButton(Icons.Rounded.MoreVert, "더보기", { open = true })
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) { more { open = false } }
        }
    }
}

@Composable
fun MintChip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (selected) cs.onPrimary else cs.primary,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) cs.primary else cs.primaryContainer.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
fun AddLinkDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    val clip = remember { clipboard.getText()?.text?.takeIf { UrlUtils.extractUrls(it).isNotEmpty() } ?: "" }
    TextInputDialog(
        title = "링크 추가",
        initial = clip,
        label = "링크 붙여넣기 (여러 개 가능)",
        singleLine = false,
        confirmText = "저장",
        onDismiss = onDismiss,
        onConfirm = { text, _ -> onConfirm(text) },
    )
}


/** [플랫폼 ▾] [★] [모음 ▾] [태그 ▾] [끊긴 링크 n] + chosen chips. */
@Composable
private fun LinkFilters(
    vm: LinksViewModel,
    query: app.linkbox.data.LinkQuery,
    platformCounts: List<app.linkbox.data.PlatformCount>,
    deadCount: Int,
) {
    val collections by vm.collections.collectAsStateWithLifecycle()
    val covers by vm.covers.collectAsStateWithLifecycle()
    val tagCounts by vm.tagCounts.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf("") }
    val freeCollection = vm.collectionId == null
    val chosenCollection = if (freeCollection) collections.firstOrNull { it.collection.id == query.collectionId } else null

    FilterRow {
        FilterPill(query.platform?.shortLabel ?: "플랫폼", query.platform != null, { sheet = "platform" })
        FavoritePill(query.favoritesOnly) { vm.setFavoritesOnly(!query.favoritesOnly) }
        if (freeCollection) FilterPill(chosenCollection?.collection?.name ?: "모음", chosenCollection != null, { sheet = "collection" })
        FilterPill(
            when (query.tags.size) { 0 -> "태그"; 1 -> "#" + query.tags[0]; else -> "태그 ${query.tags.size}" },
            query.tags.isNotEmpty(), { sheet = "tag" },
        )
        if (deadCount > 0 || query.deadOnly) FilterPill(
            "끊긴 링크 $deadCount", query.deadOnly, { vm.setDeadOnly(!query.deadOnly) },
            icon = Icons.Rounded.LinkOff, dropdown = false,
        )
    }
    val chips = buildList<Pair<String, () -> Unit>> {
        query.platform?.let { add(it.shortLabel to { vm.setPlatform(null) }) }
        if (query.favoritesOnly) add("즐겨찾기" to { vm.setFavoritesOnly(false) })
        chosenCollection?.let { add(it.collection.name to { vm.setCollection(null) }) }
        query.tags.forEach { t -> add("#$t" to { vm.setTags(query.tags - t) }) }
        if (query.deadOnly) add("끊긴 링크" to { vm.setDeadOnly(false) })
    }
    ActiveFilters(chips, onClearAll = vm::clearFilters)

    when (sheet) {
        "platform" -> PickerSheet(
            title = "플랫폼",
            items = platformCounts.map { pc -> Platform.of(pc.platform).let { PickItem(it.name, it.label, pc.count) } },
            selected = setOfNotNull(query.platform?.name),
            multi = false,
            onDismiss = { sheet = "" },
            onApply = { keys -> vm.setPlatform(keys.firstOrNull()?.let { k -> Platform.entries.first { it.name == k } }) },
            icon = Icons.Rounded.Public,
        )
        "collection" -> {
            val items = collectionPickItems(collections, covers) { it.linkCount }
            PickerSheet(
                title = "모음",
                items = items,
                selected = setOfNotNull(query.collectionId?.toString()),
                multi = false,
                onDismiss = { sheet = "" },
                onApply = { keys -> vm.setCollection(keys.firstOrNull()?.toLongOrNull()) },
                recent = remember { vm.recentCollections() }.mapNotNull { id -> items.firstOrNull { it.key == id.toString() } },
                emptyText = "링크가 든 모음이 아직 없어요",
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
            icon = Icons.Rounded.Tag,
            prefix = "#",
        )
    }
}
