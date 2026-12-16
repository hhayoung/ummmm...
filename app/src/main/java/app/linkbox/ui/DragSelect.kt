package app.linkbox.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** Where each visible tile is on screen, so a finger position can be turned into an item. */
class TileBounds {
    internal val map = HashMap<Long, Rect>()
}

fun Modifier.trackTile(bounds: TileBounds, id: Long): Modifier =
    onGloballyPositioned { bounds.map[id] = it.boundsInRoot() }

/**
 * Long-press a tile and drag without lifting: every tile between the first one and the one under
 * the finger is selected (or unselected, when the first one was already selected). Dragging back
 * shrinks the range. Near the top or bottom edge the grid scrolls by itself.
 *
 * Tiles must not handle long-press themselves (touch); this owns it.
 */
fun Modifier.dragToSelect(
    state: LazyStaggeredGridState,
    bounds: TileBounds,
    order: () -> List<Long>,
    selection: () -> Set<Long>,
    onSelection: (Set<Long>) -> Unit,
): Modifier = composed {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val edge = with(density) { 72.dp.toPx() }
    val maxSpeed = with(density) { 20.dp.toPx() }
    var gridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    onGloballyPositioned { gridCoords = it }.pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // null = the finger stayed put long enough: a long press.
            val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                    if (!c.pressed || c.isConsumed) return@withTimeoutOrNull true
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                }
                @Suppress("UNREACHABLE_CODE") true
            }
            if (cancelled != null) return@awaitEachGesture
            val coords = gridCoords ?: return@awaitEachGesture

            fun idAt(p: Offset): Long? {
                if (!coords.isAttached) return null
                val r = coords.localToRoot(p)
                val visible = state.layoutInfo.visibleItemsInfo.mapNotNullTo(HashSet()) { it.key as? Long }
                return bounds.map.entries.firstOrNull { it.key in visible && it.value.contains(r) }?.key
            }

            val ids = order()
            val startId = idAt(down.position) ?: return@awaitEachGesture
            val startIdx = ids.indexOf(startId).takeIf { it >= 0 } ?: return@awaitEachGesture
            val base = selection()
            val adding = startId !in base
            var lastIdx = -1
            fun selectTo(idx: Int) {
                if (idx == lastIdx) return
                lastIdx = idx
                val range = ids.subList(min(startIdx, idx), max(startIdx, idx) + 1).toSet()
                onSelection(if (adding) base + range else base - range)
            }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            selectTo(startIdx)

            var pos = down.position
            var speed = 0f
            val scroller = scope.launch {
                while (isActive) {
                    if (speed != 0f) {
                        state.scrollBy(speed)
                        idAt(pos)?.let { id -> ids.indexOf(id).takeIf { it >= 0 }?.let(::selectTo) }
                    }
                    delay(16)
                }
            }
            try {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    c.consume() // no scrolling, no tap on release
                    if (!c.pressed) break
                    pos = c.position
                    val h = size.height.toFloat()
                    speed = when {
                        pos.y < edge -> -maxSpeed * ((edge - pos.y) / edge).coerceIn(0f, 1f)
                        pos.y > h - edge -> maxSpeed * ((pos.y - (h - edge)) / edge).coerceIn(0f, 1f)
                        else -> 0f
                    }
                    idAt(pos)?.let { id -> ids.indexOf(id).takeIf { it >= 0 }?.let(::selectTo) }
                }
            } finally {
                scroller.cancel()
            }
        }
    }
}
