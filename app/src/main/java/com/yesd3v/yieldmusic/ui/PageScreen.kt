// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Downloads
import com.yesd3v.yieldmusic.Got
import com.yesd3v.yieldmusic.Open
import com.yesd3v.yieldmusic.Releases
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Credit
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.mix

/** "2 hr 14 min" */
fun longOf(songs: List<Track>): String {
    val s = songs.sumOf { it.duration }
    if (s < 60) return ""
    val m = Math.round(s / 60)
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

/** A playlist, an album, a mix, an artist, a genre: whatever was opened. */
@Composable
fun PageScreen(o: Open) {
    val page = o.page
    val artist = page?.isArtist == true || page == null && (o.view is View.Artist || o.view is View.NamedArtist)
    if (artist) return ArtistScreen(o)
    if (o.view is View.Browse || o.view == View.Releases) return BrowseScreen(o)
    val album = page?.collection?.kind?.isAlbum == true || o.view is View.Album || o.view is View.Named || o.view.let { it is View.At && "album" in it.url } || (o.view as? View.Kept)?.let { v -> Yield.set.collections.firstOrNull { it.id == v.id }?.kind?.isAlbum } == true
    val state = rememberLazyListState()
    val title = page?.title ?: o.name
    val image = page?.image ?: o.image
    val sign = when (o.view) { View.Liked -> Icons.HEART_FULL; View.Downloads -> Icons.DOWNLOAD; else -> null }
    var finding by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val light = LocalColors.current.p.light
    val inset = topInset()
    val songs = o.shown
    val mine = (o.view as? View.Mine)?.id
    // The line under the name leaves the screen: the name goes up into the bar.
    val edge = with(density) { (if (album) 330.dp else 330.dp).toPx() }
    val past by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > edge } }
    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val a = rememberArrival(page != null || o.error != null)
    Page(state, 0.dp, fade = album, over = { rubber ->
        // Pulled down with some force, the page has a field to find a song in.
        val far = with(density) { 72.dp.toPx() }
        LaunchedEffect(rubber) { snapshotFlow { rubber.overY > far }.collect { if (it && !finding && (o.page?.songs?.size ?: 0) > 5) finding = true } }
        LaunchedEffect(state) { snapshotFlow { state.firstVisibleItemIndex > 1 }.collect { if (it && o.filter.isEmpty()) finding = false } }
        TopBar(title, past, cover = !album) {
            val link = page?.collection?.let(Links::address)
            if (link != null) RoundButton(Icons.SHARE, t("Share"), Modifier.arriving(a)) { Yield.share(title, link) }
            if (mine != null) RoundButton(Icons.EDIT, t("Edit"), Modifier.arriving(a)) { Yield.edit(mine) }
            if (page != null) RoundButton(Icons.DOTS_THREE, t("More"), Modifier.arriving(a).onPlaced { here = it }) { Yield.menu(o, here?.boundsInRoot()) }
        }
    }) {
        item(key = "head") {
            val field by animateDpAsState(if (finding) 62.dp else 0.dp, springy(380f, 0.86f), label = "find")
            // (In one box: what a list's item is made of stands one under the other otherwise, and the field ended up under the songs.)
            Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val key = "page:${o.number}"
                if (album) {
                    Spacer(Modifier.height(inset + 66.dp + field))
                    BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
                        val side = (maxWidth * 0.68f).coerceAtMost(320.dp)
                        Box(Modifier.size(side)) { Cover(image, RoundedCornerShape(16.dp), Modifier.fillMaxSize().spot(key, with(density) { 16.dp.toPx() }), 1080, under = o.look?.takeIf { it.url == image }?.px ?: 0) }
                    }
                    Spacer(Modifier.height(22.dp))
                } else Box(Modifier.fillMaxWidth()) {
                    // The cover reaches from side to side, and melts into the page.
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { translationY = field.toPx() * 0.6f + if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset * 0.35f else 0f; compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                        drawContent()
                        melt(light)
                    }) {
                        if (sign != null) SignCover(sign, RectangleShape, Modifier.fillMaxSize().spot(key, 0f, true))
                        // (Without its name on it: that stands right under it.)
                        else Cover(image, RectangleShape, Modifier.fillMaxSize().spot(key, 0f, true), 1080, words = false, under = o.look?.takeIf { it.url == image }?.px ?: 0)
                    }
                    TopShade()
                }
                Column(Modifier.fillMaxWidth().then(if (album) Modifier else Modifier.offset(y = (-58).dp + field)).padding(horizontal = Side), horizontalAlignment = Alignment.CenterHorizontally) {
                    Txt(title, type(if (title.length > 24) 23f else 27f, 700, true, 1.12f, 1.16f, TextAlign.Center), lines = 3)
                    if (a.standing) Box(Modifier.leaving(a)) { GhostHead() }
                    Column(Modifier.fillMaxWidth().arriving(a), horizontalAlignment = Alignment.CenterHorizontally) {
                        val by = page?.subtitle ?: ""
                        if (by.isNotEmpty()) Txt(by, type(16.5f, 500, align = TextAlign.Center), Modifier.padding(top = 5.dp).then(if (album) Modifier.tap(0.96f, by) { Yield.open(page?.songs?.firstOrNull()?.takeIf { it.artist == by }?.everyone?.firstOrNull() ?: Credit(by.substringBefore(',').substringBefore(" & ").trim())) } else Modifier), 2) { it.subtle }
                        val all = page?.songs ?: emptyList()
                        val facts = listOfNotNull(page?.year?.ifEmpty { null }, if (all.isNotEmpty()) if (all.size == 1) t("1 song") else tf("{0} songs", all.size) else null, longOf(all).ifEmpty { null })
                        if (facts.isNotEmpty() && by != facts[0]) Txt(facts.joinToString(" · "), type(13f, 600, align = TextAlign.Center), Modifier.padding(top = 5.dp)) { it.faint }
                        if (all.isNotEmpty()) Buttons(o)
                        page?.description?.takeIf { it.isNotBlank() }?.let { about ->
                            var open by rememberSaveable { mutableStateOf(false) }
                            Txt(about, type(14f, 500, line = 1.4f), Modifier.fillMaxWidth().padding(top = 16.dp).tap(0.99f) { open = !open }, if (open) 40 else 2) { it.subtle }
                        }
                    }
                }
                // What's under the cover moved down by as much as the field takes, and so do the songs.
                if (!album) Spacer(Modifier.height(field.coerceAtLeast(0.dp)))
            }
            if (field > 2.dp) Box(Modifier.padding(top = inset + 58.dp).height(field).fillMaxWidth().padding(horizontal = 14.dp).graphicsLayer { alpha = (field.value / 62f).coerceIn(0f, 1f); clip = false }, Alignment.Center) { FindField(o) }
            }
        }
        standIn(a) { Column(Modifier.graphicsLayer { translationY = if (album) 0f else (-44).dp.toPx() }) { o.progress?.let { (a, b) -> Txt(tf("{0} of {1} songs", a, b), type(13f, 600), Modifier.padding(start = Side, bottom = 10.dp)) { it.subtle } }; GhostRows(8, album) } }
        if (page != null) {
            val shift = if (album) 0.dp else (-44).dp
            itemsIndexed(songs, key = { i, s -> "$i ${s.key}" }, contentType = { _, _ -> "song" }) { i, s ->
                Column(Modifier.arriving(a).graphicsLayer { translationY = shift.toPx() }) {
                    SongRow(s, if (album) o.songs.indexOf(s) + 1 else null, mine, note = if (album && s.artist == page.subtitle) s.durationText else null) { val q = o.songs; Stage.tapped(q, if (q.size == songs.size) i else q.indexOf(s)) }
                    if (i < songs.size - 1) RowLine(album)
                }
            }
            if (songs.isEmpty() && o.filter.isNotEmpty()) item { Nothing(Icons.SEARCH, t("Nothing found"), "") }
            if (page.songs.isEmpty() && page.sections.isEmpty() && !o.loading) item { Nothing(sign ?: Icons.PLAYLIST, t(if (o.view == View.Liked) "No liked songs yet" else "Nothing here yet"), t(if (o.view == View.Liked) "Tap the heart on a song and it's kept here." else "Hold a song down anywhere to add it here.")) }
            page.sections.forEachIndexed { i, s -> item(key = "more $i ${s.title}") { Box(Modifier.arriving(a)) { SectionView(s, "p${o.number}/$i ${s.title}") } } }
        } else if (o.error != null) item { Nothing(if (Yield.cutOff) Icons.OFFLINE else Icons.HELP, t("Couldn't be loaded"), o.error!!, button = t("Try again")) { Yield.load(o) } }
    }
}

@Composable
private fun FindField(o: Open) {
    val keys = LocalFocusManager.current
    Field(o.filter, t("Find a song"), Modifier.fillMaxWidth().frost(RoundedCornerShape(15.dp), { Color.Transparent }, 18.dp, solid = { ground(it).copy(alpha = 0.85f) }, line = false), 46.dp, done = { keys.clearFocus() }, tail = if (o.filter.isNotEmpty()) ({ IconButton(Icons.CLOSE, t("Clear"), box = 40.dp, icon = 16.dp) { o.filter = "" } }) else null) { o.filter = it }
}

/** What stands in for the lines under a page's name and its buttons: as high as they are, so nothing moves when they come. */
@Composable
private fun GhostHead() = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.padding(top = 5.dp), Alignment.Center) { Txt(" ", type(16.5f, 500)); Ghost(Modifier.size(120.dp, 14.dp)) }
    Box(Modifier.padding(top = 5.dp), Alignment.Center) { Txt(" ", type(13f, 600)); Ghost(Modifier.size(150.dp, 11.dp)) }
    val shape = RoundedCornerShape(17.dp)
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(14.dp)) { Ghost(Modifier.size(50.dp), shape); Ghost(Modifier.size(172.dp, 50.dp), shape); Ghost(Modifier.size(50.dp), shape) }
}

/** Shuffle, Play, and whether it's downloaded. */
@Composable
private fun Buttons(o: Open) {
    val colors = LocalColors.current
    val songs = o.songs
    val now = Stage.current?.key
    val playing = Stage.playing && songs.any { it.key == now }
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).tap(0.9f, t("Shuffle play")) { Stage.all(songs, true) }.drawBehind { quiet(colors.p, 17.dp.toPx()) }, Alignment.Center) { Ico(Icons.SHUFFLE, 23.dp) { it.quietInk } }
        Row(Modifier.height(50.dp).width(172.dp).tap(0.95f, t("Play")) { if (playing) Stage.pause() else Stage.all(songs, false) }.drawBehind { drawRoundRect(colors.p.accent, cornerRadius = androidx.compose.ui.geometry.CornerRadius(17.dp.toPx())) }, Arrangement.Center, Alignment.CenterVertically) {
            PlayPause(playing, 24.dp) { it.onAccent }
            Spacer(Modifier.width(9.dp))
            Txt(t(if (playing) "Pause" else "Play"), type(16.5f, 700)) { it.onAccent }
        }
        val got = Downloads.state(songs)
        val part = Downloads.part(songs)
        val full by animateFloatAsState(if (got == Got.Busy || got == Got.Paused) part else 0f, glide(300), label = "part")
        val keep = o.page?.collection
        // First into the library, then onto the phone.
        val add = keep != null && !Yield.isKept(keep.id) && got == Got.None
        Box(Modifier.size(50.dp).tap(0.9f, t(if (add) "Add to Library" else "Download")) {
            if (add) Yield.toggleKept(o) else when (got) { Got.All -> Yield.menu(o, null); Got.Busy -> Downloads.pause(); Got.Paused -> Downloads.resume(); Got.None -> Downloads.add(songs, o.page?.title) }
        }.drawBehind {
            quiet(colors.p, 17.dp.toPx())
            if (full > 0) { val r = 16.dp.toPx(); drawArc(colors.p.accent.fade(0.25f), 0f, 360f, false, center - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(2.4.dp.toPx())); drawArc(colors.p.accent, -90f, 360 * full, false, center - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round)) }
        }, Alignment.Center) { Morph(if (add) Icons.ADD else when (got) { Got.All -> Icons.CHECK; Got.Busy -> Icons.PAUSE; else -> Icons.DOWNLOAD }, if (got == Got.Busy) 15.dp else 23.dp) { it.quietInk } }
    }
}

// ---------------------------------------------------------------- artists

@Composable
private fun ArtistScreen(o: Open) {
    val page = o.page
    val state = rememberLazyListState()
    val name = page?.title?.ifEmpty { null } ?: o.name
    val density = LocalDensity.current
    val light = LocalColors.current.p.light
    val edge = with(density) { 300.dp.toPx() }
    val past by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > edge } }
    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val inset = topInset()
    val a = rememberArrival(page != null || o.error != null)
    Page(state, 0.dp, fade = false, over = {
        TopBar(name, past, cover = true) {
            val id = page?.collection?.id
            if (page != null) RoundButton(if (Releases.follows(id)) Icons.BELL_ON else Icons.BELL, t("Follow"), Modifier.arriving(a)) { Releases.toggle(o) }
            if (page != null) RoundButton(Icons.DOTS_THREE, t("More"), Modifier.arriving(a).onPlaced { here = it }) { Yield.menu(o, here?.boundsInRoot()) }
        }
    }) {
        item(key = "head") {
            Box(Modifier.fillMaxWidth().height(400.dp)) {
                val key = "page:${o.number}"
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset * 0.35f else 0f; compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent()
                    melt(light)
                }) { Cover(page?.banner ?: page?.image ?: o.image, RectangleShape, Modifier.fillMaxSize().spot(key, 0f, true), 1080, under = o.look?.takeIf { it.url == o.image }?.px ?: 0) }
                TopShade()
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = Side)) {
                    Txt(name, type(if (name.length > 18) 32f else 42f, 700, true, 1.18f, 1.1f), lines = 2)
                    if (a.standing) Column(Modifier.leaving(a)) {
                        Box(Modifier.padding(top = 4.dp), Alignment.CenterStart) { Txt(" ", type(14.5f, 500)); Ghost(Modifier.size(150.dp, 12.dp)) }
                        val shape = RoundedCornerShape(15.dp)
                        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { Ghost(Modifier.size(140.dp, 46.dp), shape); Ghost(Modifier.size(50.dp, 46.dp), shape); Ghost(Modifier.size(50.dp, 46.dp), shape) }
                    }
                    if (page != null) Column(Modifier.arriving(a)) {
                        Txt(said(page.subtitle), type(14.5f, 500), Modifier.padding(top = 4.dp)) { it.subtle }
                        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (page.songs.isNotEmpty()) {
                                Pill(t("Play"), Icons.PLAY, Modifier.width(140.dp), true, 46.dp) { Stage.all(page.songs, false) }
                                GlassButton(Icons.SHUFFLE, t("Shuffle play"), w = 50.dp, h = 46.dp) { Stage.all(page.songs, true) }
                                page.radio?.let { r -> GlassButton(Icons.SPARK, t("Start artist mix"), w = 50.dp, h = 46.dp) { Stage.artistMix(r) } }
                            }
                        }
                    }
                }
            }
        }
        if (page == null) { if (o.error != null) item { Nothing(Icons.HELP, t("Couldn't be loaded"), o.error!!, button = t("Try again")) { Yield.load(o) } } else standIn(a) { Column { GhostRows(4, true); GhostSection() } }; return@Page }
        standIn(a) { Column { GhostRows(4, true); GhostSection() } }
        if (page.songs.isNotEmpty()) item(key = "songs") {
            Column(Modifier.arriving(a).padding(top = 22.dp)) {
                SectionHead(page.songsTitle.ifEmpty { "Songs" }, "", open = page.allSongsId?.let { id -> { Yield.go(View.Songs(id, page.title), page.image, tf("{0}: all songs", page.title)) } })
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints { SongShelf(page.songs, page.title, maxWidth * 0.88f) }
            }
        }
        page.sections.forEachIndexed { i, s -> item(key = "row $i ${s.title}") { Box(Modifier.arriving(a)) { SectionView(s, "p${o.number}/$i ${s.title}") { Yield.moreTiles(o.asked, page.sections, i) { new -> o.page = o.page?.let { p -> p.copy(sections = p.sections.map { if (it === s) new[0] else it }) } } } } } }
        if (page.bio.isNotEmpty()) item(key = "bio") {
            var open by rememberSaveable { mutableStateOf(false) }
            val colors = LocalColors.current
            Column(Modifier.padding(horizontal = Side).padding(top = 32.dp)) {
                Heading(tf("About {0}", page.title), size = 22f)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) { for ((n, what) in page.numbers) Column { Txt(n, heading(20f)) { it.accent }; Txt(t(what), type(12.5f, 500)) { it.subtle } } }
                Column(Modifier.fillMaxWidth().padding(top = 14.dp).tap(0.99f) { open = !open }.drawBehind { drawRoundRect(colors.p.group, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx())) }.padding(16.dp)) {
                    Txt(page.bio, type(14.5f, 500, line = 1.5f), lines = if (open) 400 else 5) { it.text.mix(it.subtle, 0.4f) }
                    if (page.bioFromWikipedia) Txt(t("From Wikipedia"), type(12f, 500), Modifier.padding(top = 10.dp)) { it.faint }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- pages made of rows

@Composable
private fun BrowseScreen(o: Open) {
    val state = rememberLazyListState()
    val page = o.page
    val past by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 90 } }
    val title = page?.title?.ifEmpty { null } ?: o.name
    val a = rememberArrival(page != null || o.error != null)
    Page(state, over = { TopBar(title, past) }) {
        item(key = "head") { Column(Modifier.padding(start = Side, end = Side, top = 58.dp)) { Heading(title, size = 32f, lines = 2); page?.subtitle?.takeIf { it.isNotEmpty() }?.let { Txt(t(it), type(14.5f, 500), Modifier.padding(top = 3.dp)) { p -> p.subtle } } } }
        standIn(a) { Column { GhostSection(); GhostSection() } }
        if (page != null) {
            if (page.description.isNotEmpty()) item { Nothing(Icons.BELL, "", page.description) }
            page.sections.forEachIndexed { i, s -> item(key = "$i ${s.title}") { Box(Modifier.arriving(a)) { SectionView(s, "p${o.number}/$i") { Yield.moreTiles(o.asked, page.sections, i) { new -> o.page = o.page?.let { p -> p.copy(sections = p.sections.map { if (it === s) new[0] else it }) } } } } } }
        } else if (o.error != null) item { Nothing(Icons.HELP, t("Couldn't be loaded"), o.error!!, button = t("Try again")) { Yield.load(o) } }
    }
}
