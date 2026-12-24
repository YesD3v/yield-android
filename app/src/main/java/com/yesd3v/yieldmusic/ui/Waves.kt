// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.Heard
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.Spectrum
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Listens to what's really heard, once a frame for everything that moves with it, and only while something that does is on the screen. */
@Stable
object Pulse {
    private val spectrum = Spectrum()
    private val samples = FloatArray(2048)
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
        val live = Play.playing && Heard.read(samples)
        val raw = if (live) spectrum.of(samples, Heard.sampleRate.toDouble()) else null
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
        val on = Play.playing || Play.busy
        LaunchedEffect(on) {
            watchers++
            try {
                var go = true
                // (A song that's still loading has no sound yet: that's no reason to stop looking.)
                while (go) withFrameNanos { now -> if (now != last) { go = step(now) || on; frame++ } }
            } finally { watchers-- }
        }
    }
}

/** Home's visualizer: what's heard flows out of the Play button and fades out on its way across the page, as swinging lines, bars, or dots. The lows are on the left. */
@Composable
fun Flow(modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val style = Yield.set.homeVisual
    Pulse.Watch()
    val path = remember { Path() }
    Spacer(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        Pulse.frame
        val p = colors.p
        val (w, h, cy) = Triple(size.width, size.height, size.height / 2)
        val u1 = 1.dp.toPx()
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
                    drawRoundRect(p.accent.mix(p.text, u * 0.6f), Offset(8 * u1 + i * step, cy - t / 2), Size(4.6f * u1, t), CornerRadius(2.3f * u1))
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
                        drawCircle(p.accent.mix(p.text, u * 0.6f).fade(0.13f + 0.87f * on), (1.3f + 2.1f * on) * u1, Offset(12 * u1 + i * step, cy + j * step))
                    }
                }
            }
            else -> {
                val n = (w / (5 * u1)).toInt()
                for (k in 3 downTo 0) {
                    path.rewind()
                    for (i in 0..n) {
                        val x = i.toFloat() / n * w / u1
                        val u = i.toFloat() / n
                        val start = (x / 90f).coerceAtMost(1f)
                        val swing = sin(x / (46 + 17f * k) - turn * (2.1f - 0.25f * k) + k * 1.3f) * 0.74f + sin(x / (23 + 5f * k) - turn * 3.1f + k * 2f) * 0.26f
                        val y = cy + swing * h * 0.48f * at(u * 27 + k) * start * start * (3 - 2 * start) * (1 - 0.12f * k)
                        if (i == 0) path.moveTo(x * u1, y) else path.lineTo(x * u1, y)
                    }
                    drawPath(path, if (k == 0) p.accent else p.accent.mix(p.text, 0.22f * k).fade(0.62f - 0.15f * k), style = Stroke((if (k == 0) 3.2f else 2f) * u1, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // It comes out of the button, and is gone at the other side.
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, (10 * u1 / w) to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    })
}

private fun DrawScope.littleWave(c: Color, w: Float, h: Float, thick: Float, path: Path) {
    path.rewind()
    val n = 26
    for (i in 0..n) {
        val u = i.toFloat() / n
        val taper = max(sin(PI.toFloat() * u), 0f).pow(0.8f)
        var y = 0f
        for (k in 0 until 4) y += (0.18f + 0.82f * Pulse.band(k)) * Pulse.life * sin(2 * PI.toFloat() * (u * (1.1f + k * 0.9f)) + Pulse.phase * (1 + k * 0.55f) * 2) / 4 * 1.8f
        val at = Offset(center.x - w / 2 + u * w, center.y + y.coerceIn(-1f, 1f) * h / 2 * taper)
        if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
    }
    drawPath(path, c, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The playing song in a list: a small waveform, a few bars, or the speaker, as Settings, Appearance says. */
@Composable
fun PlayingMark(size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.accent }) {
    val colors = LocalColors.current
    val style = Yield.set.playingMark
    if (style != "speaker") Pulse.Watch()
    val path = remember { Path() }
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
            else -> { Pulse.frame; littleWave(c, s, s * 0.67f, s * 0.095f, path) }
        }
    })
}
