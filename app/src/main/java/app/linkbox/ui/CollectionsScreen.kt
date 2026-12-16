package app.linkbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.linkbox.data.CollectionWithCount
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun CollectionsScreen(
    onOpenCollection: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    vm: CollectionsViewModel = viewModel(),
) {
    val collections by vm.collections.collectAsStateWithLifecycle()
    val covers by vm.covers.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ScreenTitle("모음")
                val n = collections?.size ?: 0
                if (n > 0) Text(
                    "목적별로 모아 둔 ${n}개", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            RoundIconButton(Icons.Rounded.Settings, "설정", onOpenSettings)
        }
        val list = collections
        when {
            list == null -> Unit
            list.isEmpty() -> EmptyState(
                "모음이 없어요",
                "목적별로 링크를 모아 보세요.\n예: 여행 계획, 레시피, 공부 자료\n\n가운데 + 버튼으로 만들 수 있어요.",
                icon = Icons.Rounded.FolderCopy,
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(list, key = { it.collection.id }) { c ->
                    CollectionCard(c, covers[c.collection.id].orEmpty()) { onOpenCollection(c.collection.id) }
                }
            }
        }
    }
}

/** Cover mosaic: one image fills, two split, three or four make a grid. */
@Composable
private fun CoverMosaic(images: List<String>, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val models = images.map { p -> if (p.startsWith("/")) File(p) else p }
    val gap = 2.dp
    @Composable
    fun Img(m: Any, mod: Modifier) = AsyncImage(
        model = m, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = mod.background(cs.surfaceContainerHigh),
    )
    Box(modifier.background(cs.surfaceContainerHigh)) {
        when (models.size) {
            0 -> Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(listOf(cs.primaryContainer, cs.surfaceContainerHigh))
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.FolderCopy, null, Modifier.size(36.dp), tint = cs.primary) }
            1 -> Img(models[0], Modifier.fillMaxSize())
            2 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Img(models[0], Modifier.weight(1f).fillMaxHeight())
                Img(models[1], Modifier.weight(1f).fillMaxHeight())
            }
            3 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Img(models[0], Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Img(models[1], Modifier.weight(1f).fillMaxWidth())
                    Img(models[2], Modifier.weight(1f).fillMaxWidth())
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Img(models[r * 2], Modifier.weight(1f).fillMaxHeight())
                    Img(models[r * 2 + 1], Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun CollectionCard(c: CollectionWithCount, covers: List<String>, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fallback = listOfNotNull(c.coverThumb?.takeIf { File(it).exists() } ?: c.coverImage)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        Box {
            CoverMosaic(
                covers.ifEmpty { fallback },
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)),
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(50))
                    .background(Color(0x8C000000)).padding(horizontal = 9.dp, vertical = 3.dp),
            ) { Text("${c.linkCount}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            c.collection.name, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            c.collection.description.ifBlank { "링크 ${c.linkCount}개" },
            fontSize = 12.sp, color = cs.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
fun CollectionLinksScreen(
    onBack: () -> Unit,
    onOpenLink: (Long) -> Unit,
    vm: LinksViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val collection by vm.collection.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var showShare by rememberSaveable { mutableStateOf(false) }
    val cid = vm.collectionId ?: return

    val desc = collection?.description.orEmpty()
    val count = links?.size
    LinksScreen(
        vm = vm,
        title = collection?.name ?: "",
        subtitle = listOfNotNull(count?.let { "링크 ${it}개" }, desc.ifBlank { null }).joinToString(" · ").ifBlank { null },
        onOpenLink = onOpenLink,
        onBack = onBack,
        showAddButton = true,
        bottomPadding = 100,
        snackbarLift = 0,
        searchOpen = searchOpen,
        onSearchOpenChange = { searchOpen = it },
        menu = {
            Spacer(Modifier.width(8.dp))
            Box {
                RoundIconButton(Icons.Rounded.MoreVert, "더보기", { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("모음 공유") },
                        leadingIcon = { Icon(Icons.Rounded.Share, null) },
                        onClick = { menu = false; showShare = true },
                    )
                    DropdownMenuItem(
                        text = { Text("이름·설명 수정") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                        onClick = { menu = false; showEdit = true },
                    )
                    DropdownMenuItem(
                        text = { Text("모음 삭제") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                        onClick = { menu = false; showDelete = true },
                    )
                }
            }
        },
    )

    if (showShare) {
        val name = collection?.name ?: "모음"
        fun sharePage(withApp: Boolean) {
            showShare = false
            scope.launch {
                val page = vm.repo.exportCollectionForShare(cid)
                val app = if (withApp) vm.repo.exportAppZip() else null
                shareFiles(context, listOfNotNull(page, app), name)
            }
        }
        ShareChoiceDialog(
            title = "'$name' 공유",
            onDismiss = { showShare = false },
            onPage = { sharePage(false) },
            onPageWithApp = { sharePage(true) },
            onText = {
                showShare = false
                scope.launch { shareText(context, vm.repo.textListForCollection(cid)) }
            },
        )
    }
    if (showEdit) {
        val c = collection
        if (c != null) TextInputDialog(
            title = "모음 수정",
            initial = c.name,
            label = "이름",
            secondInitial = c.description,
            secondLabel = "설명",
            onDismiss = { showEdit = false },
            onConfirm = { name, d ->
                showEdit = false
                scope.launch {
                    if (name.isBlank() || !vm.repo.updateCollection(cid, name, d)) vm.message("같은 이름의 모음이 이미 있어요")
                }
            },
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = "모음을 삭제할까요?",
            body = "모음만 삭제되고 안에 있던 링크는 그대로 남아요.",
            confirmText = "삭제",
            onDismiss = { showDelete = false },
            onConfirm = {
                showDelete = false
                scope.launch { vm.repo.deleteCollection(cid); onBack() }
            },
        )
    }
}
