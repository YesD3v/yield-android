// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import kotlin.math.ceil
import kotlin.math.floor

@Composable fun topInset() = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
@Composable fun bottomInset() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** How much room the bar at the bottom takes. */
@Composable fun barRoom(): Dp = bottomInset() + TABS + (if (Stage.current != null || Stage.far) MINI else 0.dp) + 18.dp

private val Aside = Paint()

/**
 * What's in it goes out softly at both ends: over the strip that ends at `top`, and over the one between `low` and `end` (there's nothing after
 * that). Only these strips are drawn aside for it: doing that with all of it takes a picture as large as the screen.
 */
fun ContentDrawScope.softEnds(top: Float, head: Brush, low: Float = size.height, end: Float = size.height, foot: Brush? = null) {
    val a = ceil(top).coerceIn(0f, size.height)
    val b = floor(low).coerceIn(a, size.height)
    fun strip(from: Float, to: Float, brush: Brush) {
        if (to > from) clipRect(0f, from, size.width, to) {
            drawContext.canvas.saveLayer(Rect(0f, from, size.width, to), Aside)
            this@softEnds.drawContent()
            drawRect(brush, Offset(0f, from), Size(size.width, to - from), blendMode = BlendMode.DstIn)
            drawContext.canvas.restore()
        }
    }
    if (b > a) clipRect(0f, a, size.width, b) { this@softEnds.drawContent() }
    strip(0f, a, head)
    if (foot != null) strip(b, ceil(end).coerceIn(b, size.height), foot)
}

/**
 * A page that scrolls: it goes along with the finger past its ends, has its own scrollbar, and fades out under the status bar. `top` is
 * whether its first row starts at the very top of the screen (a big cover does).
 */
@Composable
fun Page(state: LazyListState = rememberLazyListState(), start: Dp = topInset() + 10.dp, fade: Boolean = true, over: (@Composable BoxScope.(Rubber) -> Unit)? = null, again: Boolean = false, content: LazyListScope.() -> Unit) {
    val rubber = rememberRubber()
    val end = barRoom()
    val inset = topInset()
    if (again) LaunchedEffect(Yield.upAgain) { if (Yield.upAgain > 0) state.animateScrollToItem(0) }
    val behind = rememberBehind(LocalGround.current)
    Box(Modifier.fillMaxSize()) {
        LazyColumn((if (over != null) Modifier.behind(behind) else Modifier).fillMaxSize().then(if (fade) Modifier.drawWithContent {
            val h = ceil((inset + 14.dp).toPx())
            softEnds(h, Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black, startY = 0f, endY = h))
        } else Modifier), state, PaddingValues(top = start, bottom = end), overscrollEffect = rubber, content = content)
        Scrollbar(state, rubber, inset + 52.dp, end)
        if (over != null) CompositionLocalProvider(LocalBehind provides behind) { over(rubber) }
    }
}

/** Over a cover that reaches up to the top of the screen: the clock and the buttons can be read on it, on a bright one too. */
@Composable
fun TopShade() {
    val inset = topInset()
    Box(Modifier.fillMaxWidth().height(inset + 104.dp).drawBehind {
        drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.34f), Color.Transparent), endY = (inset + 40.dp).toPx()))
        val b = Glare.top.value
        if (b > 0.01f) drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.42f * b), Color.Transparent)))
    })
}
/** How bright the cover is that buttons are on, if they're on one. */
private val LocalOnCover = staticCompositionLocalOf<(() -> Float)?> { null }

/** What floats over the top of a page: back at the left, its own buttons at the right, and its name in between once that's scrolled away. */
@Composable
fun BoxScope.TopBar(title: String, shown: Boolean, back: Boolean = true, cover: Boolean = false, buttons: @Composable RowScope.() -> Unit = {}) {
    val v by animateFloatAsState(if (shown) 1f else 0f, glide(220), label = "bar")
    val inset = topInset()
    val colors = LocalColors.current
    Box(Modifier.fillMaxWidth().height(inset + 58.dp).align(Alignment.TopCenter)) {
        if (v > 0.01f) Box(Modifier.fillMaxSize().frost(androidx.compose.ui.graphics.RectangleShape, { it.bar }, solid = { ground(it).copy(alpha = 0.97f) }, shown = { v }, line = false).drawBehind { drawRect(colors.p.divider.fade(v), Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) })
        Row(Modifier.fillMaxWidth().padding(top = inset + 7.dp, start = 14.dp, end = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalOnCover provides if (cover) { { Glare.top.value * (1 - v) } } else null) {
            if (back) RoundButton(Icons.BACK, t("Back")) { goBack() }
            Txt(title, type(16.5f, 700, align = if (back) TextAlign.Center else TextAlign.Start), Modifier.weight(1f).graphicsLayer { alpha = v; translationY = (1 - v) * 10.dp.toPx() })
            buttons()
            }
        }
    }
}

/** A quiet button that floats over a page: a little frosted, so it can be read on any cover. */
@Composable
fun RoundButton(i: com.yesd3v.yieldmusic.look.Icon, label: String, modifier: Modifier = Modifier, w: Dp = 44.dp, act: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val colors = LocalColors.current
    val on = LocalOnCover.current
    Box(modifier.size(w, 42.dp).tap(0.9f, label, act = act).frost(shape, { if (it.light) Color.Transparent else Color.Black.copy(alpha = 0.4f * (on?.invoke() ?: 0f)) }, 14.dp, solid = { ground(it).copy(alpha = 0.72f) }, line = false).drawBehind { quiet(colors.p, 14.dp.toPx(), if (colors.p.glass) 1f else 0.55f) }, Alignment.Center) { Morph(i, 21.dp) { it.quietInk } }
}
