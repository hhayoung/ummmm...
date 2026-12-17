package app.linkbox.ui

import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linkbox.data.MediaAccess
import app.linkbox.data.MediaEntity
import app.linkbox.repo
import coil.compose.AsyncImage
import java.io.File

/** What to draw in lists: our thumbnail, else the original. */
fun MediaEntity.thumbModel(): Any = thumbPath?.let { File(it) }?.takeIf { it.exists() } ?: Uri.parse(uri)

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun formatBytes(b: Long): String = when {
    b <= 0 -> ""
    b < 1024 * 1024 -> "${b / 1024}KB"
    b < 1024L * 1024 * 1024 -> "%.1fMB".format(b / 1048576.0)
    else -> "%.2fGB".format(b / 1073741824.0)
}

/** Opens the original in the gallery app (videos play there). */
fun openInGallery(context: Context, m: MediaEntity) {
    val uri = context.repo.media.shareUri(m)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, m.mime.ifBlank { if (m.isVideo) "video/*" else "image/*" })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        toast(context, "열 수 있는 앱이 없어요")
    } catch (e: SecurityException) {
        toast(context, "원본을 열 수 없어요. 사진 접근 권한을 확인해 주세요")
    }
}

/** Sends the original files (one or many) to another app. */
fun shareMedia(context: Context, items: List<MediaEntity>) {
    if (items.isEmpty()) return
    val repo = context.repo.media
    val uris = items.map { repo.shareUri(it) }
    val mime = when {
        items.all { it.isVideo } -> if (items.size == 1) items[0].mime.ifBlank { "video/*" } else "video/*"
        items.none { it.isVideo } -> if (items.size == 1) items[0].mime.ifBlank { "image/*" } else "image/*"
        else -> "*/*"
    }
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    try {
        context.startActivity(Intent.createChooser(send, "사진·동영상 ${items.size}개 보내기"))
    } catch (e: Exception) {
        toast(context, "보내지 못했어요")
    }
}

fun mediaPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/**
 * Asks for photo access. The originals are not copied, so without it 어디있더라 can show only its own
 * thumbnails. On Android 14+ "일부만 허용" makes saved photos unreadable later, hence the guidance.
 */
@Composable
fun MediaAccessBanner(access: MediaAccess, onChanged: () -> Unit, modifier: Modifier = Modifier) {
    if (access == MediaAccess.FULL) return
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var asked = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked.value = true
        onChanged()
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer.copy(alpha = 0.55f))
            .clickable {
                if (asked.value || access == MediaAccess.PARTIAL) openAppSettings(context) else launcher.launch(mediaPermissions())
            }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(26.dp), tint = cs.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (access == MediaAccess.PARTIAL) "사진 접근이 '일부만 허용'이에요" else "원본 사진을 열려면 허용이 필요해요",
                fontSize = 14.sp, fontWeight = FontWeight.Bold, color = cs.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (access == MediaAccess.PARTIAL || asked.value)
                    "설정 → 권한 → 사진 및 동영상 → '모두 허용'을 골라 주세요. 사진은 복사하지 않고 갤러리 원본을 그대로 열어요."
                else "누르고 '모두 허용'을 골라 주세요. 사진은 복사하지 않고 갤러리 원본을 그대로 열어요.",
                fontSize = 12.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (asked.value || access == MediaAccess.PARTIAL) "설정" else "허용",
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.onPrimary,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(cs.primary).padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

/** One photo/video tile in the masonry grid. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaTile(
    m: MediaEntity,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.fillMaxWidth().aspectRatio(m.ratio).clip(shape).background(cs.surfaceContainerHigh)
            .then(if (selected) Modifier.border(3.dp, cs.primary, shape) else Modifier)
            // Touch long-press is handled by the grid (dragToSelect); TalkBack still gets it here.
            .combinedClickable(onClick = onClick)
            .semantics { onLongClick("선택") { onLongClick(); true } },
    ) {
        AsyncImage(
            model = m.thumbModel(), contentDescription = m.aiDescription.lineSequence().firstOrNull() ?: m.displayName,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        if (m.missing) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)))
            ImagePill(Modifier.align(Alignment.TopStart).padding(start = if (selecting) 34.dp else 6.dp, top = 6.dp)) {
                Icon(Icons.Rounded.BrokenImage, null, Modifier.size(11.dp), tint = Color(0xFFFF8A80))
                Spacer(Modifier.width(3.dp))
                Text("원본 없음", color = Color(0xFFFF8A80), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (m.isVideo) ImagePill(Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
            Icon(Icons.Rounded.PlayArrow, "동영상", Modifier.size(12.dp), tint = Color.White)
            if (m.durationMs > 0) {
                Spacer(Modifier.width(2.dp))
                Text(formatDuration(m.durationMs), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (m.favorite) ImagePill(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            Icon(Icons.Rounded.Star, "즐겨찾기", Modifier.size(11.dp), tint = StarYellow)
        }
        if (selecting) Box(
            Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).clip(CircleShape)
                .background(if (selected) cs.primary else Color(0x8C000000))
                .border(1.5.dp, Color.White.copy(alpha = if (selected) 0f else 0.8f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Rounded.Check, "선택됨", Modifier.size(15.dp), tint = cs.onPrimary)
        }
    }
}
