// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Downloads
import com.yesd3v.yieldmusic.LibItem
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Presets
import com.yesd3v.yieldmusic.data.Section
import com.yesd3v.yieldmusic.data.Tile
import com.yesd3v.yieldmusic.data.TileKind
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.Yt
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import kotlinx.coroutines.launch

/** How far words stay from the screen's sides. */
val Side = 20.dp
val CoverShape = RoundedCornerShape(14.dp)
val SmallShape = RoundedCornerShape(9.dp)
val Tile.round get() = kind == TileKind.Artist || kind == TileKind.SpotArtist

/** The page that was just opened: its cover comes along from where it was tapped. */
private fun fly(key: String, look: Flight.Look) { val o = Yield.top ?: return; o.look = look; Flight.go(key, "page:${o.number}", o, look, false) }

/** Opens a tile, and its cover flies along to the page. `px`: how large that was loaded. */
fun openTile(tile: Tile, key: String, px: Int = 440) {
    if (tile.kind == TileKind.Track || tile.kind == TileKind.Category) return Yield.open(tile)
    Yield.open(tile, key)
    fly(key, Flight.Look(tile.image, px, tile.coverText.takeIf { tile.kind == TileKind.Mix && Yield.set.mixNames && it.isNotEmpty() }))
}
fun openItem(i: LibItem, key: String, px: Int = 400) {
    val v = i.view ?: return
    val url = if (i.group == 3) Yield.face(i.title) else i.image
    Yield.go(v, url, i.title, key)
    fly(key, Flight.Look(url, px, url?.takeIf { it.startsWith("wave:") && Yield.set.listNames }?.let(Presets::parts)?.name?.takeIf { it.isNotBlank() }, true, i.icon, i.from.takeIf { Yield.set.serviceCorner }))
}

/** "601K subscribers" comes in English. */
fun said(s: String): String { for (w in listOf("monthly listeners", "monthly audience", "subscribers")) if (s.endsWith(w)) return s.removeSuffix(w) + t(w); return s }

/** Something to open or play: a picture with two lines under it. */
@Composable
fun TileView(tile: Tile, key: String, modifier: Modifier = Modifier, w: Dp? = 152.dp) {
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val shape = if (tile.round) CircleShape else CoverShape
    val card = tile.kind == TileKind.Category
    val (ai, gray) = Yield.ai(tile) to Yield.silent(tile)
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { if (tile.round) 200.dp.toPx() else 14.dp.toPx() }
    Column(modifier.then(if (w != null) Modifier.width(w) else Modifier.fillMaxWidth()).tap(0.965f, tile.title, held = { Yield.menu(tile, at?.boundsInRoot() ?: it) }, down = { tile.song?.takeIf { tile.kind == TileKind.Track }?.let { Yt.warm(it, true) } }) { openTile(tile, key) },
        horizontalAlignment = if (tile.round) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (card) 1.6f else 1f).onPlaced { at = it }.spot(key, radius)) {
            TileCover(tile, shape, Modifier.fillMaxSize().gray(gray))
            if (tile.kind == TileKind.Track && tile.song?.key == Stage.current?.key) Playing(shape)
            if (ai != null) AiChip(ai, Modifier.align(if (tile.round) Alignment.TopCenter else Alignment.TopStart))
        }
        if (!card) {
            Spacer(Modifier.height(9.dp))
            val align = if (tile.round) TextAlign.Center else TextAlign.Start
            Txt(tile.title, type(14.5f, 700, align = align), Modifier.padding(horizontal = 1.dp).gray(gray))
            if (tile.subtitle.isNotEmpty()) Txt(said(tile.subtitle), type(12.5f, 500, align = align), Modifier.padding(start = 1.dp, top = 1.dp).gray(gray)) { it.subtle }
        }
    }
}

/** Over the cover of what plays now. */
@Composable
fun Playing(shape: androidx.compose.ui.graphics.Shape, size: Dp = 22.dp) = Box(Modifier.fillMaxSize().clip(shape).drawBehind { drawRect(Color.Black.copy(alpha = 0.5f)) }, Alignment.Center) { PlayingMark(size) { if (it.light) Color.White else it.accent } }

/** A heading and what's under it; `open`: it leads somewhere. */
@Composable
fun SectionHead(title: String, subtitle: String, modifier: Modifier = Modifier, side: Dp = Side, open: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = side)) {
        if (title.isNotEmpty()) Row((if (open != null) Modifier.tap(0.98f, title, act = open) else Modifier), verticalAlignment = Alignment.CenterVertically) {
            Heading(t(title), Modifier.weight(1f, false), 22f)
            if (open != null) Ico(Icons.RIGHT, 18.dp, Modifier.padding(start = 4.dp, top = 2.dp)) { it.subtle }
        }
        if (subtitle.isNotEmpty()) Txt(t(subtitle), type(12.5f, 500), Modifier.padding(top = 2.dp)) { it.subtle }
    }
}

/** A row that goes on sideways and stops at whole tiles. `more` is asked for when its end is near. */
@Composable
fun SectionRow(s: Section, key: String, more: (() -> Unit)? = null) {
    val state = rememberLazyListState()
    if (more != null && s.moreId != null) {
        val near by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 5 && state.firstVisibleItemIndex > 0 } }
        LaunchedEffect(near, s.items.size) { if (near) more() }
    }
    val card = s.items.all { it.kind == TileKind.Category }
    val w = if (card) 172.dp else 150.dp
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(14.dp), flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start)) {
        if (s.double) {
            val pairs = s.items.chunked(2)
            itemsIndexed(pairs, key = { i, p -> "$i ${p[0].key}" }) { i, p -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { p.forEachIndexed { k, tile -> TileView(tile, "$key/${i * 2 + k}", w = w) } } }
        } else itemsIndexed(s.items, key = { i, x -> "$i ${x.key}" }) { i, tile -> TileView(tile, "$key/$i", w = w) }
    }
}

@Composable
fun SectionView(s: Section, key: String, more: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        val open = s.moreId?.let { id -> { Yield.go(if (id.startsWith("VL") || id.startsWith("PL")) View.Playlist(id) else View.Browse(id, s.moreParams, s.title), name = t(s.title)) } }
        SectionHead(s.title, s.subtitle, open = open)
        Spacer(Modifier.height(if (s.title.isEmpty()) 0.dp else 12.dp))
        if (s.wrap) {
            val cards = s.items.all { it.kind == TileKind.Category }
            Column(Modifier.padding(horizontal = Side), verticalArrangement = Arrangement.spacedBy(if (cards) 12.dp else 18.dp)) {
                s.items.chunked(2).forEachIndexed { r, pair -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { pair.forEachIndexed { c, tile -> TileView(tile, "$key/${r * 2 + c}", Modifier.weight(1f), null) }; if (pair.size == 1) Spacer(Modifier.weight(1f)) } }
            }
        } else SectionRow(s, key, more)
    }
}

// ---------------------------------------------------------------- songs

/** Whether a song is downloaded, or how far it is on its way. */
@Composable
fun GotMark(s: Track, size: Dp = 18.dp) {
    val colors = LocalColors.current
    val part = Downloads.active[s.key]
    val coming = Downloads.coming(s.key)
    if (part != null || coming) Spacer(Modifier.size(size).drawBehind {
        val w = 2.dp.toPx()
        val r = Size(this.size.width - w, this.size.height - w)
        drawArc(colors.p.text.copy(alpha = 0.2f), 0f, 360f, false, Offset(w / 2, w / 2), r, style = Stroke(w))
        if (part != null) drawArc(colors.p.accent, -90f, 360 * part.coerceAtLeast(0.03f), false, Offset(w / 2, w / 2), r, style = Stroke(w, cap = StrokeCap.Round))
    }) else if (Downloads.has(s.key)) Spacer(Modifier.size(size).drawBehind { drawCircle(colors.p.text.copy(alpha = 0.16f)); icon(Icons.DOWNLOAD, center, this.size.minDimension * 0.68f, colors.p.subtle, 0.6f) })
}

private val QUEUE_SWIPE_THRESHOLD = 80.dp
private val QUEUE_SWIPE_MAX = 114.dp

/** Maps raw right-swipe drag pixels to displayed offset with resistance past [threshold]. */
internal fun queueSwipeOffset(raw: Float, threshold: Float, maxPull: Float): Float {
    val shown = if (raw <= 0f) 0f else if (raw <= threshold) raw else threshold + (raw - threshold) * 0.22f
    return shown.coerceAtMost(maxPull)
}

/** A song row that can be swiped left past [QUEUE_SWIPE_THRESHOLD] to add it to the queue. */
@Composable
private fun Queued(modifier: Modifier, onQueue: () -> Unit, content: @Composable () -> Unit) {
    val x = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = LocalColors.current
    val density = LocalDensity.current
    val hap = LocalHapticFeedback.current
    val act by rememberUpdatedState(onQueue)
    val threshold = with(density) { QUEUE_SWIPE_THRESHOLD.toPx() }
    val maxPull = with(density) { QUEUE_SWIPE_MAX.toPx() }
    Box(modifier.pointerInput(threshold, maxPull) {
        var raw = 0f
        var over = false
        detectHorizontalDragGestures(
            onDragStart = { raw = 0f; over = false; armed = false },
            onDragEnd = {
                val fire = over
                raw = 0f
                over = false
                armed = false
                scope.launch { x.animateTo(0f, springy(460f, 0.78f)) }
                if (fire) act()
            },
            onDragCancel = {
                raw = 0f
                over = false
                armed = false
                scope.launch { x.animateTo(0f, springy(460f, 0.78f)) }
            },
        ) { c, d ->
            c.consume()
            raw = (raw - d).coerceAtLeast(0f)
            val now = raw >= threshold
            if (now != over) {
                over = now
                armed = now
                if (now) hap.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            }
            val target = -queueSwipeOffset(raw, threshold, maxPull)
            scope.launch { x.snapTo(target) }
        }
    }.drawBehind {
        val v = -x.value
        if (v > 0f) {
            val on = (v / threshold).coerceIn(0f, 1f)
            drawRoundRect(
                colors.p.accent.copy(alpha = if (armed) 0.28f else 0.12f + 0.10f * on),
                Offset(size.width - v + 6.dp.toPx(), 5.dp.toPx()),
                Size((v - 14.dp.toPx()).coerceAtLeast(0f), size.height - 10.dp.toPx()),
                CornerRadius(12.dp.toPx()),
            )
            if (v > 42.dp.toPx()) icon(Icons.PLAY_LAST, Offset(size.width - 32.dp.toPx(), center.y), (17f + 4f * on).dp.toPx(), colors.p.accent.fade(on))
        }
    }.graphicsLayer { translationX = x.value }) { content() }
}

/** A song in a list: a tap plays it, swipe left queues it, held it shows its menu, and so do the three dots. */
@Composable
fun SongRow(s: Track, number: Int?, playlist: String? = null, modifier: Modifier = Modifier, note: String? = null, side: Dp = Side, tail: (@Composable () -> Unit)? = null, tap: () -> Unit) {
    val now = Stage.current?.key == s.key
    val away = Yield.isAway(s)
    val gray = !away && Yield.silent(s)
    Queued(modifier, onQueue = { if (!Stage.staysSilent(s)) Stage.queue(listOf(s), false) }) {
    Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).tap(0.985f, "${s.title}, ${s.artist}", held = { Yield.menu(s, playlist, it) }, down = { Yt.warm(s, true) }, act = { if (!Stage.staysSilent(s)) tap() }).graphicsLayer { alpha = if (away) 0.4f else 1f }, verticalAlignment = Alignment.CenterVertically) {
        // Liked songs have a small heart at the very side.
        Box(Modifier.width(side), Alignment.Center) { if (Yield.isLiked(s)) Ico(Icons.HEART_FULL, 10.dp) { it.accent.fade(0.85f) } }
        if (number != null) Box(Modifier.width(30.dp).gray(gray), Alignment.CenterStart) { if (now) PlayingMark(18.dp) else Txt("$number", type(15f, 500)) { it.subtle } }
        else Box(Modifier.size(48.dp).gray(gray)) { SongCover(s, SmallShape, Modifier.fillMaxSize()); if (now) Playing(SmallShape, 20.dp) }
        Column(Modifier.weight(1f).padding(start = if (number != null) 4.dp else 13.dp, top = 9.dp, bottom = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (now) Moving(s.title, type(15.5f, 600), Modifier.weight(1f, false).gray(gray), Stage.playing) { it.accent } else Txt(s.title, type(15.5f, 600), Modifier.weight(1f, false).gray(gray))
                Marks(s, gray = gray)
            }
            Txt(note ?: s.artist, type(13f, 500), Modifier.padding(top = 1.dp).gray(gray)) { it.subtle }
        }
        Spacer(Modifier.width(8.dp))
        GotMark(s)
        if (tail != null) tail() else IconButton(Icons.DOTS_THREE, t("More"), box = 46.dp, icon = 20.dp) { Yield.menu(s, playlist, card = true) }
        Spacer(Modifier.width((side - 13.dp).coerceAtLeast(0.dp)))
    }
    }
}

/** Where the words of a row start, for the line between two. */
@Composable
fun RowLine(number: Boolean) = Line(Modifier.fillMaxWidth().padding(start = if (number) Side + 34.dp else Side + 61.dp, end = Side))

/** Songs in columns of four that go on sideways, as many as fit with the start of the next one showing. */
@Composable
fun SongShelf(songs: List<Track>, own: String? = null, w: Dp) {
    val state = rememberLazyListState()
    LazyRow(state = state, contentPadding = PaddingValues(end = Side), flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start)) {
        itemsIndexed(songs.chunked(4), key = { i, _ -> i }) { c, four ->
            Column(Modifier.width(w)) {
                four.forEachIndexed { r, s ->
                    val n = c * 4 + r
                    val note = if (own == null) s.artist else {
                        val others = s.artist.split(',', '&').map { it.trim() }.filter { it.isNotEmpty() && !it.equals(own, true) }.take(3)
                        listOf(if (others.isEmpty()) s.album else com.yesd3v.yieldmusic.data.tf("With {0}", others.joinToString(", ")), s.plays).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    ShelfRow(s, n + 1, note) { Stage.list(songs, n, true) }
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(s: Track, n: Int, note: String, tap: () -> Unit) {
    val now = Stage.current?.key == s.key
    val gray = Yield.silent(s)
    Row(Modifier.fillMaxWidth().height(60.dp).tap(0.98f, "${s.title}, ${s.artist}", held = { Yield.menu(s, at = it) }, down = { Yt.warm(s, true) }, act = { if (!Stage.staysSilent(s)) tap() }).padding(start = Side), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(26.dp).gray(gray), Alignment.CenterStart) { if (now) PlayingMark(18.dp) else Txt("$n", type(14f, 500)) { it.subtle } }
        SongCover(s, SmallShape, Modifier.size(48.dp).gray(gray))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { if (now) Moving(s.title, type(15f, 700), Modifier.weight(1f, false).gray(gray), Stage.playing) { it.accent } else Txt(s.title, type(15f, 700), Modifier.weight(1f, false).gray(gray)); Marks(s, gray = gray) }
            Txt(note, type(12.5f, 500), Modifier.padding(top = 1.dp).gray(gray)) { it.subtle }
        }
        if (Yield.isLiked(s)) Ico(Icons.HEART_FULL, 13.dp, Modifier.padding(start = 6.dp)) { it.accent }
        IconButton(Icons.DOTS_THREE, t("More"), box = 40.dp, icon = 18.dp) { Yield.menu(s) }
    }
}

// ---------------------------------------------------------------- what stands in while something loads

/** Something that's waited for: once it's there it comes in softly, while what stood in for it goes. What's there from the start just is. */
@Stable
class Arrival(there: Boolean) {
    var there by mutableStateOf(there)
        internal set
    /** Whether what stands in for it can still be seen. */
    var standing by mutableStateOf(!there)
        internal set
    internal val v = Animatable(if (there) 1f else 0f)
    internal val born = System.nanoTime()
}
@Composable
fun rememberArrival(there: Boolean): Arrival {
    val a = remember { Arrival(there) }
    if (a.there != there) { a.there = there; if (!there) a.standing = true }
    LaunchedEffect(there) {
        // (What's there in no time comes in with its page.)
        if (!there) a.v.animateTo(0f, glide(140)) else { if (System.nanoTime() - a.born < 90_000_000) a.v.snapTo(1f) else a.v.animateTo(1f, glide(360)); a.standing = false }
    }
    return a
}
/** For what was waited for. */
fun Modifier.arriving(a: Arrival) = graphicsLayer { alpha = a.v.value }
/** For what stands in for it: that takes no room any more once the real thing is there. */
fun Modifier.leaving(a: Arrival) = layout { m, c -> val p = m.measure(c); layout(p.width, if (a.there) 0 else p.height) { p.place(0, 0) } }.graphicsLayer { alpha = 1 - a.v.value }
/** What stands in for a page's rows. It goes in front of them. */
fun LazyListScope.standIn(a: Arrival, ghosts: @Composable () -> Unit) { if (a.standing) item(key = "ghosts") { Box(Modifier.leaving(a)) { ghosts() } } }

/** Soft shapes where things will be; a light moves over them. */
@Composable
fun Ghost(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = SmallShape) {
    val colors = LocalColors.current
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "ghost")
    val v = t.animate(0.35f, 1f)
    Spacer(modifier.clip(shape).drawBehind { drawRect(colors.p.text.copy(alpha = 0.075f * v.value)) })
}
@Composable
private fun androidx.compose.animation.core.InfiniteTransition.animate(a: Float, b: Float) = animateFloat(a, b, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(850), androidx.compose.animation.core.RepeatMode.Reverse), label = "light")

@Composable
fun GhostSection() {
    Column(Modifier.padding(top = 28.dp)) {
        Ghost(Modifier.padding(start = Side).size(170.dp, 22.dp)); Spacer(Modifier.height(8.dp)); Ghost(Modifier.padding(start = Side).size(230.dp, 12.dp)); Spacer(Modifier.height(14.dp))
        Row(Modifier.padding(start = Side), horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(3) { Column { Ghost(Modifier.size(150.dp), CoverShape); Spacer(Modifier.height(10.dp)); Ghost(Modifier.size(110.dp, 13.dp)); Spacer(Modifier.height(7.dp)); Ghost(Modifier.size(80.dp, 11.dp)) } } }
    }
}
@Composable
fun GhostRows(n: Int, number: Boolean = false) = Column { repeat(n) { Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = Side), verticalAlignment = Alignment.CenterVertically) { if (number) Ghost(Modifier.size(16.dp)) else Ghost(Modifier.size(48.dp)); Column(Modifier.padding(start = if (number) 18.dp else 13.dp)) { Ghost(Modifier.size((130 + (it * 37) % 90).dp, 14.dp)); Spacer(Modifier.height(7.dp)); Ghost(Modifier.size((80 + (it * 53) % 60).dp, 11.dp)) } } } }

/** Nothing can be shown, and why. */
@Composable
fun Nothing(i: com.yesd3v.yieldmusic.look.Icon, title: String, about: String, modifier: Modifier = Modifier, button: String? = null, act: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(i, 62.dp) { it.accent }
        Txt(title, type(21f, 700, true, align = TextAlign.Center), Modifier.padding(top = 18.dp), 2)
        Txt(about, type(14.5f, 500, line = 1.4f, align = TextAlign.Center), Modifier.padding(top = 8.dp), 5) { it.subtle }
        if (button != null) Pill(button, null, Modifier.padding(top = 20.dp), true, act = act)
    }
}
