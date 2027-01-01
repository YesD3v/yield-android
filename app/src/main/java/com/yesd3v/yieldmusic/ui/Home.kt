// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Releases
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Credit
import com.yesd3v.yieldmusic.data.Spot
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import kotlin.random.Random

/** Home: one button for everything that's yours, the sound itself flowing out of it, and under it what was picked for you. */
@Composable
fun HomeScreen() {
    val hidden = Yield.set.taste.hiddenRows
    val rows = Yield.home.sections.filter { it.title !in hidden }.toMutableList()
    Releases.row?.takeIf { it.title !in hidden }?.let { rows.add(minOf(1, rows.size), it) }
    val a = rememberArrival(rows.isNotEmpty() || !Yield.homeBusy && Yield.ready)
    Page(again = Yield.tab == Tab.Home) {
        item(key = "top") { HomeTop() }
        standIn(a) { Column { GhostSection(); GhostSection() } }
        if (rows.isEmpty() && a.there) item(key = "none") {
            if (Yield.cutOff) Nothing(Icons.OFFLINE, t(if (Yield.set.offlineMode) "Offline mode" else "No internet"), t("Your mixes come back by themselves once you're connected. What's on this phone is in your Library."), button = t("Open Library")) { Yield.pick(Tab.Library) }
            else Txt(t("Play or like a few songs (or import a playlist) and Home fills up with mixes and songs picked for you."), type(15f, 500, line = 1.45f), Modifier.padding(horizontal = Side, vertical = 26.dp), 6) { it.subtle }
        }
        rows.forEachIndexed { i, s -> item(key = "$i ${s.title}") { Box(Modifier.arriving(a)) { SectionView(s, "home/$i ${s.title}") } } }
    }
}

@Composable
private fun HomeTop() {
    val m = rememberTextMeasurer(2)
    val (my, mix) = t("My") to t("Mix")
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = Side, end = 16.dp)) {
            // As big as fits next to the two buttons.
            val room = with(LocalDensity.current) { (maxWidth - if (Sync.driving != null || Sync.players.isNotEmpty()) 164.dp else 112.dp).toPx() }
            val size = remember(my, mix, room) { val w = m.measure("$my $mix", type(60f, 700, true, 1.3f, 1.1f), softWrap = false).size.width; (60f * room / w).coerceAtMost(60f) }
            val style = type(size, 700, true, 1.3f, 1.1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("$my ", style)
                Txt(mix, style, Modifier.weight(1f)) { it.accent }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(Icons.ROUND, t("Get new picks"), busy = Yield.homeBusy) { if (Yield.cutOff) Yield.tell(t("No internet")) else Yield.buildHome(Random.nextLong()) }
                    if (Sync.driving != null || Sync.players.isNotEmpty()) { var at by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }; GlassButton(iconOfDevice(Sync.driven), t("Devices"), Modifier.whereIs { at = it }, on = Sync.driving != null) { openDevices(at) } }
                    GlassButton(Icons.SETTINGS, t("Settings")) { Yield.go(View.Setting("")) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(96.dp).padding(start = Side, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val colors = LocalColors.current
            Box(Modifier.size(66.dp).tap(0.92f, t("Play all your mixes, shuffled")) {
                val all = Yield.home.myMix
                if (all.isEmpty()) Yield.tell(t("Play or like a few songs first, and your mixes appear here")) else Stage.all(all, true)
            }.drawBehind {
                Pulse.frame
                drawCircle(colors.p.accent.copy(alpha = 0.16f), 33.dp.toPx() + 9.dp.toPx() * Pulse.beat)
                drawCircle(colors.p.accent, 33.dp.toPx())
            }, Alignment.Center) { Ico(Icons.PLAY, 31.dp) { it.onAccent } }
            Flow(Modifier.weight(1f).height(92.dp).padding(start = 3.dp))
        }
    }
}

// ---------------------------------------------------------------- Explore

@Composable
fun ExploreScreen() {
    val e = Yield.explore
    LaunchedEffect(Unit) { Yield.loadExplore() }
    if (Yield.cutOff && e.rows.isEmpty()) return Box(Modifier.fillMaxSize(), Alignment.Center) { Nothing(Icons.OFFLINE, t(if (Yield.set.offlineMode) "Offline mode" else "No internet"), t("Explore comes back by itself once you're connected.")) }
    val a = rememberArrival(e.rows.isNotEmpty() || Yield.exploreFailed)
    val first = rememberArrival(e.spots.isNotEmpty() || a.there && !Yield.exploreBusy)
    Page(again = Yield.tab == Tab.Explore, start = topInset() + 4.dp) {
        item(key = "spot") { Column { if (first.standing) Box(Modifier.leaving(first)) { GhostSpot() }; if (e.spots.isNotEmpty()) Box(Modifier.arriving(first)) { Spotlight(e.spots) } } }
        if (Yield.exploreFailed && e.rows.isEmpty()) item { Nothing(Icons.GLOBE, t("Explore couldn't be loaded right now."), "", button = t("Try again")) { Yield.loadExplore() } }
        else item(key = "hot") { WhatsHot() }
        standIn(a) { GhostSection() }
        for ((i, s) in e.rows.withIndex()) item(key = "$i ${s.title}") { Box(Modifier.arriving(a)) { SectionView(s, "explore/$i ${s.title}") { Yield.moreTiles(Yield.exploreAsked, e.rows, i) { new -> Yield.putRow(s, new[0]) } } } }
    }
}

var spotAt by mutableIntStateOf(0)

/** An album that fits you, with the others looking out behind it. Swiped, the next one comes forward. */
@Composable
private fun Spotlight(spots: List<Spot>) {
    val n = spots.size
    val at = Math.floorMod(spotAt, n)
    val a = spots[at]
    var drag by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val step = with(density) { 54.dp.toPx() }
    Column(Modifier.fillMaxWidth().pointerInput(n) {
        var moved = false
        detectHorizontalDragGestures(onDragStart = { drag = 0f; moved = false }, onDragEnd = { drag = 0f }, onDragCancel = { drag = 0f }) { c, dx ->
            c.consume()
            drag += dx
            if (!moved && kotlin.math.abs(drag) > step) { spotAt += if (drag < 0) 1 else -1; moved = true }
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            val side = (maxWidth * 0.62f).coerceAtMost(280.dp)
            val deck = side * 1.36f
            val left = (maxWidth - deck) / 2
            Box(Modifier.fillMaxWidth().height(side + 16.dp)) {
                for (i in 0 until n) {
                    val depth = (i + n - at) % n
                    val (k, beyond, shade) = when (depth) { 0 -> Triple(1f, 0f, 0f); 1 -> Triple(0.83f, 0.19f, 0.38f); 2 -> Triple(0.68f, 0.36f, 0.62f); else -> Triple(0.56f, 0.38f, 0.8f) }
                    val s by animateFloatAsState(k, springy(260f, 0.85f), label = "size")
                    val b by animateFloatAsState(beyond, springy(260f, 0.85f), label = "place")
                    val d by animateFloatAsState(shade, glide(460), label = "shade")
                    val v by animateFloatAsState(if (depth <= 2) 1f else 0f, glide(380), label = "seen")
                    if (v <= 0.01f) continue
                    val key = "spot/$i"
                    Box(Modifier.offset(left + side * (1 + b) - side * (1 + s) / 2, 8.dp).size(side).zIndex((n - depth).toFloat()).graphicsLayer {
                        scaleX = s; scaleY = s; alpha = v
                        translationX = if (depth == 0) drag * 0.35f else 0f
                        shadowElevation = 18.dp.toPx(); shape = RoundedCornerShape(18.dp); clip = false
                        ambientShadowColor = Color.Black; spotShadowColor = Color.Black
                    }.tap(0.97f, spots[i].tile.title, held = { Yield.menu(spots[i].tile, it) }) { if (depth == 0) openTile(a.tile, key, 800) else spotAt = i }) {
                        Cover(spots[i].tile.image, RoundedCornerShape(18.dp), Modifier.fillMaxSize().spot(key, with(density) { 18.dp.toPx() }), 800)
                        if (d > 0.01f) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).drawBehind { drawRect(Color.Black.copy(alpha = d)) })
                    }
                }
            }
        }
        // Which one it is: the lit dot is long.
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
            IconButton(Icons.LEFT, t("Back"), box = 38.dp, icon = 17.dp) { spotAt-- }
            Row(Modifier.padding(horizontal = 26.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0 until n) {
                    val lit by animateFloatAsState(if (i == at) 1f else 0f, glide(300), label = "dot")
                    val colors = LocalColors.current
                    Spacer(Modifier.width(6.dp + 14.dp * lit).height(6.dp).drawBehind { drawRoundRect(colors.p.accent.fade(0.28f + 0.72f * lit), cornerRadius = CornerRadius(3.dp.toPx())) })
                }
            }
            IconButton(Icons.RIGHT, t("Next"), box = 38.dp, icon = 17.dp) { spotAt++ }
        }
        androidx.compose.animation.AnimatedContent(a, transitionSpec = { (androidx.compose.animation.fadeIn(glide(380)) + androidx.compose.animation.slideInHorizontally(glide(420)) { 60 }).togetherWithOut() }, label = "spot") { s ->
            Column(Modifier.fillMaxWidth().padding(horizontal = Side)) {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (w in listOf(s.kind, s.out, s.style)) if (w.isNotEmpty()) Tag(w) }
                val letters = s.tile.title.length
                val size = when { letters <= 8 -> 50f; letters <= 13 -> 42f; letters <= 20 -> 35f; letters <= 32 -> 29f; letters <= 50 -> 25f; else -> 21f }
                Txt(s.tile.title, type(size, 700, true, 1.16f, 1.1f), Modifier.padding(top = 10.dp).tap(0.98f, s.tile.title) { openTile(s.tile, "spot/${spots.indexOf(s)}", 800) }, 2) { it.accent }
                Txt(s.tile.by, type(17f, 600), Modifier.padding(top = 4.dp).tap(0.97f, s.tile.by) { Yield.open(Credit(s.tile.by.substringBefore(',').trim())) }) { it.subtle }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(t("Play"), Icons.PLAY, Modifier.width(140.dp), true) { Yield.play(s.tile) }
                    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
                    GlassButton(Icons.DOTS_THREE, t("More"), Modifier.onPlaced { here = it }, 48.dp, 42.dp) { Yield.menu(s.tile, here?.boundsInRoot()) }
                }
            }
        }
    }
}
private fun androidx.compose.animation.EnterTransition.togetherWithOut() = androidx.compose.animation.ContentTransform(this, androidx.compose.animation.fadeOut(glide(120)), sizeTransform = null)

/** A small plate with a word on it. */
@Composable
fun Tag(text: String, i: com.yesd3v.yieldmusic.look.Icon? = null) {
    val colors = LocalColors.current
    Row(Modifier.height(27.dp).drawBehind { drawRoundRect(colors.p.chip, cornerRadius = CornerRadius(9.dp.toPx())); edge(colors.p.edge, 9.dp.toPx()) }.padding(horizontal = 11.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (i != null) Ico(i, 13.dp) { it.subtle }
        Txt(text, type(12.5f, 600))
    }
}

@Composable
private fun GhostSpot() = Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Ghost(Modifier.size(250.dp), RoundedCornerShape(18.dp)); Spacer(Modifier.height(54.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = Side)) { Ghost(Modifier.size(210.dp, 26.dp)); Spacer(Modifier.height(12.dp)); Ghost(Modifier.size(260.dp, 44.dp)); Spacer(Modifier.height(12.dp)); Ghost(Modifier.size(130.dp, 18.dp)); Spacer(Modifier.height(16.dp)); Ghost(Modifier.size(140.dp, 42.dp)) }
}

/** What's hot: one list at a time, the types of music you play most first. */
@Composable
private fun WhatsHot() {
    val songs = Yield.hot
    Column(Modifier.fillMaxWidth().padding(top = 30.dp)) {
        Row(Modifier.padding(start = Side, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).tap(0.98f, t("What's hot")) { Yield.openHot() }, verticalAlignment = Alignment.CenterVertically) { Heading(t("What's hot"), Modifier.weight(1f, false), 22f); Ico(Icons.RIGHT, 18.dp, Modifier.padding(start = 4.dp, top = 2.dp)) { it.subtle } }
            // (They have their place before there's anything to play.)
            val on by animateFloatAsState(if (songs.isNotEmpty()) 1f else 0f, glide(280), label = "hot buttons")
            Row(Modifier.graphicsLayer { alpha = on }) { GlassButton(Icons.PLAY, t("Play them all"), icon = 18.dp) { Stage.all(Yield.hot, false) }; Spacer(Modifier.width(8.dp)); GlassButton(Icons.SHUFFLE, t("Shuffle play"), icon = 19.dp) { Stage.all(Yield.hot, true) } }
        }
        Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState(), overscrollEffect = rememberRubber()).padding(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (l in Yield.explore.lists) Chip(t(l.name), Yield.hotId == l.id) { Yield.loadHot(l.id) }
        }
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().height(240.dp)) {
            val w = maxWidth * 0.86f
            // One list goes over into the next.
            AnimatedContent(if (Yield.hotBusy) null else Yield.hotId to songs, transitionSpec = { ContentTransform(fadeIn(glide(320)), fadeOut(glide(200))) }, contentKey = { it?.first }, label = "hot") { l ->
                if (l == null) GhostRows(4) else if (l.second.isEmpty()) Txt(t("This list couldn't be loaded right now."), type(14.5f, 500), Modifier.padding(Side)) { it.subtle } else SongShelf(l.second, w = w)
            }
        }
    }
}
