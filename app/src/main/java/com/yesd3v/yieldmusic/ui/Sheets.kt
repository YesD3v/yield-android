// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.HandOver
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Candidate
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Presets
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.hsl
import com.yesd3v.yieldmusic.play.Play

/** Everything that comes up from the lower edge. */
@Composable
fun Sheets() {
    CompositionLocalProvider(LocalColors provides Dark) { SoundSheet(); WordsSheet() }
    PlaylistSheet()
    CreditsSheet()
    WrongSheet()
    ReviewSheet()
    ThemeSheet()
    UpdateSheet()
    BringSheet()
    ButtonsSheet()
}

/** Speed, pitch, effects and the equalizer, for the player. */
@Composable
private fun SoundSheet() = Drawer(Unit.takeIf { Sheet.sound }, { Sheet.sound = false }) {
    var at by remember { mutableIntStateOf(0) }
    Segments(listOf(t("Speed and effects"), t("Equalizer")), at, Modifier.padding(horizontal = 16.dp).padding(top = 4.dp)) { at = it }
    JustThis(8.dp)
    AnimatedContent(at, transitionSpec = { ContentTransform(fadeIn(glide(260)), fadeOut(glide(140))) }, label = "sound") { if (it == 0) Column { SoundRows(8.dp); CrossfadeGroup(8.dp) } else EqualizerPage(8.dp) }
}

/** How the lyrics look, where they're from and when they show. */
@Composable
private fun WordsSheet() = Drawer(Unit.takeIf { Sheet.words }, { Sheet.words = false }) {
    DrawerHead(t("Lyrics"), { Sheet.words = false })
    Column { LyricsRows(8.dp) }
}

// ---------------------------------------------------------------- a playlist

@Composable
private fun PlaylistSheet() = Drawer(Yield.editor, { Yield.editor = null }) { e ->
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) keepPicture(uri, "list") { p -> e.pictures.add(0, p); e.at = 0 } }
    val colors = LocalColors.current
    DrawerHead(t(if (e.id == null) "New playlist" else "Edit playlist"), { Yield.editor = null }, { Yield.keep(e) }, if (e.id == null && e.songs.isNotEmpty()) if (e.songs.size == 1) t("1 song") else tf("{0} songs", e.songs.size) else "")
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 16.dp), Alignment.Center) {
        AnimatedContent(e.url(e.at, ""), transitionSpec = { ContentTransform(fadeIn(glide(300)) + scaleIn(glide(340), 0.92f), fadeOut(glide(180))) }, label = "cover") { u -> Box(Modifier.size(196.dp)) { Cover(u, RoundedCornerShape(18.dp), Modifier.fillMaxSize(), 540, words = false); if (u.startsWith("wave:") && Yield.set.listNames && e.name.isNotBlank()) Letters(e.name, true) } }
        Box(Modifier.align(Alignment.BottomCenter).padding(start = 150.dp).size(44.dp).tap(0.88f, t("Your own picture")) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.drawBehind { drawCircle(colors.p.accent) }, Alignment.Center) { Ico(Icons.PICTURE, 21.dp) { it.onAccent } }
    }
    // Every cover there is to pick from.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), overscrollEffect = rememberRubber()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        for (i in 0 until e.count) {
            val v by animateFloatAsState(if (e.at == i) 1f else 0f, glide(220), label = "picked")
            Box(Modifier.size(62.dp).tap(0.9f, t("Cover")) { e.at = i }.drawBehind { if (v > 0) drawRoundRect(colors.p.accent.fade(v), cornerRadius = CornerRadius(14.dp.toPx()), style = Stroke(2.4.dp.toPx())) }.padding(4.dp)) { Cover(e.url(i, ""), RoundedCornerShape(10.dp), Modifier.fillMaxSize(), 160, words = false) }
        }
    }
    // The colors of Yield's own.
    val own = e.at >= e.pictures.size
    Only(own) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), Arrangement.SpaceBetween) {
            for (h in Presets.HUES) { val on by animateFloatAsState(if (e.hue == h) 1f else 0f, glide(200), label = "hue"); Spacer(Modifier.size(27.dp).tap(0.85f, t("Color")) { e.hue = h }.drawBehind { drawCircle(if (h < 0) Color(0xFF9A9A9E) else hsl(h, 0.72f, 0.62f), size.minDimension / 2 - 3.5.dp.toPx() * on); if (on > 0) drawCircle(colors.p.text.fade(on), size.minDimension / 2, style = Stroke(2.dp.toPx())) }) }
        }
    }
    Field(e.name, t("Name"), Modifier.fillMaxWidth().padding(horizontal = 16.dp), 52.dp, null, size = 19f, center = true, action = ImeAction.Done) { e.name = it.take(80) }
    Field(e.about, t("Description"), Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 9.dp), 46.dp, null, size = 15f, center = true, action = ImeAction.Done) { e.about = it.take(300) }
}

// ---------------------------------------------------------------- a library from another app

@Composable
private fun BringSheet() = Drawer(HandOver.offered, { HandOver.offered = null }) { s ->
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Ico(Icons.LIBRARY, 58.dp, Modifier.padding(top = 14.dp)) { it.accent }
        Txt(t("Bring your library along?"), type(25f, 700, true, 1.08f, align = TextAlign.Center), Modifier.padding(top = 14.dp, start = 20.dp, end = 20.dp), 2)
        Txt(t("This is what your other app has. It goes in beside what's here already."), type(14.5f, 500, line = 1.4f, align = TextAlign.Center), Modifier.padding(top = 6.dp, start = 28.dp, end = 28.dp), 3) { it.subtle }
    }
    Group(side = 14.dp) { for ((n, what) in s.parts) SetRow(when (what) { "liked songs" -> Icons.HEART; "playlists" -> Icons.PLAYLIST; "artists" -> Icons.SINGER; "songs you've played" -> Icons.HISTORY; "downloaded songs" -> Icons.DOWNLOAD; "your settings" -> Icons.SETTINGS; else -> Icons.COVERS }, t(what).replaceFirstChar { it.uppercase() }) { if (what == "your settings") Ico(Icons.CHECK, 18.dp) { it.accent } else Txt(thousands(n.toLong()), type(16f, 700)) { it.accent } } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
        Pill(t("Ignore"), null, Modifier.weight(1f), false, 48.dp) { HandOver.offered = null }
        Pill(t("Confirm"), Icons.CHECK, Modifier.weight(1f), true, 48.dp) { HandOver.bring() }
    }
}

// ---------------------------------------------------------------- a song's credits

@Composable
private fun CreditsSheet() = Drawer(Yield.credits, { Yield.credits = null }) { s ->
    DrawerHead(t("Credits"), { Yield.credits = null })
    Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        SongCover(s, RoundedCornerShape(14.dp), Modifier.size(86.dp), 300)
        Column(Modifier.weight(1f).padding(start = 15.dp)) { Txt(s.title, type(20f, 700, true), lines = 2); Txt(s.artist, type(14.5f, 500), Modifier.padding(top = 2.dp), 2) { it.subtle } }
    }
    Group("Artists", side = 8.dp) {
        for (a in s.everyone) Row(Modifier.fillMaxWidth().tap(0.98f, a.name) { Yield.credits = null; Yield.open(a) }.padding(horizontal = 15.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Cover(Yield.face(a.name), CircleShape, Modifier.size(44.dp), 160); Txt(a.name, type(15.5f, 600), Modifier.weight(1f).padding(start = 13.dp)); Ico(Icons.RIGHT, 15.dp) { it.faint } }
    }
    Group("The song", side = 8.dp) {
        if (s.album.isNotEmpty() && s.album != "YouTube") DoRow(Icons.ALBUM, "Album", s.album) { Yield.credits = null; Yield.openAlbum(s) }
        if (s.duration > 0) SetRow(Icons.CLOCK, t("Length")) { Txt(s.durationText, type(14.5f, 600)) { it.subtle } }
        if (s.plays.isNotEmpty()) SetRow(Icons.PLAY, t("Played")) { Txt(s.plays, type(14.5f, 600)) { it.subtle } }
        if (s.localPath == null) DoRow(Icons.LINK, "Copy the link", t("To the song on the web")) { Yield.work({ if (s.spotifyId == null) com.yesd3v.yieldmusic.data.Yt.videoId(s); Links.address(s) }) { r -> r.onSuccess(Yield::copy) } }
    }
}

// ---------------------------------------------------------------- the right song

@Composable
private fun Choice(c: Candidate, s: Track, on: Boolean, act: () -> Unit) {
    val by = c.duration - s.duration
    val off = if (s.duration > 1 && kotlin.math.abs(by) >= 3) tf(if (by > 0) "({0} s longer)" else "({0} s shorter)", Math.round(kotlin.math.abs(by))) else ""
    Row(Modifier.fillMaxWidth().tap(0.98f, c.title, act = act).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Check(on, 24.dp)
        Cover(c.image, SmallShape, Modifier.padding(start = 12.dp).size(48.dp), 160)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Txt(c.title, type(14.5f, 700), Modifier.weight(1f, false)); if (c.explicit == true) { Spacer(Modifier.width(5.dp)); Explicit() } }
            Txt(listOf(c.artists, com.yesd3v.yieldmusic.data.clock(c.duration) + if (off.isNotEmpty()) " $off" else "", if (c.music) "" else t("video")).filter { it.isNotEmpty() }.joinToString(" · "), type(12.5f, 500), Modifier.padding(top = 1.dp)) { it.subtle }
        }
        // Heard before it's chosen.
        val it = Track(title = c.title, artist = c.artists, duration = c.duration, youtubeId = c.id, image = c.image)
        val now = Play.current?.key == it.key && Play.playing
        Box(Modifier.size(42.dp).tap(0.85f, t("Play")) { if (now) Play.pause() else Play.list(listOf(it), 0, false) }, Alignment.Center) { PlayPause(now, 22.dp) { p -> p.accent } }
    }
}

@Composable
private fun WrongSheet() = Drawer(Yield.wrong, { Yield.wrong = null }) { w ->
    DrawerHead(t("Wrong song?"), { Yield.wrong = null }, { Yield.chooseOther(w) }, w.song.title)
    Group(side = 8.dp) { if (w.busy) GhostRows(5) else if (w.choices.isEmpty()) Words(t("Nothing found")) else for (c in w.choices.take(12)) Choice(c, w.song, w.pick == c.id) { w.pick = c.id } }
    Words(t("Yield remembers what you pick, for this song only."))
}

/** Songs an import isn't sure about, one after the other: this one, or leave it as it is. */
@Composable
private fun ReviewSheet() = Drawer(Yield.doubts.takeIf { Yield.reviewing && it.isNotEmpty() }, { Yield.reviewing = false }) { all ->
    val left = all.filter { !it.settled }
    val d = left.firstOrNull()
    DrawerHead(t("Is this the right song?"), { Yield.reviewing = false }, null, tf("{0} of {1}", (all.size - left.size + 1).coerceAtMost(all.size), all.size))
    if (d == null) return@Drawer
    AnimatedContent(d, transitionSpec = { ContentTransform(fadeIn(glide(280)) + androidx.compose.animation.slideInHorizontally(glide(340)) { it / 5 }, fadeOut(glide(160)) + androidx.compose.animation.slideOutHorizontally(glide(260)) { -it / 5 }) }, label = "doubt") { x ->
        Column {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SongCover(x.song, RoundedCornerShape(13.dp), Modifier.size(74.dp), 220)
                Column(Modifier.weight(1f).padding(start = 14.dp)) { Txt(x.song.title, type(18f, 700, true), lines = 2); Txt(x.song.artist, type(14f, 500)) { it.subtle }; Txt(t(x.why), type(12.5f, 600), Modifier.padding(top = 3.dp), 2) { it.warn } }
            }
            Group(side = 8.dp) { if (x.choices.isEmpty()) Words(t("Nothing found")) else for (c in x.choices) Choice(c, x.song, x.pick == c.id) { x.pick = c.id } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp)) {
                Pill(t("Ignore"), null, Modifier.weight(1f), false, 48.dp) { Yield.settle(x, null) }
                Only2(x.pick != null, Modifier.weight(1f)) { Pill(t("Confirm"), Icons.CHECK, Modifier.fillMaxWidth(), true, 48.dp) { Yield.settle(x, x.pick) } }
            }
        }
    }
}
@Composable private fun Only2(on: Boolean, modifier: Modifier, content: @Composable () -> Unit) = Box(modifier) { Only(on, content) }
