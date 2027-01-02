// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.yesd3v.yieldmusic.App
import com.yesd3v.yieldmusic.LibItem
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Covers
import com.yesd3v.yieldmusic.data.Presets
import com.yesd3v.yieldmusic.data.Service
import com.yesd3v.yieldmusic.data.Tile
import com.yesd3v.yieldmusic.data.TileKind
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.Ytm
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import kotlinx.coroutines.delay

/** What Coil is asked for: an address, or a cover Yield draws itself. Google's pictures come in the size that's needed. */
fun source(url: String, px: Int): Any = if (Covers.isDrawn(url)) App.Drawn(Yield.picture(url)).let { if (Covers.isDrawn(it.url)) it else source(it.url, px) } else if (url.startsWith("/")) java.io.File(url) else Ytm.sized(url, if (px > 640) 1080 else if (px > 300) 544 else 226)

/** One picture, as large as it's loaded. */
private data class Pic(val url: String, val px: Int, val from: Any) { constructor(url: String, px: Int) : this(url, px, source(url, px)) }
private const val FADE = 220

/**
 * A cover. Until it's there, a quiet note stands in for it, or what was there before: the picture it had, or a smaller one of the same that's
 * loaded already (`under`). That stays until the new one has come in over it.
 */
@Composable
fun Cover(url: String?, shape: Shape, modifier: Modifier = Modifier, px: Int = 400, fade: Boolean = true, words: Boolean = true, under: Int = 0) {
    val colors = LocalColors.current
    val context = LocalContext.current
    val now = url?.let { Pic(it, px) }
    var had by remember { mutableStateOf(if (url != null && under > 0) Pic(url, under) else null) }
    var coming by remember(now) { mutableStateOf(false) }
    if (coming) LaunchedEffect(now) { delay(FADE + 30L); had = now; coming = false }
    Box(modifier.clip(shape).drawBehind {
        if (had == null) {
            val ink = colors.p.text
            drawRect(Brush.linearGradient(listOf(ink.copy(alpha = 0.13f), ink.copy(alpha = 0.05f))))
            icon(Icons.NOTE, center, size.minDimension * 0.46f, ink.copy(alpha = 0.34f))
        }
    }) {
        if (now != null) {
            had?.takeIf { it != now }?.let { p -> AsyncImage(remember(p) { ImageRequest.Builder(context).data(p.from).size(p.px).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            AsyncImage(remember(now, fade) { ImageRequest.Builder(context).data(now.from).size(px).crossfade(if (fade) FADE else 0).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = { if (fade && it.result.dataSource != DataSource.MEMORY_CACHE) coming = true else had = now },
                onError = { if (had?.url != now.url) had = null })
            if (words && now.url.startsWith("wave:") && Yield.set.listNames) Presets.parts(now.url)?.name?.takeIf { it.isNotBlank() }?.let { Letters(it, true) }
        }
    }
}

@Composable
fun SongCover(t: Track, shape: Shape, modifier: Modifier = Modifier, px: Int = 160, under: Int = 0) = Cover(Yield.coverOf(t), shape, modifier, px, under = under)

/** Liked Songs, downloads: a sign on the look's own colors. */
@Composable
fun SignCover(i: Icon, shape: Shape, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    Box(modifier.clip(shape).drawBehind { drawRect(Brush.linearGradient(colors.p.liked)); icon(i, center, size.minDimension * 0.42f, Color.White) })
}

internal val linesOf: LinkedHashMap<String, String> = object : LinkedHashMap<String, String>(200, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 200
}
internal fun cachedLines(key: String, make: () -> String): String {
    synchronized(linesOf) { linesOf[key]?.let { return it } }
    val v = make()
    synchronized(linesOf) { return linesOf.getOrPut(key) { v } }
}

private fun TextMeasurer.wide(s: String, stretch: Float) = measure(s, type(100f, 800, true, stretch).copy(fontSize = 100.sp), softWrap = false, maxLines = 1).size.width / density()
private fun density() = Yield.context.resources.displayMetrics.scaledDensity

/** A mix's name on its cover, with the mark over it. "MIX|1" has a part on the left and one on the right. `own`: a playlist's name, which is broken into lines first. */
@Composable
fun Letters(text: String, own: Boolean = false) {
    val m = rememberTextMeasurer(4)
    Box(Modifier.fillMaxSize().drawWithCache {
        val words = if (!own) text else cachedLines(text) {
            Covers.breakLines(text, 3) { l -> (100 * 414 / l.maxOf { m.wide(it, 1.3f) }.coerceAtLeast(1f)).coerceAtMost(when (l.size) { 1 -> 115f; 2 -> 96f; else -> 78f }) }.joinToString("\n").replace('|', '/')
        }
        val k = size.width / 480
        val lines = words.split('\n')
        val wide = lines.maxOf { m.wide(it.replace('|', ' ') + if ('|' in it) " " else "", 1.3f) }.coerceAtLeast(1f)
        val pt = minOf(when (lines.size) { 1 -> 115f; 2 -> 96f; else -> 78f }, 100 * 414 / wide)
        val style = type(20f, 800, true, 1.3f, 1f).copy(fontSize = (pt * k).toSp())
        class Put(val l: androidx.compose.ui.text.TextLayoutResult, val at: Offset)
        val base = 445 * k
        val out = ArrayList<Put>()
        lines.asReversed().forEachIndexed { n, l ->
            val (a, b) = l.substringBefore('|') to l.substringAfter('|', "")
            val r = m.measure(a, style, softWrap = false, maxLines = 1)
            // The last line stands on the lower margin; each is a little closer to the next than type usually is.
            val y = base - n * pt * 0.72f * 1.24f * k - r.firstBaseline
            out += Put(r, Offset(31 * k, y))
            if (b.isNotEmpty()) { val q = m.measure(b, style, softWrap = false, maxLines = 1); out += Put(q, Offset(449 * k - q.size.width, y)) }
        }
        // On a picture that's shown in full, which can be bright right there, there's a little shade under them.
        val shade = if (own || Yield.set.mixDots) null else Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.26f), 0.3f to Color.Transparent, 0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.62f))
        onDrawBehind {
            shade?.let { drawRect(it) }
            mark(Rect(Offset(31 * k, 31 * k), Size(58 * k, 53 * k)), Color.White)
            for (p in out) drawText(p.l, Color.White, p.at)
        }
    })
}

/** A genre's name in big letters on its card. */
@Composable
fun CardLetters(title: String) {
    val m = rememberTextMeasurer(4)
    Box(Modifier.fillMaxSize().drawWithCache {
        val k = size.width / 528
        fun fits(l: List<String>) = (100 * 460 / l.maxOf { m.wide(it, 1.22f) }.coerceAtLeast(1f)).coerceAtMost(60f)
        val lines = cachedLines("card:$title") { Covers.breakLines(title, 3, ::fits).joinToString("\n") }.split('\n')
        val pt = fits(lines)
        val style = type(20f, 800, true, 1.22f, 1f).copy(fontSize = (pt * k).toSp())
        val out = lines.asReversed().mapIndexed { n, l -> val r = m.measure(l, style, softWrap = false, maxLines = 1); r to Offset(34 * k, (size.height - 34 * k) - n * pt * 0.98f * k - r.firstBaseline) }
        onDrawBehind { for ((r, at) in out) drawText(r, Color.White, at) }
    })
}

/** The logo of the service something came from, in the corner of its cover. */
@Composable
fun ServiceCorner(s: Service, size: Dp) {
    Box(Modifier.fillMaxSize().drawBehind {
        val w = size.toPx()
        val c = Offset(this.size.width - w * 0.95f, this.size.height - w * 0.95f)
        drawRect(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), c, w * 2f))
        icon(Icons.of(s, true), c, w, Color.White.copy(alpha = 0.92f))
    })
}

/** The cover of something in the library. */
@Composable
fun LibCover(i: LibItem, shape: Shape, modifier: Modifier = Modifier, px: Int = 400) {
    if (i.icon != null) return SignCover(i.icon, shape, modifier)
    val url = if (i.group == 3) Yield.face(i.title) else i.image
    Box(modifier) {
        Cover(url, shape, Modifier.fillMaxSize(), px)
        if (i.from != null && Yield.set.serviceCorner) Box(Modifier.fillMaxSize().clip(shape)) { ServiceCorner(i.from, if (px > 200) 22.dp else 14.dp) }
    }
}

/** A tile's picture with everything that belongs on it. */
@Composable
fun TileCover(t: Tile, shape: Shape, modifier: Modifier = Modifier, px: Int = 440) {
    Box(modifier) {
        val song = t.song.takeIf { t.kind == TileKind.Track }
        Cover(if (song != null) Yield.coverOf(song) ?: t.image else t.image, shape, Modifier.fillMaxSize(), px)
        if (t.kind == TileKind.Mix && Yield.set.mixNames) Box(Modifier.fillMaxSize().clip(shape)) { Letters(t.coverText) }
        if (t.kind == TileKind.Category && Yield.set.genreNames) CardLetters(t.title)
    }
}
