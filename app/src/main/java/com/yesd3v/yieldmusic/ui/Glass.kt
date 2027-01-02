// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.look.Palette
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.hex
import com.yesd3v.yieldmusic.look.mix
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** What's behind the glass: everything drawn under it, kept as one picture that glass can look through. `under` is what lies beneath that. */
@Stable
class Behind(val layer: GraphicsLayer, val under: Behind? = null) { var at by mutableStateOf(Offset.Zero) }
/** The page's backdrop alone: what's under a page's own content. */
val LocalGround = staticCompositionLocalOf<Behind?> { null }
private fun DrawScope.look(b: Behind, from: Offset) { b.under?.let { look(it, from) }; translate(b.at.x - from.x, b.at.y - from.y) { drawLayer(b.layer) } }
val LocalBehind = staticCompositionLocalOf<Behind?> { null }
val canBlur = Build.VERSION.SDK_INT >= 31

@Composable
fun rememberBehind(under: Behind? = null): Behind { val l = rememberGraphicsLayer(); return remember(l, under) { Behind(l, under) } }

/** Marks what glass on top of it sees. */
fun Modifier.behind(b: Behind) = onGloballyPositioned { b.at = it.positionInRoot() }.drawWithContent {
    b.layer.record { this@drawWithContent.drawContent() }
    drawLayer(b.layer)
}

private const val SMALL = 4f
private const val ROOM = 14f

private class FrostCache {
    var blurR = -1f
    var blur: BlurEffect? = null
    var strokeW = -1f
    var stroke: Stroke? = null
    var glass = false
    var light = false
    var hasLook = false
    var tabFill: Brush? = null
    var tabStroke: Brush? = null
    var edgeBrush: Brush? = null
    var lastSize = Size.Unspecified
    var lastDir = LayoutDirection.Ltr
    var lastShape: Shape? = null
}

/**
 * Frosted glass over what's behind it, in Liquid glass; a solid plate in Halftone. The blur is made at a quarter of the size: nobody can tell,
 * and it's quick enough for every frame.
 */
fun Modifier.frost(shape: Shape, tint: (Palette) -> Color, blur: Dp = 26.dp, solid: (Palette) -> Color = tint, shown: () -> Float = { 1f }, line: Boolean = true, tab: Boolean = false, glow: Float = 1f): Modifier = composed {
    val colors = LocalColors.current
    val behind = LocalBehind.current
    val small = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Zero) }
    val path = remember { Path() }
    val cache = remember { FrostCache() }
    this.onGloballyPositioned { at = it.positionInRoot() }.drawBehind {
        val p = colors.p
        val v = shown()
        if (v <= 0.001f) return@drawBehind
        if (cache.lastSize != size || cache.lastDir != layoutDirection || cache.lastShape != shape) {
            cache.lastSize = size; cache.lastDir = layoutDirection; cache.lastShape = shape
            val o = shape.createOutline(size, layoutDirection, this)
            path.rewind()
            when (o) { is Outline.Generic -> path.addPath(o.path); is Outline.Rounded -> path.addRoundRect(o.roundRect); is Outline.Rectangle -> path.addRect(o.rect) }
        }
        if (p.glass && behind != null && canBlur) {
            val r = blur.toPx() / SMALL
            if (cache.blurR != r || cache.blur == null) { cache.blurR = r; cache.blur = BlurEffect(r, r, TileMode.Mirror) }
            if (small.renderEffect !== cache.blur) small.renderEffect = cache.blur
            small.alpha = v
            // A little of what's around it counts too, but only where there is something: what isn't there would let the page through.
            val all = behind.layer.size
            val x = at.x - behind.at.x; val y = at.y - behind.at.y
            fun room(v: Float) = min(floor(v / SMALL), ROOM).coerceAtLeast(0f)
            val (a, b) = room(x) to room(y)
            val (c, d) = room(all.width - x - size.width) to room(all.height - y - size.height)
            small.record(IntSize((size.width / SMALL + a + c).toInt().coerceAtLeast(1), (size.height / SMALL + b + d).toInt().coerceAtLeast(1))) {
                translate(a, b) { scale(1 / SMALL, 1 / SMALL, Offset.Zero) { look(behind, at) } }
            }
            // (A size that isn't a multiple of four is stretched by the bit that's missing.)
            val (kx, ky) = (size.width / SMALL + a + c) / small.size.width * SMALL to (size.height / SMALL + b + d) / small.size.height * SMALL
            clipPath(path) { translate(-a * SMALL, -b * SMALL) { scale(kx, ky, Offset.Zero) { drawLayer(small) } } }
            drawPath(path, tint(p).fade(v))
        } else drawPath(path, (if (p.glass) p.floor.copy(alpha = 0.96f) else solid(p)).fade(v))
        val sw = 1.dp.toPx()
        if (cache.strokeW != sw || cache.stroke == null) { cache.strokeW = sw; cache.stroke = Stroke(sw) }
        val stroke = cache.stroke!!
        if (!cache.hasLook || cache.glass != p.glass || cache.light != p.light) {
            cache.hasLook = true; cache.glass = p.glass; cache.light = p.light
            val w = if (p.light && !p.glass) Color.Black else Color.White
            cache.tabFill = if (p.glass) Brush.verticalGradient(listOf(w.copy(alpha = if (p.light) 0.62f else 0.2f), w.copy(alpha = if (p.light) 0.42f else 0.1f))) else null
            val (a, b, c) = if (p.glass) if (p.light) Triple(0.95f, 0.6f, 0.2f) else Triple(0.42f, 0.14f, 0f) else Triple(0.16f, 0.05f, 0f)
            cache.tabStroke = Brush.verticalGradient(0f to w.copy(alpha = a), 0.7f to w.copy(alpha = b), 1f to w.copy(alpha = c))
            val edge = p.edge
            cache.edgeBrush = if (edge.isNotEmpty()) Brush.verticalGradient(*edge.toTypedArray()) else null
        }
        if (tab) {
            // A tab at the screen's edge: lit where it's away from it.
            cache.tabFill?.let { drawPath(path, it, alpha = (v * glow).coerceIn(0f, 1f)) }
            drawPath(path, cache.tabStroke!!, alpha = v.coerceIn(0f, 1f), style = stroke)
        } else if (line && cache.edgeBrush != null) drawPath(path, cache.edgeBrush!!, alpha = v.coerceIn(0f, 1f), style = stroke)
        else if (line) drawPath(path, p.accent.fade(0.16f * v), style = stroke)
    }
}

/** A quarter of a soft corner (between a circle and a square), from `a` around `c` to `b`: a curve whose handles reach most of the way to the corner. */
private fun Path.soft(ax: Float, ay: Float, cx: Float, cy: Float, bx: Float, by: Float, first: Boolean = false) {
    val h = 0.62f
    if (first) moveTo(ax, ay) else lineTo(ax, ay)
    cubicTo(ax + (cx - ax) * h, ay + (cy - ay) * h, bx + (cx - bx) * h, by + (cy - by) * h, bx, by)
}

/**
 * The outline of a tab that grows out of the screen's lower edge, like the ones on the desktop grow out of the window's: it flares into the
 * edge at both sides, and its upper corners are round. `side` is how far it stays from the screen's sides (the flares go there).
 */
class TabShape(private val side: Dp, private val flare: Dp, private val round: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val s = side.toPx()
        val f = min(flare.toPx(), max(s, 0.1f))
        val r = min(round.toPx(), size.height * 0.7f)
        val (x, x2, h) = Triple(s, size.width - s, size.height)
        Outline.Generic(Path().apply {
            soft(x - f, h, x, h, x, h - f, true)
            soft(x, r, x, 0f, x + r, 0f)
            soft(x2 - r, 0f, x2, 0f, x2, r)
            soft(x2, h - f, x2, h, x2 + f, h)
            lineTo(x2 + f, h + 4)
            lineTo(x - f, h + 4)
            close()
        })
    }
    override fun equals(other: Any?) = other is TabShape && side == other.side && flare == other.flare && round == other.round
    override fun hashCode() = (side.hashCode() * 31 + flare.hashCode()) * 31 + round.hashCode()
}

/** Corners between a circle and a square, all around. */
class SoftShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val r = min(radius.toPx() * 1.12f, min(size.width, size.height) / 2)
        val (w, h) = size.width to size.height
        Outline.Generic(Path().apply { soft(0f, r, 0f, 0f, r, 0f, true); soft(w - r, 0f, w, 0f, w, r); soft(w, h - r, w, h, w - r, h); soft(r, h, 0f, h, 0f, h - r); close() })
    }
    override fun equals(other: Any?) = other is SoftShape && radius == other.radius
    override fun hashCode() = radius.hashCode()
}

/** What tabs at the screen's edge are made of in Halftone: the page's color, nearly black, so it belongs to what plays. */
fun ground(p: Palette): Color = if (p.light) p.panel.mix(p.accent.copy(alpha = 1f), 0.05f) else hex(0xFF0B0B0D).mix(p.accent.copy(alpha = 1f), 0.035f)
