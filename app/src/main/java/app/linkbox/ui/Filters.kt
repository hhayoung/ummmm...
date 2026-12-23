package app.linkbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.linkbox.data.CollectionWithCount
import app.linkbox.ui.theme.Pretendard
import coil.compose.AsyncImage
import java.io.File

/** One row in a [PickerSheet]. */
data class PickItem(val key: String, val label: String, val count: Int, val thumb: Any? = null)

/**
 * The filter row: a few fixed buttons that open sheets, so it never grows with the number of
 * collections or tags. What is chosen is shown underneath by [ActiveFilters].
 */
@Composable
fun FilterRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** Rounded button; mint when a value is chosen. [dropdown] adds ▾ (opens a sheet). */
@Composable
fun FilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    dropdown: Boolean = true,
    iconTint: Color? = null,
    iconLabel: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val fg = if (active) cs.onPrimary else cs.onSurface
    Row(
        Modifier.height(38.dp).clip(RoundedCornerShape(50))
            .background(if (active) cs.primary else cs.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(start = if (icon != null) 10.dp else 14.dp, end = if (dropdown) 8.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, iconLabel, Modifier.size(18.dp), tint = iconTint ?: fg)
            if (label.isNotEmpty()) Spacer(Modifier.width(5.dp))
        }
        if (label.isNotEmpty()) Text(
            label, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp),
        )
        if (dropdown) Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp), tint = fg)
    }
}

/** ★ toggle used in both tabs. */
@Composable
fun FavoritePill(on: Boolean, onToggle: () -> Unit) =
    FilterPill("", on, onToggle, icon = if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder, dropdown = false,
        iconTint = if (on) MaterialTheme.colorScheme.onPrimary else StarYellow, iconLabel = "즐겨찾기만")

/** 전체 | 사진 | 동영상 in one pill. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.height(38.dp).clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Box(
                Modifier.height(32.dp).clip(RoundedCornerShape(50))
                    .background(if (sel) cs.onSurface else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 13.5.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    color = if (sel) cs.surface else cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** "여행 계획 ✕   #바다 ✕   모두 지우기" */
@Composable
fun ActiveFilters(chips: List<Pair<String, () -> Unit>>, onClearAll: () -> Unit) {
    if (chips.size < 2) return // one filter is already readable on its pill
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chips.forEach { (label, remove) ->
            Row(
                Modifier.clip(RoundedCornerShape(50)).border(1.dp, cs.primary.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable(onClick = remove).padding(start = 11.dp, end = 7.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = cs.primary, maxLines = 1)
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Rounded.Close, "$label 빼기", Modifier.size(14.dp), tint = cs.primary)
            }
        }
        if (chips.size > 1) Text(
            "모두 지우기", fontSize = 12.5.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClearAll).padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

fun collectionPickItems(
    collections: List<CollectionWithCount>,
    covers: Map<Long, List<String>>,
    count: (CollectionWithCount) -> Int,
): List<PickItem> = collections.filter { count(it) > 0 && !it.collection.locked }.map { c ->
    val cover = covers[c.collection.id]?.firstOrNull()
    PickItem(c.collection.id.toString(), c.collection.name, count(c), cover?.let { if (it.startsWith("/")) File(it) else it })
}

/**
 * Bottom sheet with a search box and a list. Single choice closes on tap; multiple choice
 * applies with the button. [recent] is shown on top while nothing is typed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerSheet(
    title: String,
    items: List<PickItem>,
    selected: Set<String>,
    multi: Boolean,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit,
    recent: List<PickItem> = emptyList(),
    emptyText: String = "아직 없어요",
    icon: ImageVector = Icons.Rounded.FolderCopy,
    prefix: String = "",
    hint: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    var q by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(selected) }
    fun tap(key: String) {
        if (multi) chosen = if (key in chosen) chosen - key else chosen + key
        else { onApply(if (key in selected) emptySet() else setOf(key)); onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface, modifier = Modifier.weight(1f))
                if (multi && chosen.isNotEmpty()) TextButton(onClick = { chosen = emptySet() }) { Text("선택 해제") }
            }
            if (hint != null) Text(
                hint, fontSize = 13.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp))
                    .background(cs.surfaceContainerHigh).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = cs.primary)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("$title 찾기", fontSize = 15.sp, color = cs.onSurfaceVariant)
                    BasicTextField(
                        value = q, onValueChange = { q = it }, singleLine = true,
                        textStyle = TextStyle(fontFamily = Pretendard, fontSize = 15.sp, color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary), modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val term = q.trim().trimStart('#')
            val shown = if (term.isEmpty()) items else items.filter { it.label.contains(term, ignoreCase = true) }
            val recentShown = if (term.isEmpty()) recent.filter { r -> items.any { it.key == r.key } } else emptyList()
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                if (recentShown.isNotEmpty()) {
                    item { SheetSection("최근") }
                    items(recentShown, key = { "r" + it.key }) { PickRow(it, it.key in (if (multi) chosen else selected), icon, prefix) { tap(it.key) } }
                    item { SheetSection("전체") }
                }
                items(shown, key = { it.key }) { PickRow(it, it.key in (if (multi) chosen else selected), icon, prefix) { tap(it.key) } }
                if (shown.isEmpty()) item {
                    Text(
                        if (term.isEmpty()) emptyText else "'$term'에 맞는 게 없어요",
                        color = cs.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(24.dp),
                    )
                }
            }
            if (multi) Button(
                onClick = { onApply(chosen); onDismiss() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(50.dp),
            ) { Text(if (chosen.isEmpty()) "전체 보기" else "${chosen.size}개로 보기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun SheetSection(text: String) = Text(
    text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 4.dp),
)

@Composable
private fun PickRow(item: PickItem, selected: Boolean, icon: ImageVector, prefix: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .background(if (selected) cs.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(cs.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item.thumb != null) AsyncImage(item.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.size(42.dp))
            else Icon(icon, null, Modifier.size(20.dp), tint = cs.primary)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            prefix + item.label, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Text("${item.count}", fontSize = 13.sp, color = cs.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(if (selected) cs.primary else Color.Transparent)
                .then(if (selected) Modifier else Modifier.border(1.5.dp, cs.outline, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Rounded.Check, "선택됨", Modifier.size(15.dp), tint = cs.onPrimary) }
    }
}

/** Tag counts → sheet rows, most used first. */
fun tagPickItems(tagCounts: List<Pair<String, Int>>): List<PickItem> =
    tagCounts.map { (t, n) -> PickItem(t, t, n) }

val TagIcon get() = Icons.Rounded.Tag
