// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import com.yesd3v.yieldmusic.look.lerp

/**
 * Covers that fly: what's opened takes its cover along from where it was tapped to the place it has on the new page, and back again. The two
 * real ones are out of sight meanwhile.
 */
@Stable
object Flight {
    class Trip(val url: String?, val from: Rect, val radius: Float, val key: String, val to: String, val back: Boolean, val draw: (@Composable (Modifier) -> Unit)? = null)
    var trip by mutableStateOf<Trip?>(null)
        private set
    private class Spot(val at: LayoutCoordinates, val radius: Float)
    private val spots = HashMap<String, Spot>()

    fun put(key: String, c: LayoutCoordinates, radius: Float) { spots[key] = Spot(c, radius) }
    private fun where(key: String): Pair<Rect, Float>? {
        val s = spots[key]?.takeIf { it.at.isAttached } ?: return null
        val p = s.at.positionInRoot()
        return Rect(p, androidx.compose.ui.geometry.Size(s.at.size.width.toFloat(), s.at.size.height.toFloat())) to s.radius
    }
    /** Whether any of it can be seen (a row it's in may have scrolled on). */
    private fun seen(key: String) = spots[key]?.at?.takeIf { it.isAttached }?.boundsInRoot()?.let { it.width > 8 && it.height > 8 } == true

    /** From the cover with this key to the one that will be called `to`. */
    fun go(key: String, to: String, url: String?, back: Boolean = false, draw: (@Composable (Modifier) -> Unit)? = null) {
        val (r, radius) = where(key)?.takeIf { seen(key) } ?: return
        trip = Trip(url, r, radius, key, to, back, draw)
    }
    fun hides(key: String) = trip.let { it != null && (it.key == key || it.to == key) }
    fun end(t: Trip) { if (trip === t) trip = null }
    fun target(t: Trip) = where(t.to)?.takeIf { !t.back || seen(t.to) }
}

/** A cover that can fly. */
fun Modifier.spot(key: String?, radius: Float) = if (key == null) this else onPlaced { Flight.put(key, it, radius) }.graphicsLayer { alpha = if (Flight.hides(key)) 0f else 1f }

/** Draws the one that's flying, over everything. */
@Composable
fun FlightLayer() {
    val t = Flight.trip ?: return
    val density = LocalDensity.current
    androidx.compose.runtime.key(t) {
        val v = remember { Animatable(0f) }
        var to by remember { mutableStateOf<Pair<Rect, Float>?>(null) }
        var gone by remember { mutableStateOf(false) }
        LaunchedEffect(t) {
            // Its place is there a frame or two later.
            var tries = 0
            while (to == null && tries++ < 14) { withFrameNanos {}; to = Flight.target(t) }
            if (to == null) { gone = true; v.animateTo(1f, glide(140)); return@LaunchedEffect Flight.end(t) }
            v.animateTo(1f, springy(if (t.back) 360f else 300f, 0.86f)) { Flight.target(t)?.let { if (it != to) to = it } }
            Flight.end(t)
        }
        val big = to?.first ?: t.from
        val side = with(density) { maxOf(big.width, t.from.width).toDp() to maxOf(big.height, t.from.height).toDp() }
        Box(Modifier.size(side.first, side.second).graphicsLayer {
            val (r, radius) = to ?: (t.from to t.radius)
            val k = if (gone) 0f else v.value
            val (w, h) = lerp(t.from.width, r.width, k) to lerp(t.from.height, r.height, k)
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            scaleX = w / size.width; scaleY = h / size.height
            translationX = lerp(t.from.left, r.left, k); translationY = lerp(t.from.top, r.top, k)
            alpha = if (gone) 1 - v.value else 1f
            val c = lerp(t.radius, radius, k.coerceIn(0f, 1f))
            this.shape = GenericShape { s, _ -> addRoundRect(RoundRect(0f, 0f, s.width, s.height, CornerRadius(c / scaleX, c / scaleY))) }
            clip = true
            shadowElevation = 0f
        }) { if (t.draw != null) t.draw.invoke(Modifier.fillMaxSize()) else Cover(t.url, androidx.compose.ui.graphics.RectangleShape, Modifier.fillMaxSize(), 700, fade = false) }
    }
}
