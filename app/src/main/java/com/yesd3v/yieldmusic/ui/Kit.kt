// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yesd3v.yieldmusic.R
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Ai
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.Palette
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.look.palette
import kotlinx.coroutines.launch
import java.util.IdentityHashMap
import kotlin.math.min

/** The colors as they are now. They're only read while drawing, so when the accent glides from one cover's to the next, nothing has to be laid out again. */
@Stable
class Colors(first: Palette) { var p by mutableStateOf(first) }
val Bright = Colors(palette(false, false, Color.White))
/** The player is always dark. */
val Dark = Colors(palette(false, false, Color.White))
val LocalColors = staticCompositionLocalOf { Bright }
typealias Ink = (Palette) -> Color

/** Slows down on the way, like everything in Yield. */
val Ease: Easing = Easing { t -> val u = 1 - t; 1 - u * u * u * u }
val Soft: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
fun <T> glide(ms: Int = 260) = tween<T>(ms, easing = Ease)
fun <T> springy(stiff: Float = 420f, damp: Float = 0.82f) = spring<T>(damp, stiff)

/** Whether the UI is in the foreground and interactive; hidden tickers stop while this is false. */
@Composable
internal fun rememberResumed(): State<Boolean> {
    val owner = LocalLifecycleOwner.current
    val resumed = remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed.value = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        resumed.value = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

// ---------------------------------------------------------------- words

private fun face(weight: Int, size: Float) = Font(R.font.inter, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", size)))
private val Small = FontFamily(face(400, 14f), face(500, 14f), face(560, 14f), face(700, 14f), face(800, 14f))
private val Mid = FontFamily(face(400, 20f), face(500, 20f), face(560, 20f), face(700, 20f), face(800, 20f))
private val Big = FontFamily(face(400, 32f), face(500, 32f), face(560, 32f), face(700, 32f), face(800, 32f))

/** How words look: the same letters as on the desktop, wider for headings. */
fun type(size: Float, weight: Int = 500, display: Boolean = false, stretch: Float = 1f, line: Float = 1.3f, align: TextAlign = TextAlign.Unspecified) = TextStyle(
    fontFamily = if (display || size >= 26) Big else if (size >= 18) Mid else Small, fontWeight = FontWeight(if (weight == 600) 560 else weight), fontSize = size.sp, lineHeight = line.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None), textGeometricTransform = if (stretch != 1f) TextGeometricTransform(stretch) else null, textAlign = align,
    letterSpacing = if (display) (-0.01).em else 0.em,
)
fun heading(size: Float) = type(size, 700, true, 1.16f, 1.2f)

/** Words. Ones that don't fit on their line fade out at its end. */
@Composable
fun Txt(text: String, style: TextStyle, modifier: Modifier = Modifier, lines: Int = 1, ink: Ink = { it.text }) {
    val colors = LocalColors.current
    var over by remember { mutableStateOf(false) }
    val one = lines == 1
    BasicText(text, if (one && over) modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val w = min(size.width * 0.4f, 26.dp.toPx())
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), size.width - w, size.width), Offset(size.width - w, 0f), Size(w, size.height), blendMode = BlendMode.DstOut)
    } else modifier, style, onTextLayout = { val o = one && it.didOverflowWidth; if (o != over) over = o }, overflow = if (one) TextOverflow.Clip else TextOverflow.Ellipsis, softWrap = !one, maxLines = lines, color = ColorProducer { ink(colors.p) })
}

/** A heading: its last word (the last two, when there are four or more) in the accent color. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, size: Float = 24f, style: TextStyle = heading(size), lines: Int = 1) {
    val colors = LocalColors.current
    val words = remember(text) { text.split(' ').filter { it.isNotEmpty() } }
    val tail = if (words.size >= 4) 2 else if (words.size >= 2) 1 else 0
    val m = androidx.compose.ui.text.rememberTextMeasurer(2)
    val wide = remember(text, style) { m.measure(text, style, softWrap = false, maxLines = 1).size.width + 2 }
    val plain = colors.p.glass || tail == 0
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        // One that doesn't fit is a little smaller; one that's much too long goes on in a second line.
        val k = if (wide <= room) 1f else (room / wide.toFloat() * 0.98f).coerceAtLeast(0.8f)
        val s = if (k < 1f) style.copy(fontSize = style.fontSize * k) else style
        if (wide * k > room + 1) { if (plain) Txt(text, s, lines = maxOf(2, lines)) else androidx.compose.foundation.layout.Column { Txt(words.dropLast(tail).joinToString(" "), s, lines = 2); Txt(words.takeLast(tail).joinToString(" "), s) { it.accent } } }
        else if (plain) Txt(text, s) else Row(verticalAlignment = Alignment.CenterVertically) { Txt(words.dropLast(tail).joinToString(" ") + " ", s); Txt(words.takeLast(tail).joinToString(" "), s) { it.accent } }
    }
}

// ---------------------------------------------------------------- icons

private class Shapes(i: Icon) {
    val stroke: Path? = i.stroke.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() }
    val fill: Path? = i.fill.takeIf { it.isNotEmpty() }?.let { PathParser().parsePathString(it).toPath() }
    /** Lines and plates grown together into one outline: see-through, there'd be a seam wherever the two meet. (Done large, so its curves stay round.) */
    val whole: Path? = runCatching {
        val (lines, plates) = (stroke ?: return@runCatching null) to (fill ?: return@runCatching null)
        val big = android.graphics.Matrix().apply { setScale(64f, 64f) }
        val line = android.graphics.Path(lines.asAndroidPath()).apply { transform(big) }
        val out = android.graphics.Path()
        android.graphics.Paint().apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = i.weight * 64; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND }.getFillPath(line, out)
        out.op(android.graphics.Path(plates.asAndroidPath()).apply { transform(big) }, android.graphics.Path.Op.UNION)
        out.transform(android.graphics.Matrix().apply { setScale(1 / 64f, 1 / 64f) })
        out.asComposePath()
    }.getOrNull()
}
private val shapes = IdentityHashMap<Icon, Shapes>()
private fun shapes(i: Icon) = shapes.getOrPut(i) { Shapes(i) }
val MarkPath: Path by lazy { PathParser().parsePathString(Icons.MARK).toPath() }

/** Draws an icon `side` pixels big around a point. */
fun DrawScope.icon(i: Icon, center: Offset, side: Float, c: Color, bold: Float = 0f, turn: Float = 0f) {
    val s = shapes(i)
    val k = side / 24f
    withTransform({
        translate(center.x - 12 * k, center.y - 12 * k)
        scale(k, k, Offset.Zero)
        if (i.mirror) scale(-1f, 1f, Offset(12f, 12f))
        if (turn != 0f) rotate(turn, Offset(12f, 12f))
    }) {
        if (s.whole != null && bold == 0f) return@withTransform drawPath(s.whole, c)
        s.fill?.let { drawPath(it, c) }
        s.stroke?.let { drawPath(it, c, style = Stroke(i.weight + bold, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

@Composable
fun Ico(i: Icon, size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.text }) {
    val colors = LocalColors.current
    Spacer(modifier.size(size).drawBehind { icon(i, center, this.size.minDimension, ink(colors.p)) })
}

/** An icon that turns into another one when it changes. */
@Composable
fun Morph(i: Icon, size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.text }) {
    val colors = LocalColors.current
    var now by remember { mutableStateOf(i) }
    var old by remember { mutableStateOf<Icon?>(null) }
    val v = remember { Animatable(1f) }
    LaunchedEffect(i) { if (i !== now) { old = now; now = i; v.snapTo(0f); v.animateTo(1f, glide(320)); old = null } }
    Spacer(modifier.size(size).drawBehind {
        val c = ink(colors.p)
        val t = v.value
        old?.let { o -> val s = 1 - (t * 1.6f).coerceAtMost(1f); if (s > 0) icon(o, center, this.size.minDimension * (0.5f + 0.5f * s), c.fade(s), turn = 40 * (1 - s)) }
        icon(now, center, this.size.minDimension * (0.5f + 0.5f * t), c.fade(t), turn = -40 * (1 - t))
    })
}

/** Yield's mark. */
fun DrawScope.mark(r: Rect, c: Color) {
    val k = min(r.width / 171.92f, r.height / 158f)
    withTransform({ translate(r.center.x, r.center.y + 15 * k); scale(k, k, Offset.Zero) }) { drawPath(MarkPath, c) }
}

// ---------------------------------------------------------------- touching

/** Something to tap: it gives in a little while it's held. `rect` in `held` is where it is, for a menu that grows out of it. */
fun Modifier.tap(give: Float = 0.96f, label: String? = null, held: ((Rect) -> Unit)? = null, down: (() -> Unit)? = null, act: () -> Unit): Modifier = composed {
    val scope = rememberCoroutineScope()
    val v = remember { Animatable(0f) }
    val hap = LocalHapticFeedback.current
    val on by rememberUpdatedState(act)
    val hold by rememberUpdatedState(held)
    val first by rememberUpdatedState(down)
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val holds = held != null
    this.onGloballyPositioned { at = it }.semantics { role = Role.Button; if (label != null) contentDescription = label; onClick { on(); true } }
        .graphicsLayer { val s = 1 - (1 - give) * v.value; scaleX = s; scaleY = s }
        .pointerInput(holds) {
            detectTapGestures(
                onPress = {
                    val j = scope.launch { kotlinx.coroutines.delay(40); first?.invoke(); v.animateTo(1f, tween(110)) }
                    tryAwaitRelease()
                    j.cancel()
                    scope.launch { if (v.value < 0.5f) v.animateTo(0.6f, tween(60)); v.animateTo(0f, springy(500f, 0.6f)) }
                },
                onLongPress = if (holds) { { hap.performHapticFeedback(HapticFeedbackType.LongPress); at?.let { hold?.invoke(it.boundsInRoot()) } } } else null,
                onTap = { on() },
            )
        }
}

/** Taps end here: nothing under it hears them. */
fun Modifier.wall(act: () -> Unit = {}) = pointerInput(Unit) { detectTapGestures { act() } }

/** Follows whether something is being touched, without taking the touch. */
fun Modifier.touching(on: (Boolean) -> Unit) = pointerInput(Unit) { awaitEachGesture { awaitFirstDown(false); on(true); do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed }); on(false) } }

// ---------------------------------------------------------------- what things are made of

fun DrawScope.edge(stops: List<Pair<Float, Color>>, radius: Float, width: Float = 1.dp.toPx()) {
    if (stops.isEmpty()) return
    val h = width / 2
    drawRoundRect(Brush.verticalGradient(*stops.toTypedArray()), Offset(h, h), Size(size.width - width, size.height - width), CornerRadius(radius - h), style = Stroke(width))
}

/** What quiet buttons are made of: glass with a little frost on it, lit from above, or in Halftone a clean plate with a thin line in the cover's color. `v`: how much of it is there. */
fun DrawScope.quiet(p: Palette, radius: Float, v: Float = 1f) {
    val w = Color.White
    if (p.glass) {
        val (top, low) = if (p.light) 0.78f to 0.5f else 0.23f to 0.11f
        drawRoundRect(Brush.verticalGradient(listOf(w.copy(alpha = top * v), w.copy(alpha = low * v))), cornerRadius = CornerRadius(radius))
        edge((if (p.light) listOf(0f to 0.95f, 0.4f to 0.6f, 1f to 0.45f) else listOf(0f to 0.42f, 0.4f to 0.16f, 1f to 0.1f)).map { it.first to w.copy(alpha = it.second * v) }, radius)
    } else {
        drawRoundRect(p.main.mix(p.accent.copy(alpha = 1f), 0.035f).fade(v), cornerRadius = CornerRadius(radius))
        edge(p.accent.fade(0.3f * v).let { listOf(0f to it, 1f to it) }, radius)
    }
}
/** What stands on a quiet button. */
val Palette.quietInk get() = if (glass) text else accent

/** A quiet button with an icon. */
@Composable
fun GlassButton(i: Icon, label: String, modifier: Modifier = Modifier, w: Dp = 44.dp, h: Dp = 40.dp, radius: Dp = 13.dp, icon: Dp = 21.dp, on: Boolean = false, busy: Boolean = false, act: () -> Unit) {
    val colors = LocalColors.current
    Box(modifier.size(w, h).tap(0.92f, label, act = act).drawBehind { quiet(colors.p, radius.toPx()); if (on) drawRoundRect(colors.p.selected, cornerRadius = CornerRadius(radius.toPx())) }, Alignment.Center) {
        if (busy) Spinner(icon * 0.8f) { it.quietInk } else Morph(i, icon) { it.quietInk }
    }
}

/** An icon to tap; `on` lights it up in the accent color. */
@Composable
fun IconButton(i: Icon, label: String, modifier: Modifier = Modifier, box: Dp = 44.dp, icon: Dp = 22.dp, on: Boolean = false, ink: Ink = { if (on) it.accent else it.subtle }, held: ((Rect) -> Unit)? = null, act: () -> Unit) {
    Box(modifier.size(box).tap(0.86f, label, held, act = act), Alignment.Center) { Morph(i, icon, ink = ink) }
}

/** A button with words: filled with the accent color, or quiet. */
@Composable
fun Pill(text: String, i: Icon? = null, modifier: Modifier = Modifier, strong: Boolean = false, h: Dp = 42.dp, size: Float = 15f, radius: Dp = 13.dp, act: () -> Unit) {
    val colors = LocalColors.current
    Row(modifier.height(h).tap(0.95f, text, act = act).drawBehind { if (strong) drawRoundRect(colors.p.accent, cornerRadius = CornerRadius(radius.toPx())) else quiet(colors.p, radius.toPx()) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        val ink: Ink = { if (strong) it.onAccent else it.quietInk }
        if (i != null) { Ico(i, 18.dp, ink = ink); Spacer(Modifier.width(9.dp)) }
        Txt(text, type(size, 600), ink = ink)
    }
}

/** One of a few choices. */
@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, h: Dp = 34.dp, i: Icon? = null, act: () -> Unit) {
    val colors = LocalColors.current
    val lit by animateFloatAsState(if (on) 1f else 0f, glide(240), label = "chip")
    Row(modifier.height(h).tap(0.94f, text, act = act).drawBehind { val r = 12.dp.toPx(); if (lit < 1) quiet(colors.p, r, 1 - lit); if (lit > 0) drawRoundRect(colors.p.accent.fade(lit), cornerRadius = CornerRadius(r)) }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(7.dp)) {
        if (i != null) Ico(i, 15.dp) { it.text.mix(it.onAccent, lit) }
        Txt(text, type(13.5f, 600)) { it.text.mix(it.onAccent, lit) }
    }
}

@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val t by animateFloatAsState(if (on) 1f else 0f, springy(520f, 0.75f), label = "switch")
    Spacer(modifier.size(48.dp, 29.dp).drawBehind {
        val p = colors.p
        val h = size.height
        drawRoundRect(p.switch.mix(p.accent, t.coerceIn(0f, 1f)), cornerRadius = CornerRadius(h / 2))
        val k = h - 9.dp.toPx()
        val wide = k + 5.dp.toPx() * (1 - kotlin.math.abs(2 * t - 1)).coerceAtLeast(0f)
        val m = 4.5.dp.toPx()
        drawRoundRect(if (p.light) Color.White else Color.White.mix(Color(0xFF101016), t.coerceIn(0f, 1f)), Offset(m + (size.width - 2 * m - wide) * t, m), Size(wide, k), CornerRadius(k / 2))
    })
}

/** A thin slider. While it's dragged it's thicker, and says where it is. */
@Composable
fun Slide(value: Float, modifier: Modifier = Modifier, h: Dp = 30.dp, thick: Dp = 5.dp, knob: Boolean = true, rail: Ink = { it.rail }, fill: Ink = { it.accent }, done: ((Float) -> Unit)? = null, moved: (Float) -> Unit) {
    val colors = LocalColors.current
    var held by remember { mutableStateOf<Float?>(null) }
    val on by rememberUpdatedState(moved)
    val end by rememberUpdatedState(done)
    val now by rememberUpdatedState(value)
    val big by animateFloatAsState(if (held != null) 1f else 0f, springy(600f, 0.8f), label = "slider")
    Spacer(modifier.height(h).pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            val start = now
            var last = d.position.x
            var v = start
            var dragging = false
            // It follows the finger from where it is, wherever that lands; a tap goes there.
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) { if (!dragging) { v = (d.position.x / size.width).coerceIn(0f, 1f); on(v) } else c.consume(); end?.invoke(v); break }
                val dx = c.position.x - last
                if (!dragging && kotlin.math.abs(c.position.x - d.position.x) > viewConfiguration.touchSlop / 2) { dragging = true; last = c.position.x; held = v; c.consume(); continue }
                if (!dragging && kotlin.math.abs(c.position.y - d.position.y) > viewConfiguration.touchSlop) break
                if (dragging) { v = (v + dx / size.width).coerceIn(0f, 1f); last = c.position.x; held = v; on(v); c.consume() }
            }
            held = null
        }
    }.drawBehind {
        val p = colors.p
        val t = thick.toPx() * (1 + 0.7f * big)
        val y = center.y - t / 2
        val v = (held ?: now).coerceIn(0f, 1f)
        drawRoundRect(rail(p), Offset(0f, y), Size(size.width, t), CornerRadius(t / 2))
        if (v > 0) drawRoundRect(fill(p), Offset(0f, y), Size((size.width * v).coerceAtLeast(t), t), CornerRadius(t / 2))
        if (knob) drawCircle(p.knob, 7.5.dp.toPx() + 2.dp.toPx() * big, Offset((size.width * v).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx()), center.y))
    })
}

@Composable
fun Spinner(size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.accent }) {
    val colors = LocalColors.current
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "turn")
    Spacer(modifier.size(size).drawBehind { val w = (this.size.minDimension * 0.13f).coerceAtLeast(1.8.dp.toPx()); drawArc(ink(colors.p), t.value, 250f, false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round)) })
}

/** The small E of explicit songs. */
@Composable
fun Explicit(modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    Spacer(modifier.size(15.dp).drawBehind { withTransform({ scale(size.width / 12.5f, size.width / 12.5f, Offset.Zero) }) { drawPath(EMark, colors.p.inactive) } })
}
/** The same with "AI" in it, for what's made with it. */
@Composable
fun AiMark(says: Ai.Says, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val why = t(says.why)
    Spacer(modifier.size(21.6.dp, 15.dp).semantics { contentDescription = why }.drawBehind { withTransform({ scale(size.height / 12.5f, size.height / 12.5f, Offset.Zero) }) { drawPath(AMark, colors.p.inactive) } })
}
private val AMark: Path by lazy { PathParser().parsePathString("M2.9,0 H15.1 A2.9,2.9 0 0 1 18,2.9 V9.6 A2.9,2.9 0 0 1 15.1,12.5 H2.9 A2.9,2.9 0 0 1 0,9.6 V2.9 A2.9,2.9 0 0 1 2.9,0 Z M3,9.5 L5.7,3 H7.5 L10.2,9.5 H8.55 L8.05,8.2 H5.15 L4.65,9.5 Z M5.65,6.9 H7.55 L6.6,4.45 Z M11.7,3 H13.3 V9.5 H11.7 Z").toPath().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd } }

/** Behind the title of a song that plays from a lossless file. */
@Composable
fun LosslessMark(s: Track, gap: Dp = 6.dp) {
    val what = if (Yield.set.lossless) com.yesd3v.yieldmusic.data.Local.lossless(s) else null
    if (what == null) return
    val colors = LocalColors.current
    Spacer(Modifier.width(gap))
    val said = "${t("Lossless")}: $what"
    Box(Modifier.semantics { contentDescription = said }) { Ico(Icons.LOSSLESS, 19.dp) { it.accent } }
}

/** What stands behind a song's title: that it's explicit, and that it's made with AI. YouTube is asked for its label here, once the song has been in sight for a moment. */
@Composable
fun Marks(s: Track, gap: Dp = 6.dp, gray: Boolean = false) {
    if (s.explicit == true) { Spacer(Modifier.width(gap)); Explicit(Modifier.gray(gray)) }
    Yield.ai(s)?.let { Spacer(Modifier.width(gap)); AiMark(it) }
    LaunchedEffect(s.key) { kotlinx.coroutines.delay(400); Ai.look(s, Yield.lookedFor) }
}
/** What's made with AI is gray; its mark isn't. */
fun Modifier.gray(on: Boolean) = if (on) graphicsLayer { alpha = 0.42f } else this
/** The mark on a cover. */
@Composable
fun AiChip(says: Ai.Says, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    Box(modifier.padding(7.dp).size(32.dp, 25.dp).drawBehind { drawRoundRect(colors.p.floor.copy(alpha = 0.82f), cornerRadius = CornerRadius(8.dp.toPx())) }, Alignment.Center) { AiMark(says) }
}
private val EMark: Path by lazy { PathParser().parsePathString("M2.9,0 H9.6 A2.9,2.9 0 0 1 12.5,2.9 V9.6 A2.9,2.9 0 0 1 9.6,12.5 H2.9 A2.9,2.9 0 0 1 0,9.6 V2.9 A2.9,2.9 0 0 1 2.9,0 Z M4.1,3 V9.5 H8.5 V8.05 H5.7 V6.95 H8.15 V5.55 H5.7 V4.45 H8.5 V3 Z").toPath().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd } }

/** A line between rows. */
@Composable
fun Line(modifier: Modifier = Modifier) { val colors = LocalColors.current; Spacer(modifier.height(1.dp).drawBehind { drawRect(colors.p.divider) }) }

/** The heart: it beats when a song is liked. */
@Composable
fun Heart(on: Boolean, size: Dp, modifier: Modifier = Modifier, off: Ink = { it.subtle }) {
    val colors = LocalColors.current
    val fill by animateFloatAsState(if (on) 1f else 0f, springy(500f, 0.55f), label = "heart")
    val pop = remember { Animatable(0f) }
    var was by remember { mutableStateOf(on) }
    LaunchedEffect(on) { if (on && !was) { pop.snapTo(0f); pop.animateTo(1f, tween(520, easing = Ease)); pop.snapTo(0f) }; was = on }
    Spacer(modifier.size(size).drawBehind {
        val s = this.size.minDimension
        val p = colors.p
        val t = pop.value
        if (t > 0 && t < 1) { // a ring and sparks fly off it
            drawCircle(p.accent.fade((1 - t) * 0.7f), s * (0.35f + 0.5f * t), center, style = Stroke(s * 0.09f * (1 - t)))
            for (i in 0 until 7) { val a = i * 6.2832f / 7 - 1.57f; val r = s * (0.5f + 0.42f * t); drawCircle(p.accent.fade(1 - t), s * 0.055f * (1 - t * 0.6f), Offset(center.x + r * kotlin.math.cos(a), center.y + r * kotlin.math.sin(a))) }
        }
        val f = fill.coerceAtLeast(0f)
        if (f < 1) icon(Icons.HEART, center, s, off(p).fade((1 - f).coerceIn(0f, 1f)))
        if (f > 0) icon(Icons.HEART_FULL, center, s * (0.6f + 0.4f * f), p.accent.fade(f.coerceAtMost(1f)))
    })
}

/** Play and pause as one shape: the triangle is two halves that straighten into the two bars. */
private val PLAY = floatArrayOf(9f, 5.6f, 13.4f, 8.45f, 13.4f, 14.95f, 9f, 17.8f, 13.4f, 8.45f, 18.5f, 11.7f, 18.5f, 11.7f, 13.4f, 14.95f)
private val PAUSE = floatArrayOf(5.75f, 5.5f, 9.25f, 5.5f, 9.25f, 18.5f, 5.75f, 18.5f, 14.75f, 5.5f, 18.25f, 5.5f, 18.25f, 18.5f, 14.75f, 18.5f)
@Composable
fun PlayPause(playing: Boolean, size: Dp, modifier: Modifier = Modifier, ink: Ink = { it.text }) {
    val colors = LocalColors.current
    val t by animateFloatAsState(if (playing) 1f else 0f, glide(300), label = "play")
    val path = remember { Path() }
    Spacer(modifier.size(size).drawBehind {
        val k = this.size.minDimension / 24
        path.rewind()
        for (h in 0..1) { for (i in 0 until 4) { val j = h * 8 + i * 2; val x = (PLAY[j] + (PAUSE[j] - PLAY[j]) * t) * k; val y = (PLAY[j + 1] + (PAUSE[j + 1] - PLAY[j + 1]) * t) * k; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close() }
        val c = ink(colors.p)
        drawPath(path, c)
        drawPath(path, c, style = Stroke(3 * k, join = StrokeJoin.Round, cap = StrokeCap.Round))
    })
}

/** Tells where something is, for a menu that grows out of it. */
fun Modifier.whereIs(at: (Rect) -> Unit) = onGloballyPositioned { at(it.boundsInRoot()) }
