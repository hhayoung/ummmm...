package app.linkbox.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.linkbox.ui.theme.LinkBoxTheme

class HomeActivity : ComponentActivity() {
    companion object {
        const val ACTION_SEARCH = "app.linkbox.action.SEARCH"
        const val EXTRA_LINK_ID = "linkId"
    }

    private val pendingLink = mutableStateOf<Long?>(null)
    private val pendingSearch = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            LinkBoxTheme {
                AppNav(
                    pendingLink = pendingLink.value,
                    onPendingLinkHandled = { pendingLink.value = null },
                    pendingSearch = pendingSearch.value,
                    onPendingSearchHandled = { pendingSearch.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val id = intent.getLongExtra(EXTRA_LINK_ID, -1)
        if (id > 0) pendingLink.value = id
        if (intent.action == ACTION_SEARCH) pendingSearch.value = true
    }
}

@Composable
private fun AppNav(
    pendingLink: Long?,
    onPendingLinkHandled: () -> Unit,
    pendingSearch: Boolean,
    onPendingSearchHandled: () -> Unit,
) {
    val nav = rememberNavController()
    LaunchedEffect(pendingLink) {
        if (pendingLink != null) {
            nav.navigate("link/$pendingLink") { launchSingleTop = true }
            onPendingLinkHandled()
        }
    }
    LaunchedEffect(pendingSearch) {
        if (pendingSearch) nav.popBackStack("home", inclusive = false)
    }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onOpenLink = { nav.navigate("link/$it") },
                onOpenCollection = { nav.navigate("collection/$it") },
                onOpenSettings = { nav.navigate("settings") },
                onOpenMedia = { id, cid, q -> nav.navigate("media/$id?cid=${cid ?: -1}&q=${android.net.Uri.encode(q)}") },
                focusSearch = pendingSearch,
                onSearchFocused = onPendingSearchHandled,
            )
        }
        composable("link/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            LinkDetailScreen(
                onBack = { nav.popBackStack() },
                onOpenCollection = { nav.navigate("collection/$it") },
            )
        }
        composable("collection/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            CollectionLinksScreen(
                onBack = { nav.popBackStack() },
                onOpenLink = { nav.navigate("link/$it") },
                onOpenMedia = { id, cid, q -> nav.navigate("media/$id?cid=${cid ?: -1}&q=${android.net.Uri.encode(q)}") },
            )
        }
        composable(
            "media/{mid}?cid={cid}&q={q}",
            arguments = listOf(
                navArgument("mid") { type = NavType.LongType },
                navArgument("cid") { type = NavType.LongType; defaultValue = -1L },
                navArgument("q") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { MediaViewerScreen(onBack = { nav.popBackStack() }) }
        composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
    }
}

@Composable
private fun HomeScreen(
    onOpenLink: (Long) -> Unit,
    onOpenCollection: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMedia: (Long, Long?, String) -> Unit,
    focusSearch: Boolean,
    onSearchFocused: () -> Unit,
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var lastBack by remember { mutableLongStateOf(0L) }
    LaunchedEffect(focusSearch) {
        if (focusSearch) { tab = 0; searchOpen = true; onSearchFocused() }
    }
    val linksVm: LinksViewModel = viewModel()
    val collectionsVm: CollectionsViewModel = viewModel()
    val mediaVm: MediaViewModel = viewModel()
    val pickMedia = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(100)
    ) { uris -> mediaVm.addPicked(uris) }
    fun openPicker() = runCatching {
        pickMedia.launch(
            androidx.activity.result.PickVisualMediaRequest(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageAndVideo
            )
        )
    }

    // Declared first so the screens' own handlers (search, selection) win; this one only
    // sees back presses on the bare home screen.
    BackHandler {
        if (tab != 0) { tab = 0; return@BackHandler }
        val now = SystemClock.uptimeMillis()
        if (now - lastBack < 2000) {
            (context as? android.app.Activity)?.finish()
        } else {
            lastBack = now
            android.widget.Toast.makeText(context, "한 번 더 누르면 종료돼요", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (tab) {
            0 -> LinksScreen(
                vm = linksVm,
                title = "어디있더라",
                onOpenLink = onOpenLink,
                onOpenSettings = onOpenSettings,
                searchOpen = searchOpen,
                onSearchOpenChange = { searchOpen = it },
            )
            1 -> MediaScreen(
                vm = mediaVm,
                onOpenMedia = onOpenMedia,
                onOpenSettings = onOpenSettings,
                searchOpen = searchOpen,
                onSearchOpenChange = { searchOpen = it },
            )
            else -> CollectionsScreen(
                onOpenCollection = onOpenCollection,
                onOpenSettings = onOpenSettings,
                vm = collectionsVm,
            )
        }
        GalleryNavBar(
            tab = tab,
            onTab = { if (it != tab) { searchOpen = false; tab = it } },
            onAdd = {
                when (tab) {
                    0 -> showAdd = true
                    1 -> openPicker()
                    else -> showCreate = true
                }
            },
            onSearch = { if (tab == 2) tab = 0; searchOpen = true },
            addLabel = when (tab) { 0 -> "링크 추가"; 1 -> "사진 추가"; else -> "새 모음" },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    if (showAdd) AddLinkDialog(onDismiss = { showAdd = false }) { showAdd = false; linksVm.addLink(it) }
    if (showCreate) {
        TextInputDialog(
            title = "새 모음",
            label = "이름",
            secondInitial = "",
            secondLabel = "설명 (선택)",
            confirmText = "만들기",
            onDismiss = { showCreate = false },
            onConfirm = { name, desc -> showCreate = false; if (name.isNotBlank()) collectionsVm.create(name, desc) },
        )
    }
}

/** Bottom bar from the gallery concept: 링크 · 사진 | round mint + | 모음 · 찾기. */
@Composable
private fun GalleryNavBar(
    tab: Int,
    onTab: (Int) -> Unit,
    onAdd: () -> Unit,
    onSearch: () -> Unit,
    addLabel: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(cs.surfaceContainerLow)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavItem(Icons.Rounded.GridView, "링크", tab == 0, { onTab(0) }, Modifier.weight(1f))
                NavItem(Icons.Rounded.PhotoLibrary, "앨범", tab == 1, { onTab(1) }, Modifier.weight(1f))
                Spacer(Modifier.width(80.dp))
                NavItem(Icons.Rounded.FolderCopy, "모음", tab == 2, { onTab(2) }, Modifier.weight(1f))
                NavItem(Icons.Rounded.Search, "찾기", false, onSearch, Modifier.weight(1f))
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).navigationBarsPadding()
                .padding(bottom = 30.dp)
                .size(62.dp)
                .shadow(10.dp, CircleShape, ambientColor = cs.primary, spotColor = cs.primary)
                .clip(CircleShape)
                .background(cs.primary)
                .border(4.dp, cs.background, CircleShape)
                .clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, addLabel, Modifier.size(30.dp), tint = cs.onPrimary)
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val color = if (selected) cs.primary else cs.onSurfaceVariant
    Column(
        modifier.fillMaxHeight().testTag("nav_$label").clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = color)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = color)
    }
}
