// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Open
import com.yesd3v.yieldmusic.data.Service
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Mood
import com.yesd3v.yieldmusic.look.lerp
import com.yesd3v.yieldmusic.look.soft
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Covers that fly: what's opened takes its cover along from where it was tapped to the place it has on the new page, and back again. It flies
 * behind everything that belongs to the page (its name, the fade at the cover's lower end), so nothing jumps in front of it or behind it when it
 * lands. The two real ones are out of sight meanwhile.
 */
@Stable
object Flight {
    /** A cover as it looks where it was tapped: its picture, how large that is loaded there, and what's written or drawn on it. */
    class Look(val url: String?, val px: Int, val letters: String? = null, val own: Boolean = false, val sign: Icon? = null, val corner: Service? = null)
    /** `open` is the page it belongs to, `melts`: its lower end fades into the page there. */
    class Trip(val open: Open, val look: Look, val from: Rect, val radius: Float, val key: String, val to: String, val back: Boolean, val melts: Boolean)
    class Spot(val at: LayoutCoordinates, val radius: Float, val melts: Boolean)

    var trip by mutableStateOf<Trip?>(null)
        private set
    internal val spots: HashMap<String, Spot> = HashMap()

    fun put(key: String, c: LayoutCoordinates, radius: Float, melts: Boolean) {
        if (spots.size > 64) spots.entries.removeAll { !it.value.at.isAttached }
        spots[key] = Spot(c, radius, melts)
    }
    fun drop(key: String, c: LayoutCoordinates?) { if (c == null || spots[key]?.at === c) spots.remove(key) }
    private fun spot(key: String) = spots[key]?.let { if (it.at.isAttached) it else { spots.remove(key); null } }
    fun rect(s: Spot) = Rect(s.at.positionInRoot(), Size(s.at.size.width.toFloat(), s.at.size.height.toFloat()))
    /** Whether any of it can be seen (a row it's in may have scrolled on). */
    private fun seen(s: Spot) = s.at.boundsInRoot().let { it.width > 8 && it.height > 8 }

    /** From the cover with this key to the one that will be called `to`. */
    fun go(key: String, to: String, open: Open, look: Look, back: Boolean) {
        val s = spot(key)?.takeIf(::seen) ?: return
        if (back && spot(to)?.let(::seen) == false) return
        trip = Trip(open, look, rect(s), s.radius, key, to, back, s.melts)
    }
    fun hides(key: String) = trip.let { it != null && (it.key == key || it.to == key) }
    fun end(t: Trip) { if (trip === t) trip = null }
    fun target(t: Trip) = spot(t.to)?.takeIf { !t.back || seen(it) }

    const val LONG = 460
}

/** A cover that can fly. */
fun Modifier.spot(key: String?, radius: Float, melts: Boolean = false) = if (key == null) this else composed {
    var last by remember(key) { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(key) { onDispose { Flight.drop(key, last) } }
    onPlaced { last = it; Flight.put(key, it, radius, melts) }.graphicsLayer { alpha = if (Flight.hides(key)) 0f else 1f }
}

/** How bright the open page's cover is where buttons and its name stand on it (0: dark enough for them), so they can be read on any picture. */
object Glare {
    val top = Animatable(0f)
    val low = Animatable(0f)
    suspend fun follow(m: Mood?) = coroutineScope {
        launch { top.animateTo(soft(m?.top ?: 0f, 0.4f, 0.8f), glide(420)) }
        launch { low.animateTo(soft(m?.low ?: 0f, 0.35f, 0.75f), glide(420)) }
    }
}

/** The lower end of a wide cover melts into the page; `v`: how much it does. (Drawn over it, in a layer of its own.) */
fun DrawScope.melt(light: Boolean, v: Float = 1f) {
    // The name stands there: a bright picture gets a little darker first, and in light mode a dark one brighter. (Only the picture: while it's
    // still flying there, there's nothing here to darken.)
    val much = (if (light) 1 - Glare.low.value else Glare.low.value) * v * 0.6f
    if (much > 0.01f) { val c = if (light) Color.White else Color.Black; drawRect(Brush.verticalGradient(0.45f to c.copy(alpha = 0f), 0.8f to c.copy(alpha = much), 1f to c.copy(alpha = much)), blendMode = BlendMode.SrcAtop) }
    fun at(a: Float) = Color.Black.copy(alpha = lerp(1f, a, v.coerceIn(0f, 1f)))
    drawRect(Brush.verticalGradient(0.46f to Color.Black, 0.71f to at(0.71f), 0.9f to at(0.19f), 1f to at(0f)), blendMode = BlendMode.DstIn)
}

/** The picture a page has at its top. */
val Open.picture get() = (if (page?.isArtist == true) page?.banner else null) ?: page?.image ?: image

/** Draws the one that's flying to or from this page. It belongs behind everything else on it. */
@Composable
fun Flying(page: Open?) {
    val t = Flight.trip?.takeIf { it.open === page } ?: return
    val light = LocalColors.current.p.light
    androidx.compose.runtime.key(t) {
        val v = remember { Animatable(0f) }
        var to by remember { mutableStateOf<Rect?>(null) }
        var radius by remember { mutableStateOf(t.radius) }
        var melts by remember { mutableStateOf(t.melts) }
        var gone by remember { mutableStateOf(false) }
        var home by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(t) {
            fun look() = Flight.target(t)?.let { s -> val r = Flight.rect(s); if (r != to) to = r; radius = s.radius; melts = melts || s.melts }
            // Its place is there a frame or two later.
            var tries = 0
            while (to == null && tries++ < 14) { withFrameNanos {}; look() }
            if (to == null) { gone = true; v.animateTo(1f, glide(140)); return@LaunchedEffect Flight.end(t) }
            v.animateTo(1f, tween(Flight.LONG, easing = Soft)) { look() }
            Flight.end(t)
        }
        /** How far along it is, and how much it looks like it does on the page (0..1). */
        fun way() = if (gone) 0f else v.value
        fun there() = if (t.back) 1 - way() else way()
        fun now(): Rect { val (r, k) = (to ?: t.from) to way(); return Rect(lerp(t.from.left, r.left, k), lerp(t.from.top, r.top, k), lerp(t.from.right, r.right, k), lerp(t.from.bottom, r.bottom, k)) }
        Box(Modifier.fillMaxSize().onPlaced { home = it.positionInRoot() }) {
            // It's laid out as large as it is at every moment (and moved by the bit that's less than a pixel): it lands just as sharp as what's there.
            Box(Modifier.layout { m, _ ->
                val r = now()
                val (w, h) = ceil(r.width).toInt().coerceAtLeast(1) to ceil(r.height).toInt().coerceAtLeast(1)
                val p = m.measure(Constraints.fixed(w, h))
                layout(w, h) {
                    p.placeWithLayer(0, 0) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = r.width / w; scaleY = r.height / h
                        translationX = r.left - home.x; translationY = r.top - home.y
                        alpha = if (gone) 1 - v.value else 1f
                        shape = RoundedCornerShape(lerp(t.radius, radius, way()))
                        clip = true
                        compositingStrategy = if (melts) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    }
                }
            }.drawWithContent { drawContent(); if (melts) melt(light, there()) }) {
                val l = t.look
                val big = t.open.picture ?: l.url
                if (l.sign != null) SignCover(l.sign, RectangleShape, Modifier.fillMaxSize()) else {
                    Cover(big, RectangleShape, Modifier.fillMaxSize(), 1080, words = false, under = if (big == l.url) l.px else 0)
                    // Another picture than on the page, or a smaller one: the one turns into the other on the way.
                    if (big != l.url || t.back) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - there() }) { Cover(l.url, RectangleShape, Modifier.fillMaxSize(), l.px, fade = false, words = false) }
                }
                // What's only on it where it was tapped goes on the way, and comes back on the way back. (It keeps the size it has there, and is stretched.)
                if (l.letters != null || l.corner != null) Box(Modifier.layout { m, c ->
                    val r = if (t.back) to ?: t.from else t.from
                    val p = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                    layout(c.maxWidth, c.maxHeight) {
                        p.placeWithLayer(0, 0) { transformOrigin = TransformOrigin(0f, 0f); scaleX = c.maxWidth / p.width.toFloat(); scaleY = c.maxHeight / p.height.toFloat(); alpha = (1 - there() * 1.6f).coerceIn(0f, 1f) }
                    }
                }) {
                    if (l.letters != null) Letters(l.letters, l.own)
                    if (l.corner != null) ServiceCorner(l.corner, if (l.px > 200) 22.dp else 14.dp)
                }
            }
        }
    }
}
