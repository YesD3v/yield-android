// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.Play
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ROW = 60.dp

/** What comes next, and pulled down what was played. A row is moved by its handle, and wiped away to take it out. */
@Composable
fun QueueView(low: Dp) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val played = Play.history.asReversed()
    val real = Play.coming(400)
    /** While one is dragged: the order as it would be. */
    var order by remember { mutableStateOf<List<Pair<String, Play.Coming>>?>(null) }
    // (The same song can come more than once. Counted from the end, so the others keep their names when the first is played.)
    val named = remember(Play.version) { val times = HashMap<String, Int>(); real.asReversed().map { c -> val n = times.merge(c.song.key, 1, Int::plus)!!; "next ${c.song.key} $n" to c }.asReversed() }
    val coming = order ?: named
    val now by rememberUpdatedState(coming)
    val list = rememberLazyListState(if (played.isEmpty()) 0 else played.size + 1)
    var held by remember { mutableStateOf<String?>(null) }
    var off by remember { mutableFloatStateOf(0f) }
    var from by remember { mutableStateOf(0) }
    val rubber = rememberRubber()
    val finding = Play.looking && coming.isEmpty()

    fun swap() {
        val info = list.layoutInfo.visibleItemsInfo
        val me = info.firstOrNull { it.key == held } ?: return
        val mid = me.offset + me.size / 2f + off
        val over = info.firstOrNull { it.key != held && it.key.toString().startsWith("next ") && mid > it.offset && mid < it.offset + it.size } ?: return
        val l = now.toMutableList()
        val (a, b) = l.indexOfFirst { it.first == held } to l.indexOfFirst { it.first == over.key }
        if (a < 0 || b < 0) return
        // Only once it's past the other's middle.
        if (b > a && mid < over.offset + over.size * 0.5f || b < a && mid > over.offset + over.size * 0.5f) return
        l.add(b, l.removeAt(a))
        off += (me.offset - over.offset).toFloat()
        order = l
    }
    // Near the ends, the list goes on by itself.
    LaunchedEffect(held) {
        while (held != null && isActive) {
            androidx.compose.runtime.withFrameNanos {}
            val me = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == held } ?: continue
            val y = me.offset + off
            val (a, b) = 40 * density.density to list.layoutInfo.viewportEndOffset - with(density) { (low + ROW + 20.dp).toPx() }
            val by = if (y < a) (y - a) * 0.09f else if (y > b) (y - b) * 0.09f else 0f
            if (abs(by) > 0.5f) { val done = list.scrollBy(by.coerceIn(-26f, 26f)); off += done; swap() }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                val h = size.height
                val b = (h - low.toPx() + 6.dp.toPx()) / h
                drawRect(Brush.verticalGradient(0f to Color.Transparent, (14.dp.toPx() / h) to Color.Black, (b - 0.09f) to Color.Black, b to Color.Transparent), blendMode = BlendMode.DstIn)
            }, list, PaddingValues(top = 8.dp, bottom = low + 26.dp), overscrollEffect = rubber) {
                if (played.isNotEmpty()) {
                    item(key = "past") { Label(t("Recently played")) }
                    itemsIndexed(played, key = { i, s -> "past ${s.key} ${played.size - i}" }) { _, s -> Line(s, Modifier.animateItem(), 0.55f, { Play.list(listOf(s), 0, true) }, { Yield.menu(s, at = it) }) { IconButton(Icons.DOTS_THREE, t("More"), box = 46.dp, icon = 19.dp) { Yield.menu(s) } } }
                }
                item(key = "head") {
                    Row(Modifier.fillMaxWidth().animateItem().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label(t(if (finding || coming.firstOrNull()?.second?.let(Play::isFound) == true) "Songs you might like" else "Up next"), Modifier.weight(1f))
                        // Songs like these go on when it runs out.
                        val on = Yield.set.taste.keepPlaying
                        IconButton(Icons.SPARK, t("Keep playing"), box = 42.dp, icon = 20.dp, on = on) { Yield.change { copy(taste = taste.copy(keepPlaying = !taste.keepPlaying)) }; Yield.tell(t(if (Yield.set.taste.keepPlaying) "When the queue runs out, songs picked for you go on" else "The music stops when the queue runs out")) }
                        if (coming.isNotEmpty()) {
                            IconButton(Icons.NEW_LIST, t("Save the queue as a playlist"), box = 42.dp, icon = 20.dp) { Yield.player = false; Yield.edit(null, listOfNotNull(Play.current) + coming.map { it.second.song }) }
                            IconButton(Icons.REMOVE, t("Clear the queue"), box = 42.dp, icon = 19.dp) { Play.clear() }
                        }
                    }
                }
                if (finding) item(key = "finding") { GhostRows(6) }
                else if (coming.isEmpty()) item(key = "none") { Txt(t("Nothing queued. Hold a song down to play it next or add it to the queue."), type(14f, 500, line = 1.4f), Modifier.padding(horizontal = 22.dp, vertical = 8.dp), 4) { it.faint } }
                itemsIndexed(coming, key = { _, c -> c.first }) { i, (key, c) ->
                    val mine = held == key
                    val lift by animateFloatAsState(if (mine) 1f else 0f, springy(), label = "lift")
                    Wiped(Modifier.zIndex(if (mine) 1f else 0f).then(if (mine) Modifier else Modifier.animateItem()).graphicsLayer { translationY = if (mine) off else 0f; val k = 1 + 0.025f * lift; scaleX = k; scaleY = k }, lift, { Play.takeOut(c) }) {
                        Line(c.song, Modifier, 1f, { Play.play(c) }, { Yield.menu = Yield.Menu(Yield.songItems(c.song, null) + Item.Line + Item.Do(Icons.MINUS, t("Take it out of the queue"), red = true) { Play.takeOut(c) }, c.song.title, c.song.artist, c.song.album, Yield.coverOf(c.song), at = it) }, Play.isPick(c.song) || Play.isFound(c) && i > 0 && !Play.isFound(coming[i - 1].second)) {
                            Box(Modifier.size(48.dp, ROW).pointerInput(key) {
                                detectDragGestures(onDragStart = { from = now.indexOfFirst { it.first == key }; order = now; held = key; off = 0f },
                                    onDragEnd = { val to = now.indexOfFirst { it.first == key }; val was = off; held = null; off = 0f; if (to >= 0 && to != from) Play.move(from, to); order = null; scope.launch { was } },
                                    onDragCancel = { held = null; off = 0f; order = null }) { p, d -> p.consume(); off += d.y; swap() }
                            }, Alignment.Center) { Ico(Icons.HANDLE, 22.dp) { it.faint } }
                        }
                    }
                }
            }
            Scrollbar(list, rubber, 10.dp, low + 10.dp)
        }
    }
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) = Txt(text, type(18f, 700, true), modifier.padding(start = 22.dp, top = 11.dp, bottom = 9.dp))

@Composable
private fun Line(s: Track, modifier: Modifier, shown: Float, act: () -> Unit, held: (androidx.compose.ui.geometry.Rect) -> Unit, found: Boolean = false, tail: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().height(ROW).padding(start = 22.dp, end = 8.dp).graphicsLayer { alpha = shown }, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).height(ROW).tap(0.98f, "${s.title}, ${s.artist}", held, act = act), verticalAlignment = Alignment.CenterVertically) {
            SongCover(s, SmallShape, Modifier.size(46.dp))
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Txt(s.title, type(15.5f, 600), Modifier.weight(1f, false)); if (s.explicit == true) { Spacer(Modifier.width(6.dp)); Explicit() } }
                Row(verticalAlignment = Alignment.CenterVertically) { if (found) Ico(Icons.SPARK, 12.dp, Modifier.padding(end = 4.dp)) { it.accent }; Txt(s.artist, type(13f, 500), Modifier.padding(top = 1.dp)) { it.subtle } }
            }
        }
        tail()
    }
}

/** A row that can be wiped to the left, off the list. */
@Composable
private fun Wiped(modifier: Modifier, lift: Float, gone: () -> Unit, content: @Composable () -> Unit) {
    val x = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val colors = LocalColors.current
    val act by rememberUpdatedState(gone)
    Box(modifier.pointerInput(Unit) {
        detectHorizontalDragGestures(onDragEnd = { if (x.value < -size.width * 0.3f) scope.launch { x.animateTo(-size.width.toFloat(), glide(180)); act() } else scope.launch { x.animateTo(0f, springy()) } }, onDragCancel = { scope.launch { x.animateTo(0f, springy()) } }) { c, d -> c.consume(); scope.launch { x.snapTo((x.value + d).coerceAtMost(0f)) } }
    }.drawBehind {
        val v = x.value
        if (v < 0) {
            val on = (-v / (size.width * 0.3f)).coerceIn(0f, 1f)
            drawRoundRect(colors.p.error.copy(alpha = 0.16f + 0.14f * on), Offset(size.width + v + 6.dp.toPx(), 5.dp.toPx()), Size((-v - 14.dp.toPx()).coerceAtLeast(0f), size.height - 10.dp.toPx()), CornerRadius(12.dp.toPx()))
            if (-v > 46.dp.toPx()) icon(Icons.REMOVE, Offset(size.width - 34.dp.toPx(), center.y), (17 + 4 * on).dp.toPx(), colors.p.error.fade(on))
        }
        // Lifted, it stands on a plate of its own.
        if (lift > 0) drawRoundRect(colors.p.floor.mix(colors.p.text, 0.1f).fade(lift.coerceAtMost(1f) * 0.96f), Offset(9.dp.toPx(), 0f), Size(size.width - 14.dp.toPx(), size.height), CornerRadius(14.dp.toPx()))
    }.graphicsLayer { translationX = x.value }) { content() }
}
