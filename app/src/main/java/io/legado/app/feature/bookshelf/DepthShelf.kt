package io.legado.app.feature.bookshelf

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.focusable
import io.legado.app.core.ui.bookshelf.BookshelfHeaderBook
import io.legado.app.core.ui.bookshelf.DimensionalShelfScene
import io.legado.app.core.ui.bookshelf.dimensionalShelfPitch
import kotlinx.collections.immutable.ImmutableList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.R
import io.legado.app.ui.theme.LegadoTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun DepthShelf(
    modifier: Modifier, initialIndex: Int, tint: Boolean, resetRequest: Long,
    books: ImmutableList<BookshelfHeaderBook>,
    onFocus: (Int) -> Unit, onAction: (Int, Boolean) -> Unit
) {
    val count = books.size
    if (count == 0) return
    val last = count - 1
    val start = initialIndex.coerceIn(0, last)
    val scope = rememberCoroutineScope()
    val offset = remember(count, start) { mutableDoubleStateOf(start.toDouble()) }
    var position by offset
    var motion by remember { mutableStateOf<Job?>(null) }
    val focus by remember(offset, last) { derivedStateOf { offset.doubleValue.roundToInt().coerceIn(0, last) } }
    val current = books[focus]
    val latestFocus by rememberUpdatedState(onFocus)
    val latestAction by rememberUpdatedState(onAction)
    DisposableEffect(count, start) { onDispose { motion?.cancel() } }
    LaunchedEffect(count, start) { latestFocus(start) }

    fun select(index: Int) {
        motion?.cancel()
        val end = index.coerceIn(0, last)
        motion = scope.launch {
            animate(position.toFloat(), end.toFloat(), animationSpec = tween(275)) { value, _ -> position = value.toDouble() }
            latestFocus(end)
        }
    }
    LaunchedEffect(resetRequest) {
        if (resetRequest > 0) {
            motion?.cancel()
            position = 0.0
            latestFocus(0)
        }
    }
    val ink = LegadoTheme.colorScheme.onSurface
    val previous = stringResource(R.string.shelf_prev)
    val next = stringResource(R.string.shelf_next)
    val open = stringResource(R.string.shelf_open, current.title)
    val details = stringResource(R.string.shelf_details)
    val label = stringResource(R.string.shelf_index, focus + 1, count)

    BoxWithConstraints(modifier) {
        val viewport = maxWidth
        val unit = LocalDensity.current.density
        val step = with(LocalDensity.current) { dimensionalShelfPitch(maxWidth).toPx() * 1.55f }
        val drag = rememberDraggableState { dx ->
            motion?.cancel()
            position = (position - dx / step).coerceIn(0.0, last.toDouble())
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).clipToBounds()
                .onKeyEvent {
                    if (it.type != KeyEventType.KeyUp) false else when (it.key) {
                        Key.DirectionLeft -> { select(focus - 1); true }
                        Key.DirectionRight -> { select(focus + 1); true }
                        Key.Enter, Key.DirectionCenter -> { onAction(focus, false); true }
                        else -> false
                    }
                }.focusable()
                .draggable(drag, Orientation.Horizontal, onDragStarted = { motion?.cancel() },
                    onDragStopped = { velocity ->
                        select(snapShelfIndex(position, velocity / step, count))
                    })
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val cell = 39 * unit
                    for (i in 1..(size.width / cell).toInt()) {
                        drawLine(ink.copy(alpha = .075f), Offset(i * cell, 0f), Offset(i * cell, size.height * .68f))
                    }
                    for (i in 1..5) {
                        drawLine(ink.copy(alpha = .07f), Offset(0f, i * cell), Offset(size.width, i * cell))
                    }
                }
                DimensionalShelfScene(
                    books = books,
                    position = offset,
                    viewportWidth = viewport,
                    selectedSlot = focus,
                    onOpen = { if (it == focus) latestAction(it, false) else select(it) },
                    onPreview = { latestAction(it, true) },
                    preferCache = true,
                    fullShelf = true,
                    tintSpines = tint
                )
            }
            Column(Modifier.padding(horizontal = 24.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 66.dp)
                    .combinedClickable(onClick = { onAction(focus, false) },
                        onLongClick = { onAction(focus, true) }, onClickLabel = open, onLongClickLabel = details),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(current.title, color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val subtitle = listOf(current.author, current.chapter).filter { it.isNotBlank() }.joinToString(" · ")
                        if (subtitle.isNotBlank()) Text(subtitle, color = ink.copy(alpha = .68f),
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("↗", color = ink, fontSize = 24.sp, modifier = Modifier.padding(start = 12.dp))
                }
                if (count > 24) {
                    // Scrub the index without queuing a separate animation for every crossed item.
                    Slider(
                        value = focus.toFloat(),
                        onValueChange = {
                            motion?.cancel()
                            position = it.roundToInt().coerceIn(0, last).toDouble()
                            latestFocus(position.toInt())
                        },
                        valueRange = 0f..last.toFloat(),
                        modifier = Modifier.semantics { contentDescription = label }
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.shelf_depth), color = ink.copy(alpha = .65f),
                        fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(enabled = focus > 0, onClick = { select(focus - 1) },
                        modifier = Modifier.semantics { contentDescription = previous }) {
                        Text("‹", color = ink.copy(alpha = if (focus > 0) 1f else .3f), fontSize = 25.sp)
                    }
                    Text(stringResource(R.string.dimensional_bookshelf_counter, focus + 1, count), color = ink, fontSize = 13.sp,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = label })
                    IconButton(enabled = focus < last, onClick = { select(focus + 1) },
                        modifier = Modifier.semantics { contentDescription = next }) {
                        Text("›", color = ink.copy(alpha = if (focus < last) 1f else .3f), fontSize = 25.sp)
                    }
                }
            }
        }
    }
}
