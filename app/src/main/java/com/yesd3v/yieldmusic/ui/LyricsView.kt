// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.overscroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.rtl
import com.yesd3v.yieldmusic.data.Line
import com.yesd3v.yieldmusic.data.LyricsLook
import com.yesd3v.yieldmusic.data.Word
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.Palette
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.LyricsNow
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** How long the lines take to their new places, how much later each one sets off than the one before, and how long the way back to the song is (seconds). */
private const val JUMP = 0.78
private const val STAGGER = 0.045
private const val BACK = 0.9
private const val ANCHOR = 0.24f

private fun spring(t: Double): Double { val k = 6.5; return (1 - (1 + k * t) * exp(-k * t)) / (1 - (1 + k) * exp(-k)) }
private fun wayLeft(secs: Double): Float { val t = secs / JUMP; return if (t <= 0) 1f else if (t >= 1) 0f else 1 - spring(t).toFloat() }
private fun smooth(x: Float): Float { val v = x.coerceIn(0f, 1f); return v * v * (3 - 2 * v) }

/** Words of a line, laid out: where each of them starts and ends in the text. */
/** `back`: something in it is read from right to left. */
internal class Sung(val l: TextLayoutResult, val words: List<Word>, val from: IntArray, val to: IntArray, val back: Boolean)
internal class Row(val line: Line, val y: Float, val h: Float, val main: Sung?, val mainY: Float, val back: Sung?, val backY: Float, val note: TextLayoutResult?, val noteY: Float)
/** `right`: the song is read from right to left (Arabic, Hebrew), so all of its lines stand at the right. */
private class Laid(val rows: List<Row>, val tall: Float, val synced: Boolean, val top: Float, val right: Boolean, val wide: Int)

/** First row within 6 px of [ty], or -1 in a gap. */
internal fun rowsAt(rows: List<Row>, ty: Float): Int {
    var l = 0
    var r = rows.size
    while (l < r) { val mid = (l + r) ushr 1; if (rows[mid].y + rows[mid].h + 6f >= ty) r = mid else l = mid + 1 }
    return if (l < rows.size && ty >= rows[l].y - 6f) l else -1
}

/** Rows visible between [lo] and [hi]. */
internal fun rowsInRange(rows: List<Row>, lo: Float, hi: Float): IntRange {
    if (rows.isEmpty()) return 0..-1
    var l = 0
    var r = rows.size
    while (l < r) { val mid = (l + r) ushr 1; if (rows[mid].y + rows[mid].h > lo) r = mid else l = mid + 1 }
    val a = if (l < rows.size) l else 0
    var bl = 0
    var br = rows.size
    while (bl < br) { val mid = (bl + br) ushr 1; if (rows[mid].y < hi) bl = mid + 1 else br = mid }
    return a..(bl - 1)
}

private fun lay(m: TextMeasurer, lines: List<Line>, notes: List<String>, look: LyricsLook, w: Float, view: Float, d: Density): Laid = with(d) {
    val k = (look.size / 100).toFloat()
    val gap = 11.dp.toPx() * (look.gap / 100).toFloat()
    val synced = lines.any { it.time != null }
    val ways = lines.mapNotNull { rtl(it.text) }
    val right = ways.count { it } * 2 > ways.size
    fun placed(s: androidx.compose.ui.text.TextStyle) = if (right) s.copy(textAlign = TextAlign.Right, textDirection = TextDirection.Content) else s
    val (main, back, note) = Triple(placed(type(31f * k, 800, true, 1f, 1.2f)), placed(type(20f * k, 700, true, 1f, 1.22f)), placed(type(16f * k, 600, line = 1.25f)))
    val room = if (right) Constraints(minWidth = w.toInt(), maxWidth = w.toInt()) else Constraints(maxWidth = w.toInt())
    fun sung(words: List<Word>, s: androidx.compose.ui.text.TextStyle): Sung {
        val from = IntArray(words.size); val to = IntArray(words.size)
        val text = buildString { words.forEachIndexed { i, x -> if (x.row && isNotEmpty()) append('\n'); from[i] = length; append(x.text); to[i] = from[i] + x.text.trimEnd().length } }
        val st = if (!right && rtl(text) == true) s.copy(textAlign = TextAlign.Left, textDirection = TextDirection.Content) else s
        return Sung(m.measure(text, st, constraints = room), words, from, to, words.any { rtl(it.text) == true })
    }
    var y = if (synced) view * ANCHOR else 18.dp.toPx()
    val top = y
    var wide = 120
    val rows = lines.mapIndexed { i, l ->
        y += gap
        val start = y
        var inner = 0f
        var (a, b) = null as Sung? to null as Sung?
        var (ay, by) = 0f to 0f
        if (l.isBreak) inner = 46.dp.toPx()
        else {
            if (l.backFirst && l.back.isNotEmpty()) { b = sung(l.back, back); by = inner; inner += b.l.size.height + 3.dp.toPx() }
            if (l.words.isNotEmpty()) { a = sung(l.words, main); ay = inner; inner += a.l.size.height } else if (l.text.isEmpty()) inner += 21.dp.toPx() * k
            if (!l.backFirst && l.back.isNotEmpty()) { inner += 3.dp.toPx(); b = sung(l.back, back); by = inner; inner += b.l.size.height }
        }
        val ny = inner + 4.dp.toPx()
        val n = notes.getOrNull(i)?.takeIf { it.isNotEmpty() && !l.isBreak }?.let { m.measure(it, note, constraints = room) }
        if (n != null) inner = ny + n.size.height
        y += inner + gap
        wide = maxOf(wide, a?.l?.size?.width ?: 0, b?.l?.size?.width ?: 0, n?.size?.width ?: 0)
        Row(l, start, inner, a, ay, b, by, n, ny)
    }
    Laid(rows, y, synced, top, right, wide)
}

/** Where the lines are and which one is sung. */
@Stable
private class Flowing(val laid: Laid, val view: Float) {
    var off by mutableFloatStateOf(0f)
    var active by mutableIntStateOf(-1)
    var focus by mutableIntStateOf(-1)
    var now by mutableDoubleStateOf(0.0)
    var pos by mutableDoubleStateOf(0.0)
    /** Scrolled by hand: it stays there for a moment. */
    var held by mutableStateOf(!laid.synced)
    private val from = FloatArray(laid.rows.size)
    private val since = DoubleArray(laid.rows.size) { -9.0 }
    var placed = false
        private set
    private var back: Pair<Float, Double>? = null
    var moving = false
        private set
    val max get() = (if (laid.synced) (laid.rows.lastOrNull()?.y ?: 0f) - view * ANCHOR + 20 else laid.tall - view * 0.8f).coerceAtLeast(0f)
    private fun goal(i: Int) = (laid.rows[i].y - view * ANCHOR).coerceIn(0f, max)

    fun wake(t: Double) { if (back != null) back = back!!.first to t; now = t }

    fun shift(i: Int, t: Double) = if (from[i] == 0f) 0f else from[i] * wayLeft(t - since[i])
    fun drawn(t: Double): Float { val (a, s) = back ?: return off; val u = ((t - s) / BACK).coerceIn(0.0, 1.0).toFloat(); val e = if (u < 0.5f) 4 * u * u * u else 1 - (2 - 2 * u).let { it * it * it } / 2; return a + (off - a) * e }

    /** The finger takes over. */
    fun grab() { if (!held || back != null) { off = drawn(now); back = null; from.fill(0f); held = true } }
    fun by(d: Float): Float { grab(); val to = (off - d).coerceIn(0f, max); val used = off - to; off = to; return used }
    /** Back to what's being sung. */
    fun release() { if (!laid.synced) return; back = off to now; held = false }

    /** `dragged`: the song is being moved by hand, so all lines go there together, right away. */
    fun step(t: Double, p: Double, dragged: Boolean) {
        val rows = laid.rows
        if (dragged && held && laid.synced) release()
        var at = -1
        for ((i, r) in rows.withIndex()) { val s = r.line.starts ?: continue; if (s <= p + 0.1) at = i else break }
        val over = at >= 0 && rows[at].line.ends?.let { p > it + 1.2 } == true
        active = if (over) -1 else at
        if (back?.let { t - it.second >= BACK } == true) back = null
        if (!held && at >= 0) {
            val to = goal(at)
            if (!placed) off = to
            else if (focus != at || abs(to - off) > 0.5f) {
                if (back != null) { back = drawn(t) to t; off = to }
                else {
                    val by = to - off
                    if (abs(by) <= view * 1.1f) for (k in rows.indices) { val rank = if (by > 0) k - (at - 1) else at + 1 - k; from[k] = shift(k, t) + by; since[k] = if (dragged) t else t + rank.coerceIn(0, 9) * STAGGER }
                    else for (k in rows.indices) { from[k] = sign(by) * 60; since[k] = t }
                    off = to
                }
            }
            placed = true
        }
        if (at >= 0) focus = at
        moving = back != null || since.indices.any { from[it] != 0f && t - since[it] < JUMP }
        if (moving || now == 0.0) now = t else if (from.any { it != 0f }) { from.fill(0f); now = t }
        if (pos != p) pos = p
    }
}

private data class LyricsWake(val playing: Boolean, val scrubbing: Boolean, val jumps: Int, val shift: Double, val held: Boolean)

/** The song's lyrics, lit as they're sung; the lines around it are out of focus. A tap on one goes there. */
@Composable
fun LyricsView(low: Dp, touch: () -> Unit, bars: (Boolean) -> Unit) {
    val density = LocalDensity.current
    val fonts = LocalFontFamilyResolver.current
    val dir = LocalLayoutDirection.current
    val measurer = remember(fonts, density, dir) { TextMeasurer(fonts, density, dir, 0) }
    val lines = LyricsNow.lines
    val notes = LyricsNow.translated
    val look = Yield.set.lyrics
    val colors = LocalColors.current
    val awake by rememberResumed()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = 26.dp
        val (w, view) = with(density) { (maxWidth - side * 2).toPx() to maxHeight.toPx() }
        var flow by remember { mutableStateOf<Flowing?>(null) }
        LaunchedEffect(lines, notes, look.size, look.gap, w, view, measurer) {
            if (lines.isEmpty()) { flow = null; return@LaunchedEffect }
            val l = withContext(Dispatchers.Default) { lay(measurer, lines, notes, look, w, view, density) }
            flow = Flowing(l, view)
        }
        val f = flow?.takeIf { lines.isNotEmpty() }
        if (f == null) {
            if (LyricsNow.busy || lines.isNotEmpty()) Waiting(Modifier.padding(start = side + 2.dp, top = maxHeight * ANCHOR))
            else Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { bars(true) } }.padding(bottom = low), Alignment.Center) {
                if (Yield.cutOff && !Stage.playing) Ico(Icons.OFFLINE, 70.dp) { it.faint } else Txt("${t("No")}\n${t("lyrics")}", type(58f, 800, true, 1.1f, 1.02f, TextAlign.Center), lines = 2) { it.ghost.fade(1.5f) }
            }
            return@BoxWithConstraints
        }
        // Every frame: which line it is, and how far each is on its way.
        // While the progress bar is dragged, they go along with it.
        LaunchedEffect(f, awake) {
            if (!awake || !f.laid.synced) return@LaunchedEffect
            var asleep = true
            snapshotFlow { LyricsWake(Stage.playing, Sheet.scrub != null, Stage.jumps, LyricsNow.shift, f.held) }.collectLatest {
                var first = true
                do {
                    withFrameNanos { n ->
                        val t = n / 1e9
                        if (first && asleep) { f.wake(t); asleep = false }
                        first = false
                        val s = Sheet.scrub
                        f.step(t, (s ?: Stage.position) - LyricsNow.shift, s != null)
                    }
                } while (Stage.playing || Sheet.scrub != null || f.moving || (f.laid.synced && !f.placed))
                asleep = true
            }
        }
        val rubber = rememberRubber()
        val scroll = rememberScrollableState { d -> if (abs(d) > 0.5f) bars(d > 0); f.by(d) }
        LaunchedEffect(scroll.isScrollInProgress, rubber.isInProgress, f) { if (f.laid.synced && f.held && !scroll.isScrollInProgress && !rubber.isInProgress) { delay(2000); f.release() } }
        val floor by animateFloatAsState(with(density) { low.toPx() }, glide(420), label = "floor")
        val shown = remember(f) { Animatable(0f) }
        LaunchedEffect(f) { shown.animateTo(1f, tween(520, easing = Ease)) }
        val tapped by rememberUpdatedState(bars)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value; translationY = (1 - shown.value) * 28.dp.toPx() }.drawWithContent {
            // They come up out of nothing at both ends.
            val a = 34.dp.toPx()
            val end = (size.height - floor).coerceAtLeast(a + 1)
            val from = (end - 0.13f * size.height).coerceAtLeast(a)
            softEnds(a, Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, a), from, end, Brush.verticalGradient(listOf(Color.Black, Color.Transparent), from, end))
        }.scrollable(scroll, Orientation.Vertical, rubber).pointerInput(f) {
            detectTapGestures { o ->
                val at = f.drawn(f.now)
                val rows = f.laid.rows
                val i = rowsAt(rows, o.y + at)
                val time = rows.getOrNull(i)?.line?.time
                if (o.y < size.height - floor && time != null) { Stage.seek((time + LyricsNow.shift).coerceAtLeast(0.0)); if (f.held) f.release() } else tapped(true)
                touch()
            }
        }.overscroll(rubber)) {
            // Only what's near the screen is there at all.
            val range by remember(f) {
                derivedStateOf { val o = f.off; rowsInRange(f.laid.rows, o - view * 0.35f, o + view * 1.35f) }
            }
            for (i in range) androidx.compose.runtime.key(i) { LyricRow(f, i, side, look.blur.toFloat() / 100, measurer) }
        }
    }
}

private fun lit(p: Palette) = if (p.glass) if (p.light) Color(0xF0101014) else Color.White else p.accent
private fun dim(p: Palette) = if (p.light) Color(0xFF101014).copy(alpha = 0.34f) else Color.White.copy(alpha = if (p.glass) 0.37f else 0.36f)
private fun dimBack(p: Palette) = if (p.light) Color(0xFF101014).copy(alpha = 0.25f) else Color.White.copy(alpha = if (p.glass) 0.27f else 0.25f)

/** How far out of focus the pictures of a line are (as `blur` below counts it). */
private val BLURS = floatArrayOf(3.4f, 6f, 9f)
private fun strongest(p: Palette) = maxOf(dim(p).alpha, p.subtle.alpha)

/**
 * A line out of focus: a small picture of it, drawn larger. What's blurred has no fine detail, so nobody can tell; blurring the line itself on
 * every frame takes a hundred times as much of the graphics memory.
 */
private class Hazy(val image: ImageBitmap, val k: Float, val pad: Float) {
    fun draw(d: DrawScope, c: Color, alpha: Float) = d.withTransform({ translate(-pad, -pad); scale(1 / k, 1 / k, Offset.Zero) }) { drawImage(image, alpha = alpha.coerceIn(0f, 1f), colorFilter = ColorFilter.tint(c)) }
}

private fun hazy(m: TextMeasurer, r: Row, strength: Float, p: Palette, d: Density): List<Hazy> {
    // (Laid out once more, as the ones on the screen are being drawn meanwhile.)
    fun again(l: TextLayoutResult) = m.measure(l.layoutInput.text, l.layoutInput.style, constraints = l.layoutInput.constraints)
    val most = strongest(p)
    val parts = listOfNotNull(r.main?.let { Triple(again(it.l), r.mainY, dim(p).alpha / most) }, r.back?.let { Triple(again(it.l), r.backY, dimBack(p).alpha / most) }, r.note?.let { Triple(again(it), r.noteY, p.subtle.alpha / most) })
    val w = parts.maxOfOrNull { it.first.size.width } ?: 1
    return BLURS.map { b ->
        // Small enough for the blur to be the same few steps for each of them.
        val soft = 0.577f * b * strength * 0.42f * d.density + 0.5f
        val k = (1.41f / soft).coerceAtMost(1f)
        val pad = ceil(3 * soft)
        val map = Bitmap.createBitmap(ceil((w + 2 * pad) * k).toInt(), ceil((r.h + 2 * pad) * k).toInt(), Bitmap.Config.ALPHA_8)
        val c = Canvas(android.graphics.Canvas(map))
        c.scale(k, k); c.translate(pad, pad)
        for ((l, y, v) in parts) { c.save(); c.translate(0f, y); l.multiParagraph.paint(c, Color.Black.copy(alpha = v)); c.restore() }
        soften(map)
        Hazy(map.asImageBitmap(), k, pad)
    }
}

private val softenBuffer = ThreadLocal<ByteBuffer>()

/** Three times the average of each point and the ones next to it, both ways: as good as a real blur. */
private fun soften(m: Bitmap) {
    val (w, h, row) = Triple(m.width, m.height, m.rowBytes)
    val need = row * h
    var all = softenBuffer.get()
    if (all == null || all.capacity() < need) { all = ByteBuffer.allocate(maxOf(need, 4096)); softenBuffer.set(all) }
    all.clear(); all.limit(need)
    m.copyPixelsToBuffer(all)
    val p = all.array()
    fun along(start: Int, n: Int, step: Int) {
        var before = 0
        var here = p[start].toInt() and 255
        for (i in 0 until n) {
            val at = start + i * step
            val next = if (i + 1 < n) p[at + step].toInt() and 255 else 0
            p[at] = ((before + here + next + 1) / 3).toByte()
            before = here; here = next
        }
    }
    repeat(3) { for (y in 0 until h) along(y * row, w, 1); for (x in 0 until w) along(x, h, row) }
    all.rewind()
    m.copyPixelsFromBuffer(all)
}

@Composable
private fun LyricRow(f: Flowing, i: Int, side: Dp, strength: Float, measurer: TextMeasurer) {
    val colors = LocalColors.current
    val r = f.laid.rows[i]
    val synced = f.laid.synced
    val on by remember(f) { derivedStateOf { f.active == i } }
    val away by remember(f) { derivedStateOf { if (f.focus < 0) i else abs(i - f.focus) } }
    val held = f.held
    val d = away.toFloat()
    val (blur, seen) = when {
        !synced -> 0f to 1f
        held -> 0f to if (on) 1f else 0.9f
        f.focus < 0 -> d.coerceAtMost(4f) * 1.8f to 1 - d.coerceAtMost(5f) * 0.08f
        on -> 0f to 1f
        d == 0f -> 1.5f to 0.85f
        else -> (3.4f + (d - 1) * 1.7f).coerceAtMost(9f) to (0.92f - d * 0.11f).coerceAtLeast(0.42f)
    }
    // Its pictures out of focus are made when they're needed, and then they're there.
    val density = LocalDensity.current
    var haze by remember(strength) { mutableStateOf<List<Hazy>?>(null) }
    if (synced && !held && strength > 0 && haze == null && !r.line.isBreak) LaunchedEffect(r, strength, measurer) { haze = withContext(Dispatchers.Default) { hazy(measurer, r, strength, colors.p, density) } }
    val b by animateFloatAsState(if (haze != null) blur else 0f, glide(420), label = "blur")
    val a by animateFloatAsState(seen, glide(420), label = "seen")
    val grown by animateFloatAsState(if (on || !synced) 1f else 0f, glide(380), label = "grown")
    // The light goes out slowly once it's sung.
    val light = remember { Animatable(0f) }
    LaunchedEffect(on) { if (on) light.snapTo(1f) else light.animateTo(0f, glide(560)) }
    val h = with(density) { r.h.toDp() }
    val w = with(density) { f.laid.wide.toDp() }
    Spacer(Modifier.padding(start = side).size(w, h).graphicsLayer {
        val t = f.now
        translationY = r.y - f.drawn(t) + f.shift(i, t)
        val s = 0.96f + 0.04f * grown
        scaleX = s; scaleY = s; transformOrigin = TransformOrigin(if (f.laid.right) 1f else 0f, 0.5f)
    }.drawBehind {
        val p = colors.p
        val all = haze
        // Between which two of its pictures it is: 0 is the line itself, as sharp as it gets.
        var k = 0
        while (k < BLURS.size && b > BLURS[k]) k++
        val low = if (k == 0) 0f else BLURS[k - 1]
        val part = if (all == null) 0f else if (k == BLURS.size) 1f else ((b - low) / (BLURS[k] - low)).coerceIn(0f, 1f)
        if (all != null) {
            val c = dim(p).copy(alpha = 1f).mix(lit(p).copy(alpha = 1f), light.value)
            // (While it goes out of focus its light goes too.)
            val much = strongest(p) + (1 - strongest(p)) * light.value
            if (k in 1..BLURS.size && part < 1f) all[k - 1].draw(this, c, much * a * (1 - part))
            if (part > 0.004f) all[minOf(k, BLURS.size - 1)].draw(this, c, much * a * part)
            if (k > 0) return@drawBehind
        }
        val see = a * (1 - part)
        val (bright, off, offBack) = Triple(lit(p).fade(see), dim(p).fade(see), dimBack(p).fade(see))
        if (r.line.isBreak) {
            val (start, end) = (r.line.time ?: 0.0) to r.line.end
            dots(if (f.laid.right) size.width - 2.dp.toPx() - 12.dp.toPx() * 4.28f else 2.dp.toPx(), size.height / 2, 12.dp.toPx(), if (on) (f.pos - start).toFloat() to (end - start).toFloat() else null, off, bright)
            return@drawBehind
        }
        val glow = light.value
        r.main?.let { m -> sung(m, r.mainY, off, if (synced) bright else Color.White.copy(alpha = if (p.light) 0f else 0.85f * see), if (synced) glow else 1f, if (!synced || !on || !r.line.wordTimed) null else f.pos) }
        r.back?.let { m -> sung(m, r.backY, offBack, if (synced) bright.fade(0.85f) else Color.White.copy(alpha = 0.6f * see), if (synced) glow else 1f, if (!synced || !on || !r.line.wordTimed) null else f.pos) }
        r.note?.let { drawText(it, p.subtle.fade(see), Offset(1f, r.noteY)) }
    })
}

/** Words, lit up to where the song is (`pos`; null: all of them), the light with a soft edge. */
private fun DrawScope.sung(s: Sung, y: Float, off: Color, bright: Color, light: Float, pos: Double?) {
    val l = s.l
    val c = off.mix(bright, light)
    if (pos == null) { drawText(l, if (light > 0) c else off, Offset(0f, y)); return }
    drawText(l, off, Offset(0f, y))
    // The word that's being sung, and how far it is.
    var k = -1
    for ((i, w) in s.words.withIndex()) if (w.start <= pos) k = i
    if (k < 0) return
    val word = s.words[k]
    val part = ((pos - word.start) / max(word.length, 0.05)).toFloat().coerceIn(0f, 1f)
    val row = l.getLineForOffset(s.from[k])
    if (s.back && s.to[k] > s.from[k]) {
        // Words can stand on either side of the one that's sung: all that were are lit as they are, and the light goes the way this one is read.
        val at = Offset(0f, y)
        if (s.from[k] > 0) clipPath(l.getPathForRange(0, s.from[k]).apply { translate(at) }) { drawText(l, c, at) }
        val (one, two) = l.getBoundingBox(s.from[k]) to l.getBoundingBox(s.to[k] - 1)
        val (left, end) = min(one.left, two.left) to max(one.right, two.right)
        val (top, low) = l.getLineTop(row) to l.getLineBottom(row)
        val soft = (low - top) * 0.46f
        val gone = part * (end - left + soft) - soft
        clipRect(left - 1, y + top, end + 1, y + low) {
            if (part >= 1f) drawText(l, c, at)
            else if (rtl(word.text) == true) drawText(l, Brush.horizontalGradient(listOf(c.copy(alpha = 0f), c), end - gone - soft, end - gone), at)
            else drawText(l, Brush.horizontalGradient(listOf(c, c.copy(alpha = 0f)), left + gone, left + gone + soft), at)
        }
        return
    }
    val (a, b) = l.getHorizontalPosition(s.from[k], true) to (if (s.to[k] > s.from[k]) l.getBoundingBox(s.to[k] - 1).right else l.getHorizontalPosition(s.from[k], true))
    val (top, low) = l.getLineTop(row) to l.getLineBottom(row)
    val at = Offset(0f, y)
    if (row > 0) clipRect(-20f, y - 20, size.width + 20, y + top) { drawText(l, c, at) }
    // (Letters hang out of their row a little: cut exactly between rows, nothing of it is lost.)
    clipRect(-20f, y + top, a, y + low) { drawText(l, c, at) }
    val soft = (low - top) * 0.46f
    val x = a + part * (b - a + soft) - soft
    if (part >= 1f) clipRect(a, y + top, b + 2, y + low) { drawText(l, c, at) }
    else clipRect(a, y + top, b + 2, y + low) { drawText(l, Brush.horizontalGradient(listOf(c, c.copy(alpha = 0f)), x, x + soft), at) }
}

/** Three dots: a light goes over them, and the one that grows pushes the others aside. */
private fun DrawScope.row(x: Float, y: Float, size: Float, front: Float, scale: Float, all: Float, dim: Color, lit: Color) {
    val gap = size * 0.64f
    val grown = FloatArray(3); val light = FloatArray(3)
    for (i in 0..2) { val d = front - (i + 0.5f); val peak = exp(-d * d / (2 * 0.62f * 0.62f)); light[i] = max(peak, 0.25f * smooth(front - i)); grown[i] = size * (1 + 0.26f * peak) * scale }
    val rest = (size * 3 + gap * 2) * scale
    var at = x + (rest - (grown.sum() + gap * 2 * scale)) / 2
    for (i in 0..2) { drawCircle(dim.mix(lit, 0.82f * light[i]).fade(all), grown[i] / 2, Offset(at + grown[i] / 2, y)); at += grown[i] + gap * scale }
}
private fun DrawScope.dots(x: Float, y: Float, size: Float, time: Pair<Float, Float>?, dim: Color, lit: Color) {
    var (all, scale, front) = Triple(1f, 1f, -9f)
    if (time != null) { val (gone, long) = time; front = (gone / max(long - 0.6f, 0.1f)).coerceIn(0f, 1f) * 3; val out = smooth((long - gone) / 0.6f); all = min(smooth(gone / 0.35f), out); scale = 0.6f + 0.4f * out }
    row(x, y, size, front, scale, all, dim.mix(lit, 0.08f), lit)
}

/** While they're looked for, the light goes across the dots again and again. */
@Composable
private fun Waiting(modifier: Modifier) {
    val colors = LocalColors.current
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { snapshotFlow { Sheet.v.value > 0.001f || Yield.full }.collectLatest { on -> if (on) while (true) withFrameNanos { t = it } } }
    Spacer(modifier.size(120.dp, 40.dp).drawBehind { row(0f, center.y, 12.dp.toPx(), ((t / 1e9 * 0.85) % 1.0).toFloat() * 4.6f - 0.8f, 1f, 1f, dim(colors.p), lit(colors.p)) })
}

/** Where the lyrics can come from, for a menu. */
fun lyricSources(): List<Item> = LyricsNow.all.mapIndexed { i, l -> Item.Do(if (i == LyricsNow.pick) Icons.CHECK else Icons.LYRICS, l.from, t(listOf("word by word", "line by line", "not timed")[l.kind.coerceIn(0, 2)])) { LyricsNow.choose(i) } }
