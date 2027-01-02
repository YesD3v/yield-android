// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Notice
import com.yesd3v.yieldmusic.Sign
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What lies over everything while a menu or a sheet is open: the page out of focus, or darker in Halftone. */
fun Modifier.veil(v: () -> Float, strength: Float = 1f): Modifier = frost(RectangleShape, { if (it.light) Color.White.copy(alpha = 0.30f * strength) else Color.Black.copy(alpha = 0.34f * strength) }, 18.dp, solid = { Color.Black.copy(alpha = (if (it.light) 0.42f else 0.66f) * strength) }, shown = v, line = false)

/** The menu: the page behind goes out of focus, what was held comes forward as a card, and its choices grow out of where it was. */
@Composable
fun MenuLayer() {
    val m = Yield.menu
    var kept by remember { mutableStateOf<Yield.Menu?>(null) }
    val v = remember { Animatable(0f) }
    val focus = LocalFocusManager.current
    val keys = LocalSoftwareKeyboardController.current
    LaunchedEffect(m) { if (m != null) { focus.clearFocus(); keys?.hide(); kept = m; v.animateTo(1f, springy(430f, 0.8f)) } else if (kept != null) { v.animateTo(0f, glide(170)); kept = null } }
    val n = m ?: kept ?: return
    BackHandler(m != null) { Yield.menu = null }
    val top = topInset() + 10.dp
    val nav = bottomInset()
    val ime = WindowInsets.ime
    val card = n.title.isNotEmpty()
    val from = n.at
    androidx.compose.runtime.key(n) {
        var inside by remember { mutableStateOf<Item.More?>(null) }
        val anchorY = remember { IntArray(1) { -1 } }
        BackHandler(inside != null) { inside = null }
        Layout({
            Box(Modifier.fillMaxSize().veil({ v.value.coerceIn(0f, 1f) }).wall { Yield.menu = null })
            Panel(n, inside, { inside = it }, Modifier.width(272.dp))
            if (card) Card(n)
        }) { ms, c ->
            val (w, h) = c.maxWidth to c.maxHeight
            val low = maxOf(nav.roundToPx(), ime.getBottom(this)) + 14.dp.roundToPx()
            val veil = ms[0].measure(c)
            val side = 34.dp.roundToPx()
            val held = ms.getOrNull(2)?.measure(Constraints.fixedWidth(w - 2 * side))
            val gap = 10.dp.roundToPx()
            val room = h - top.roundToPx() - low - (held?.let { it.height + gap } ?: 0)
            val panel = ms[1].measure(Constraints(maxWidth = w - 2 * side, maxHeight = room.coerceIn(0, (h * 0.66f).toInt())))
            val all = panel.height + (held?.let { it.height + gap } ?: 0)
            val (lo, hi) = top.roundToPx() to (h - low - all).coerceAtLeast(top.roundToPx())
            val at = from ?: Rect(w / 2f, h / 2f, w / 2f, h / 2f)
            val x: Int
            val y: Int
            if (held != null) {
                x = side
                val want = if (inside != null && anchorY[0] >= 0) anchorY[0] else at.top.toInt() - 14.dp.roundToPx()
                y = want.coerceIn(lo, hi)
            } else {
                x = (at.right.toInt() - panel.width).coerceIn(12.dp.roundToPx(), w - panel.width - 12.dp.roundToPx())
                val under = at.bottom.toInt() + 8.dp.roundToPx()
                val raw = if (from == null) hi else if (under <= hi) under else (at.top.toInt() - 8.dp.roundToPx() - panel.height).let { if (it >= lo) it else hi }
                y = if (inside != null && anchorY[0] >= 0) anchorY[0].coerceIn(lo, hi) else raw
            }
            if (inside == null) anchorY[0] = y
            layout(w, h) {
                veil.place(0, 0)
                val py = y + (held?.let { it.height + gap } ?: 0)
                panel.placeWithLayer(x, py) {
                    val t = v.value
                    transformOrigin = if (held != null) TransformOrigin(0.12f, -0.04f) else TransformOrigin(((at.center.x - x) / panel.width).coerceIn(0f, 1f), ((at.center.y - py) / panel.height).coerceIn(-0.1f, 1.1f))
                    val s = 0.42f + 0.58f * t
                    scaleX = s; scaleY = s
                    alpha = (t * 1.7f).coerceIn(0f, 1f)
                }
                held?.placeWithLayer(x, y) {
                    // It lifts off from where it was.
                    val t = v.value
                    translationX = (at.center.x - (x + held.width / 2f)) * (1 - t)
                    translationY = (at.center.y - (y + held.height / 2f)) * (1 - t)
                    val s = 0.72f + 0.28f * t
                    scaleX = s; scaleY = s
                    alpha = (t * 2f).coerceIn(0f, 1f)
                }
            }
        }
    }
}

@Composable
private fun Card(n: Yield.Menu) {
    Row(Modifier.fillMaxWidth().tap(0.97f, n.title) { val o = n.open; Yield.menu = null; o?.invoke() }.frost(SoftShape(20.dp), { it.menu }, 30.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(n.image, if (n.round) CircleShape else RoundedCornerShape(11.dp), Modifier.size(62.dp), 220)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Txt(n.title, type(16.5f, 700))
            if (n.subtitle.isNotEmpty()) Txt(n.subtitle, type(14f, 500), Modifier.padding(top = 1.dp)) { it.subtle }
            if (n.about.isNotEmpty()) Txt(n.about, type(13f, 500), Modifier.padding(top = 1.dp)) { it.faint }
        }
        if (n.open != null) Ico(Icons.RIGHT, 17.dp, Modifier.padding(end = 4.dp)) { it.subtle }
    }
}

/** A thin bar at the side of something short that scrolls. */
fun Modifier.slimBar(s: ScrollState, colors: Colors) = drawWithContent {
    drawContent()
    if (s.maxValue in 1 until Int.MAX_VALUE) {
        val all = size.height + s.maxValue
        val h = (size.height * size.height / all).coerceAtLeast(28.dp.toPx())
        val y = (size.height - h - 12.dp.toPx()) * s.value / s.maxValue + 6.dp.toPx()
        drawRoundRect(colors.p.text.copy(alpha = 0.28f), Offset(size.width - 6.dp.toPx(), y), Size(3.dp.toPx(), h), CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun Panel(n: Yield.Menu, inside: Item.More?, setInside: (Item.More?) -> Unit, modifier: Modifier) {
    val colors = LocalColors.current
    Box(modifier.frost(SoftShape(22.dp), { it.menu }, 34.dp).wall()) {
        AnimatedContent(inside, transitionSpec = {
            val on = if (targetState != null) 1 else -1
            ContentTransform(slideInHorizontally(glide(300)) { it / 3 * on } + fadeIn(glide(240)), slideOutHorizontally(glide(260)) { -it / 3 * on } + fadeOut(glide(130)), sizeTransform = SizeTransform(true) { _, _ -> springy(420f, 0.9f) })
        }, label = "menu") { more ->
            val s = rememberScrollState()
            Column(Modifier.slimBar(s, colors).clipToBounds().verticalScroll(s, overscrollEffect = rememberRubber()).padding(vertical = 7.dp)) {
                if (more != null) {
                    Entry(Icons.BACK, more.text, "", { it.subtle }, bold = true) { setInside(null) }
                    Rule()
                }
                for (i in remember(more) { more?.items?.invoke() ?: n.items }) when (i) {
                    is Item.Do -> Entry(i.icon, i.text, i.about, { if (i.red) it.error else it.text }) { Yield.menu = null; i.act() }
                    is Item.More -> Entry(i.icon, i.text, i.about, { it.text }, true) { setInside(i) }
                    is Item.Pair -> Row(Modifier.fillMaxWidth().height(70.dp)) { Big(i.a, Modifier.weight(1f)); Spacer(Modifier.width(1.dp).height(46.dp).align(Alignment.CenterVertically).drawBehind { drawRect(colors.p.divider) }); Big(i.b, Modifier.weight(1f)) }
                    is Item.Sure -> Asks(i)
                    Item.Line -> Rule()
                }
            }
        }
    }
}

@Composable
private fun Rule() { val colors = LocalColors.current; Spacer(Modifier.fillMaxWidth().height(13.dp).drawBehind { drawRect(colors.p.divider, Offset(18.dp.toPx(), 6.dp.toPx()), Size(size.width - 36.dp.toPx(), 1.dp.toPx())) }) }

@Composable
private fun Big(i: Item.Do, modifier: Modifier) = Column(modifier.height(70.dp).tap(0.93f, i.text) { Yield.menu = null; i.act() }.padding(horizontal = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    if (i.icon === Icons.HEART_FULL) Ico(i.icon, 24.dp) { it.accent } else Ico(i.icon, 24.dp)
    Txt(i.text, type(12.5f, 500, line = 1.12f, align = androidx.compose.ui.text.style.TextAlign.Center), Modifier.padding(top = 6.dp), 2)
}

@Composable
private fun Entry(i: com.yesd3v.yieldmusic.look.Icon, text: String, about: String, ink: Ink, more: Boolean = false, bold: Boolean = false, act: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).tap(0.97f, text, act = act).padding(start = 18.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Ico(i, 21.dp, ink = ink)
        Column(Modifier.weight(1f).padding(start = 15.dp, top = 6.dp, bottom = 6.dp)) {
            Txt(text, type(15.5f, if (bold) 700 else 500, line = 1.2f), lines = 2, ink = ink)
            if (about.isNotEmpty()) Txt(about, type(12.5f, 500)) { it.subtle }
        }
        if (more) Ico(Icons.RIGHT, 14.dp) { it.faint }
    }
}

/** Something that can't be undone asks once more, in its own place. */
@Composable
private fun Asks(i: Item.Sure) {
    var sure by remember { mutableStateOf(false) }
    val v by animateFloatAsState(if (sure) 1f else 0f, glide(200), label = "sure")
    LaunchedEffect(sure) { if (sure) { delay(3500); sure = false } }
    val colors = LocalColors.current
    Box(Modifier.drawBehind { if (v > 0) drawRoundRect(colors.p.error.copy(alpha = 0.14f * v), Offset(8.dp.toPx(), 0f), Size(size.width - 16.dp.toPx(), size.height), CornerRadius(12.dp.toPx())) }) {
        Entry(i.icon, if (sure) i.asks else i.text, "", { it.error }, bold = sure) { if (sure) { Yield.menu = null; i.act() } else sure = true }
    }
}

// ---------------------------------------------------------------- what Yield has to say

/** The pill at the top: it drops in, says what happened, and goes again. A tap does something about it, a push upwards sends it off. */
@Composable
fun BoxScope.NoticePill() {
    val n = Yield.notice
    var kept by remember { mutableStateOf<Notice?>(null) }
    if (n != null && kept !== n) kept = n
    val v by animateFloatAsState(if (n != null) 1f else 0f, if (n != null) springy(330f, 0.72f) else glide(240), label = "notice")
    LaunchedEffect(n == null) { if (n == null) { delay(420); kept = null } }
    val s = n ?: kept ?: return
    val scope = rememberCoroutineScope()
    val push = remember { Animatable(0f) }
    LaunchedEffect(s.number) { push.snapTo(0f) }
    val inset = topInset()
    val colors = LocalColors.current
    Row(Modifier.align(Alignment.TopCenter).padding(top = inset + 6.dp, start = 18.dp, end = 18.dp).graphicsLayer { translationY = -(1 - v) * (size.height + inset.toPx() + 16.dp.toPx()) + push.value; val k = 0.9f + 0.1f * v; scaleX = k; scaleY = k }
        .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (push.value < -18.dp.toPx()) Yield.notice?.let { Yield.drop(it.number) } else scope.launch { push.animateTo(0f, springy()) } }) { c, dy -> c.consume(); scope.launch { push.snapTo((push.value + dy).coerceAtMost(10f)) } } }
        .tap(0.96f, s.text) { val c = s.click; if (c != null) { if (s.sign != Sign.Busy) Yield.drop(s.number); c() } }
        .widthIn(max = 420.dp).frost(SoftShape(19.dp), { it.toast }, 26.dp).padding(start = 15.dp, end = 18.dp).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp), Alignment.Center) {
            when (s.sign) {
                Sign.Busy -> if (s.part != null) { val part by animateFloatAsState(s.part, glide(300), label = "part"); Spacer(Modifier.size(19.dp).drawBehind { val w = 2.6.dp.toPx(); val r = Size(size.width - w, size.height - w); drawArc(colors.p.text.copy(alpha = 0.18f), 0f, 360f, false, Offset(w / 2, w / 2), r, style = Stroke(w)); drawArc(colors.p.accent, -90f, 360 * part.coerceAtLeast(0.02f), false, Offset(w / 2, w / 2), r, style = Stroke(w, cap = StrokeCap.Round)) }) } else Spinner(18.dp)
                Sign.Done -> Ico(Icons.CHECK, 20.dp) { it.accent }
                Sign.Error -> Ico(Icons.HELP, 20.dp) { it.error }
                Sign.Info -> Ico(Icons.ABOUT, 20.dp) { it.accent }
            }
        }
        AnimatedContent(s.text.takeIf { s.sign != Sign.Busy } ?: "", transitionSpec = { ContentTransform(fadeIn(glide(220)), fadeOut(glide(120))) }, label = "words") { w -> Txt(w.ifEmpty { s.text }, type(14f, 600, line = 1.25f), Modifier.padding(start = 11.dp, top = 9.dp, bottom = 9.dp), 3) }
    }
}

// ---------------------------------------------------------------- sheets

/** A sheet that grows out of the lower edge, cut out like the bar. Pulled down it goes away. */
@Composable
fun <T : Any> Drawer(of: T?, close: () -> Unit, scrolls: Boolean = true, content: @Composable ColumnScope.(T) -> Unit) {
    var kept by remember { mutableStateOf<T?>(null) }
    val v = remember { Animatable(0f) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(of) { if (of != null) { kept = of; pull.snapTo(0f); v.animateTo(1f, springy(330f, 0.88f)) } else if (kept != null) { v.animateTo(0f, glide(230)); kept = null; pull.snapTo(0f) } }
    val n = of ?: kept ?: return
    BackHandler(of != null, close)
    val low = bottomInset()
    val colors = LocalColors.current
    fun end(speed: Float) { if (pull.value > 260f || speed > 1400f && pull.value > 20f) close() else scope.launch { pull.animateTo(0f, springy()) } }
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull.value <= 0 || available.y >= 0) return Offset.Zero
                val used = available.y.coerceAtLeast(-pull.value)
                scope.launch { pull.snapTo(pull.value + used) }
                return Offset(0f, used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
                scope.launch { pull.snapTo(pull.value + available.y * 0.8f) }
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity { if (pull.value <= 0) return Velocity.Zero; end(available.y); return available }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().veil({ v.value.coerceIn(0f, 1f) }, 0.8f).wall(close))
        Column(Modifier.align(Alignment.BottomCenter).padding(top = topInset() + 24.dp).fillMaxWidth().imePadding().graphicsLayer { translationY = (1 - v.value) * (size.height + 40) + pull.value.coerceAtLeast(0f) }
            .frost(TabShape(12.dp, 12.dp, 28.dp), { it.sheet }, 34.dp, solid = { ground(it) }, tab = true, glow = 0.3f).wall().padding(horizontal = 12.dp).nestedScroll(nested)) {
            Box(Modifier.fillMaxWidth().height(24.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { end(0f) }) { c, dy -> c.consume(); scope.launch { pull.snapTo(pull.value + dy) } } }.drawBehind { drawRoundRect(colors.p.text.copy(alpha = 0.26f), Offset(center.x - 18.dp.toPx(), 9.dp.toPx()), Size(36.dp.toPx(), 4.5.dp.toPx()), CornerRadius(3.dp.toPx())) })
            val s = rememberScrollState()
            Column((if (scrolls) Modifier.weight(1f, false).slimBar(s, colors).clipToBounds().verticalScroll(s, overscrollEffect = rememberRubber()) else Modifier.weight(1f, false)).padding(bottom = low + 14.dp)) { content(n) }
        }
    }
}

/** A sheet's head: its name in the middle, a cross and a check at the sides. */
@Composable
fun DrawerHead(title: String, close: () -> Unit, done: (() -> Unit)? = null, about: String = "") {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassButton(Icons.CLOSE, t("Close"), icon = 17.dp) { close() }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Txt(title, type(17f, 700, true)); if (about.isNotEmpty()) Txt(about, type(12.5f, 500)) { it.subtle } }
        if (done != null) { val colors = LocalColors.current; Box(Modifier.size(44.dp, 40.dp).tap(0.9f, t("Done"), act = done).drawBehind { drawRoundRect(colors.p.accent, cornerRadius = CornerRadius(13.dp.toPx())) }, Alignment.Center) { Ico(Icons.CHECK, 21.dp) { it.onAccent } } } else Spacer(Modifier.width(44.dp))
    }
}
