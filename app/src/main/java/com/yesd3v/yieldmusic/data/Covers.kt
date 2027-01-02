// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.yesd3v.yieldmusic.look.Main
import com.yesd3v.yieldmusic.look.Pixels
import com.yesd3v.yieldmusic.look.hslInt
import com.yesd3v.yieldmusic.look.hslOf
import com.yesd3v.yieldmusic.look.mainColor
import java.io.File
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The covers Yield draws itself: mixes and YouTube's own playlists as dots in one color, and the cards of moods and genres with a picture of
 * each. Only the picture is made here; the mark and the letters go over it when it's drawn, so they're always sharp.
 *
 * They have addresses of their own: "dots:210|https://…" (a mix: a picture as dots in that hue; -1 is grey), "genre:Chill", and "list:id" or
 * "chart:id" for YouTube's own playlists.
 */
object Covers {
    /** Dots per side of a cover. */
    private const val DOTS = 36
    private const val COLUMNS = 48
    private const val ROWS = 30
    /** How much finer a genre's picture is drawn than its dots. */
    private const val FINE = 8

    var pictures: () -> Typeface? = { null }

    fun isDrawn(url: String) = url.startsWith("dots:") || url.startsWith("genre:") || url.startsWith("list:") || url.startsWith("chart:") || url.startsWith("wave:")

    // ---------------------------------------------------------------- pictures from elsewhere

    private const val MAX_FILES = 1000
    private const val MAX_BYTES = 32L shl 20
    private val dir get() = File(Store.local, "covers")
    private fun place(url: String) = File(dir, MessageDigest.getInstance("SHA-1").digest(url.encodeToByteArray()).joinToString("") { b -> "%02x".format(b) })

    fun size(): Long = dir.listFiles()?.filter { !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L
    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private fun trim(d: File, keepName: String) {
        val all = d.listFiles() ?: return
        val now = System.currentTimeMillis()
        var bytes = 0L
        val files = ArrayList<File>(all.size)
        for (f in all) {
            if (f.name.endsWith(".tmp")) { if (now - f.lastModified() > 60_000) f.delete() }
            else { bytes += f.length(); files += f }
        }
        if (files.size <= MAX_FILES && bytes <= MAX_BYTES) return
        var count = files.size
        for (f in files.sortedBy { it.lastModified() }) {
            if (count <= MAX_FILES && bytes <= MAX_BYTES) break
            if (f.name == keepName) continue
            bytes -= f.length()
            if (f.delete()) count--
        }
    }

    fun bytes(url: String): ByteArray? {
        if (url.isEmpty()) return null
        if (!url.startsWith("http")) return runCatching { File(url.removePrefix("file://")).readBytes() }.getOrNull()
        val f = place(url)
        if (f.exists()) return runCatching { f.readBytes().also { f.setLastModified(System.currentTimeMillis()) } }.getOrNull()
        val b = runCatching { Net.bytes(url) }.getOrNull()?.takeIf { it.size > 100 } ?: return null
        runCatching {
            val d = f.parentFile!!.apply { mkdirs() }
            val t = File(f.path + ".tmp")
            try { t.writeBytes(b); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) } } finally { t.delete() }
            trim(d, f.name)
        }
        return b
    }

    /** Decoded about this big (the shorter side), as pixels. */
    fun decode(b: ByteArray, size: Int): Pixels? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) return null
        o.inJustDecodeBounds = false
        o.inSampleSize = max(1, Integer.highestOneBit(max(1, min(o.outWidth, o.outHeight) / size)))
        o.inPreferredConfig = Bitmap.Config.ARGB_8888
        val original = BitmapFactory.decodeByteArray(b, 0, b.size, o) ?: return null
        val k = size.toFloat() / min(original.width, original.height)
        val scaled = if (k < 0.99f) Bitmap.createScaledBitmap(original, max(1, Math.round(original.width * k)), max(1, Math.round(original.height * k)), true) else original
        return try {
            val d = IntArray(scaled.width * scaled.height)
            scaled.getPixels(d, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            Pixels(d, scaled.width, scaled.height)
        } finally {
            if (scaled !== original) scaled.recycle()
            original.recycle()
        }
    }

    /** A picture boiled down to one brightness per dot, and its main hue. */
    class Picture(val light: FloatArray, val hue: Float?) {
        companion object {
            /** null if it's one flat color: nothing to draw. */
            fun from(b: ByteArray): Picture? {
                val p = decode(b, DOTS * 6) ?: return null
                val side = min(p.w, p.h)
                // The middle, a little above center in a tall photo: that's where faces are.
                val (x0, y0) = (p.w - side) / 2 to (p.h - side) / 4
                val light = FloatArray(DOTS * DOTS)
                for (y in 0 until DOTS) for (x in 0 until DOTS) {
                    val (ax, ay) = x0 + x * side / DOTS to y0 + y * side / DOTS
                    val (bx, by) = max(x0 + (x + 1) * side / DOTS, ax + 1) to max(y0 + (y + 1) * side / DOTS, ay + 1)
                    var sum = 0f
                    for (j in ay until by) for (i in ax until bx) { val k = j * p.w + i; sum += 0.114f * p.b(k) + 0.587f * p.g(k) + 0.299f * p.r(k) }
                    light[y * DOTS + x] = sum / ((bx - ax) * (by - ay))
                }
                val sorted = light.sortedArray()
                val (lo, hi) = sorted[sorted.size * 3 / 100] to sorted[sorted.size * 97 / 100]
                if (hi - lo < 0.05f) return null
                for (i in light.indices) light[i] = ((light[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
                return Picture(light, mainColor(p)?.takeIf { it.much > 0.3f }?.let { hslOf(it.color)[0] })
            }

            fun made(f: (Float, Float) -> Float) = Picture(FloatArray(DOTS * DOTS) { f((it % DOTS + 0.5f) / DOTS, (it / DOTS + 0.5f) / DOTS).coerceIn(0.04f, 1f) }, null)

            /** Something abstract, the same every time for the same seed. */
            fun pattern(kind: Int, seed: ByteArray): Picture {
                fun s(i: Int) = (seed[i % 20].toInt() and 255) / 255f
                val pi = PI.toFloat()
                val (cx, cy, turn) = Triple(0.25f + 0.5f * s(4), 0.18f + 0.3f * s(5), s(6) * 2 * pi)
                fun away(x: Float, y: Float) = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                return when (kind) {
                    0 -> made { x, y -> (0.5f + 0.5f * sin(away(x, y) * (20 + 14 * s(7)) - turn)) * (1.05f - 0.6f * away(x, y)) } // rings spreading from a point
                    1 -> made { x, y -> 0.5f + 0.5f * sin(y * (13 + 8 * s(7)) + sin(x * (4 + 4 * s(8)) + turn) * 1.7f) } // rolling waves
                    2 -> made { x, y -> if (away(x, y) >= 0.24f + 0.08f * s(7)) 0.22f - 0.2f * y else if (y > cy && sin(y * y * 150) > 0.35f) 0.16f else 1 - 0.55f * (y - cy + 0.3f) } // a sun behind bands
                    3 -> made { x, y -> 0.5f + 0.5f * sin(atan2(y - cy, x - cx) * (2 + (seed[7].toInt() and 255) % 3) + away(x, y) * 15 + turn) } // a spiral
                    4 -> made { x, y -> // drops melting into each other
                        var sum = 0f
                        for (i in 0 until 5) sum += 0.013f / ((x - s(8 + 2 * i)).let { it * it } + (y - 0.8f * s(9 + 2 * i)).let { it * it } + 0.004f)
                        if (sum < 0.55f) sum * 0.35f else 0.35f + 0.4f * min(sum, 1.6f)
                    }
                    5 -> made { x, y -> // hills under a moon
                        if (away(x, y) < 0.13f) 1f else when (val i = (0 until 3).firstOrNull { i -> y <= 0.42f + 0.14f * i + 0.09f * sin(x * (5 + 3 * s(7 + i)) + 6 * s(10 + i)) }) { null -> 0.9f; 0 -> 0.10f; else -> 0.30f + 0.2f * i }
                    }
                    else -> made { x, y -> // a chart: bars
                        val bar = (x * 7).toInt()
                        val tall = 0.25f + 0.09f * bar + 0.2f * s(8 + bar)
                        if (x * 7 - bar > 0.78f) 0.06f else if (1 - y < tall + 0.15f) 0.55f + 0.45f * (1 - y) else 0.10f
                    }
                }
            }
        }
    }

    /** The background and its dots, pixel by pixel. `dim` fades the dots and `shade` darkens everything, by where. */
    private fun dots(light: FloatArray, columns: Int, rows: Int, width: Int, hue: Float, dim: (Float, Float) -> Float, shade: (Float, Float) -> Float): Pixels {
        val grey = hue < 0
        fun tone(s: Float, l: Float) = hslInt(max(hue, 0f), if (grey) 0f else s, l)
        val cell = width.toFloat() / columns
        val height = Math.round(cell * rows)
        val radius = FloatArray(rows * columns) { cell * 0.5f * (0.30f + 0.64f * sqrt(light[it])) }
        val alpha = FloatArray(rows * columns) { dim((it % columns + 0.5f) / columns, (it / columns + 0.5f) / rows) * (0.45f + 0.55f * light[it]) }
        val dark = FloatArray(rows * columns) { shade((it % columns + 0.5f) / columns, (it / columns + 0.5f) / rows) }
        val color = IntArray(rows * columns) { light[it].let { l -> tone(0.62f + 0.2f * l, if (grey) 0.28f + 0.42f * l else 0.30f + 0.35f * l) } }
        val (top, bottom, deep) = Triple(tone(0.72f, if (grey) 0.16f else 0.22f), tone(0.78f, if (grey) 0.07f else 0.12f), tone(0.8f, 0.06f))
        val data = IntArray(width * height)
        for (y in 0 until height) {
            val back = blend(top, bottom, (y + 0.5f) / height)
            val row = min((y / cell).toInt(), rows - 1)
            val dy = y + 0.5f - (row + 0.5f) * cell
            for (x in 0 until width) {
                val i = row * columns + min((x / cell).toInt(), columns - 1)
                val dx = x + 0.5f - (i % columns + 0.5f) * cell
                val on = alpha[i] * (radius[i] - sqrt(dx * dx + dy * dy) + 0.5f).coerceIn(0f, 1f)
                data[y * width + x] = blend(if (on > 0) blend(back, color[i], on) else back, deep, dark[i])
            }
        }
        return Pixels(data, width, height)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val k = (t * 256).toInt()
        fun m(s: Int) = (a shr s and 255) + (((b shr s and 255) - (a shr s and 255)) * k shr 8)
        return 0xFF shl 24 or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    /** A mix's cover: a picture as dots. The dots step back behind the letters, and it's a little deeper under them. */
    fun mix(picture: Picture?, hue: Float, size: Int): Pixels {
        val p = picture ?: Picture.made { u, v -> 0.85f - 1.7f * sqrt((u - 0.5f) * (u - 0.5f) + (v - 0.4f) * (v - 0.4f)) }
        return dots(p.light, DOTS, DOTS, max(size, 252), hue, { _, v -> 1 - 0.62f * ((v - 0.6f) / 0.25f).coerceIn(0f, 1f) }, { _, v -> 0.55f * ((v - 0.5f) / 0.5f).coerceIn(0f, 1f) })
    }

    /** Any picture as dots in one color: `f` is how bright it is where. */
    fun dotted(hue: Float, size: Int, f: (Float, Float) -> Float) = mix(Picture.made(f), hue, size)

    /** A cover for a playlist made by YouTube itself: a pattern of its own, always the same one. */
    fun list(id: String, chart: Boolean, size: Int): Pixels {
        val seed = MessageDigest.getInstance("SHA-1").digest(id.encodeToByteArray())
        fun b(i: Int) = seed[i].toInt() and 255
        return mix(Picture.pattern(if (chart) 6 else b(1) % 6, seed), ((b(2) * 256 + b(3)) % 360).toFloat(), size)
    }

    /** The hues for pictures without a color of their own, and when two would look the same. */
    private val HUES = doubleArrayOf(198.0, 52.0, 232.0, 342.0, 152.0, 28.0, 276.0, 8.0, 96.0, 310.0, 176.0, 72.0)

    /** What a picture's hue is: null when there's no picture, below 0 when it's grey. */
    fun hueOf(url: String): Double? = bytes(url)?.let(Picture::from)?.let { (it.hue ?: -1f).toDouble() }

    /** The picture's own hue if nothing near it is taken yet, else the next free one. Below 0 is grey. */
    fun pickHue(own: Double?, used: MutableList<Double>): Double {
        fun free(h: Double) = used.all { it < 0 || abs(((h - it + 540) % 360 + 360) % 360 - 180) >= 24 }
        val pick = if (own != null && own >= 0 && free(own)) own else if (own != null && own < 0 && -1.0 !in used) -1.0 // one black and white cover per page
        else HUES.firstOrNull(::free) ?: HUES[used.size % HUES.size]
        used += pick
        return pick
    }

    // ---------------------------------------------------------------- moods and genres

    /** Words a name may contain, its picture, and its hue (below 0 is grey). The first match wins. */
    private val GENRES = listOf(
        g("🌊", 180, "chill", "relax"), g("🎄", 135, "christmas", "holiday"), g("🚗", 208, "commute", "travel", "road trip", "drive"), g("⚡", 48, "energize", "energy", "boost"),
        g("🌞", 24, "feel good", "happy"), g("🎯", 190, "focus", "study"), g("🎮", 268, "gaming", "game"), g("🎃", 30, "halloween"), g("🕎", 222, "hanukkah"), g("🪩", 312, "party"),
        g("❤", 345, "romance", "love", "valentine"), g("🌧", 214, "sad", "rainy"), g("🌙", 246, "sleep", "bedtime"), g("🏋", 8, "workout", "fitness"), g("🏖", 42, "summer", "beach"),
        g("🌈", 300, "pride"), g("🎆", 265, "new year"), g("🦃", 26, "thanksgiving"), g("🪘", 32, "african", "afro"), g("star", 162, "arabic"), g("🪷", 328, "bollywood", "indian", "desi"),
        g("🎸", 226, "blues"), g("🦜", 112, "brazil", "samba"), g("🕊", 204, "christian", "gospel"), g("🎻", 36, "classical"), g("🐎", 20, "country", "americana"),
        g("🎛", 286, "dance", "electronic", "edm", "house"), g("📼", 302, "decades", "0s"), g("🧸", 40, "family", "kids", "children"), g("🪕", 84, "folk", "acoustic"), g("🗼", 232, "franco", "french"),
        g("🎤", 14, "hip-hop", "hip hop", "rap"), g("📻", 172, "indie", "alternative"), g("🌸", 338, "j-pop", "japan", "anime"), g("🫰", 290, "k-pop", "korea"), g("🎷", 256, "jazz"),
        g("🪇", 4, "latin", "reggaeton", "salsa"), g("🏮", 0, "mando", "canto", "c-pop"), g("💀", -1, "metal"), g("🎙", 274, "r&b", "soul"), g("🌴", 122, "reggae", "caribbean"), g("🤘", 356, "rock", "punk"),
        g("🎹", 196, "songwriter", "producer"), g("🎭", 50, "soundtrack", "musical", "film"), g("🎈", 320, "pop"), g("🚀", 200, "new release"), g("👑", 46, "chart"), g("🎙", 150, "podcast"),
    )
    private class Genre(val picture: String, val hue: Float, val words: List<String>)
    private fun g(picture: String, hue: Int, vararg words: String) = Genre(picture, hue.toFloat(), words.toList())

    fun genreHue(title: String) = genreOf(title).second

    private fun genreOf(title: String): Pair<String, Float> {
        val name = title.lowercase()
        // One it doesn't know: a record, in a color of its own.
        return GENRES.firstOrNull { g -> g.words.any { it in name } }?.let { it.picture to it.hue } ?: ("💿" to (name.fold(17) { h, c -> (h * 31 + c.code) and 0xFFFF } % 360).toFloat())
    }

    /** `dotted`: drawn in dots, else in plain colors. `icons`: with a picture of the genre. `own`: this hue instead of the genre's. */
    fun genre(title: String, width: Int, dotted: Boolean, icons: Boolean, own: Float?): Pixels {
        val (picture, usual) = genreOf(title)
        val hue = own ?: usual
        val lines = if (icons) lines(picture) else null
        if (!dotted) return plain(lines, max(width, 336), hue)
        val light = if (lines == null) FloatArray(COLUMNS * ROWS) else FloatArray(COLUMNS * ROWS) { i ->
            val (x, y) = i % COLUMNS to i / COLUMNS
            var sum = 0f
            for (k in 0 until FINE * FINE) { val at = (y * FINE + k / FINE) * COLUMNS * FINE + x * FINE + k % FINE; sum += max(lines.first[at], if (lines.second[at]) 0f else 0.384f) }
            val (dx, dy) = (x + 0.5f) / COLUMNS - 0.71f to ((y + 0.5f) / ROWS - 0.44f) * 0.62f
            (0.03f + 0.17f * exp(-(dx * dx + dy * dy) / 0.09f) + sum / (FINE * FINE)).coerceIn(0f, 1f)
        }
        fun part(v: Float, from: Float, over: Float) = ((v - from) / over).coerceIn(0f, 1f)
        // The dots step back behind the letters, less so under the picture on the right.
        return dots(light, COLUMNS, ROWS, max(width, 336), hue, { u, v -> 1 - 0.5f * part(v, 0.5f, 0.3f) * (1 - 0.65f * part(u, 0.5f, 0.3f)) }, { u, v -> 0.6f * part(v, 0.4f, 0.6f) * (1 - 0.45f * part(u, 0.45f, 0.4f)) })
    }

    /** A card in plain colors: its picture as bright lines over a softer inside. */
    private fun plain(picture: Pair<FloatArray, BooleanArray>?, width: Int, hue: Float): Pixels {
        val (w, h) = COLUMNS * FINE to ROWS * FINE
        val grey = hue < 0
        fun tone(s: Float, l: Float) = hslInt(max(hue, 0f), if (grey) 0f else s, l)
        val (top, bottom, ink) = Triple(tone(0.58f, 0.34f), tone(0.64f, 0.17f), tone(0.72f, 0.84f))
        val height = width * ROWS / COLUMNS
        val data = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val (u, v) = (x + 0.5f) / width to (y + 0.5f) / height
            var c = blend(top, bottom, (0.35f * u + 0.65f * v).coerceIn(0f, 1f))
            if (picture != null) {
                // Between the four points around it, so it's smooth at any size.
                val (fx, fy) = max(u * w - 0.5f, 0f) to max(v * h - 0.5f, 0f)
                val (x0, y0) = min(fx.toInt(), w - 2) to min(fy.toInt(), h - 2)
                val (dx, dy) = min(fx - x0, 1f) to min(fy - y0, 1f)
                fun at(x: Int, y: Int) = (y * w + x).let { max(picture.first[it], if (picture.second[it]) 0f else 0.30f) }
                val l = (at(x0, y0) * (1 - dx) + at(x0 + 1, y0) * dx) * (1 - dy) + (at(x0, y0 + 1) * (1 - dx) + at(x0 + 1, y0 + 1) * dx) * dy
                val far = ((u - 0.71f) * (u - 0.71f) + ((v - 0.44f) * 0.62f).let { it * it }) / 0.06f
                c = blend(c, ink, 0.10f * exp(-far))
                // It steps back behind the name.
                c = blend(c, ink, 0.62f * l * (1 - 0.55f * ((v - 0.55f) / 0.4f).coerceIn(0f, 1f)))
            }
            data[y * width + x] = c
        }
        return Pixels(data, width, height)
    }

    /** A genre's picture, small, turned a little, in its corner: how bright its lines are, and what lies outside of it. */
    private fun lines(picture: String): Pair<FloatArray, BooleanArray>? {
        val (w, h) = COLUMNS * FINE to ROWS * FINE
        val face = pictures() ?: return null
        val m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        try {
            val c = Canvas(m).apply { drawColor(-0x1000000); translate(w * 0.71f, h * 0.44f); rotate(-7f) }
            val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; typeface = face; textSize = 100f }
            fun fit(pw: Float, ph: Float) = min(h * 0.82f / ph, w * 0.56f / pw)
            if (picture == "star") {
                val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -0x1000000 }
                fit(141.4f, 141.4f).let { c.scale(it, it) }
                for ((r, p) in listOf(50f to white, 41f to black, 26f to white, 19f to black)) repeat(2) { n -> c.save(); c.rotate(45f * n); c.drawRect(-r, -r, r, r, p); c.restore() }
                c.drawCircle(0f, 0f, 8f, white)
            } else {
                val b = Rect()
                white.getTextBounds(picture, 0, picture.length, b)
                if (b.isEmpty) return null
                fit(b.width().toFloat(), b.height().toFloat()).let { c.scale(it, it) }
                c.drawText(picture, -b.exactCenterX(), -b.exactCenterY(), white)
            }
            m.getPixels(px, 0, w, 0, 0, w, h)
        } finally { m.recycle() }
        val line = FloatArray(w * h) { (px[it] and 255) / 255f }
        // What can't be reached from the edge is inside the picture.
        val outside = BooleanArray(w * h)
        val next = IntArray(w * h * 5)
        var n = 0
        for (x in 0 until w) { next[n++] = x; next[n++] = (h - 1) * w + x }
        for (y in 0 until h) { next[n++] = y * w; next[n++] = y * w + w - 1 }
        while (n > 0) {
            val i = next[--n]
            if (outside[i] || line[i] > 0.5f) continue
            outside[i] = true
            val (x, y) = i % w to i / w
            if (x > 0) next[n++] = i - 1
            if (x + 1 < w) next[n++] = i + 1
            if (y > 0) next[n++] = i - w
            if (y + 1 < h) next[n++] = i + w
        }
        return line to outside
    }

    /** What an address of Yield's own shows, about `size` pixels wide. */
    fun make(url: String, size: Int): Pixels? {
        val (kind, rest) = url.substringBefore(':') to url.substringAfter(':')
        return when (kind) {
            "dots" -> mix(bytes(rest.substringAfter('|', ""))?.let(Picture::from), rest.substringBefore('|').toFloatOrNull() ?: -1f, size)
            // "genre:11|210|Chill": in dots or not, with its picture or not, and a hue (or none).
            "genre" -> rest.split('|', limit = 3).let { p -> if (p.size < 3) genre(rest, size, true, true, null) else genre(p[2], size, p[0].startsWith("1"), p[0].endsWith("1"), p[1].toFloatOrNull()) }
            // "wave:3:212:1": the style, the hue, and whether it's in dots.
            "wave" -> rest.substringBefore('|').split(':').let { p -> Presets.paint((p[0].toIntOrNull() ?: 0) % Presets.STYLES, p.getOrNull(1)?.toFloatOrNull() ?: -1f, p.getOrNull(2) == "1", size) }
            "list" -> list(rest.substringBefore('|'), false, size)
            "chart" -> list(rest.substringBefore('|'), true, size)
            else -> null
        }
    }

    /** Breaks a title into lines, whichever way lets the letters be biggest. */
    fun breakLines(title: String, most: Int, size: (List<String>) -> Float): List<String> {
        val words = title.uppercase().replace("& ", "&\u00a0").split(' ').filter { it.isNotEmpty() }.take(7)
        var best = 0f to listOf(words.joinToString(" "))
        for (breaks in 0 until (1 shl max(words.size - 1, 0))) {
            val lines = arrayListOf(words.firstOrNull() ?: "")
            for (i in 1 until words.size) if (breaks shr (i - 1) and 1 == 1) lines += words[i] else lines[lines.size - 1] += " ${words[i]}"
            if (lines.size <= most) size(lines).let { if (it > best.first + 0.5f) best = it to lines }
        }
        return best.second
    }

    fun main(url: String): Main? = bytes(url)?.let { decode(it, 64) }?.let(::mainColor)
}
