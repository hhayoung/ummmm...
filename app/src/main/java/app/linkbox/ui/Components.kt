package app.linkbox.ui

import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.linkbox.data.CollectionWithCount
import app.linkbox.data.FetchStatus
import app.linkbox.data.LinkEntity
import app.linkbox.data.LinkStatus
import app.linkbox.data.Platform
import app.linkbox.data.SummaryType
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ helpers

fun formatDate(ms: Long): String = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA).format(Date(ms))
fun formatDateTime(ms: Long): String = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA).format(Date(ms))

fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "링크를 열 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show()
    }
}

fun shareText(context: Context, text: String, title: String = "링크 공유") {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, title))
}

fun shareFile(context: Context, uri: Uri, title: String, mime: String = "text/html", text: String? = null) =
    shareFiles(context, listOf(uri), title, mime, text)

/** Shares one or more cached files; with several it uses SEND_MULTIPLE. */
fun shareFiles(context: Context, uris: List<Uri>, title: String, mime: String = "text/html", text: String? = null) {
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (text != null) send.putExtra(Intent.EXTRA_TEXT, text)
    send.clipData = ClipData.newRawUri(title, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(send, title))
}

fun toast(context: Context, msg: String) = ContextCompat.getMainExecutor(context).execute {
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

// ------------------------------------------------------------------ gallery pieces

/** Dark translucent pill used on top of images. */
private val Scrim = Color(0x8C000000)
val StarYellow = Color(0xFFFFC857)

fun Platform.glyph(): ImageVector = when (this) {
    Platform.YOUTUBE -> Icons.Rounded.PlayArrow
    Platform.INSTAGRAM -> Icons.Rounded.PhotoCamera
    Platform.NAVER_BLOG -> Icons.Rounded.EditNote
    Platform.NAVER -> Icons.Rounded.Article
    Platform.TISTORY -> Icons.Rounded.Article
    Platform.FACEBOOK -> Icons.Rounded.ThumbUp
    Platform.THREADS -> Icons.Rounded.AlternateEmail
    Platform.X -> Icons.Rounded.Tag
    Platform.TIKTOK -> Icons.Rounded.MusicNote
    Platform.WEB -> Icons.Rounded.Public
}

/** Short label for tabs and image pills. */
val Platform.shortLabel: String
    get() = when (this) {
        Platform.INSTAGRAM -> "인스타"
        Platform.NAVER_BLOG -> "블로그"
        else -> label
    }

/** Width / height used for a card image when the real one is unknown. */
fun LinkEntity.galleryAspect(): Float {
    if (thumbAspect > 0f) return thumbAspect.coerceIn(0.62f, 1.9f)
    val hasImage = thumbPath != null || imageUrl != null
    if (!hasImage) return 1.6f
    return when (platformEnum) {
        Platform.YOUTUBE -> 16f / 9f
        Platform.INSTAGRAM, Platform.THREADS -> 4f / 5f
        Platform.TIKTOK -> 3f / 4f
        Platform.NAVER_BLOG, Platform.TISTORY -> 4f / 3f
        else -> 1.6f
    }
}

fun LinkEntity.imageModel(): Any? = thumbPath?.let { File(it) }?.takeIf { it.exists() } ?: imageUrl

/** Colored tile with the platform's glyph: shown while there is no image, and behind images while they load. */
@Composable
fun PlatformTile(platform: Platform, modifier: Modifier = Modifier, glyphSize: Dp = 32.dp) {
    val base = Color(platform.color)
    Box(
        modifier.background(
            Brush.linearGradient(listOf(base.copy(alpha = 0.95f), base.copy(alpha = 0.55f).compositeOver(Color(0xFF16161A))))
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(platform.glyph(), null, Modifier.size(glyphSize), tint = Color.White.copy(alpha = 0.9f))
    }
}

@Composable
fun Thumbnail(link: LinkEntity, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val model = link.imageModel()
    Box(modifier.clip(shape)) {
        PlatformTile(link.platformEnum, Modifier.fillMaxSize(), glyphSize = 24.dp)
        if (model != null) AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(model).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun ImagePill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Scrim).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun PlatformBadge(platform: Platform, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(platform.color).copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(platform.glyph(), null, Modifier.size(12.dp), tint = Color(platform.color).brighten())
        Spacer(Modifier.width(4.dp))
        Text(platform.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(platform.color).brighten(), maxLines = 1)
    }
}

/** Platform colors like X/Threads are near-black; lift them so they read on the dark canvas. */
private fun Color.brighten(): Color = if (luminance() < 0.08f) Color(0xFFD0D0D8) else this

@Composable
fun StatusLine(link: LinkEntity) {
    when {
        link.fetchStatus == FetchStatus.PENDING -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp)
            Spacer(Modifier.width(6.dp))
            Text("분석 중…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        link.linkStatus == LinkStatus.DEAD -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LinkOff, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(4.dp))
            Text("끊긴 링크", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
        link.fetchStatus == FetchStatus.FAILED ->
            Text("분석 실패 · 다시 분석해 보세요", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

/** One tile of the masonry gallery: image with platform pill, then title, a summary line and the author. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryCard(
    link: LinkEntity,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) cs.primaryContainer else cs.surfaceContainer)
            .then(if (selected) Modifier.border(2.dp, cs.primary, shape) else Modifier)
            // Touch long-press is handled by the grid (dragToSelect); TalkBack still gets it here.
            .combinedClickable(onClick = onClick)
            .semantics { onLongClick("선택") { onLongClick(); true } },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(link.galleryAspect())) {
            Thumbnail(link, Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp))
            if (link.linkStatus == LinkStatus.DEAD) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)))
            }
            ImagePill(Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                Icon(link.platformEnum.glyph(), null, Modifier.size(11.dp), tint = Color.White)
                Spacer(Modifier.width(3.dp))
                Text(link.platformEnum.shortLabel, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (link.summaryType == SummaryType.AI) ImagePill {
                    Icon(Icons.Rounded.AutoAwesome, "AI 요약", Modifier.size(11.dp), tint = cs.primary)
                }
                if (link.favorite) ImagePill {
                    Icon(Icons.Rounded.Star, "즐겨찾기", Modifier.size(12.dp), tint = StarYellow)
                }
            }
            when {
                link.fetchStatus == FetchStatus.PENDING -> ImagePill(Modifier.align(Alignment.TopStart).padding(start = if (selecting) 40.dp else 8.dp, top = 8.dp)) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color.White)
                    Spacer(Modifier.width(5.dp))
                    Text("분석 중", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
                link.linkStatus == LinkStatus.DEAD -> ImagePill(Modifier.align(Alignment.TopStart).padding(start = if (selecting) 40.dp else 8.dp, top = 8.dp)) {
                    Icon(Icons.Rounded.LinkOff, null, Modifier.size(11.dp), tint = Color(0xFFFF8A80))
                    Spacer(Modifier.width(3.dp))
                    Text("끊긴 링크", color = Color(0xFFFF8A80), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                link.fetchStatus == FetchStatus.FAILED -> ImagePill(Modifier.align(Alignment.TopStart).padding(start = if (selecting) 40.dp else 8.dp, top = 8.dp)) {
                    Text("분석 실패", color = Color(0xFFFFC857), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (selecting) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).clip(CircleShape)
                        .background(if (selected) cs.primary else Scrim)
                        .border(1.5.dp, Color.White.copy(alpha = if (selected) 0f else 0.8f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Rounded.Check, "선택됨", Modifier.size(16.dp), tint = cs.onPrimary)
                }
            }
        }
        Column(Modifier.padding(start = 11.dp, end = 11.dp, top = 9.dp, bottom = 11.dp)) {
            Text(
                link.displayTitle,
                fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                color = cs.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val sub = link.summary.lineSequence().map { it.trim().removePrefix("•").removePrefix("-").trim() }
                .firstOrNull { it.isNotBlank() } ?: link.description.trim()
            if (sub.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    sub, fontSize = 12.sp, lineHeight = 16.sp, color = cs.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            val tags = link.tagList
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    tags.take(4).joinToString("  ") { "#$it" },
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = cs.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                link.author.ifBlank { link.siteName.ifBlank { link.host } },
                fontSize = 11.sp, color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Round dark icon button from the gallery header. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    size: Dp = 44.dp,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.size(size).clip(CircleShape)
            .background(if (active) cs.primary else cs.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(22.dp), tint = if (active) cs.onPrimary else cs.onSurface)
    }
}

/** "어디있더라?" wordmark with the mint question mark. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Text(
        buildAnnotatedString {
            append("어디있더라")
            withStyle(SpanStyle(color = accent)) { append("?") }
        },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

/** Big screen title used by sub screens. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

/** Text tab with a mint underline when selected. */
@Composable
fun TextTab(text: String, selected: Boolean, onClick: () -> Unit, count: Int? = null) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                color = if (selected) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
            )
            if (count != null) {
                Spacer(Modifier.width(3.dp))
                Text(
                    "$count", fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = if (selected) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier.height(3.dp).width(22.dp).clip(RoundedCornerShape(2.dp))
                .background(if (selected) cs.primary else Color.Transparent)
        )
    }
}

/** Section header inside lists: bold label, optional trailing count. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface)
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            Text(trailing, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

/** Groups by when a link was saved: 오늘, 어제, 이번 주, 이번 달, then by month. */
fun dateBucket(ms: Long, now: Long = System.currentTimeMillis()): String {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = now
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    val today = cal.timeInMillis
    val day = 24L * 60 * 60 * 1000
    val thisMonth = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    return when {
        ms >= today -> "오늘"
        ms >= today - day -> "어제"
        ms >= today - 6 * day -> "이번 주"
        then.get(java.util.Calendar.YEAR) == thisMonth.get(java.util.Calendar.YEAR) &&
            then.get(java.util.Calendar.MONTH) == thisMonth.get(java.util.Calendar.MONTH) -> "이번 달"
        then.get(java.util.Calendar.YEAR) == thisMonth.get(java.util.Calendar.YEAR) ->
            "${then.get(java.util.Calendar.MONTH) + 1}월"
        else -> "${then.get(java.util.Calendar.YEAR)}년 ${then.get(java.util.Calendar.MONTH) + 1}월"
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.Search) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(34.dp), tint = cs.primary) }
        Spacer(Modifier.height(18.dp))
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            body, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center, lineHeight = 21.sp,
        )
    }
}

/** "휴지통으로 옮겼어요 [되돌리기]". True when the user wants them back. */
suspend fun androidx.compose.material3.SnackbarHostState.askUndo(count: Int): Boolean {
    currentSnackbarData?.dismiss()
    return showSnackbar("${count}개를 휴지통으로 옮겼어요", "되돌리기", duration = androidx.compose.material3.SnackbarDuration.Long) ==
        androidx.compose.material3.SnackbarResult.ActionPerformed
}

// ------------------------------------------------------------------ dialogs

@Composable
fun TextInputDialog(
    title: String,
    initial: String = "",
    label: String = "",
    singleLine: Boolean = true,
    confirmText: String = "확인",
    secondInitial: String? = null,
    secondLabel: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var second by rememberSaveable { mutableStateOf(secondInitial ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = if (label.isNotEmpty()) ({ Text(label) }) else null,
                    singleLine = singleLine,
                    minLines = if (singleLine) 1 else 4,
                    keyboardOptions = KeyboardOptions(imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (secondInitial != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = second, onValueChange = { second = it },
                        label = { Text(secondLabel) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text, second) }) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String = "확인",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/**
 * Lets the user tick collections. [initial] is the current membership; the result is the
 * full set of ticked ids plus an optional name for a new collection.
 */
@Composable
fun CollectionPickerDialog(
    title: String,
    collections: List<CollectionWithCount>,
    initial: Set<Long>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Long>, String?) -> Unit,
) {
    var selected by remember { mutableStateOf(initial) }
    var newName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(collections, key = { it.collection.id }) { c ->
                        val id = c.collection.id
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable { selected = if (id in selected) selected - id else selected + id },
                        ) {
                            Checkbox(checked = id in selected, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                            Text(c.collection.name, modifier = Modifier.weight(1f))
                            if (c.collection.locked) Icon(
                                Icons.Rounded.Lock, "잠금 모음", Modifier.padding(end = 8.dp).size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            ) else Text(
                                "${c.linkCount + c.mediaCount}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it },
                    label = { Text("새 모음 만들기 (선택)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected, newName.trim().takeIf { it.isNotEmpty() }) }) { Text("확인") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
fun ImportConfirmDialog(
    preview: app.linkbox.data.ImportPreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val f = preview.file
    val body = buildString {
        if (!f.title.isNullOrBlank()) append("「${f.title}」\n\n")
        append("링크 ${f.links.size}개")
        if (preview.existingLinks > 0) append(" (새 링크 ${preview.newLinks}개, 이미 있는 링크 ${preview.existingLinks}개)")
        if (f.collections.isNotEmpty()) append("\n모음: ").append(f.collections.joinToString(", ") { it.name })
        if (preview.isPlainText) append("\n\n일반 파일에서 찾은 링크예요. 저장한 뒤 하나씩 분석합니다.")
        if (preview.existingLinks > 0) append("\n\n이미 있는 링크는 태그와 모음만 합쳐집니다.")
    }
    ConfirmDialog("링크 가져오기", body, confirmText = "가져오기", onDismiss = onDismiss, onConfirm = onConfirm)
}

@Composable
internal fun PackChoice(onClick: () -> Unit) = Choice(
    Icons.Rounded.FolderZip, "어디있더라 쓰는 친구에게", "태그와 모음까지 함께 보내요. 친구는 그대로 받거나 고쳐서 받을 수 있어요.", onClick,
)

@Composable
internal fun Choice(icon: ImageVector, head: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(20.dp), tint = cs.primary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(head, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
            Text(sub, fontSize = 12.5.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** How to send links: a web page (works without the app), the page plus the app installer, or plain text. */
@Composable
fun ShareChoiceDialog(
    title: String,
    onDismiss: () -> Unit,
    onPage: () -> Unit,
    onPageWithApp: () -> Unit,
    onText: () -> Unit,
    linkCount: Int = 1,
    mediaCount: Int = 0,
    onMedia: () -> Unit = {},
    onPack: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (mediaCount > 0) PackChoice(onPack)
                if (linkCount > 0) {
                    Choice(Icons.Rounded.Public, "링크를 웹페이지로 공유", "앱이 없어도 브라우저에서 카드로 보여요. 어디있더라로 열면 한 번에 저장돼요.", onPage)
                    Choice(Icons.Rounded.InstallMobile, "웹페이지 + 앱 설치 파일", "앱이 없는 친구용. 설치 파일(zip)을 함께 보내요. 약 19MB", onPageWithApp)
                    Choice(Icons.Rounded.Notes, "링크를 텍스트로 공유", "제목과 주소만 메시지로 보내요.", onText)
                }
                if (mediaCount > 0) Choice(
                    Icons.Rounded.PhotoLibrary, "사진·동영상 ${mediaCount}개 보내기",
                    "원본 파일을 그대로 보내요. 링크와는 따로 보내져요.", onMedia,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
