package app.linkbox.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.GridCells
import androidx.glance.appwidget.lazy.LazyVerticalGrid
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.linkbox.R
import app.linkbox.data.LinkQuery
import app.linkbox.data.LinkStatus
import app.linkbox.data.Platform
import app.linkbox.repo
import app.linkbox.ui.HomeActivity
import app.linkbox.ui.ShareActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

object WidgetKeys {
    val MODE = stringPreferencesKey("mode")
    val COLLECTION = longPreferencesKey("collection")
    const val MODE_RECENT = "recent"
    const val MODE_FAVORITE = "favorite"
    const val MODE_COLLECTION = "collection"
}

private data class WidgetItem(
    val id: Long,
    val title: String,
    val subtitle: String,
    val url: String,
    val platform: Platform,
    val dead: Boolean,
    val thumb: Bitmap?,
)

private data class WidgetData(
    val title: String, val items: List<WidgetItem>, val scale: Float, val dark: Boolean,
    val accent: app.linkbox.data.Accent = app.linkbox.data.Accent.MINT,
)

/** Gallery palette, fixed so the widget matches the app instead of the wallpaper. */
private class Palette(dark: Boolean, a: app.linkbox.data.Accent) {
    val bg = ColorProvider(if (dark) Color(0xFF111114) else Color(0xFFF4F4F7))
    val card = ColorProvider(if (dark) Color(0xFF1C1C21) else Color(0xFFFFFFFF))
    val button = ColorProvider(if (dark) Color(0xFF26262C) else Color(0xFFE6E6EC))
    val text = ColorProvider(if (dark) Color(0xFFF2F2F5) else Color(0xFF111114))
    val sub = ColorProvider(if (dark) Color(0xFF9A9AA6) else Color(0xFF5E5E6A))
    val accent = ColorProvider(if (dark) Color(a.dark) else Color(a.light))
    val onAccent = ColorProvider(if (dark) Color(a.onDark) else Color(0xFFFFFFFF))
    val danger = ColorProvider(Color(0xFFFF6B6B))
}

class LinkWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            val mode = prefs[WidgetKeys.MODE] ?: WidgetKeys.MODE_RECENT
            val collectionId = prefs[WidgetKeys.COLLECTION]
            val flow = remember(mode, collectionId) { dataFlow(context, mode, collectionId) }
            val data by flow.collectAsState(initial = null)
            Content(data)
        }
    }

    private fun dataFlow(context: Context, mode: String, collectionId: Long?): Flow<WidgetData> {
        val repo = context.repo
        val query = when (mode) {
            WidgetKeys.MODE_FAVORITE -> LinkQuery(favoritesOnly = true)
            WidgetKeys.MODE_COLLECTION -> LinkQuery(collectionId = collectionId ?: -1)
            else -> LinkQuery()
        }
        val titleFlow: Flow<String> = when (mode) {
            WidgetKeys.MODE_FAVORITE -> kotlinx.coroutines.flow.flowOf("즐겨찾기")
            WidgetKeys.MODE_COLLECTION -> repo.observeCollection(collectionId ?: -1).map { if (it?.locked == true) "잠긴 모음" else it?.name ?: "삭제된 모음" }
            else -> kotlinx.coroutines.flow.flowOf("최근 저장")
        }
        return combine(titleFlow, repo.observeLinks(query), repo.uiSettings) { title, links, ui ->
            val dark = when (ui.themeMode) {
                1 -> false
                2 -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                else -> true
            }
            WidgetData(title, links.take(16).map { l ->
                WidgetItem(
                    id = l.id,
                    title = l.displayTitle,
                    subtitle = l.author.ifBlank { l.siteName.ifBlank { l.host } },
                    url = l.url,
                    platform = l.platformEnum,
                    dead = l.linkStatus == LinkStatus.DEAD,
                    thumb = l.thumbPath?.let { loadThumb(it) },
                )
            }, ui.fontScale, dark, ui.accent)
        }.flowOn(Dispatchers.IO)
    }

    private fun loadThumb(path: String): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 240) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    @Composable
    private fun Content(data: WidgetData?) {
        val context = androidx.glance.LocalContext.current
        val c = Palette(data?.dark ?: true, data?.accent ?: app.linkbox.data.Accent.MINT)
        val k = data?.scale ?: 1f
        Column(
            GlanceModifier.fillMaxSize()
                .background(c.bg)
                .cornerRadius(26.dp)
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)
        ) {
            Row(
                GlanceModifier.fillMaxWidth().padding(start = 4.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    GlanceModifier.defaultWeight()
                        .clickable(actionStartActivity(Intent(context, HomeActivity::class.java))),
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("어디있더라", style = TextStyle(color = c.text, fontSize = (17 * k).sp, fontWeight = FontWeight.Bold))
                        Text("?", style = TextStyle(color = c.accent, fontSize = (17 * k).sp, fontWeight = FontWeight.Bold))
                    }
                    Text(
                        data?.title ?: "최근 저장",
                        style = TextStyle(color = c.sub, fontSize = (11 * k).sp),
                        maxLines = 1,
                    )
                }
                HeaderButton(
                    R.drawable.ic_search, c.button, c.text,
                    Intent(context, HomeActivity::class.java)
                        .setAction(HomeActivity.ACTION_SEARCH)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
                Spacer(GlanceModifier.width(8.dp))
                HeaderButton(
                    R.drawable.ic_add, c.accent, c.onAccent,
                    Intent(context, ShareActivity::class.java)
                        .setAction(ShareActivity.ACTION_PASTE)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            when {
                data == null -> Unit
                data.items.isEmpty() -> Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "저장된 링크가 없어요\n다른 앱에서 공유 → 어디있더라",
                        style = TextStyle(color = c.sub, fontSize = (13 * k).sp),
                    )
                }
                else -> LazyVerticalGrid(GridCells.Fixed(2), GlanceModifier.fillMaxSize()) {
                    items(data.items, itemId = { it.id }) { item -> Tile(item, c, k) }
                }
            }
        }
    }

    @Composable
    private fun HeaderButton(icon: Int, bg: ColorProvider, fg: ColorProvider, intent: Intent) {
        Box(
            GlanceModifier.size(36.dp).cornerRadius(18.dp)
                .background(bg)
                .clickable(actionStartActivity(intent)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                modifier = GlanceModifier.size(20.dp),
                colorFilter = ColorFilter.tint(fg),
            )
        }
    }

    @Composable
    private fun Tile(item: WidgetItem, c: Palette, k: Float) {
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Box(GlanceModifier.fillMaxWidth().padding(4.dp)) {
            Column(
                GlanceModifier.fillMaxWidth().cornerRadius(14.dp).background(c.card)
                    .clickable(actionStartActivity(open)),
            ) {
                Box(GlanceModifier.fillMaxWidth().height(78.dp)) {
                    if (item.thumb != null) {
                        Image(
                            provider = ImageProvider(item.thumb),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = GlanceModifier.fillMaxWidth().height(78.dp),
                        )
                    } else {
                        Box(
                            GlanceModifier.fillMaxWidth().height(78.dp)
                                .background(ColorProvider(Color(item.platform.color))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                item.platform.label,
                                style = TextStyle(color = ColorProvider(Color.White), fontWeight = FontWeight.Bold, fontSize = 13.sp),
                            )
                        }
                    }
                }
                Column(GlanceModifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp)) {
                    if (item.dead) Text(
                        "끊긴 링크",
                        style = TextStyle(color = c.danger, fontSize = (10 * k).sp, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        item.title,
                        style = TextStyle(color = c.text, fontSize = (12.5f * k).sp, fontWeight = FontWeight.Bold),
                        maxLines = 2,
                    )
                    Text(
                        item.subtitle,
                        style = TextStyle(color = c.sub, fontSize = (10.5f * k).sp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

class LinkWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LinkWidget()
}

/** Debounced "refresh all widgets" so bursts of DB writes cause one update. */
class WidgetUpdater(private val context: Context, private val scope: CoroutineScope) {
    private var job: Job? = null

    @Synchronized
    fun requestUpdate() {
        job?.cancel()
        job = scope.launch {
            delay(800)
            runCatching { LinkWidget().updateAll(context) }
        }
    }
}
