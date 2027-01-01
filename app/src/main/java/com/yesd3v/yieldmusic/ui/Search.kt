// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.LibItem
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Tile
import com.yesd3v.yieldmusic.data.TileKind
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.Play

/** A field to type in, on a quiet plate. */
@Composable
fun Field(text: String, hint: String, modifier: Modifier = Modifier, h: Dp = 48.dp, icon: Icon? = Icons.SEARCH, focus: FocusRequester? = null, size: Float = 16.5f, center: Boolean = false, action: ImeAction = ImeAction.Search, focused: ((Boolean) -> Unit)? = null, done: () -> Unit = {}, tail: (@Composable () -> Unit)? = null, change: (String) -> Unit) {
    val colors = LocalColors.current
    val f = LocalFocusManager.current
    val style = type(size, 500, align = if (center) TextAlign.Center else TextAlign.Start)
    BasicTextField(text, change, modifier.height(h).then(if (focus != null) Modifier.focusRequester(focus) else Modifier).onFocusChanged { focused?.invoke(it.isFocused) }, singleLine = true, textStyle = style.copy(color = colors.p.text), cursorBrush = SolidColor(colors.p.accent),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = action), keyboardActions = KeyboardActions { f.clearFocus(); done() }, decorationBox = { inner ->
            Row(Modifier.fillMaxSize().drawBehind { val r = 15.dp.toPx(); drawRoundRect(colors.p.raised, cornerRadius = CornerRadius(r)); if (colors.p.glass) edge(colors.p.edge, r) }.padding(start = if (icon != null) 14.dp else 16.dp, end = if (tail != null) 4.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) { Ico(icon, 20.dp) { it.subtle }; Spacer(Modifier.width(11.dp)) }
                Box(Modifier.weight(1f), if (center) Alignment.Center else Alignment.CenterStart) { if (text.isEmpty()) Txt(hint, style) { it.faint }; inner() }
                tail?.invoke()
            }
        })
}

/** Search: moods and genres to look through, and once the field is tapped, everything there is. */
@Composable
fun SearchScreen() {
    val on = Yield.searching
    val focus = remember { FocusRequester() }
    val keys = LocalFocusManager.current
    val up by animateFloatAsState(if (on) 1f else 0f, springy(380f, 0.9f), label = "search")
    val state = rememberLazyListState()
    val found = rememberLazyListState()
    val inset = topInset()
    LaunchedEffect(Unit) { Yield.loadExplore() }
    LaunchedEffect(Yield.query) { found.scrollToItem(0) }
    // What comes in later may belong above what's there: until somebody scrolls, the first one stays in sight.
    LaunchedEffect(Yield.foundTiles, Yield.foundSongs) { if (found.firstVisibleItemIndex < 3 && !found.isScrollInProgress) found.scrollToItem(0) }
    LaunchedEffect(on) { if (on && Yield.query.isEmpty()) runCatching { focus.requestFocus() } }
    fun close() { Yield.searching = false; Yield.search(""); keys.clearFocus() }
    BackHandler(on && Yield.tab == Tab.Search && !Yield.player && Yield.menu == null) { close() }
    val speak = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { Yield.searching = true; Yield.search(it, true) } }
    val title = 62.dp * (1 - up)
    // The field, and what's right under it.
    val head: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = Side, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(Yield.query, t("Artists, songs, lyrics and more"), Modifier.weight(1f), focus = focus, focused = { if (it) Yield.searching = true }, done = { if (Links.parse(Yield.query) != null) { Yield.import(Yield.query); close() } }, tail = {
                    if (Yield.query.isNotEmpty()) IconButton(Icons.CLOSE, t("Clear"), box = 40.dp, icon = 17.dp) { Yield.search("") }
                    else IconButton(Icons.MIC, t("Say it"), box = 40.dp, icon = 20.dp) { runCatching { speak.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) } }
                }) { Yield.search(it) }
                if (up > 0.02f) Box(Modifier.width(56.dp * up).graphicsLayer { alpha = up }, Alignment.CenterEnd) { if (up > 0.6f) GlassButton(Icons.CLOSE, t("Close"), w = 48.dp, h = 48.dp, radius = 15.dp) { close() } }
            }
            if (up > 0.02f) Column(Modifier.height(if (Yield.query.isEmpty() || Yield.searchMine) 56.dp * up else 100.dp * up).graphicsLayer { alpha = up; clip = true }) {
                Segments(listOf("Yield", t("Library")), if (Yield.searchMine) 1 else 0, Modifier.padding(horizontal = Side).padding(top = 10.dp), size = 15.5f) { Yield.searchMine = it == 1 }
                if (Yield.query.isNotEmpty() && !Yield.searchMine) Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState(), overscrollEffect = rememberRubber()).padding(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All" to Icons.GRID, "Songs" to Icons.NOTE, "Artists" to Icons.ARTIST, "Albums" to Icons.ALBUM, "Playlists" to Icons.PLAYLIST).forEachIndexed { i, (n, c) -> Chip(t(n), Yield.searchKind == i, h = 32.dp, i = c) { Yield.searchKind = i } }
                }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (up < 0.99f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1 - up; translationY = -up * 30.dp.toPx() }) {
            val cards = Yield.explore.rows.firstOrNull { it.items.all { t -> t.kind == TileKind.Category } }?.items ?: emptyList()
            val a = rememberArrival(cards.isNotEmpty() || Yield.cutOff)
            Page(state, inset + 62.dp + 74.dp, again = Yield.tab == Tab.Search) {
                standIn(a) { Column(Modifier.padding(horizontal = Side), Arrangement.spacedBy(14.dp)) { repeat(5) { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(2) { Ghost(Modifier.weight(1f).height(110.dp), CoverShape) } } } } }
                itemsIndexed(cards.chunked(2), key = { i, p -> "$i ${p[0].key}" }) { r, p -> Row(Modifier.arriving(a).padding(horizontal = Side).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { p.forEachIndexed { c, tile -> TileView(tile, "genre/${r * 2 + c}", Modifier.weight(1f), null) }; if (p.size == 1) Spacer(Modifier.weight(1f)) } }
                if (cards.isEmpty() && a.there) item { Nothing(Icons.OFFLINE, t("No internet"), t("Your Library can still be searched.")) }
            }
        }
        if (up > 0.01f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = up }) { Results(found, inset + 4.dp + 52.dp + (if (Yield.query.isEmpty() || Yield.searchMine) 62.dp else 104.dp)) }
        // The title and the field stay over what scrolls.
        val scrolled = if (on) 0f else with(LocalDensity.current) { if (state.firstVisibleItemIndex > 0) 999f else state.firstVisibleItemScrollOffset.toDp().value }
        val gone = (scrolled / 60f).coerceIn(0f, 1f)
        val v by animateFloatAsState(if (if (on) found.canScrollBackward else scrolled > 50) 1f else 0f, glide(200), label = "veil")
        val room = title * (1 - gone)
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize().frost(androidx.compose.ui.graphics.RectangleShape, { it.bar }, solid = { ground(it).copy(alpha = 0.97f) }, shown = { v }, line = false))
            Column(Modifier.padding(top = inset + 4.dp, bottom = 9.dp)) {
                Box(Modifier.height(room).fillMaxWidth().graphicsLayer { alpha = (1 - up) * (1 - gone * 1.4f).coerceAtLeast(0f); clip = true }) { Txt(t("Search"), heading(33f), Modifier.padding(start = Side, top = 6.dp)) }
                head()
            }
        }
    }
}

/** Two or more choices on one plate; the mark glides to what's picked. */
@Composable
fun Segments(all: List<String>, at: Int, modifier: Modifier = Modifier, h: Dp = 40.dp, size: Float = 14f, pick: (Int) -> Unit) {
    val colors = LocalColors.current
    val x by animateFloatAsState(at.toFloat(), springy(420f, 0.8f), label = "segment")
    val m = androidx.compose.ui.text.rememberTextMeasurer(8)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
    // All of them in one size: the one asked for, or as much smaller as the longest needs to fit its place.
    val room = constraints.maxWidth / all.size - with(LocalDensity.current) { 16.dp.toPx() }
    val fit = remember(all, size, room) { val wide = all.maxOf { m.measure(it, type(size, 600), softWrap = false, maxLines = 1).size.width }.coerceAtLeast(1); if (wide <= room) size else (size * room / wide).coerceAtLeast(9f) }
    Row(Modifier.fillMaxWidth().height(h).drawBehind {
        val p = colors.p
        val r = 13.dp.toPx()
        drawRoundRect(p.raised, cornerRadius = CornerRadius(r))
        val w = (this.size.width - 6.dp.toPx()) / all.size
        val m = 3.dp.toPx()
        drawRoundRect(if (p.glass) p.accent.copy(alpha = if (p.light) 0.9f else 0.95f) else p.accent, Offset(m + w * x, m), Size(w, this.size.height - 2 * m), CornerRadius(r - m))
    }) {
        all.forEachIndexed { i, n -> Box(Modifier.weight(1f).fillMaxSize().tap(0.96f, n) { pick(i) }, Alignment.Center) { val v = (1 - kotlin.math.abs(x - i)).coerceIn(0f, 1f); 
            Txt(n, type(fit, 600, align = TextAlign.Center)) { it.subtle.mix(it.onAccent, v) }
        } }
    }
    }
}

@Composable
private fun Results(state: androidx.compose.foundation.lazy.LazyListState, top: Dp) {
    val q = Yield.query
    val link = remember(q) { Links.parse(q) }
    val keys = LocalFocusManager.current
    LaunchedEffect(state) { androidx.compose.runtime.snapshotFlow { state.isScrollInProgress }.collect { if (it) keys.clearFocus() } }
    val mine = remember(q, Yield.everySong) { Yield.mine(q) }
    val shelves = remember(q, Yield.libraryPlaylists, Yield.libraryAlbums, Yield.libraryArtists) { val w = q.trim().lowercase(); if (w.isEmpty()) emptyList() else (Yield.libraryArtists + Yield.libraryPlaylists + Yield.libraryAlbums).filter { w in it.title.lowercase() }.take(12) }
    val songs = Yield.shownSongs
    val tiles = Yield.shownTiles
    val kind = Yield.searchKind
    fun picked(s: Track) = Yield.remember(Tile.of(s, listOf(s), 0))
    val a = rememberArrival(Yield.foundSongs.isNotEmpty() || Yield.foundTiles.isNotEmpty() || !Yield.searchBusy)
    // (Not all of it is found at the same time: what's there makes room for what comes later.)
    @Composable fun LazyItemScope.moves() = Modifier.animateItem(glide(260), springy(800f, 1f), glide(120)).arriving(a)
    Page(state, top, fade = false) {
        when {
            link != null -> item(key = "link") {
                Row(Modifier.fillMaxWidth().padding(horizontal = Side, vertical = 10.dp).tap { Yield.import(q); Yield.searching = false; Yield.search("") }, verticalAlignment = Alignment.CenterVertically) {
                    val colors = LocalColors.current
                    Box(Modifier.size(52.dp).drawBehind { drawRoundRect(colors.p.raised, cornerRadius = CornerRadius(12.dp.toPx())) }, Alignment.Center) { Ico(Icons.of(link.service), 28.dp) { androidx.compose.ui.graphics.Color(link.service.color.toInt()) } }
                    Column(Modifier.weight(1f).padding(start = 13.dp)) { Txt(t("Open this link"), type(16f, 700)); Txt(t(link.describe), type(13f, 500), lines = 3) { it.subtle } }
                    Ico(Icons.RIGHT, 17.dp) { it.faint }
                }
            }
            q.isBlank() -> {
                val recent = Yield.set.recentTiles
                if (recent.isNotEmpty()) item(key = "recent") { Row(Modifier.padding(start = Side, end = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Txt(t("Recent searches"), heading(19f), Modifier.weight(1f)); Box(Modifier.tap(0.94f) { Yield.change { copy(recentTiles = emptyList(), recentSearches = emptyList()) } }.padding(10.dp)) { Txt(t("Clear"), type(14.5f, 600)) { it.accent } } } }
                itemsIndexed(recent, key = { _, x -> "recent ${x.key} ${x.title}" }) { i, x -> Found(x, "recents/$i", Modifier.animateItem()) }
                if (recent.isEmpty()) item { Nothing(Icons.SEARCH, t("Search everything on Yield"), t("Or paste a link to a playlist, an album or a song from another app.")) }
            }
            Yield.searchMine -> {
                itemsIndexed(shelves, key = { _, i -> i.key }) { n, i -> Shelfed(i, "mine/$n") }
                itemsIndexed(mine, key = { _, s -> "mine ${s.key}" }) { i, s -> Column { SongRow(s, null) { picked(s); Play.list(mine, i, false) }; RowLine(false) } }
                if (mine.isEmpty() && shelves.isEmpty()) item { Nothing(Icons.LIBRARY, t("Nothing in your Library"), "") }
            }
            else -> {
                standIn(a) { GhostRows(8) }
                if (kind == 0) itemsIndexed(mine.take(3), key = { _, s -> "mine ${s.key}" }) { i, s -> Box(moves()) { SongRow(s, null, note = "${t("From your library")} · ${s.artist}") { picked(s); Play.list(mine, i, false) } } }
                val own = mine.take(3).mapTo(HashSet()) { com.yesd3v.yieldmusic.data.squash(it.title + it.primaryArtist) }
                val artists = tiles.map { it.value }.filter { it.round }
                // The artist first, when that's plainly who is meant.
                val sure = artists.firstOrNull { com.yesd3v.yieldmusic.data.squash(it.title) == com.yesd3v.yieldmusic.data.squash(q) }
                if (kind == 0 && sure != null) item(key = "sure") { Found(sure, "found/sure", moves()) }
                if (kind <= 1) items(songs.filter { (_, s) -> kind == 1 || com.yesd3v.yieldmusic.data.squash(s.title + s.primaryArtist) !in own }.take(if (kind == 0) 12 else 40), key = { "song ${it.index} ${it.value.youtubeId}" }) { (_, s) ->
                    Box(moves()) { SongRow(s, null, note = if (kind == 0) "${t("Song")} · ${s.artist}" else null) { picked(s); Play.list(listOf(s), 0, true) } }
                }
                if (kind != 1) items(tiles.filter { it.value !== sure && of(it.value, kind) }, key = { "${it.index} ${it.value.key}" }) { (i, x) -> Found(x, "found/$i", moves()) }
                // What's made with AI isn't shown, but it's said that it's there.
                val hidden = (if (kind <= 1) Yield.foundSongs.size - songs.size else 0) + if (kind != 1) Yield.foundTiles.count { of(it, kind) } - tiles.count { of(it.value, kind) } else 0
                if (songs.isEmpty() && tiles.isEmpty() && a.there) item(key = "none") {
                    val again = { Yield.search(Yield.query, true) }
                    when {
                        Yield.cutOff -> Nothing(Icons.OFFLINE, t("No internet"), "")
                        Yield.searchLimited == true -> Nothing(Icons.CLOCK, t("Rate limited by YouTube"), t("That's about your connection, not about what you searched for: YouTube turns it away for a while after many questions. Try again in a few minutes, or without a VPN."), button = t("Try again"), act = again)
                        Yield.searchLimited == false -> Nothing(Icons.HELP, t("YouTube Music didn't answer"), t("Check your internet connection, then try again."), button = t("Try again"), act = again)
                        else -> Nothing(Icons.SEARCH, t("Nothing found"), t("YouTube Music has nothing like that. Check the spelling, or try fewer words."))
                    }
                } else if (Yield.searchLimited != null && a.there) item(key = "part") {
                    Row(moves().fillMaxWidth().padding(start = Side, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(t(if (Yield.searchLimited == true) "Some results are missing: rate limited by YouTube" else "Some results are missing: YouTube Music didn't answer"), type(13.5f, 500), Modifier.weight(1f, false), 2) { it.subtle }
                        Box(Modifier.tap(0.94f, t("Try again")) { Yield.search(Yield.query, true) }.padding(horizontal = 10.dp, vertical = 8.dp)) { Txt(t("Try again"), type(13.5f, 700)) { it.accent } }
                    }
                }
                if (hidden > 0 && a.there) item(key = "ai") {
                    Row(moves().fillMaxWidth().padding(start = Side, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Txt(if (hidden == 1) t("1 result made with AI is hidden") else tf("{0} results made with AI are hidden", hidden), type(13.5f, 500), Modifier.weight(1f, false), 2) { it.subtle }
                        Box(Modifier.tap(0.94f, t("Show")) { Yield.searchAi = true }.padding(horizontal = 10.dp, vertical = 8.dp)) { Txt(t("Show"), type(13.5f, 700)) { it.accent } }
                    }
                }
            }
        }
    }
}
/** Whether it belongs under All, Artists, Albums or Playlists. */
private fun of(it: Tile, kind: Int) = kind == 0 || kind == 2 && it.round || kind == 3 && it.kind == TileKind.Album || kind == 4 && it.kind == TileKind.Playlist

@Composable
private fun Shelfed(i: LibItem, key: String) {
    val r = with(LocalDensity.current) { if (i.group == 3) 24.dp.toPx() else 9.dp.toPx() }
    Row(Modifier.fillMaxWidth().height(64.dp).tap(0.985f, i.title, held = { Yield.menu(i, it) }) { openItem(i, key, 160) }.padding(horizontal = Side), verticalAlignment = Alignment.CenterVertically) {
        LibCover(i, if (i.group == 3) CircleShape else SmallShape, Modifier.size(48.dp).spot(key, r).gray(Yield.silent(i)), 160)
        Column(Modifier.weight(1f).padding(start = 13.dp).gray(Yield.silent(i))) { Txt(i.title, type(15.5f, 600)); Txt(i.subtitle, type(13f, 500)) { it.subtle } }
        Yield.ai(i)?.let { AiMark(it, Modifier.padding(end = 10.dp)) }
        Ico(Icons.RIGHT, 16.dp) { it.faint }
    }
}

/** Something that was found, or looked for before: a song plays, the rest opens. */
@Composable
private fun Found(x: Tile, key: String, modifier: Modifier = Modifier) {
    val kind = t(when (x.kind) { TileKind.Track -> "Song"; TileKind.Album, TileKind.SpotAlbum, TileKind.Named -> "Album"; TileKind.Artist, TileKind.SpotArtist -> "Artist"; else -> "Playlist" })
    val said = if (x.subtitle.startsWith(kind) || x.subtitle.startsWith("Album") || x.subtitle.startsWith("Single") || x.subtitle.startsWith("EP") || x.subtitle.isEmpty()) x.subtitle.ifEmpty { kind } else "$kind · ${said(x.subtitle)}"
    val s = x.song?.takeIf { x.kind == TileKind.Track }
    if (s != null) return SongRow(s, null, note = "$kind · ${s.artist}", modifier = modifier) { Yield.remember(x); Play.list(listOf(s), 0, true) }
    val r = with(LocalDensity.current) { if (x.round) 24.dp.toPx() else 9.dp.toPx() }
    val (ai, gray) = Yield.ai(x) to Yield.silent(x)
    Row(modifier.fillMaxWidth().heightIn(min = 62.dp).tap(0.985f, x.title, held = { Yield.menu(x, it) }) { Yield.remember(x); openTile(x, key, 160) }.padding(start = Side, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(x.image, if (x.round) CircleShape else SmallShape, Modifier.size(48.dp).spot(key, r).gray(gray), 160, words = false)
        Column(Modifier.weight(1f).padding(start = 13.dp).gray(gray)) { Txt(x.title, type(15.5f, 600)); Txt(said, type(13f, 500), Modifier.padding(top = 1.dp)) { it.subtle } }
        if (ai != null) AiMark(ai, Modifier.padding(start = 8.dp))
        IconButton(Icons.DOTS_THREE, t("More"), box = 46.dp, icon = 20.dp) { Yield.menu(x) }
    }
}
