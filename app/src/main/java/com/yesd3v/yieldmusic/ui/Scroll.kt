// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.look.fade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Where there's nothing left to scroll, the page still goes along with the finger, less and less, and shows the dark behind it; let go of, it
 * springs back. A fling that arrives at the end carries on over it a little.
 */
@Stable
class Rubber(private val scope: CoroutineScope, private val density: Density) : OverscrollEffect {
    /** How far past the end it is: x sideways, y up and down. */
    private val x = Animatable(0f)
    private val y = Animatable(0f)
    val overY get() = y.value
    val overX get() = x.value
    private val most = with(density) { 420.dp.toPx() }

    /** What's left of a movement, the further out the less. */
    private fun eased(at: Float, by: Float) = by * 0.55f * (1 - (abs(at) / most).coerceAtMost(1f)).let { it * it }

    private fun pull(a: Animatable<Float, AnimationVector1D>, by: Float): Float {
        // On the way back it gives exactly what's asked, so the page is under the finger again.
        val at = a.value
        if (at == 0f || by == 0f || sign(at) == sign(by)) return 0f
        val used = if (abs(by) >= abs(at)) -at else by
        scope.launch { a.snapTo(at + used) }
        return used
    }

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        val back = Offset(pull(x, delta.x), pull(y, delta.y))
        val left = delta - back
        val done = performScroll(left)
        val over = left - done
        if (source == NestedScrollSource.UserInput) {
            if (abs(over.y) > 0.5f) scope.launch { y.snapTo(y.value + eased(y.value, over.y)) }
            if (abs(over.x) > 0.5f) scope.launch { x.snapTo(x.value + eased(x.value, over.x)) }
        }
        return delta
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        // Pulled out already: it goes back first, and nothing under it runs off.
        val out = abs(y.value) > 0.5f || abs(x.value) > 0.5f
        val left = if (out) velocity else { val used = performFling(velocity); velocity - used }
        val spring = springy<Float>(170f, 0.92f)
        scope.launch { y.animateTo(0f, spring, (left.y * if (out) 0.3f else 0.45f).coerceIn(-9000f, 9000f)) }
        scope.launch { x.animateTo(0f, spring, (left.x * if (out) 0.3f else 0.45f).coerceIn(-9000f, 9000f)) }
    }

    override val isInProgress get() = x.value != 0f || y.value != 0f

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val p = measurable.measure(constraints)
            return layout(p.width, p.height) { p.placeWithLayer(0, 0) { translationX = x.value; translationY = y.value } }
        }
    }
}

class RubberFactory(private val scope: CoroutineScope, private val density: Density) : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = Rubber(scope, density)
    override fun equals(other: Any?) = other is RubberFactory && other.density == density && other.scope == scope
    override fun hashCode() = density.hashCode()
}

/**
 * The thin bar at the right. It shows while the page moves, gets shorter the further it's pulled past its end, and goes away again. Held, it can
 * be dragged.
 */
@Composable
fun BoxScope.Scrollbar(list: LazyListState, rubber: Rubber?, top: Dp, bottom: Dp) {
    val colors = LocalColors.current
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    /** The heights of rows that were seen: the others are taken to be like them. */
    val sizes = remember { HashMap<Int, Int>() }
    var tall by remember { mutableFloatStateOf(0f) }
    val at by remember {
        derivedStateOf {
            val i = list.layoutInfo
            for (v in i.visibleItemsInfo) sizes[v.index] = v.size
            val n = i.totalItemsCount
            if (n == 0) return@derivedStateOf null
            // Rows at the top are often taller than the many that follow: those count for the rest.
            val usual = if (sizes.size > 4) sizes.values.sorted()[sizes.size / 2].toFloat() else sizes.values.sum().toFloat() / sizes.size.coerceAtLeast(1)
            val before = (0 until list.firstVisibleItemIndex).sumOf { (sizes[it] ?: usual.toInt()).toLong() }.toFloat() + list.firstVisibleItemScrollOffset
            var all = sizes.values.sum() + usual * (n - sizes.size) + i.beforeContentPadding + i.afterContentPadding
            val view = (i.viewportEndOffset - i.viewportStartOffset).toFloat()
            if (!list.canScrollForward) all = before + view
            tall = all
            if (all <= view * 1.05f) null else Triple(before / (all - view), view / all, view)
        }
    }
    LaunchedEffect(list, rubber) {
        snapshotFlow { Triple(list.isScrollInProgress, rubber?.isInProgress == true, held) }.collect { (a, b, c) ->
            if (a || b || c) launch { shown.animateTo(1f, glide(120)) } else { delay(700); if (!list.isScrollInProgress && rubber?.isInProgress != true && !held) shown.animateTo(0f, glide(420)) }
        }
    }
    val wide = remember { Animatable(0f) }
    LaunchedEffect(held) { wide.animateTo(if (held) 1f else 0f, springy()) }
    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = top, bottom = bottom).width(18.dp).pointerInput(list) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            if (shown.value < 0.3f || at == null) return@awaitEachGesture
            d.consume()
            held = true
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) break
                val dy = c.position.y - c.previousPosition.y
                val view = at?.third ?: 1f
                val room = size.height * (1 - (at?.second ?: 0f)).coerceAtLeast(0.05f)
                list.dispatchRawDelta(dy / room * (tall - view))
                c.consume()
            }
            held = false
        }
    }.drawBehind {
        val (part, share) = at ?: return@drawBehind
        val v = shown.value
        if (v <= 0f) return@drawBehind
        val over = rubber?.overY ?: 0f
        val full = (size.height * share).coerceIn(44.dp.toPx(), size.height)
        val long = (full * (1 - (abs(over) / (240.dp.toPx())).coerceAtMost(0.82f))).coerceAtLeast(9.dp.toPx())
        // Past the top it stays up there and shrinks; past the end, down there.
        val y = if (over > 0) 0f else if (over < 0) size.height - long else (size.height - long) * part.coerceIn(0f, 1f)
        val w = (3.2f + 3 * wide.value).dp.toPx()
        drawRoundRect(colors.p.text.copy(alpha = 0.42f + 0.25f * wide.value).fade(v), Offset(size.width - w - 3.dp.toPx(), y), Size(w, long), CornerRadius(w / 2))
    })
}

/** The same for a grid, by its lines. */
@Composable
fun BoxScope.Scrollbar(grid: LazyGridState, rubber: Rubber?, top: Dp, bottom: Dp) {
    val colors = LocalColors.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(grid, rubber) { snapshotFlow { grid.isScrollInProgress || rubber?.isInProgress == true }.collect { if (it) shown.animateTo(1f, glide(120)) else { delay(700); shown.animateTo(0f, glide(420)) } } }
    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = top, bottom = bottom).width(12.dp).drawBehind {
        val i = grid.layoutInfo
        val v = shown.value
        if (v <= 0f || i.visibleItemsInfo.isEmpty()) return@drawBehind
        val share = i.visibleItemsInfo.size.toFloat() / i.totalItemsCount
        if (share >= 1) return@drawBehind
        val over = rubber?.overY ?: 0f
        val long = ((size.height * share).coerceIn(44.dp.toPx(), size.height) * (1 - (abs(over) / 240.dp.toPx()).coerceAtMost(0.82f))).coerceAtLeast(9.dp.toPx())
        val part = if (!grid.canScrollForward) 1f else grid.firstVisibleItemIndex.toFloat() / (i.totalItemsCount - i.visibleItemsInfo.size).coerceAtLeast(1)
        val y = if (over > 0) 0f else if (over < 0) size.height - long else (size.height - long) * part.coerceIn(0f, 1f)
        val w = 3.2.dp.toPx()
        drawRoundRect(colors.p.text.copy(alpha = 0.42f).fade(v), Offset(size.width - w - 3.dp.toPx(), y), Size(w, long), CornerRadius(w / 2))
    })
}

@Composable
fun rememberRubber(): Rubber { val s = rememberCoroutineScope(); val d = androidx.compose.ui.platform.LocalDensity.current; return remember(s, d) { Rubber(s, d) } }
