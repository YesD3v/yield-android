// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import com.yesd3v.yieldmusic.look.Pixels
import com.yesd3v.yieldmusic.look.hslInt
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Yield's own covers, for playlists without a picture: smooth sound waves in eight styles and any color, with the playlist's name on them.
 * Their address is "wave:style:hue|name" (a hue below 0 is grey).
 */
object Presets {
    const val STYLES = 8
    /** The colors to pick from. */
    val HUES = floatArrayOf(212f, 262f, 318f, 346f, 14f, 38f, 96f, 158f, 186f, -1f)

    /** The cover something without a picture gets by itself: always the same one, on every device. */
    fun forId(key: String, name: String): String {
        val n = sip(key.encodeToByteArray() + 0xFF.toByte())
        return "wave:${java.lang.Long.remainderUnsigned(n, STYLES.toLong())}:${num(HUES[java.lang.Long.remainderUnsigned(n ushr 8, HUES.size - 1L).toInt()])}|$name"
    }

    fun num(v: Float) = if (v == floor(v)) v.toInt().toString() else v.toString()

    class Parts(val style: Int, val hue: Float, val name: String)
    /** "wave:style:hue|name" in parts. */
    fun parts(url: String): Parts? {
        if (!url.startsWith("wave:")) return null
        val look = url.substring(5).substringBefore('|').split(':')
        return Parts((look.getOrNull(0)?.toIntOrNull() ?: return null) % STYLES, look.getOrNull(1)?.toFloatOrNull() ?: return null, url.substringAfter('|', ""))
    }

    /** SipHash-1-3, as the desktop app picks by. */
    private fun sip(d: ByteArray): Long {
        var v0 = 0x736f6d6570736575L; var v1 = 0x646f72616e646f6dL; var v2 = 0x6c7967656e657261L; var v3 = 0x7465646279746573L
        fun round() {
            v0 += v1; v1 = v1.rotateLeft(13); v1 = v1 xor v0; v0 = v0.rotateLeft(32)
            v2 += v3; v3 = v3.rotateLeft(16); v3 = v3 xor v2
            v0 += v3; v3 = v3.rotateLeft(21); v3 = v3 xor v0
            v2 += v1; v1 = v1.rotateLeft(17); v1 = v1 xor v2; v2 = v2.rotateLeft(32)
        }
        val whole = d.size / 8 * 8
        for (i in 0 until whole step 8) {
            var m = 0L
            for (k in 7 downTo 0) m = m shl 8 or (d[i + k].toLong() and 255)
            v3 = v3 xor m; round(); v0 = v0 xor m
        }
        var m = d.size.toLong() shl 56
        for (k in whole until d.size) m = m or ((d[k].toLong() and 255) shl 8 * (k - whole))
        v3 = v3 xor m; round(); v0 = v0 xor m
        v2 = v2 xor 0xff
        repeat(3) { round() }
        return v0 xor v1 xor v2 xor v3
    }

    // ---------------------------------------------------------------- the pictures

    private const val PI_ = PI.toFloat()
    private fun soft(from: Float, to: Float, v: Float): Float { val u = ((v - from) / (to - from)).coerceIn(0f, 1f); return u * u * (3 - 2 * u) }
    private fun mix(a: Float, b: Float, u: Float) = a + (b - a) * u
    private fun sq(v: Float) = v * v

    /** How bright a point is, and how far its color leans to one side or the other (in `o`). `e` is a pixel's width. */
    private fun light(style: Int, x: Float, y: Float, e: Float, o: FloatArray) {
        var l: Float
        var s: Float
        when (style) {
            0 -> { // Swell: waves behind waves, each lit at its crest.
                l = 0.30f - 0.26f * y; s = -0.7f
                for (i in 0 until 5) {
                    val f = i.toFloat()
                    val edge = 0.24f + 0.135f * f + 0.07f * sin(x * (4.2f + 0.7f * f) + f * 1.9f) + 0.022f * sin(x * (9 + f) + f * 3.1f)
                    val on = soft(edge - e, edge + e, y)
                    val deep = ((y - edge) / 0.30f).coerceIn(0f, 1f)
                    l = mix(l, (0.98f - 0.12f * f) * (1 - deep).pow(1.7f) + 0.07f, on)
                    s = mix(s, -0.5f + 0.35f * f, on)
                }
            }
            1 -> { // Strands: thin lines swinging through each other.
                l = 0.07f + 0.10f * max(1 - sqrt(sq(x - 0.5f) + sq(y - 0.42f)) * 1.6f, 0f)
                val wide = max(e, 0.0032f)
                val room = max(sin(PI_ * x), 0f).pow(0.9f)
                for (k in 0 until 20) {
                    val f = k / 19f
                    val at = 0.42f + 0.30f * room * (sin(x * 5.2f + f * 2.3f) * 0.72f + sin(x * 9 - f * 3.2f) * 0.28f) * (0.25f + 0.75f * f)
                    val d = abs(y - at)
                    if (d < 0.12f) l += 0.42f * exp(-sq(d / wide)) + 0.035f * exp(-sq(d / 0.03f))
                }
                l = min(l, 1f); s = x * 2 - 1
            }
            2 -> { // Ripples: two of them, meeting.
                val a = sqrt(sq(x - 0.28f) + sq(y - 0.30f)); val b = sqrt(sq(x - 0.92f) + sq(y - 0.12f))
                val v = 0.5f + 0.27f * sin(a * 44) * (1 - 0.5f * a) + 0.23f * sin(b * 44) * (1 - 0.5f * b)
                l = v.coerceIn(0f, 1f).pow(1.7f) * (1.05f - 0.75f * a) + 0.05f; s = (a - b) * 1.4f
            }
            3 -> { // Pulse: a song's bars.
                val n = 13f
                val i = floor(x * n)
                val mid = (i + 0.5f) / n
                val tall = 0.045f + 0.30f * sin(PI_ * mid).pow(0.8f) * (0.35f + 0.65f * abs(sin(i * 1.9f) * cos(i * 0.77f + 1)))
                val r = 0.30f / n
                val dx = abs(x - mid); val dy = max(abs(y - 0.40f) - tall + r, 0f)
                val d = sqrt(dx * dx + dy * dy) - r
                val on = soft(e, -e, d)
                val inside = 0.98f - 0.5f * ((y - 0.40f + tall) / (2 * tall)).coerceIn(0f, 1f)
                l = mix(0.07f + 0.22f * exp(-max(d, 0f) * 26), inside, on); s = (y - 0.4f) * 2.4f
            }
            4 -> { // Ridges: lines one in front of the other, high in the middle.
                val n = 21
                val wide = max(e, 0.0035f)
                l = 0.05f; s = -1f
                for (i in n - 1 downTo 0) {
                    val f = i.toFloat()
                    val hump = exp(-sq((x - 0.5f - 0.10f * sin(f * 1.3f)) / 0.17f))
                    val rough = 0.55f + 0.45f * (sin(x * 23 + f * 2.1f) * cos(x * 11 - f * 1.7f))
                    val at = 0.16f + 0.034f * f - hump * max(rough, 0.05f) * 0.135f - 0.004f * sin(x * 40 + f * 5)
                    if (y > at - 2 * wide) {
                        val line = exp(-sq((y - at) / wide))
                        val under = 0.13f * (1 - ((y - at) / 0.05f).coerceIn(0f, 1f))
                        l = 0.04f + under + (0.45f + 0.5f * hump) * line; s = f / n * 2 - 1
                        break
                    }
                }
            }
            5 -> { // Silk: folds of light.
                val a = sin(x * 3.1f + 1.7f * sin(y * 2.3f + 0.6f))
                val b = sin(y * 3.6f + 1.9f * a + x * 1.7f)
                val fold = 0.5f + 0.5f * sin(4.2f * b + 2.4f * a + 3 * (x + y))
                l = 0.05f + 0.85f * fold.pow(2.1f); s = a
            }
            6 -> { // Halo: a ring that sings.
                val dx = x - 0.5f; val dy = y - 0.41f
                val r = sqrt(dx * dx + dy * dy); val turn = atan2(dy, dx)
                val wide = max(e, 0.0034f)
                l = 0.05f + 0.30f * exp(-sq((r - 0.25f) / 0.10f))
                if (r in 0.1f..0.4f) for (k in 0 until 12) {
                    val f = k / 11f
                    val at = 0.245f + 0.012f * (f - 0.5f) + (0.012f + 0.05f * f) * sin(turn * 5 + f * 2.6f) + 0.022f * sin(turn * 3 - f * 3)
                    l += 0.50f * exp(-sq((r - at) / wide))
                }
                l = min(l, 1f); s = dy / max(r, 0.01f) * 0.9f
            }
            else -> { // Dusk: a sun over a calm sea.
                val dx = x - 0.5f; val sky = 0.56f
                val r = sqrt(dx * dx + sq(y - 0.40f))
                if (y < sky) {
                    val sun = soft(0.235f + e, 0.235f - e, r)
                    l = mix(0.10f + 0.24f * sq(y / sky) + 0.28f * exp(-max(r - 0.235f, 0f) * 9), 0.98f - 0.42f * ((y - 0.165f) / 0.4f).coerceIn(0f, 1f), sun); s = mix(-0.9f, 0.7f * (y / sky), max(sun, 0.3f))
                } else {
                    val deep = (y - sky) / (1 - sky)
                    val wave = sin(sqrt(deep + 0.05f) * 62 + sin(x * 9 + deep * 5) * 1.1f)
                    val wide = 0.20f * (1 - 0.45f * deep) + 0.05f * wave
                    val on = soft(wide + 0.03f, wide - 0.03f, abs(dx)) * soft(-0.25f, 0.35f, wave) * (1 - 0.75f * deep)
                    l = 0.09f + 0.05f * max(wave, 0f) * (1 - deep) + 0.72f * on; s = 0.5f - deep
                }
            }
        }
        o[0] = l; o[1] = s
    }

    /** One of them, `size` pixels wide: smooth, or in dots like the mixes. */
    fun paint(style: Int, hue: Float, dotted: Boolean, size: Int): Pixels {
        val o = FloatArray(2)
        if (dotted) return Covers.dotted(hue, size) { x, y -> light(style, x, y, 0.014f, o); o[0] }
        val n = max(size, 64)
        val e = 1f / n
        val grey = hue < 0
        // The colors along the way, so a pixel only looks its own up.
        val shades = IntArray(33 * 256) { i ->
            val lean = (i / 256) / 16f - 1; val l = (i % 256) / 255f
            hslInt((max(hue, 0f) + 30 * lean + 360) % 360, if (grey) 0f else 0.62f + 0.22f * l, 0.045f + (if (grey) 0.80f else 0.70f) * l)
        }
        val data = IntArray(n * n)
        for (j in 0 until n) {
            val y = (j + 0.5f) * e
            // It's darker where the name stands.
            val dim = 1 - 0.7f * soft(0.44f, 0.95f, y)
            for (i in 0 until n) {
                light(style, (i + 0.5f) * e, y, e, o)
                data[j * n + i] = shades[Math.round((o[1].coerceIn(-1f, 1f) + 1) * 16) * 256 + ((o[0] * dim).coerceIn(0f, 1f) * 255).toInt()]
            }
        }
        return Pixels(data, n, n)
    }
}
