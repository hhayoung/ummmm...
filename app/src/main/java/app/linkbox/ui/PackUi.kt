package app.linkbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linkbox.data.ImportPreview
import app.linkbox.data.LinkEntity
import app.linkbox.data.LinkRepository
import app.linkbox.data.MediaEntity
import app.linkbox.data.PackOptions
import app.linkbox.data.ReceiveEdit
import app.linkbox.data.Tags
import app.linkbox.repo
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Sharing photos: to a friend with the app (tags and all), or just the files. */
@Composable
fun PhotoShareDialog(items: List<MediaEntity>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var pack by remember { mutableStateOf(false) }
    if (pack) { PackDialog(items, emptyList(), "사진·동영상 ${items.size}개", null, onDismiss); return }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("사진·동영상 ${items.size}개 공유", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PackChoice { pack = true }
                Choice(Icons.Rounded.PhotoLibrary, "사진만 보내기", "원본 파일만 보내요. 앱이 없어도 볼 수 있어요.") {
                    onDismiss(); shareMedia(context, items)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/** Chooses what goes along, makes the zip and hands it to the share sheet. */
@Composable
fun PackDialog(media: List<MediaEntity>, links: List<LinkEntity>, title: String, onlyCollection: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var options by remember { mutableStateOf(PackOptions()) }
    var done by remember { mutableIntStateOf(-1) }
    val busy = done >= 0
    val bytes = remember(media) { media.sumOf { it.sizeBytes } }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (busy) "묶는 중이에요" else "함께 보낼 것", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column {
                if (busy) {
                    LinearProgressIndicator(progress = { done.toFloat() / media.size.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text("$done / ${media.size}", fontSize = 13.sp, color = cs.onSurfaceVariant)
                } else {
                    Text(
                        listOfNotNull(
                            "사진·동영상 ${media.size}개".takeIf { media.isNotEmpty() }, "링크 ${links.size}개".takeIf { links.isNotEmpty() },
                            formatBytes(bytes).ifBlank { null }?.let { "약 $it" },
                        ).joinToString(" · "),
                        fontSize = 13.sp, color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    CheckRow("태그", options.tags) { options = options.copy(tags = it) }
                    CheckRow("모음 이름", options.collections) { options = options.copy(collections = it) }
                    CheckRow("내가 쓴 메모", options.memo) { options = options.copy(memo = it) }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "zip 파일 하나로 보내요. 친구가 그 파일을 어디있더라(1.9.0 이상)로 열면 받을 수 있어요." +
                            if (bytes > 200L * 1024 * 1024) "\n\n용량이 커서 메신저에서 막힐 수 있어요. 나눠 보내거나 Quick Share를 써 보세요." else "",
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (!busy) TextButton(onClick = {
                done = 0
                scope.launch {
                    val r = try {
                        context.repo.packs.create(media, links, title, onlyCollection, options) { done = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    if (r == null) toast(context, "묶지 못했어요. 원본 사진 접근 권한이나 저장 공간을 확인해 주세요")
                    else {
                        if (r.skipped > 0) toast(context, "원본을 열 수 없는 ${r.skipped}개는 빼고 묶었어요")
                        shareFile(context, r.uri, title, "application/zip")
                    }
                    onDismiss()
                }
            }) { Text("보내기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
private fun CheckRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!on) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(on, null, Modifier.padding(8.dp))
        Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** What a friend sent. "가져오기" right away keeps everything as it came; anything can be changed first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReceiveEditor(repo: LinkRepository, preview: ImportPreview, onCancel: () -> Unit, onConfirm: (ReceiveEdit) -> Unit) {
    val f = preview.file
    val cs = MaterialTheme.colorScheme
    var edit by remember(preview) { mutableStateOf(ReceiveEdit()) }
    var tagText by remember(preview) { mutableStateOf("") }
    var renaming by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val mine by remember { repo.observeCollections() }.collectAsState(initial = emptyList())
    val locked = mine.filter { it.collection.locked }.map { it.collection.name }.toSet()
    val incoming = remember(preview) { (f.collections.map { it.name } + f.media.flatMap { it.collections } + f.links.flatMap { it.collections }).distinct() }
    val tags = remember(preview) { (f.media.flatMap { it.tags } + f.links.flatMap { it.tags }).distinct() }
    val hasMemo = remember(preview) { f.media.any { it.memo.isNotBlank() } || f.links.any { it.memo.isNotBlank() } }
    val photos = f.media.size - edit.skipMedia.size
    val links = f.links.size - edit.skipLinks.size

    Text(if (f.media.isEmpty()) "링크 가져오기" else "친구가 보낸 묶음", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
    Text(
        listOfNotNull(
            f.title?.takeIf { it.isNotBlank() }?.let { "「$it」" },
            "사진·동영상 ${photos}개".takeIf { f.media.isNotEmpty() },
            "링크 ${links}개".takeIf { f.links.isNotEmpty() },
            "이미 있는 링크 ${preview.existingLinks}개".takeIf { preview.existingLinks > 0 },
        ).joinToString(" · "),
        fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
    )
    Text("그대로 가져오거나, 아래에서 고쳐서 가져올 수 있어요.", fontSize = 13.sp, color = cs.onSurfaceVariant)
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = { onConfirm(edit.copy(addTags = Tags.fromInput(tagText))) }, enabled = photos + links > 0, modifier = Modifier.fillMaxWidth(),
    ) { Text(if (edit == ReceiveEdit() && tagText.isBlank()) "그대로 가져오기" else "고친 대로 가져오기", fontWeight = FontWeight.Bold) }

    if (f.media.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(f.media.size) { i ->
                val on = i !in edit.skipMedia
                Box(
                    Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)
                        .clickable { edit = edit.copy(skipMedia = if (on) edit.skipMedia + i else edit.skipMedia - i) },
                ) {
                    AsyncImage(
                        preview.pack?.thumbs?.getOrNull(i), f.media[i].displayName.ifBlank { "사진 ${i + 1}" },
                        Modifier.fillMaxSize().alpha(if (on) 1f else 0.3f), contentScale = ContentScale.Crop,
                    )
                    if (f.media[i].isVideo) Icon(Icons.Rounded.PlayArrow, "동영상", Modifier.align(Alignment.BottomEnd).padding(4.dp).size(18.dp), tint = Color.White)
                    Box(
                        Modifier.align(Alignment.TopStart).padding(5.dp).size(20.dp).clip(CircleShape)
                            .background(if (on) cs.primary else Color(0x8C000000)).border(1.5.dp, Color.White.copy(alpha = if (on) 0f else 0.8f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Icon(Icons.Rounded.Check, "가져옴", Modifier.size(14.dp), tint = cs.onPrimary) }
                }
            }
        }
    }
    if (f.links.isNotEmpty()) {
        Label("링크")
        LazyColumn(Modifier.heightIn(max = 180.dp)) {
            items(f.links.size) { i ->
                val on = i !in edit.skipLinks
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { edit = edit.copy(skipLinks = if (on) edit.skipLinks + i else edit.skipLinks - i) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(on, null, Modifier.padding(6.dp))
                    Text(f.links[i].title.ifBlank { f.links[i].url }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                }
            }
        }
    }

    Label("모음")
    incoming.forEach { name ->
        val on = name !in edit.collections || edit.collections[name] != null
        val target = edit.collections[name] ?: name
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .clickable { edit = edit.copy(collections = if (on) edit.collections + (name to null) else edit.collections - name) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(on, null, Modifier.padding(6.dp))
            Column(Modifier.weight(1f)) {
                Text(target, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                if (on && target in locked) Text("내 잠금 모음에 들어가요", fontSize = 12.sp, color = cs.onSurfaceVariant)
                else if (on && mine.any { it.collection.name == target }) Text("내 모음에 합쳐져요", fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
            if (on) Icon(
                Icons.Rounded.Edit, "$target 이름 바꾸기",
                Modifier.clip(CircleShape).clickable { renaming = name }.padding(8.dp).size(20.dp), tint = cs.onSurfaceVariant,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        edit.addCollections.forEach { c ->
            FilterChip(
                true, { edit = edit.copy(addCollections = edit.addCollections - c) }, { Text(c) },
                leadingIcon = if (c in locked) ({ Icon(Icons.Rounded.Lock, "잠금 모음", Modifier.size(16.dp)) }) else null,
            )
        }
        AssistChip({ picking = true }, { Text("내 모음에 넣기") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(16.dp)) })
    }

    Label("태그")
    if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { t ->
            val on = t !in edit.dropTags
            FilterChip(on, { edit = edit.copy(dropTags = if (on) edit.dropTags + t else edit.dropTags - t) }, { Text("#$t") })
        }
    }
    OutlinedTextField(
        tagText, { tagText = it }, label = { Text("모두에 더할 태그") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    if (hasMemo) CheckRow("보낸 사람의 메모도 가져오기", edit.memo) { edit = edit.copy(memo = it) }
    if (f.media.isNotEmpty()) Text(
        "사진은 내 갤러리의 '어디있더라' 앨범에 저장돼요.", fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
    )
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel) { Text("취소") }
        Spacer(Modifier.width(8.dp))
        Button(onClick = { onConfirm(edit.copy(addTags = Tags.fromInput(tagText))) }, enabled = photos + links > 0) {
            Text("가져오기", fontWeight = FontWeight.Bold)
        }
    }

    renaming?.let { name ->
        TextInputDialog(
            title = "모음 이름 바꾸기", initial = edit.collections[name] ?: name, label = "내 모음 이름을 쓰면 거기에 합쳐져요",
            onDismiss = { renaming = null },
            onConfirm = { t, _ -> renaming = null; if (t.isNotBlank()) edit = edit.copy(collections = edit.collections + (name to t.trim())) },
        )
    }
    if (picking) CollectionPickerDialog(
        title = "내 모음에 넣기", collections = mine,
        initial = mine.filter { it.collection.name in edit.addCollections }.map { it.collection.id }.toSet(),
        onDismiss = { picking = false },
        onConfirm = { ids, new ->
            picking = false
            edit = edit.copy(addCollections = (mine.filter { it.collection.id in ids }.map { it.collection.name } + listOfNotNull(new)).distinct())
        },
    )
}

@Composable
private fun Label(text: String) = Text(
    text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
)
