// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.lerp
import com.yesd3v.yieldmusic.look.mix
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** How high the row of tabs is, and the one with what plays over it. */
val TABS = 58.dp
val MINI = 60.dp
/** How far the bar stays from the screen's sides: that's where it flares out into the edge. */
private val OUT = 13.dp

/** Whether the bar is folded up into one row. It does that when you scroll on, and unfolds on the way back. */
@Stable
object Fold : NestedScrollConnection {
    var small by mutableStateOf(false)
    private var far = 0f
    var density = 2.6f
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val y = consumed.y
        if (abs(consumed.x) > abs(y)) return Offset.Zero
        if (y != 0f) {
            if (sign(y) != sign(far)) far = 0f
            far += y
            if (far < -46 * density) small = true else if (far > 34 * density) small = false
        }
        if (available.y > 1) small = false
        return Offset.Zero
    }
}

/** Where the song is, looked at a few times a second while it plays. */
@Composable
fun position(often: Long = 200): State<Double> = position(often, true)

@Composable
internal fun position(often: Long, active: Boolean): State<Double> {
    val at = remember { mutableDoubleStateOf(Stage.position) }
    val v = Stage.version
    LaunchedEffect(Stage.playing, Stage.current?.key, v, Stage.jumps, often, active) {
        if (!active) return@LaunchedEffect
        at.doubleValue = Stage.position
        while (Stage.playing) { delay(often); at.doubleValue = Stage.position }
        delay(120); at.doubleValue = Stage.position
    }
    return at
}

private val ICONS = mapOf(Tab.Home to Icons.HOME, Tab.Explore to Icons.GLOBE, Tab.Library to Icons.LIBRARY, Tab.Search to Icons.SEARCH)

/** The bar at the bottom, cut out of the screen's edge: what plays, and the four places. */
@Composable
fun BoxScope.BottomBar() {
    val some = Stage.current != null || Stage.far
    val typing = Yield.searching && Yield.tab == Tab.Search && imeUp()
    val fold by animateFloatAsState(if (Fold.small && some) 1f else 0f, springy(420f, 0.86f), label = "fold")
    val there by animateFloatAsState(if (some) 1f else 0f, springy(320f, 0.84f), label = "mini")
    val away by animateFloatAsState(if (typing) 1f else 0f, glide(220), label = "bar")
    val low = bottomInset()
    LaunchedEffect(Yield.tab, Yield.top) { Fold.small = false }
    val colors = LocalColors.current
    val shape = remember { TabShape(OUT, OUT, 24.dp) }
    Box(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .graphicsLayer { translationY = size.height * away }
            // (Its height goes along with the folding, without anything in it being measured again.)
            .layout { m, c ->
                val h = (low + lerp(TABS.value + MINI.value * there, MINI.value, fold).dp).roundToPx()
                val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                layout(p.width, h) { p.place(0, 0) }
            }
            .frost(shape, { androidx.compose.ui.graphics.Color.Transparent }, 26.dp, solid = { ground(it) }, tab = true)
            .wall().padding(horizontal = OUT)
    ) {
        if (there > 0.01f) Mini(Modifier.graphicsLayer { alpha = there.coerceIn(0f, 1f); translationY = (1 - there) * 30.dp.toPx() }, { fold })
        // The four places. Folded, only where you are and the search are left, at both sides of what plays.
        val at = Yield.tab
        val glideTo by animateFloatAsState(at.ordinal.toFloat(), springy(420f, 0.78f), label = "tab")
        Box(Modifier.fillMaxSize().drawBehind {
            // The light behind the place you're at.
            val v = 1 - fold
            if (v <= 0) return@drawBehind
            val each = size.width / 4
            val w = (each - 14.dp.toPx()).coerceAtMost(88.dp.toPx())
            val y = MINI.toPx() * there * v + 4.dp.toPx()
            drawRoundRect(colors.p.selected.fade(v * (if (colors.p.glass) 0.8f else 0.9f)), Offset(each * (glideTo + 0.5f) - w / 2, y), Size(w, TABS.toPx() - 5.dp.toPx()), CornerRadius(16.dp.toPx()))
        }) {
            for (t in Tab.entries) Place(t, at, { fold }, { there })
        }
    }
}

@Composable
private fun BoxScope.Place(t: Tab, at: Tab, fold: () -> Float, there: () -> Float) {
    val left = if (at == Tab.Search) Tab.Home else at
    val stays = t == left || t == Tab.Search
    val on by animateFloatAsState(if (t == at) 1f else 0f, glide(240), label = "on")
    Box(Modifier.layout { m, c ->
        val f = fold()
        val each = c.maxWidth / 4
        val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(each, TABS.roundToPx()))
        layout(c.maxWidth, c.maxHeight) {
            val open = each * t.ordinal
            val shut = if (t == Tab.Search) c.maxWidth - 28.dp.roundToPx() - each / 2 else 28.dp.roundToPx() - each / 2
            val y = lerp(MINI.toPx() * there(), 1.dp.toPx() + 6.dp.toPx(), f)
            p.placeWithLayer(lerp(open.toFloat(), (if (stays) shut else open).toFloat(), f).toInt(), y.toInt()) { alpha = if (stays) 1f else (1 - f * 2.2f).coerceIn(0f, 1f) }
        }
    }) {
        // (Folded, the one at the left unfolds the bar again.)
        val folded = Fold.small && (Stage.current != null || Stage.far)
        if (stays || !folded) Column(Modifier.fillMaxSize().then(if (folded) Modifier.padding(horizontal = 14.dp) else Modifier).tap(0.9f, t(t.name)) { if (Fold.small && t != Tab.Search) Fold.small = false else { if (t == Tab.Search && t == at && Yield.top == null) Yield.searching = true; Yield.pick(t) } }, horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(9.dp))
            Ico(ICONS[t]!!, 23.dp) { it.subtle.mix(it.accent, on) }
            Txt(t(t.name), type(10.5f, 600, align = TextAlign.Center), Modifier.padding(top = 5.dp).graphicsLayer { alpha = (1 - fold() * 2.4f).coerceIn(0f, 1f) }) { it.subtle.mix(it.accent, on) }
        }
    }
}

/** What plays, small: a tap or a pull upwards opens the player, a wipe goes to the next song or back. */
@Composable
private fun Mini(modifier: Modifier, fold: () -> Float) {
    val colors = LocalColors.current
    val s = Stage.current ?: run {
        // Controlled, and quiet: a tap leads back to the list of devices.
        val d = Sync.driven ?: return
        Row(modifier.fillMaxWidth().height(MINI).tap(0.985f, t("Devices")) { openDevices() }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Ico(iconOfDevice(d), 21.dp) { it.accent }
            Txt("${d.name} · ${t("Nothing is playing there")}", type(14f, 600), Modifier.weight(1f).padding(start = 12.dp))
        }
        return
    }
    val scope = rememberCoroutineScope()
    val aside = remember { Animatable(0f) }
    val seen by remember { derivedStateOf { Sheet.v.value < 1f && !Yield.full } }
    val at = position(500, seen)
    LaunchedEffect(s.key) { if (aside.value != 0f) { aside.snapTo(-aside.value * 0.6f); aside.animateTo(0f, springy(300f, 0.85f)) } }
    Row(modifier.layout { m, c ->
        val in_ = lerp(0f, 50.dp.toPx(), fold()).toInt()
        val p = m.measure(c.copy(minWidth = c.maxWidth - 2 * in_, maxWidth = c.maxWidth - 2 * in_, minHeight = MINI.roundToPx(), maxHeight = MINI.roundToPx()))
        layout(c.maxWidth, p.height) { p.place(in_, 0) }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            Sheet.near = true
            val v = VelocityTracker()
            v.addPosition(d.uptimeMillis, d.position)
            var way = 0 // 1 up, 2 sideways
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                v.addPosition(c.uptimeMillis, c.position)
                if (!c.pressed) {
                    if (way == 1) { c.consume(); Sheet.settle(-v.calculateVelocity().y, scope) }
                    if (way == 2) {
                        c.consume()
                        val x = aside.value
                        val far = 64.dp.toPx()
                        if (x < -far) Stage.skip() else if (x > far) Stage.previous() else scope.launch { aside.animateTo(0f, springy()) }
                        if (abs(x) > far) scope.launch { aside.animateTo(sign(x) * size.width * 0.5f, glide(110)); aside.snapTo(-sign(x) * 60.dp.toPx()); aside.animateTo(0f, springy(300f, 0.85f)) }
                    }
                    break
                }
                val by = c.position - d.position
                if (way == 0 && by.y < -viewConfiguration.touchSlop && -by.y > abs(by.x)) way = 1
                if (way == 0 && abs(by.x) > viewConfiguration.touchSlop && abs(by.x) > abs(by.y)) way = 2
                val step = c.position - c.previousPosition
                if (way == 1) { c.consume(); Sheet.pull(-step.y, scope) }
                if (way == 2) { c.consume(); val x = aside.value + step.x * 0.8f; scope.launch { aside.snapTo(x) } }
            }
        }
    }.tap(0.985f, "${s.title}, ${s.artist}", held = { Yield.menu(s, at = it) }) { Yield.player = true }
        .drawBehind {
            // How far along it is: a fine line, right under it.
            val part = if (Stage.length > 0) (at.value / Stage.length).toFloat().coerceIn(0f, 1f) else 0f
            val (x, w) = 12.dp.toPx() to size.width - 24.dp.toPx()
            val y = size.height - 2.dp.toPx()
            val v = 1 - 0.4f * fold()
            drawRoundRect(colors.p.rail.fade(0.3f * v), Offset(x, y), Size(w, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
            drawRoundRect(colors.p.accent.fade(v), Offset(x, y), Size(w * part, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        }.padding(start = 9.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).onPlaced { Sheet.mini = Rect(it.boundsInRoot().topLeft, Size(it.size.width.toFloat(), it.size.height.toFloat())) }.graphicsLayer { alpha = if (Sheet.v.value > 0.001f) 0f else 1f }) { SongCover(s, SmallShape, Modifier.fillMaxSize(), 160) }
        Column(Modifier.weight(1f).padding(start = 11.dp).graphicsLayer { translationX = aside.value; alpha = (1 - abs(aside.value) / (130.dp.toPx())).coerceIn(0f, 1f) }) {
            Row(verticalAlignment = Alignment.CenterVertically) { Moving(s.title, type(14.5f, 700), Modifier.weight(1f, false), Stage.playing && !Yield.player); Marks(s, 5.dp) }
            Sync.driven?.let { d -> Row(Modifier.padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) { Ico(iconOfDevice(d), 13.dp) { it.accent }; Moving("${d.name} · ${s.artist}", type(12.5f, 600), Modifier.padding(start = 4.dp), Stage.playing && !Yield.player) { it.accent } } }
                ?: Moving(s.artist, type(12.5f, 500), Modifier.padding(top = 1.dp), Stage.playing && !Yield.player) { it.subtle }
        }
        Box(Modifier.size(46.dp).tap(0.82f, t(if (Stage.playing) "Pause" else "Play")) { Stage.toggle() }, Alignment.Center) { if (Stage.busy) Spinner(21.dp) { it.text } else PlayPause(Stage.playing, 25.dp) }
        // Folded there's less room: only Play is left.
        Box(Modifier.layout { m, c -> val w = lerp(42.dp.toPx(), 0f, fold()).toInt().coerceAtLeast(0); val p = m.measure(c.copy(minWidth = 0, maxWidth = 42.dp.roundToPx())); layout(w, p.height) { p.placeWithLayer(0, 0) { alpha = (1 - fold() * 1.6f).coerceIn(0f, 1f) } } }) { IconButton(Icons.NEXT, t("Next"), box = 42.dp, icon = 23.dp, ink = { it.text }) { Stage.skip() } }
    }
}

/** Whether the keyboard is up. */
@Composable
fun imeUp(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 200
