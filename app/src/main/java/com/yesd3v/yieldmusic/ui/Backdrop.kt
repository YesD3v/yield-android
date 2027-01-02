// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.look.Pixels
import com.yesd3v.yieldmusic.look.accentFromChoice
import com.yesd3v.yieldmusic.look.accentFromCover
import com.yesd3v.yieldmusic.look.colorOf
import com.yesd3v.yieldmusic.look.hex
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.look.palette
import com.yesd3v.yieldmusic.look.wash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun isLight(): Boolean = when (Yield.set.lightMode) { "light" -> true; "windows" -> !isSystemInDarkTheme(); else -> false }

/** Keeps the colors in step with the look, the theme and what's playing. The accent glides from one cover's to the next. */
@Composable
fun Colorful() {
    val light = isLight()
    val set = Yield.set
    val mood = Yield.mood
    val half = set.halftone
    fun want(light: Boolean) = if (set.lookColorMode == "theme") accentFromChoice(colorOf(set.lookColor) ?: hex(0xFFDFF5CB), light) else accentFromCover(mood?.main, light)
    val main = remember { mutableStateOf(want(light)) }
    val dark = remember { mutableStateOf(want(false)) }
    remember(half, light) { Bright.p = palette(half, light, main.value); Dark.p = palette(half, false, dark.value); 0 }
    LaunchedEffect(half, light, mood, set.lookColorMode, set.lookColor) {
        val (a, b) = main.value to dark.value
        val (x, y) = want(light) to want(false)
        Animatable(0f).animateTo(1f, glide(450)) {
            main.value = a.mix(x, value); dark.value = b.mix(y, value)
            Bright.p = palette(half, light, main.value); Dark.p = palette(half, false, dark.value)
        }
    }
}

/** Four times as many points, on a smooth curve between the ones there are: stretched over the screen, its squares would show otherwise. */
private fun smooth(p: Pixels): ImageBitmap {
    val n = 6
    val (w, h) = p.w * n to p.h * n
    fun ch(i: Int, s: Int) = (p.data[i] ushr s and 255).toFloat()
    fun cubic(a: Float, b: Float, c: Float, d: Float, t: Float) = b + 0.5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)))
    // Sideways first, then down.
    val mid = Array(4) { FloatArray(w * p.h) }
    for (y in 0 until p.h) for (x in 0 until w) {
        val f = ((x + 0.5f) / n - 0.5f).coerceIn(0f, p.w - 1f); val i = f.toInt(); val t = f - i
        fun at(o: Int) = y * p.w + (i + o).coerceIn(0, p.w - 1)
        for (c in 0..3) mid[c][y * w + x] = cubic(ch(at(-1), c * 8), ch(at(0), c * 8), ch(at(1), c * 8), ch(at(2), c * 8), t)
    }
    val out = IntArray(w * h)
    val dice = java.util.Random(7)
    for (y in 0 until h) {
        val f = ((y + 0.5f) / n - 0.5f).coerceIn(0f, p.h - 1f); val i = f.toInt(); val t = f - i
        for (x in 0 until w) {
            fun at(o: Int) = (i + o).coerceIn(0, p.h - 1) * w + x
            var v = 0
            val grain = dice.nextFloat() - 0.5f // (so dark colors don't come in steps)
            for (c in 3 downTo 0) v = v shl 8 or (cubic(mid[c][at(-1)], mid[c][at(0)], mid[c][at(1)], mid[c][at(2)], t) + if (c < 3) grain else 0f).toInt().coerceIn(0, 255)
            out[y * w + x] = v
        }
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private class Layer(val image: ImageBitmap?, val colors: List<Color>, val half: Boolean, val glare: Float = 0f)
private val FALLBACK_COLORS = listOf(hex(0xFF26262C), hex(0xFF1C1C21), hex(0xFF141418))
private val DARK_VIGNETTE = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.42f)))

private fun DrawScope.stretched(i: ImageBitmap, at: Offset, side: Offset, alpha: Float) = drawImage(i, IntOffset.Zero, IntSize(i.width, i.height), IntOffset(at.x.toInt(), at.y.toInt()), IntSize(side.x.toInt(), side.y.toInt()), alpha, filterQuality = FilterQuality.High)

/** What's behind everything: the cover's own colors, blurred, in Liquid glass; in Halftone one soft wash in the accent color, fading down the page. `player`: behind the player, where it's always dark and fills the whole screen. */
@Composable
fun Backdrop(modifier: Modifier = Modifier, player: Boolean = false) {
    val set = Yield.set
    val half = set.halftone
    val light = !player && isLight()
    val mood = Yield.mood
    val colors = if (player) Dark else Bright
    var now by remember { mutableStateOf<Layer?>(null) }
    var old by remember { mutableStateOf<Layer?>(null) }
    val v = remember { Animatable(1f) }
    val key = if (half) listOf(mood, light, set.lookColorMode, set.lookColor) else listOf(mood)
    LaunchedEffect(half, key) {
        val made = withContext(Dispatchers.Default) {
            val accent = if (set.lookColorMode == "theme") accentFromChoice(colorOf(set.lookColor) ?: hex(0xFFDFF5CB), light) else accentFromCover(mood?.main, light)
            if (half) Layer(smooth(wash(mood, accent, light)), emptyList(), true) else if (mood != null) Layer(smooth(mood.blur), listOf(mood.a, mood.c, mood.b), false, mood.glare) else Layer(null, emptyList(), false)
        }
        val first = now == null
        old = now
        v.snapTo(if (first) 1f else 0f)
        now = made
        if (!first) { v.animateTo(1f, glide(800)); old = null }
    }
    // With motion it's a little larger, and wanders.
    var time by remember { mutableFloatStateOf(0f) }
    val moving = set.backdropMotion && !half && set.backdropMode != "color"
    val awake by rememberResumed()
    LaunchedEffect(moving, player, awake) {
        if (!moving || !awake) return@LaunchedEffect
        snapshotFlow { player || (Sheet.v.value < 1f && !Yield.full) }.collectLatest { on ->
            if (on) while (true) withFrameNanos { time = (it / 1_000_000 % 10_000_000) / 1000f }
        }
    }
    Spacer(modifier.fillMaxSize().drawWithCache {
        val mode = set.backdropMode
        val colorBrush = if (!half && mode == "color") {
            val (x, y) = (colorOf(set.backdropColor1) ?: Color.Black) to (colorOf(set.backdropColor2) ?: Color.Black)
            val (a, b) = if (light) x.mix(Color.White, 0.58f) to y.mix(Color.White, 0.74f) else x to y
            Brush.linearGradient(listOf(a, b), Offset.Zero, Offset(size.width, size.height))
        } else null
        val fallbackBrush = if (!half && mode != "color") Brush.linearGradient(FALLBACK_COLORS, Offset.Zero, Offset(size.width, size.height)) else null
        val oldBrush = old?.takeIf { !it.half && it.colors.size >= 2 }?.let { Brush.linearGradient(it.colors, Offset.Zero, Offset(size.width, size.height)) }
        val nowBrush = now?.takeIf { !it.half && it.colors.size >= 2 }?.let { Brush.linearGradient(it.colors, Offset.Zero, Offset(size.width, size.height)) }
        onDrawBehind {
            val p = colors.p
            drawRect(if (half) if (player) p.window else p.main else p.window)
            if (half) {
                val part = if (player) 0.95f else 1f
                val all = Offset(size.width, size.height * if (player) 1.25f else 1f)
                old?.takeIf { it.half }?.image?.let { stretched(it, Offset.Zero, all, (1 - v.value) * part) }
                now?.takeIf { it.half }?.image?.let { stretched(it, Offset.Zero, all, v.value * part) }
                return@onDrawBehind
            }
            if (mode == "color") {
                colorBrush?.let { drawRect(it) }
                val d = (100 - set.backdropBrightness.toFloat()) / 100
                drawRect(if (light) hex(0xFFFCFCFE).copy(alpha = 0.25f * (1 - d)) else Color.Black.copy(alpha = 0.4f * d))
            } else {
                if (now?.image == null || now?.half == true) fallbackBrush?.let { drawRect(it) }
                val tint = set.backdropTint.toFloat() / 100
                val out = (if (moving) 140.dp else 60.dp).toPx()
                val side = max(size.width, size.height) + 2 * out
                val go = if (moving) Offset(sin(time * 0.11f) * 70.dp.toPx(), cos(time * 0.083f) * 60.dp.toPx()) else Offset.Zero
                fun paint(l: Layer?, brush: Brush?, o: Float) {
                    if (l?.image == null || l.half) return
                    // The middle of it: a phone is narrow.
                    stretched(l.image, Offset((size.width - side) / 2, -out) + go, Offset(side, side), o)
                    if (brush != null && tint * o > 0.001f) drawRect(brush, alpha = (tint * o).coerceIn(0f, 1f))
                    // Words stand right on it here: a white cover is taken back until they can be read.
                    if (!light && l.glare > 0.01f) drawRect(Color.Black.copy(alpha = 0.36f * l.glare * o))
                }
                paint(old, oldBrush, 1f)
                paint(now, nowBrush, v.value)
                val bright = set.backdropBrightness.toFloat()
                if (light) drawRect(hex(0xFFFCFCFE).copy(alpha = (0.6f + (bright - 50) / 50 * 0.3f).coerceIn(0.3f, 0.9f)))
                else {
                    val d = ((100 - bright) / 50).coerceIn(0f, 1f)
                    if (d > 0.001f) drawRect(DARK_VIGNETTE, alpha = d)
                    if (bright < 50) drawRect(Color.Black.copy(alpha = (50 - bright) / 50 * 0.65f))
                }
            }
            if (!player) drawRect(p.main)
        }
    })
}
