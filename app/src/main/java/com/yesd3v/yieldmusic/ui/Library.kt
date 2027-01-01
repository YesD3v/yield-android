// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Downloads
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.LibItem
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Offline
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons

private class Sect(val key: String, val icon: Icon, val name: String, val view: View)
private val SECTS = listOf(Sect("playlists", Icons.PLAYLIST, "Playlists", View.Shelf("playlists")), Sect("artists", Icons.SINGER, "Artists", View.Shelf("artists")), Sect("albums", Icons.COVERS, "Albums", View.Shelf("albums")),
    Sect("songs", Icons.NOTE, "Songs", View.Shelf("songs")), Sect("downloads", Icons.DOWNLOAD, "Downloads", View.Shelf("downloads")), Sect("local", Icons.FOLDER, "Your own music", View.Local))

private var editing by mutableStateOf("")

/** The Library: what's pinned on top, its sections, and what came in last. */
@Composable
fun LibraryScreen() {
    val pins = Yield.pinnedItems()
    val recent = Yield.libraryRecent
    Page(again = Yield.tab == Tab.Library) {
        item(key = "top") {
            var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
            Row(Modifier.fillMaxWidth().padding(start = Side, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(t("Library"), heading(33f), Modifier.weight(1f))
                if (editing.isNotEmpty()) GlassButton(Icons.CHECK, t("Done"), w = 48.dp) { editing = "" }
                else {
                    GlassButton(Icons.NEW_LIST, t("New playlist"), w = 48.dp) { Yield.edit(null) }
                    Spacer(Modifier.width(8.dp))
                    GlassButton(Icons.DOTS_THREE, t("More"), Modifier.onPlaced { at = it }, 48.dp) {
                        Yield.menu = Yield.Menu(buildList {
                            if (pins.isNotEmpty()) add(Item.Do(Icons.PIN, t("Edit pins")) { editing = "pins" })
                            add(Item.Do(Icons.SECTIONS, t("Edit sections")) { editing = "sections" })
                            add(Item.Line)
                            add(Item.More(Icons.SORT, t("Sort by"), t(ORDERS.first { it.first == Yield.set.libraryOrder }.second)) { ORDERS.map { (k, n) -> Item.Do(if (Yield.set.libraryOrder == k) Icons.CHECK else Icons.BLANK, t(n)) { Yield.change { copy(libraryOrder = k) } } } })
                            add(Item.Do(Icons.LINK, t("Import")) { Yield.go(View.Setting("import")) })
                        }, at = at?.boundsInRoot())
                    }
                }
            }
        }
        if (pins.isNotEmpty() && editing != "sections") item(key = "pins") { Pins(pins) }
        item(key = "sections") { Sections() }
        if (editing.isEmpty()) {
            if (recent.isNotEmpty()) item(key = "recent") { Heading(t("Recently added"), Modifier.padding(start = Side, end = Side, top = 30.dp, bottom = 14.dp), 22f) }
            val pairs = recent.chunked(2)
            itemsIndexed(pairs, key = { _, p -> p[0].key }) { r, pair -> Pair(pair, "recent/$r", Modifier.animateItem()) }
            if (recent.isEmpty() && Yield.ready && Yield.cutOff) item(key = "away") { Nothing(Icons.OFFLINE, t(if (Yield.set.offlineMode) "Offline mode" else "No internet"), t("Your playlists and albums come back by themselves once you're connected. What you've downloaded stays here.")) }
            else if (recent.isEmpty() && Yield.ready) item(key = "none") { Nothing(Icons.LIBRARY, t("Your Library is empty"), t("Playlists you make, albums you add and lists you bring in from other apps show up here."), button = t("Import a playlist")) { Yield.go(View.Setting("import")) } }
        }
    }
}
private val ORDERS = listOf("added" to "Newest first", "az" to "A to Z", "own" to "Your order")

/** Two covers next to each other. */
@Composable
fun Pair(pair: List<LibItem>, key: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = Side).padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        pair.forEachIndexed { c, i -> LibTile(i, "$key/$c", Modifier.weight(1f)) }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
fun LibTile(i: LibItem, key: String, modifier: Modifier = Modifier, small: Boolean = false, tap: (() -> Unit)? = null) {
    var at by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val round = i.group == 3
    val shape = if (round) CircleShape else CoverShape
    val radius = with(LocalDensity.current) { if (round) 300.dp.toPx() else 14.dp.toPx() }
    val (ai, gray) = Yield.ai(i) to Yield.silent(i)
    Column(modifier.tap(0.965f, i.title, held = { Yield.menu(i, at?.boundsInRoot() ?: it) }) { tap?.invoke() ?: if (i.song != null) Stage.list(listOf(i.song), 0, true) else openItem(i, key, 540) }, horizontalAlignment = if (small || round) Alignment.CenterHorizontally else Alignment.Start) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).onPlaced { at = it }.spot(key, radius)) { LibCover(i, shape, Modifier.fillMaxSize().gray(gray), 540); if (ai != null && i.song == null) AiChip(ai, Modifier.align(if (round) Alignment.TopCenter else Alignment.TopStart)); if (i.song != null && Stage.current?.key == i.song.key) Playing(shape) }
        val align = if (small || round) TextAlign.Center else TextAlign.Start
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Txt(i.title, type(if (small) 13f else 14.5f, 700, align = align), Modifier.weight(1f, false).gray(gray)); if (i.song != null) Marks(i.song, 5.dp, gray) }
        if (!small) Txt(i.subtitle, type(12.5f, 500, align = align), Modifier.padding(top = 1.dp).gray(gray)) { it.subtle }
    }
}

/** What's pinned: in the middle of the page, three to a row. */
@Composable
private fun Pins(pins: List<LibItem>) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        pins.chunked(3).forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Side), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                row.forEachIndexed { c, i ->
                    val n = r * 3 + c
                    Box(Modifier.width(if (pins.size == 1) 128.dp else 108.dp).wiggle(editing == "pins", n)) {
                        LibTile(i, "pin/${i.key}", small = true, tap = if (editing == "pins") ({ }) else null)
                        androidx.compose.animation.AnimatedVisibility(editing == "pins", Modifier.align(Alignment.TopStart), enter = fadeIn() + androidx.compose.animation.scaleIn(), exit = fadeOut() + androidx.compose.animation.scaleOut()) {
                            val colors = LocalColors.current
                            Box(Modifier.graphicsLayer { translationX = -8.dp.toPx(); translationY = -8.dp.toPx() }.size(28.dp).tap(0.85f, t("Unpin")) { Yield.togglePin(i.key) }.drawBehind { drawCircle(colors.p.floor); drawCircle(colors.p.accent, size.minDimension / 2 - 1.dp.toPx()) }, Alignment.Center) { Ico(Icons.CLOSE, 15.dp) { it.onAccent } }
                        }
                    }
                }
            }
        }
    }
}

/** Shakes a little while it's being edited. */
@Composable
private fun Modifier.wiggle(on: Boolean, n: Int): Modifier {
    if (!on) return this
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "wiggle")
    val a = tr.animateFloatOf(-1.3f, 1.3f, 130 + n % 3 * 17)
    return graphicsLayer { rotationZ = a.value }
}
@Composable
fun androidx.compose.animation.core.InfiniteTransition.animateFloatOf(a: Float, b: Float, ms: Int) = animateFloat(a, b, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(ms, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "")

/** The Library's sections; while they're edited, each can be switched off and dragged to another place. */
@Composable
private fun Sections() {
    val edit = editing == "sections"
    val set = Yield.set
    val all = set.libraryAll.mapNotNull { k -> SECTS.firstOrNull { it.key == k } }
    val rowH = 58.dp
    val rowPx = with(LocalDensity.current) { rowH.toPx() }
    var held by remember { mutableStateOf<String?>(null) }
    var off by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        for (s in all) {
            val on = s.key in set.librarySections
            androidx.compose.runtime.key(s.key) {
                AnimatedVisibility(edit || on, enter = expandVertically(glide(300)) + fadeIn(glide(300)), exit = shrinkVertically(glide(260)) + fadeOut(glide(160))) {
                    val v by animateFloatAsState(if (edit) 1f else 0f, glide(280), label = "edit")
                    val mine = held == s.key
                    val lift by animateFloatAsState(if (mine) 1f else 0f, springy(), label = "lift")
                    val order by rememberUpdatedState(set.libraryAll)
                    Box(Modifier.fillMaxWidth().height(rowH).zIndex(if (mine) 1f else 0f).graphicsLayer { translationY = if (mine) off else 0f; scaleX = 1 + 0.02f * lift; scaleY = 1 + 0.02f * lift }) {
                        Row(Modifier.fillMaxSize().tap(0.985f, t(s.name)) {
                            if (edit) Yield.change { copy(librarySections = if (on) librarySections - s.key else librarySections + s.key) }
                            else Yield.go(s.view, name = t(s.name))
                        }.padding(start = Side, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (v > 0) Box(Modifier.width(38.dp * v).graphicsLayer { alpha = v }) { Check(on) }
                            Box(Modifier.width(40.dp)) { Ico(s.icon, 25.dp) { it.accent } }
                            Txt(t(s.name), type(18.5f, 500), Modifier.weight(1f))
                            if (v < 1) Ico(Icons.RIGHT, 17.dp, Modifier.graphicsLayer { alpha = 1 - v }) { it.faint }
                            if (v > 0) Box(Modifier.size(44.dp).graphicsLayer { alpha = v }.pointerInput(s.key) {
                                detectDragGestures(onDragStart = { held = s.key; off = 0f }, onDragEnd = { held = null; off = 0f }, onDragCancel = { held = null; off = 0f }) { c, d ->
                                    c.consume()
                                    off += d.y
                                    val i = order.indexOf(s.key)
                                    val to = if (off > rowPx * 0.55f) i + 1 else if (off < -rowPx * 0.55f) i - 1 else i
                                    if (to != i && to in order.indices) { off += if (to > i) -rowPx else rowPx; Yield.change { copy(libraryAll = libraryAll.toMutableList().apply { add(to, removeAt(i)) }) } }
                                }
                            }, Alignment.Center) { Ico(Icons.HANDLE, 23.dp) { it.faint } }
                        }
                        Line(Modifier.align(Alignment.BottomEnd).fillMaxWidth().padding(start = Side + 40.dp + 38.dp * v, end = 18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun Check(on: Boolean, size: Dp = 25.dp) {
    val colors = LocalColors.current
    val v by animateFloatAsState(if (on) 1f else 0f, springy(520f, 0.7f), label = "check")
    Spacer(Modifier.size(size).drawBehind {
        val p = colors.p
        drawCircle(p.faint, this.size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx()))
        val t = v.coerceIn(0f, 1.2f)
        if (t > 0) { drawCircle(p.accent, this.size.minDimension / 2 * t); icon(Icons.CHECK, center, this.size.minDimension * 0.66f * t, p.onAccent, 0.8f) }
    })
}

// ---------------------------------------------------------------- one of its sections

@Composable
fun ShelfPage(v: View.Shelf) {
    val state = rememberLazyListState()
    val past by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 90 } }
    fun here(i: LibItem) = Yield.songsOf(i.view)?.let { s -> s.isNotEmpty() && s.all { Offline.has(it.key) } } == true
    Downloads.version
    val name = SECTS.first { it.key == v.what }.name
    val head: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = { item(key = "head") { Txt(t(name), heading(33f), Modifier.padding(start = Side, end = Side, top = 58.dp, bottom = 12.dp)) } }
    val bar: @Composable androidx.compose.foundation.layout.BoxScope.(Rubber) -> Unit = {
        TopBar(t(name), past) {
            if (v.what == "playlists" && !v.here) RoundButton(Icons.NEW_LIST, t("New playlist")) { Yield.edit(null) }
            if (v.what == "downloads") RoundButton(if (Downloads.on && !Downloads.paused) Icons.PAUSE else Icons.STORAGE, t("Storage")) { if (Downloads.on && !Downloads.paused) Downloads.pause() else Yield.go(View.Setting("storage")) }
        }
    }
    when (v.what) {
        "downloads" -> {
            val recent = (Yield.libraryPlaylists + Yield.libraryAlbums).filter(::here)
            val songs = Offline.songs()
            Page(state, over = bar) {
                head()
                item(key = "rows") { Column { for (s in SECTS) if (s.key in setOf("playlists", "artists", "albums", "songs")) { Go(s.icon, t(s.name)) { Yield.go(if (s.key == "songs") View.Downloads else View.Shelf(s.key, true), name = t(s.name)) } } } }
                if (recent.isNotEmpty()) { item(key = "recent") { Heading(t("Recently downloaded"), Modifier.padding(start = Side, end = Side, top = 28.dp, bottom = 14.dp), 22f) }; itemsIndexed(recent.chunked(2), key = { _, p -> p[0].key }) { r, p -> Pair(p, "down/$r") } }
                else if (songs.isNotEmpty()) { item(key = "recent") { Heading(t("Recently downloaded"), Modifier.padding(start = Side, end = Side, top = 28.dp, bottom = 8.dp), 22f) }; itemsIndexed(songs.take(30), key = { _, s -> s.key }) { i, s -> SongRow(s, null) { Stage.tapped(songs, i) } } }
                else item { Nothing(Icons.DOWNLOAD, t("Nothing downloaded yet"), t("Songs, albums and playlists you download play without the internet.")) }
            }
        }
        "songs" -> {
            val songs = Yield.everySong.sortedBy { it.title.lowercase() }
            Page(state, over = bar) {
                head()
                item(key = "play") { PlayRow(songs) }
                itemsIndexed(songs, key = { _, s -> s.key }) { i, s -> Column { SongRow(s, null) { Stage.tapped(songs, i) }; RowLine(false) } }
            }
        }
        "artists" -> {
            val all = if (v.here) Yield.libraryArtists.filter { a -> Offline.songs().any { com.yesd3v.yieldmusic.data.squash(it.everyone.firstOrNull()?.name ?: "") == a.key.removePrefix("artist:") } } else Yield.libraryArtists
            Page(state, over = bar) {
                head()
                itemsIndexed(all, key = { _, i -> i.key }) { n, i ->
                    val key = "artists/$n"
                    val r = with(LocalDensity.current) { 27.dp.toPx() }
                    Row(Modifier.fillMaxWidth().height(70.dp).tap(0.985f, i.title, held = { Yield.menu(i, it) }) { openItem(i, key, 160) }.padding(horizontal = Side), verticalAlignment = Alignment.CenterVertically) {
                        LibCover(i, CircleShape, Modifier.size(54.dp).spot(key, r).gray(Yield.silent(i)), 160)
                        Column(Modifier.weight(1f).padding(start = 14.dp).gray(Yield.silent(i))) { Txt(i.title, type(16f, 600)); Txt(i.subtitle, type(13f, 500)) { it.subtle } }
                        Yield.ai(i)?.let { AiMark(it, Modifier.padding(end = 10.dp)) }
                        Ico(Icons.RIGHT, 16.dp) { it.faint }
                    }
                }
            }
        }
        else -> {
            val all = (if (v.what == "albums") Yield.libraryAlbums else Yield.libraryPlaylists).let { if (v.here) it.filter(::here) else it }
            Page(state, over = bar) {
                head()
                if (all.isEmpty()) item { Nothing(Icons.PLAYLIST, t("Nothing here yet"), "") }
                itemsIndexed(all.chunked(2), key = { _, p -> p[0].key }) { r, p -> Pair(p, "${v.what}/$r", Modifier.animateItem()) }
            }
        }
    }
}

/** A row that leads somewhere. */
@Composable
fun Go(i: Icon, text: String, about: String = "", act: () -> Unit) {
    Column(Modifier.tap(0.985f, text, act = act)) {
        Row(Modifier.fillMaxWidth().height(58.dp).padding(start = Side, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(40.dp)) { Ico(i, 25.dp) { it.accent } }
            Txt(text, type(18.5f, 500), Modifier.weight(1f))
            if (about.isNotEmpty()) Txt(about, type(14f, 500), Modifier.padding(end = 8.dp)) { it.subtle }
            Ico(Icons.RIGHT, 17.dp) { it.faint }
        }
        Line(Modifier.fillMaxWidth().padding(start = Side + 40.dp, end = 18.dp))
    }
}

/** Play and shuffle, for a list. */
@Composable
fun PlayRow(songs: List<com.yesd3v.yieldmusic.data.Track>) = Row(Modifier.fillMaxWidth().padding(horizontal = Side, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Pill(t("Play"), Icons.PLAY, Modifier.weight(1f), true, 46.dp) { Stage.all(songs, false) }
    Pill(t("Shuffle"), Icons.SHUFFLE, Modifier.weight(1f), false, 46.dp) { Stage.all(songs, true) }
}
