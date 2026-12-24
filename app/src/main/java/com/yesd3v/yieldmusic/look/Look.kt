// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.look

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** From 0xAARRGGBB. */
fun hex(v: Long) = Color(v.toInt())
fun Color.fade(by: Float) = copy(alpha = alpha * by)
/** Straight from one to the other, part by part. */
fun Color.mix(to: Color, t: Float): Color {
    fun m(a: Float, b: Float) = (a + (b - a) * t).coerceIn(0f, 1f)
    return Color(m(red, to.red), m(green, to.green), m(blue, to.blue), m(alpha, to.alpha))
}

/** The two looks, each dark or light. Liquid glass: see-through panels over the cover's own colors. Halftone: flat, with one accent color. */
@Immutable
data class Palette(
    val glass: Boolean, val light: Boolean, val accent: Color, val accentHover: Color, val play: Color, val window: Color, val text: Color, val subtle: Color, val faint: Color,
    val inactive: Color, val ghost: Color, val warn: Color, val error: Color, val onAccent: Color, val panel: Color, val main: Color, val bar: Color, val raised: Color, val hover: Color,
    val selected: Color, val chip: Color, val divider: Color, val rail: Color, val knob: Color, val switch: Color, val scroll: Color, val sheet: Color, val menu: Color, val floor: Color,
    val toast: Color, val card: Color, val group: Color, val tab: Color,
) {
    /** The edge of a pane: lit from the top in glass, hardly there in Halftone. */
    val edge: List<Pair<Float, Color>> get() = when {
        glass && !light -> listOf(0f to hex(0x38FFFFFF), 0.35f to hex(0x0FFFFFFF), 1f to hex(0x0AFFFFFF))
        glass -> listOf(0f to hex(0xD9FFFFFF), 1f to hex(0x59FFFFFF))
        light -> listOf(0f to hex(0x12000000), 1f to hex(0x12000000))
        else -> emptyList()
    }

    /** Liked Songs' tile. */
    val liked: List<Color> get() = when {
        glass && !light -> listOf(hex(0x99FFFFFF), hex(0x2BFFFFFF))
        glass -> listOf(hex(0xFF8A8A96), hex(0xFF4A4A55))
        light -> listOf(accent.mix(Color.White, 0.3f), accent.mix(Color.Black, 0.25f))
        else -> listOf(accent.mix(Color.Black, 0.25f), accent.mix(Color.Black, 0.8f))
    }

    /** What a quiet button's words and lines are drawn in. */
    val line get() = if (glass) text.copy(alpha = 0.16f) else accent.copy(alpha = 0.34f)
}

fun palette(halftone: Boolean, light: Boolean, chosen: Color): Palette {
    fun pick(glassDark: Long, glassLight: Long, flatDark: Long, flatLight: Long) = hex(if (halftone) if (light) flatLight else flatDark else if (light) glassLight else glassDark)
    val accent = if (halftone) chosen else if (light) hex(0xFF17171B) else Color.White
    val toward = if (light) Color.Black else Color.White
    return Palette(
        glass = !halftone, light = light, accent = accent,
        accentHover = if (halftone) accent.mix(toward, if (light) 0.22f else 0.35f) else accent.copy(alpha = if (light) 0.84f else 0.9f),
        play = if (halftone || light) accent else accent.copy(alpha = 0.95f),
        window = pick(0xFF0A0A0C, 0xFFF1F1F4, 0xFF070807, 0xFFEDEEEA),
        text = pick(0xFFF2F2F5, 0xFF17171B, 0xFFF2F2F5, 0xFF171816),
        subtle = pick(0xB3FFFFFF, 0xA6000000, 0x9EFFFFFF, 0x9E000000),
        faint = pick(0x80FFFFFF, 0x78000000, 0x70FFFFFF, 0x75000000),
        inactive = pick(0x73FFFFFF, 0x80000000, 0x8CFFFFFF, 0x80000000),
        ghost = pick(0x1FFFFFFF, 0x17000000, 0x12FFFFFF, 0x12000000),
        warn = pick(0xFFFFC46B, 0xFF9C5B00, 0xFFFFC46B, 0xFF9C5B00),
        error = pick(0xFFFF9A8A, 0xFFC5221F, 0xFFFF9A8A, 0xFFC5221F),
        onAccent = pick(0xFF0A0A0C, 0xFFFFFFFF, 0xFF0A0A0C, 0xFFFFFFFF),
        panel = pick(0x4D06070C, 0x70FFFFFF, 0xFF0D0E0D, 0xFFF7F8F5),
        main = pick(0x2606070C, 0x57FFFFFF, 0xFF0C0D0C, 0xFFFBFBF9),
        bar = pick(0x5906070C, 0x80FFFFFF, 0xFF0D0E0D, 0xFFF7F8F5),
        raised = pick(0x17FFFFFF, 0x14000000, 0x17FFFFFF, 0x12000000),
        hover = pick(0x29FFFFFF, 0x1C000000, 0x26FFFFFF, 0x19000000),
        selected = if (halftone) accent.copy(alpha = if (light) 0.15f else 0.19f) else pick(0x38FFFFFF, 0x24000000, 0, 0),
        chip = pick(0x17FFFFFF, 0x80FFFFFF, 0x1AFFFFFF, 0x10000000),
        divider = pick(0x1AFFFFFF, 0x17000000, 0x14FFFFFF, 0x14000000),
        rail = pick(0x5AFFFFFF, 0x2E000000, 0x5AFFFFFF, 0x2B000000),
        knob = pick(0xFFFFFFFF, 0xFF17171B, 0xFFFFFFFF, 0xFF171816),
        switch = pick(0x33FFFFFF, 0x2E000000, 0x33FFFFFF, 0x2B000000),
        scroll = pick(0x2EFFFFFF, 0x33000000, 0x2EFFFFFF, 0x33000000),
        sheet = pick(0x80141418, 0xB0F7F7FA, 0xFF131413, 0xFFF4F5F2),
        menu = pick(0x8C16161C, 0xB8F9F9FB, 0xFF1A1B1A, 0xFFFDFDFB),
        floor = pick(0xFF131317, 0xFFF6F6F9, 0xFF131317, 0xFFF4F5F2),
        toast = pick(0x99101016, 0xF2FFFFFF, 0xFF1C1D1C, 0xFFFFFFFF),
        card = pick(0x17FFFFFF, 0x8CFFFFFF, 0xFF1C1D1C, 0xFFFFFFFF),
        group = pick(0x17FFFFFF, 0x0E000000, 0x0AFFFFFF, 0x0B000000),
        tab = pick(0x38FFFFFF, 0xD9FFFFFF, 0x21FFFFFF, 0xFFFFFFFF),
    )
}

// ---------------------------------------------------------------- hue, saturation, lightness

/** Hue in degrees, the others 0..1. */
fun hslOf(r: Float, g: Float, b: Float, out: FloatArray = FloatArray(3)): FloatArray {
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val l = (hi + lo) / 2
    val d = hi - lo
    out[2] = l
    if (d <= 0f) { out[0] = 0f; out[1] = 0f; return out }
    out[1] = if (l > 0.5f) d / (2 - hi - lo) else d / (hi + lo)
    out[0] = 60 * (if (hi == r) (g - b) / d + (if (g < b) 6 else 0) else if (hi == g) (b - r) / d + 2 else (r - g) / d + 4)
    return out
}
fun hslOf(c: Color) = hslOf(c.red, c.green, c.blue)

private fun part(n: Float, h: Float, a: Float, l: Float): Float {
    val k = ((n + h / 30) % 12 + 12) % 12
    return l - a * min(k - 3, 9 - k).coerceIn(-1f, 1f)
}
/** As 0xFFRRGGBB. */
fun hslInt(h: Float, s: Float, l: Float): Int {
    val a = s * min(l, 1 - l)
    fun b(v: Float) = (v * 255f).toInt().coerceIn(0, 255)
    return 0xFF shl 24 or (b(part(0f, h, a, l)) shl 16) or (b(part(8f, h, a, l)) shl 8) or b(part(4f, h, a, l))
}
fun hsl(h: Float, s: Float, l: Float): Color {
    val a = s * min(l, 1 - l)
    return Color(part(0f, h, a, l).coerceIn(0f, 1f), part(8f, h, a, l).coerceIn(0f, 1f), part(4f, h, a, l).coerceIn(0f, 1f))
}

/** Hue in degrees, strength and brightness 0..1. */
fun hsvOf(c: Color): FloatArray {
    val hi = max(c.red, max(c.green, c.blue))
    val span = hi - min(c.red, min(c.green, c.blue))
    val hue = if (span <= 0) 0f else if (hi == c.red) (c.green - c.blue) / span + 6 else if (hi == c.green) (c.blue - c.red) / span + 2 else (c.red - c.green) / span + 4
    return floatArrayOf(hue * 60 % 360, if (hi > 0) span / hi else 0f, hi)
}
fun hsv(h: Float, s: Float, v: Float): Color {
    fun p(n: Float): Float { val k = (n + h / 60) % 6; return (v - v * s * min(k, 4 - k).coerceIn(0f, 1f)).coerceIn(0f, 1f) }
    return Color(p(5f), p(3f), p(1f))
}

fun colorOf(s: String): Color? = s.trim().trimStart('#').takeIf { it.length == 6 }?.toLongOrNull(16)?.let { hex(0xFF000000 or it) }
fun hexOf(c: Color): String = "#%02X%02X%02X".format(Math.round(c.red * 255), Math.round(c.green * 255), Math.round(c.blue * 255))

/** A picture's dominant color, and how much it dominates (0..1). */
@Immutable
data class Main(val color: Color, val much: Float)

/**
 * A cover's main color as an accent: light enough to read on black (or deep enough on white), soft, not neon. The less a cover is about
 * color, the closer it gets to the soft white (or ink) of a black and white one.
 */
fun accentFromCover(main: Main?, light: Boolean): Color {
    val plain = hex(if (light) 0xFF2C2D2B else 0xFFECECE8)
    if (main == null) return plain
    val (h, s) = hslOf(main.color)
    val full = if (light) hsl(h, (s * 1.15f).coerceIn(0.45f, 0.8f), if (h > 40 && h < 190) 0.29f else 0.4f) else hsl(h, (s * 1.2f).coerceIn(0.45f, 0.88f), 0.81f)
    return plain.mix(full, main.much)
}

/** The hue covers are drawn in to go along with a picture. Below 0 is grey, for a black and white one. */
fun hueOf(main: Main?): Float = if (main != null && main.much > 0.3f) Math.round(hslOf(main.color)[0]).toFloat() else -1f

/** A picked color, unless it can't be read on this ground. */
fun accentFromChoice(c: Color, light: Boolean): Color {
    val (h, s, l) = hslOf(c)
    if (!light) return if (l >= 0.62f) c else hsl(h, s, 0.62f)
    val deepest = if (h > 40 && h < 190) 0.3f else 0.42f
    return if (l <= deepest) c else if (s < 0.12f) hex(0xFF3A3B39) else hsl(h, s.coerceIn(0.4f, 0.82f), deepest)
}

// ---------------------------------------------------------------- what a cover gives the background

/** Pixels as 0xAARRGGBB. */
class Pixels(val data: IntArray, val w: Int, val h: Int) {
    fun r(i: Int) = (data[i] shr 16 and 255) / 255f
    fun g(i: Int) = (data[i] shr 8 and 255) / 255f
    fun b(i: Int) = (data[i] and 255) / 255f
}

/** What a cover gives the page behind the music. */
class Mood(
    /** Tiny and blurred: stretched over the screen it reads as a blur. */
    val blur: Pixels, val a: Color, val b: Color, val c: Color, val main: Main?,
    /** How bright it is where buttons (at its top) and a name (at its lower end) stand on it, 0..1. */
    val top: Float = 0f, val low: Float = 0f,
    /** How much of it is so bright that white words get lost on it, 0..1. */
    val glare: Float = 0f,
) {
    val hue get() = hueOf(main)
}

fun soft(x: Float, a: Float, b: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

/** The average, more vivid, and dark enough for white words on it. Covers without much color stay neutral. */
private fun tune(sum: FloatArray, much: Float): Color {
    val (r, g, b) = Triple(sum[0] / sum[3], sum[1] / sum[3], sum[2] / sum[3])
    val (h, s, l) = hslOf(r, g, b)
    val tint = ((max(r, max(g, b)) - min(r, min(g, b)) - 0.03f) / 0.12f).coerceIn(0f, 1f)
    // (A plain cover with a little color on it stays plain.)
    return hsl(h, min(s * 1.65f * tint, 1f) * (0.12f + 0.88f * much), l.coerceIn(0.10f + 0.16f * tint, 0.48f))
}

/**
 * It's the range of hues that fills most of the picture, set against everything white and grey around it: Yeezus is a white cover, whatever
 * the red on it and the shimmer of its disc. (What's black hardly counts: on a black cover the little there is to see gives it its color.)
 * null if it's black and white.
 */
fun mainColor(p: Pixels): Main? {
    val bins = Array(36) { FloatArray(6) }
    val n = p.w * p.h
    var plain = 0f
    val t = FloatArray(3)
    for (i in 0 until n) {
        val (r, g, b) = Triple(p.r(i), p.g(i), p.b(i))
        val chroma = max(r, max(g, b)) - min(r, min(g, b))
        val on = soft(chroma, 0.05f, 0.17f)
        plain += (1 - on) * (0.299f * r + 0.587f * g + 0.114f * b).pow(1.5f)
        if (on > 0) {
            // How much it fills picks the hue (vivid counts a little more); its most vivid parts say how it looks.
            val w = on * chroma * chroma
            val bin = bins[(hslOf(r, g, b, t)[0] / 10).toInt() % 36]
            bin[0] += r * w; bin[1] += g * w; bin[2] += b * w; bin[3] += w; bin[4] += on * (0.2f + 0.8f * chroma); bin[5] += on
        }
    }
    fun around(k: Int, reach: Int, c: Int): Float { var s = 0f; for (d in 36 - reach..36 + reach) s += bins[(k + d) % 36][c]; return s }
    val best = (0 until 36).maxBy { around(it, 1, 4) }
    val (total, fills) = around(best, 1, 3) to around(best, 2, 5)
    if (fills / n <= 0.004f || total <= 0) return null
    return Main(Color(around(best, 1, 0) / total, around(best, 1, 1) / total, around(best, 1, 2) / total), soft(fills / (fills + plain), 0.3f, 0.62f))
}

/** Brightness of each pixel, with the contrast stretched (0..1). */
fun greys(p: Pixels): FloatArray {
    val lum = FloatArray(p.w * p.h) { 0.299f * p.r(it) + 0.587f * p.g(it) + 0.114f * p.b(it) }
    val sorted = lum.sortedArray()
    val (lo, hi) = sorted[sorted.size * 3 / 100] to sorted[sorted.size * 97 / 100]
    if (hi - lo >= 0.05f) for (i in lum.indices) lum[i] = ((lum[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
    return lum
}

fun mood(p: Pixels): Mood {
    val main = mainColor(p)
    val much = main?.much ?: 0f
    val (a, b, all) = Triple(FloatArray(4), FloatArray(4), FloatArray(4))
    for (y in 0 until p.h) for (x in 0 until p.w) {
        val i = y * p.w + x
        val (r, g, bl) = Triple(p.r(i), p.g(i), p.b(i))
        val chroma = max(r, max(g, bl)) - min(r, min(g, bl))
        val weight = 0.15f + chroma * chroma * (0.1f + 0.9f * much) // (a little color on a plain cover doesn't tint it all)
        val half = if (x * p.h + y * p.w < p.w * p.h) a else b
        for (s in arrayOf(half, all)) { s[0] += r * weight; s[1] += g * weight; s[2] += bl * weight; s[3] += weight }
    }
    val d = p.data.copyOf()
    repeat(3) { for (sideways in booleanArrayOf(true, false)) boxBlur(d, p.w, p.h, sideways) }
    val soft = Pixels(d, p.w, p.h)
    val light = FloatArray(p.w * p.h) { 0.299f * soft.r(it) + 0.587f * soft.g(it) + 0.114f * soft.b(it) }.sortedArray()
    val glare = soft(light[light.size * 4 / 5], 0.56f, 0.88f)
    fun bright(from: Float, to: Float): Float { val rows = (p.h * from).toInt() * p.w until (p.h * to).toInt() * p.w; return rows.sumOf { (0.299f * p.r(it) + 0.587f * p.g(it) + 0.114f * p.b(it)).toDouble() }.toFloat() / rows.count().coerceAtLeast(1) }
    return Mood(Pixels(d, p.w, p.h), tune(a, much), tune(b, much), tune(all, much), main, bright(0.06f, 0.26f), bright(0.7f, 0.95f), glare)
}

private fun boxBlur(d: IntArray, w: Int, h: Int, sideways: Boolean) {
    val from = d.copyOf()
    for (y in 0 until h) for (x in 0 until w) {
        var (r, g, b) = Triple(0, 0, 0)
        for (o in -1..1) {
            val c = if (sideways) from[y * w + (x + o).coerceIn(0, w - 1)] else from[(y + o).coerceIn(0, h - 1) * w + x]
            r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255
        }
        d[y * w + x] = 0xFF shl 24 or (r / 3 shl 16) or (g / 3 shl 8) or b / 3
    }
}

/** Halftone's wash behind a page: the cover in one color, fading out down the page. */
fun wash(m: Mood?, accent: Color, light: Boolean): Pixels {
    val n = 64
    val (hue, s0) = hslOf(accent)
    val sat = (s0 * 0.4f).coerceIn(0f, 0.42f)
    val out = IntArray(n * n)
    for (i in out.indices) {
        val (x, y) = (i % n).toFloat() / n to (i / n).toFloat() / n
        // Always some light from the top right, so a black cover doesn't leave the page black.
        val glow = (1 - 1.5f * sqrt((x - 0.72f) * (x - 0.72f) + (y - 0.12f) * (y - 0.12f))).coerceIn(0f, 1f)
        val lum = if (m == null) 0.8f * glow else {
            val k = min((y * m.blur.h).toInt(), m.blur.h - 1) * m.blur.w + min((x * m.blur.w).toInt(), m.blur.w - 1)
            val l = 0.114f * m.blur.b(k) + 0.587f * m.blur.g(k) + 0.299f * m.blur.r(k)
            0.75f * (if (light) 1 - l else l) + 0.25f * glow
        }
        val fade = 1 - ((i / n).toFloat() / (n - 1) - 0.04f).coerceIn(0f, 0.62f) / 0.62f
        val a = fade * fade * (3 - 2 * fade) * 0.88f
        val c = if (light) hslInt(hue, min(sat * 1.7f, 1f), 0.965f - 0.3f * lum) else hslInt(hue, sat, 0.05f + 0.33f * lum)
        out[i] = ((a * 255).toInt() shl 24) or (c and 0xFFFFFF)
    }
    return Pixels(out, n, n)
}

/** Rises from 0 to 1 and slows down on the way, like everything in Yield. */
fun easeOut(t: Float): Float { val u = 1 - t.coerceIn(0f, 1f); return 1 - u * u * u * u }
fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
fun near(a: Float, b: Float, by: Float = 0.001f) = abs(a - b) < by
