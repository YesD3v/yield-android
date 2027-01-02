// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.Heard
import com.yesd3v.yieldmusic.play.Spectrum
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Listens to what's really heard, once a frame for everything that moves with it, and only while something that does is on the screen. */
@Stable
object Pulse {
    private val spectrum = Spectrum()
    private val samples = FloatArray(2048)
    private val farRaw = FloatArray(32)
    /** Goes up with every frame: what draws with it is drawn again. */
    var frame by mutableLongStateOf(0L)
        private set
    private var last = 0L
    private var watchers = 0

    // For Home's visualizer: 32 bands, how loud each has been lately, and the beat.
    val level = FloatArray(32)
    private val loud = FloatArray(32)
    private var floor = 0f
    var beat = 0f
        private set
    private var still = 9f
    var turn = 0f
        private set
    // For the small marks: 4 bands.
    private val low = FloatArray(4)
    private val top = FloatArray(4)
    var life = 0f
        private set
    var phase = 0f
        private set
    private val GROUPS = intArrayOf(0, 3, 8, 16, 32)

    fun reach(b: Float): Float {
        val i = b.toInt().coerceIn(0, 31)
        val j = min(i + 1, 31)
        val a = level[i] / max(loud[i], 0.01f)
        val c = level[j] / max(loud[j], 0.01f)
        return (0.06f + 0.94f * max(a + (c - a) * (b - b.toInt()), 0f).pow(1.6f)).coerceIn(0f, 1f)
    }
    /** How strong each part of the sound is now, from the lows up (0..1). */
    fun band(i: Int) = (low[i] / max(top[i], 0.02f)).coerceIn(0f, 1f).pow(1.3f) * life

    private fun step(now: Long): Boolean {
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0.001f, 0.1f)
        last = now
        // (What another device plays isn't heard here. It moves gently, so it's seen that something's on.)
        val far = Stage.far && Stage.playing
        val live = far || Stage.playing && Heard.read(samples)
        val raw = if (far) {
            val t = (now / 1e9 % 1000).toFloat()
            for (b in 0 until 32) farRaw[b] = (0.5f * exp(-b / 14f) + 0.12f) * (1 + 0.5f * sin(t * (1.9f + 0.23f * b) + b * 1.7f))
            farRaw
        } else if (live) spectrum.of(samples, Heard.sampleRate.toDouble()) else null
        var bass = 0f
        for (b in 0 until 32) {
            val r = raw?.get(b) ?: 0f
            level[b] += (r - level[b]) * (1 - exp(-dt * if (r > level[b]) 30 else 7))
            loud[b] = max(max(level[b], 0.08f), loud[b] * exp(-dt * 0.35f))
            if (b < 6) bass += level[b] / 6
        }
        floor += (bass - floor) * (1 - exp(-dt * 1.5f))
        val hit = if (live) ((bass - floor) * 4.2f).coerceIn(0f, 1f) else 0f
        beat += (hit - beat) * (1 - exp(-dt * if (hit > beat) 40f else 7.5f))
        still = if (live) 0f else still + dt
        if (still < 1.6f) turn = (turn + dt * (0.9f + 2.6f * beat)) % 1000f
        for (g in 0 until 4) {
            var r = 0f
            if (raw != null) for (i in GROUPS[g] until GROUPS[g + 1]) r += raw[i]
            r /= GROUPS[g + 1] - GROUPS[g]
            low[g] += (r - low[g]) * (1 - exp(-dt * if (r > low[g]) 26 else 6))
            top[g] = max(max(low[g], 0.05f), top[g] * exp(-dt * 0.4f))
        }
        life += ((if (live) 1f else 0f) - life) * (1 - exp(-dt * if (live) 6 else 3))
        if (life < 0.004f && !live) life = 0f
        phase = (phase + dt * (2.4f + 3 * band(1)) * life) % 1000f
        return live || still < 1.6f || life > 0
    }

    fun state() = "watchers $watchers, level ${level.average()}, loudest ${loud.average()}, beat $beat"

    /** Runs while somebody watches and something moves. */
    @Composable
    fun Watch() {
        val awake by rememberResumed()
        val on = Stage.playing || Stage.busy
        val need = awake && on && !Stage.far
        DisposableEffect(need) {
            if (need) Heard.demand(+1)
            onDispose { if (need) Heard.demand(-1) }
        }
        LaunchedEffect(on, awake) {
            if (!awake) return@LaunchedEffect
            watchers++
            try {
                var go = true
                // (A song that's still loading has no sound yet: that's no reason to stop looking.)
                while (go) withFrameNanos { now -> if (now != last) { go = step(now) || on; frame++ } }
            } finally { watchers-- }
        }
    }
}

/**
 * A line that takes another course on every frame, as a thin mesh with soft edges. (As a path, each new course would leave a picture of its own
 * in the graphics memory: a thousand of them within seconds.)
 */
private class Ribbon(private val n: Int) {
    private val at = FloatArray((n + 1) * 2)
    private val xy = FloatArray((n + 1) * 8)
    private val ink = IntArray((n + 1) * 4)
    private val order = ShortArray(n * 18)
    private val path = Path()
    private val paint = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }

    init {
        var k = 0
        for (i in 0 until n) for (j in 0..2) { val a = i * 4 + j; for (v in intArrayOf(a, a + 1, a + 4, a + 1, a + 5, a + 4)) order[k++] = v.toShort() }
    }

    fun put(i: Int, x: Float, y: Float) { at[i * 2] = x; at[i * 2 + 1] = y }

    /** The color of this point; `seen`: how much of it is to be seen there (0..1). */
    fun shade(i: Int, c: Color, seen: Float) {
        val clear = c.copy(alpha = 0f).toArgb()
        val full = c.copy(alpha = c.alpha * seen).toArgb()
        ink[i * 4] = clear; ink[i * 4 + 1] = full; ink[i * 4 + 2] = full; ink[i * 4 + 3] = clear
    }
    /** `brush`, `c`: the same, for the way without a mesh. */
    fun draw(d: DrawScope, thick: Float, brush: Brush?, c: Color = Color.White) {
        // Before Android 10 there's no drawing of meshes.
        if (Build.VERSION.SDK_INT < 29) {
            path.rewind()
            for (i in 0..n) if (i == 0) path.moveTo(at[0], at[1]) else path.lineTo(at[i * 2], at[i * 2 + 1])
            val s = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
            return with(d) { if (brush != null) drawPath(path, brush, style = s) else drawPath(path, c, style = s) }
        }
        // (No pairs and the like here: this is done for hundreds of points, on every frame.)
        val inner = (thick / 2 - 0.5f).coerceAtLeast(0f)
        val outer = thick / 2 + 0.5f
        for (i in 0..n) {
            val a = max(i - 1, 0) * 2
            val b = min(i + 1, n) * 2
            val dx = at[b] - at[a]
            val dy = at[b + 1] - at[a + 1]
            val l = hypot(dx, dy).coerceAtLeast(0.001f)
            val nx = -dy / l
            val ny = dx / l
            val x = at[i * 2]
            val y = at[i * 2 + 1]
            val k = i * 8
            xy[k] = x - nx * outer; xy[k + 1] = y - ny * outer
            xy[k + 2] = x - nx * inner; xy[k + 3] = y - ny * inner
            xy[k + 4] = x + nx * inner; xy[k + 5] = y + ny * inner
            xy[k + 6] = x + nx * outer; xy[k + 7] = y + ny * outer
        }
        d.drawContext.canvas.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, xy.size, xy, 0, null, 0, ink, 0, order, 0, order.size, paint)
    }
}

/** Home's visualizer: what's heard flows out of the Play button and fades out on its way across the page, as swinging lines, bars, or dots. The lows are on the left. */
@Composable
fun Flow(modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val style = Yield.set.homeVisual
    // (Under the open player nobody sees it.)
    val seen by remember { derivedStateOf { Sheet.v.value < 1f && !Yield.full } }
    if (seen) Pulse.Watch()
    val lines = remember(style) { if (style == "bars" || style == "dots") null else arrayOfNulls<Ribbon>(4) to IntArray(1) }
    Spacer(modifier.drawBehind {
        Pulse.frame
        val p = colors.p
        val (w, h, cy) = Triple(size.width, size.height, size.height / 2)
        val u1 = 1.dp.toPx()
        // It comes out of the button, and is gone at the other side.
        fun seen(u: Float) = min(u * w / (10 * u1), if (u < 0.55f) 1f else (1 - u) / 0.45f).coerceIn(0f, 1f)
        // Between the bands around it, so nothing jumps from one to the next.
        fun at(b: Float) = (Pulse.reach(max(b - 1, 0f)) + 2 * Pulse.reach(b) + Pulse.reach(b + 1)) / 4
        val turn = Pulse.turn
        when (style) {
            "bars" -> {
                val step = 9 * u1
                val n = (w / step).toInt()
                for (i in 0 until n) {
                    val u = i.toFloat() / n
                    val v = at(u * 29) * (0.72f + 0.28f * sin(i * 1.9f + turn * 2))
                    val t = max(h * 0.92f * v, 4 * u1)
                    drawRoundRect(p.accent.mix(p.text, u * 0.6f).fade(seen((8 * u1 + i * step) / w)), Offset(8 * u1 + i * step, cy - t / 2), Size(4.6f * u1, t), CornerRadius(2.3f * u1))
                }
            }
            "dots" -> {
                val step = 11 * u1
                val n = (w / step).toInt()
                val rows = 4
                for (i in 0 until n) {
                    val u = i.toFloat() / n
                    val v = at(u * 29) * (0.75f + 0.25f * sin(i * 1.3f - turn * 2)) * (rows + 0.6f)
                    for (j in -rows..rows) {
                        val on = (v - kotlin.math.abs(j) + 0.6f).coerceIn(0f, 1f)
                        drawCircle(p.accent.mix(p.text, u * 0.6f).fade((0.13f + 0.87f * on) * seen((12 * u1 + i * step) / w)), (1.3f + 2.1f * on) * u1, Offset(12 * u1 + i * step, cy + j * step))
                    }
                }
            }
            else -> {
                val lines = lines ?: return@drawBehind
                val n = (w / (3 * u1)).toInt().coerceIn(8, 400)
                if (lines.second[0] != n) { lines.second[0] = n; for (k in 0..3) lines.first[k] = Ribbon(n) }
                for (k in 3 downTo 0) {
                    val line = lines.first[k]!!
                    for (i in 0..n) {
                        val x = i.toFloat() / n * w / u1
                        val u = i.toFloat() / n
                        val start = (x / 90f).coerceAtMost(1f)
                        val swing = sin(x / (46 + 17f * k) - turn * (2.1f - 0.25f * k) + k * 1.3f) * 0.74f + sin(x / (23 + 5f * k) - turn * 3.1f + k * 2f) * 0.26f
                        line.put(i, x * u1, cy + swing * h * 0.48f * at(u * 27 + k) * start * start * (3 - 2 * start) * (1 - 0.12f * k))
                    }
                    val c = if (k == 0) p.accent else p.accent.mix(p.text, 0.22f * k).fade(0.62f - 0.15f * k)
                    for (i in 0..n) line.shade(i, c, seen(i.toFloat() / n))
                    line.draw(this, (if (k == 0) 3.2f else 2f) * u1, if (Build.VERSION.SDK_INT < 29) Brush.horizontalGradient(0f to c.copy(alpha = 0f), 10 * u1 / w to c, 0.55f to c, 1f to c.copy(alpha = 0f)) else null)
                }
            }
        }
    })
}

private fun DrawScope.littleWave(c: Color, w: Float, h: Float, thick: Float, line: Ribbon) {
    for (i in 0..LITTLE) {
        val u = i.toFloat() / LITTLE
        val taper = max(sin(PI.toFloat() * u), 0f).pow(0.8f)
        var y = 0f
        for (k in 0 until 4) y += (0.18f + 0.82f * Pulse.band(k)) * Pulse.life * sin(2 * PI.toFloat() * (u * (1.1f + k * 0.9f)) + Pulse.phase * (1 + k * 0.55f) * 2) / 4 * 1.8f
        line.put(i, center.x - w / 2 + u * w, center.y + y.coerceIn(-1f, 1f) * h / 2 * taper)
        line.shade(i, c, 1f)
    }
    line.draw(this, thick, null, c)
    if (Build.VERSION.SDK_INT >= 29) for (x in floatArrayOf(-w / 2, w / 2)) drawCircle(c, thick / 2, Offset(center.x + x, center.y))
}
private const val LITTLE = 26

/** The playing song in a list: a small waveform, a few bars, or the speaker, as Settings, Appearance says. */
@Composable
fun PlayingMark(size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.accent }) {
    val colors = LocalColors.current
    val style = Yield.set.playingMark
    val seen by remember { derivedStateOf { Sheet.v.value < 1f && !Yield.full } }
    if (style != "speaker" && seen) Pulse.Watch()
    val line = remember(style) { if (style == "speaker" || style == "bars") null else Ribbon(LITTLE) }
    Spacer(modifier.size(size).drawBehind {
        val c = ink(colors.p)
        val s = this.size.minDimension
        when (style) {
            "speaker" -> icon(Icons.VOLUME, center, s * 0.9f, c)
            "bars" -> {
                Pulse.frame
                val (bw, gap) = s * 0.145f to s * 0.11f
                val x0 = center.x - (4 * bw + 3 * gap) / 2
                for (i in 0 until 4) {
                    // A little of its own movement too, so they never stand in a row.
                    val own = 0.5f + 0.5f * sin(Pulse.phase * (1.3f + i * 0.7f) + i)
                    val v = (0.22f + 0.78f * (0.75f * Pulse.band(i) + 0.25f * own * Pulse.life)).coerceIn(0.22f, 1f)
                    val h = max(s * 0.84f * v, bw)
                    drawRoundRect(c, Offset(x0 + i * (bw + gap), center.y - h / 2), Size(bw, h), CornerRadius(bw / 2))
                }
            }
            else -> line?.let { Pulse.frame; littleWave(c, s, s * 0.67f, s * 0.095f, it) }
        }
    })
}
