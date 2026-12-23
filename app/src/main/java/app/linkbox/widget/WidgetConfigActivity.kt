package app.linkbox.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.lifecycleScope
import app.linkbox.repo
import app.linkbox.ui.theme.LinkBoxTheme
import kotlinx.coroutines.launch

class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish(); return
        }
        setContent { LinkBoxTheme { ConfigScreen() } }
    }

    private fun choose(mode: String, collectionId: Long?) {
        lifecycleScope.launch {
            val glanceId = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(appWidgetId)
            updateAppWidgetState(this@WidgetConfigActivity, glanceId) { prefs ->
                prefs[WidgetKeys.MODE] = mode
                if (collectionId != null) prefs[WidgetKeys.COLLECTION] = collectionId
                else prefs.remove(WidgetKeys.COLLECTION)
            }
            LinkWidget().update(this@WidgetConfigActivity, glanceId)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
            finish()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ConfigScreen() {
        val collections by repo.observeCollections().collectAsState(initial = emptyList())
        Scaffold(topBar = { TopAppBar(title = { Text("위젯에 보여줄 링크") }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                item { Option(Icons.Default.Schedule, "최근 저장", "새로 저장한 링크 순서") { choose(WidgetKeys.MODE_RECENT, null) } }
                item { Option(Icons.Default.Star, "즐겨찾기", "즐겨찾기한 링크") { choose(WidgetKeys.MODE_FAVORITE, null) } }
                if (collections.isNotEmpty()) item { HorizontalDivider() }
                items(collections.filter { !it.collection.locked }, key = { it.collection.id }) { c ->
                    Option(Icons.Default.Folder, c.collection.name, "링크 ${c.linkCount}개") {
                        choose(WidgetKeys.MODE_COLLECTION, c.collection.id)
                    }
                }
            }
        }
    }

    @Composable
    private fun Option(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(subtitle) },
            leadingContent = { Icon(icon, null) },
            modifier = Modifier.clickable(onClick = onClick),
        )
    }
}
