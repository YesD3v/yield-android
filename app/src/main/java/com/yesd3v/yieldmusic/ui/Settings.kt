// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.BuildConfig
import com.yesd3v.yieldmusic.Downloads
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Releases
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Cache
import com.yesd3v.yieldmusic.data.Explore
import com.yesd3v.yieldmusic.data.Home
import com.yesd3v.yieldmusic.data.Lang
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Local
import com.yesd3v.yieldmusic.data.LyricsLook
import com.yesd3v.yieldmusic.data.Not
import com.yesd3v.yieldmusic.data.Offline
import com.yesd3v.yieldmusic.data.Sound
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Styles
import com.yesd3v.yieldmusic.data.Taste
import com.yesd3v.yieldmusic.data.Net
import com.yesd3v.yieldmusic.data.Way
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.LyricsNow
import com.yesd3v.yieldmusic.play.Play
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

private class Part(val key: String, val name: String, val about: String, val icon: Icon, val group: Int)
private val PARTS = listOf(
    Part("playback", "Playback", "How songs sound and how fast they go.", Icons.PLAY, 0), Part("equalizer", "Equalizer", "Shape the sound, or pick a curve that's ready.", Icons.EQUALIZER, 0), Part("lyrics", "Lyrics", "How lyrics look, and in which language.", Icons.LYRICS, 0),
    Part("appearance", "Appearance", "Choose the overall appearance of the app.", Icons.PALETTE, 1), Part("covers", "Covers", "How mixes, playlists and genres are drawn.", Icons.PICTURE, 1),
    Part("taste", "Recommendations", "How Yield picks music for you: Home, Explore, mixes, radio and what plays next.", Icons.SPARK, 2), Part("local", "Your files", "Play music you already have on this phone.", Icons.FOLDER, 2),
    Part("import", "Import", "Bring in a playlist, album or song: copy its share link in another app and paste it here.", Icons.LINK, 2),
    Part("sync", "Device Sync", "Keep your devices alike, and control one from the other.", Icons.PHONE, 3),
    Part("carry", "Your data", "Take your library, history and settings to another device, or keep them in a file.", Icons.CARRY, 3),
    Part("connection", "Connection", "How Yield reaches YouTube and everybody else.", Icons.GLOBE, 3),
    Part("storage", "Storage", "What Yield keeps on this phone.", Icons.STORAGE, 3), Part("about", "About", "Your version, updates, and what Yield is made of.", Icons.ABOUT, 3),
)
private val GROUPS = listOf("Player", "Interface", "Music", "Application")

/** What the search finds: the page, the setting, other words for it. */
private val FINDS = listOf(
    Triple("you", "Your listening", "stats top artists songs hours played wrapped styles favorite album"), Triple("playback", "Speed", "faster slower tempo"), Triple("playback", "Slowed, nightcore", "reverb style edit sped up"),
    Triple("playback", "Pitch", "higher lower semitones key follows speed record"), Triple("playback", "Reverb", "room hall echo space"), Triple("playback", "Just for this song", "own speed equalizer remember per song"),
    Triple("playback", "Same loudness for every song", "normalize volume level quiet loud lufs replaygain"), Triple("playback", "Crossfade", "fade blend smooth transition overlap gapless next song"), Triple("playback", "Pause when headphones are unplugged", "disconnect resume bluetooth"), Triple("playback", "8D audio", "spatial surround headphones orbit circle"),
    Triple("playback", "Music quality", "opus aac data saver bitrate kbps"), Triple("playback", "What a tap does", "click play next queue"), Triple("equalizer", "Equalizer", "eq bass treble bands presets boost"), Triple("equalizer", "Save a curve", "own preset custom equalizer"),
    Triple("lyrics", "Lyrics timing", "sync offset delay early late sooner later nudge"), Triple("lyrics", "Where lyrics come from", "source netease lrclib youtube music wrong switch"), Triple("lyrics", "Translate lyrics", "language google"), Triple("lyrics", "Text size", "bigger smaller lyrics font blur distance"),
    Triple("appearance", "Halftone", "look design flat dots"), Triple("appearance", "Liquid glass", "look design blur transparent"), Triple("appearance", "Color theme", "accent colour own new dynamic"), Triple("appearance", "Dark or light", "mode night day white black"),
    Triple("appearance", "Background", "tint brightness motion blur"), Triple("appearance", "Visualizer on Home", "waves bars dots"), Triple("appearance", "Playing indicator", "waveform bars speaker mark"), Triple("appearance", "Language", "english deutsch français español italiano português translate"),
    Triple("appearance", "Cover in the player", "size bigger smaller"), Triple("covers", "Covers", "dotted dynamic color name mix playlists genres own picture"), Triple("covers", "Logo of the service on covers", "corner icon badge where it came from"),
    Triple("taste", "Familiar or new", "discover fresh known"), Triple("taste", "Hits or deep cuts", "popular famous"), Triple("taste", "Types of music", "genre style more less never"), Triple("taste", "Not interested", "block hide artist song dislike"),
    Triple("taste", "New music", "release follow artists bell"), Triple("taste", "Explicit songs", "swearing clean"), Triple("taste", "AI music", "artificial intelligence generated suno udio label tag gray hide filter block"), Triple("taste", "Smart shuffle", "mix in similar"), Triple("taste", "Keep playing", "autoplay queue radio endless"), Triple("taste", "Charts", "country explore"), Triple("taste", "Sections on Home", "rows hide sections new picks"),
    Triple("local", "Your files", "mp3 flac own music phone device"), Triple("import", "Import", "spotify apple youtube soundcloud deezer amazon link playlist transfer"), Triple("import", "Verify songs after an import", "wrong missing"),
    Triple("playback", "Lossless", "flac wav hi-res hifi quality bit perfect own files"), Triple("appearance", "Buttons in the player", "bar lyrics queue sleep timer speakers airplay full screen order move hide"), Triple("sync", "Device Sync", "library remote control appearance synchronize phone pc devices automatic"), Triple("carry", "Send everything to another device", "move transfer sync phone pc computer wifi airdrop localsend new device share data library"), Triple("carry", "Everything as a file", "export import backup restore json data library history playlists liked songs save"), Triple("connection", "Proxy", "socks5 http network internet youtube blocked country through address port password"), Triple("connection", "With a VPN", "warp cloudflare one split tunneling sign in network blocked"),
    Triple("storage", "Offline mode", "no internet flight"), Triple("storage", "Downloads", "offline remove lyrics"), Triple("storage", "Song cache", "disk space limit clear"), Triple("about", "Updates", "update newer version check automatic download"), Triple("about", "Stats for nerds", "codec bitrate info"), Triple("about", "License", "third party notices website version"),
)

@Composable
fun SettingsPage(page: String) {
    val state = rememberLazyListState()
    val part = PARTS.firstOrNull { it.key == page }
    val title = t(part?.name ?: when (page) { "" -> "Settings"; "you" -> "You"; "license" -> "License"; "notices" -> "Third-party notices"; "log" -> "The log"; else -> "Settings" })
    val past by remember { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 80 } }
    var find by rememberSaveable { mutableStateOf("") }
    Page(state, over = { TopBar(title, past) }) {
        item(key = "head") {
            Column(Modifier.padding(start = Side, end = Side, top = 58.dp, bottom = 2.dp)) {
                Heading(title, size = 33f, style = heading(33f))
                if (part != null) Txt(t(part.about), type(14f, 500, line = 1.35f), Modifier.padding(top = 4.dp), 3) { it.subtle }
            }
        }
        when (page) {
            "" -> main(find) { find = it }
            "you" -> item { YouPage() }
            "playback" -> playback()
            "equalizer" -> item { Column { JustThis(); EqualizerPage() } }
            "lyrics" -> item { LyricsPage() }
            "appearance" -> item { AppearancePage() }
            "covers" -> item { CoversPage() }
            "taste" -> taste()
            "local" -> item { LocalPage() }
            "import" -> item { ImportPage() }
            "sync" -> item { SyncPage() }
            "carry" -> item { CarryPage() }
            "connection" -> item { ConnectionPage() }
            "storage" -> item { StoragePage() }
            "about" -> item { AboutPage() }
            "license", "notices" -> item { val words = remember { runCatching { Yield.context.assets.open("legal/$page.txt").use { it.readBytes().decodeToString() } }.getOrDefault("") }; Txt(words, type(12.5f, 500, line = 1.5f), Modifier.padding(horizontal = Side, vertical = 14.dp), 5000) { it.subtle } }
            "log" -> item { val words = remember { runCatching { File(Store.local, "logs/yield.log").readLines().takeLast(300).asReversed().joinToString("\n") }.getOrDefault("") }; Txt(words, type(11.5f, 500, line = 1.5f), Modifier.padding(horizontal = Side, vertical = 14.dp), 5000) { it.subtle } }
        }
        item(key = "end") { Spacer(Modifier.height(12.dp)) }
    }
}

private fun open(p: String) { val x = PARTS.firstOrNull { it.key == p }; Yield.go(View.Setting(p), name = t(x?.name ?: "You")) }

private fun LazyListScope.main(find: String, typed: (String) -> Unit) {
    item(key = "find") { Field(find, t("Find a setting"), Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp), 46.dp, tail = if (find.isNotEmpty()) ({ IconButton(Icons.CLOSE, t("Clear"), box = 40.dp, icon = 16.dp) { typed("") } }) else null, change = typed) }
    if (find.isNotBlank()) {
        val words = find.trim().lowercase().split(' ')
        val hits = FINDS.filter { (_, n, more) -> val all = "$n ${t(n)} $more".lowercase(); words.all { it in all } }
        item(key = "found") {
            if (hits.isEmpty()) Nothing(Icons.SEARCH, t("Nothing found"), "")
            else Group { for ((p, n, _) in hits) DoRow(PARTS.firstOrNull { it.key == p }?.icon ?: Icons.ARTIST, n, t(PARTS.firstOrNull { it.key == p }?.name ?: "You")) { open(p) } }
        }
        return
    }
    item(key = "you") { Group { DoRow(Icons.ARTIST, "You", t("Your top artists, songs and styles")) { open("you") } } }
    GROUPS.forEachIndexed { g, name -> item(key = name) { Group(name) { for (p in PARTS) if (p.group == g) DoRow(p.icon, p.name, t(p.about)) { open(p.key) } } } }
}

// ---------------------------------------------------------------- Playback

@Composable
fun JustThis(side: androidx.compose.ui.unit.Dp = 16.dp) {
    val s = Play.current
    val own = Play.ownSound != null
    Group(side = side) { Only(s != null) { SetRow(Icons.NOTE, t("Just for this song"), if (s == null) t("Play a song first") else tf(if (own) "What you change here stays with “{0}”" else "Give “{0}” a speed, pitch, effects and equalizer of its own", s.title), Modifier.tap(0.985f, t("Just for this song")) { Play.ownSound(!own) }) { Toggle(own) } } }
}

/** Speed, pitch and effects: in Settings, and in the player's sheet. */
@Composable
fun SoundRows(side: androidx.compose.ui.unit.Dp = 16.dp) {
    val s = Play.soundNow
    Group("Speed and effects", side = side) {
        SetRow(Icons.ALBUM, t("Style"), t("The usual edits, in one tap"), under = {
            Column(Modifier.padding(horizontal = 14.dp).padding(top = 9.dp), Arrangement.spacedBy(8.dp)) { for (two in Sound.STYLES.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, n) in two) Chip(t(n), s.style == k, Modifier.weight(1f), 38.dp) { Play.change { styled(k) } } } }
        })
        SlideRow(Icons.SPEED, "Speed", if (s.pitchFollows) "The pitch goes along with it" else "The pitch stays as it is", s.speed, 0.5, 2.0, 0.05, { "${Math.round(it * 100) / 100.0}×" }) { v -> Play.change { copy(speed = v) } }
        SwitchRow(Icons.LINK, "Pitch follows the speed", "Like a record: slower is deeper, faster is higher", s.pitchFollows) { Play.change { copy(pitchFollows = it) } }
        SlideRow(Icons.SORT, "Pitch", "In semitones. The speed stays as it is", s.semitones, -12.0, 12.0, 1.0, { if (it == 0.0) "0" else "%+.0f".format(java.util.Locale.ROOT, it) }) { v -> Play.change { copy(semitones = v) } }
        SlideRow(Icons.ECHO, "Reverb", "How much of a room is around the music", s.reverb, 0.0, 100.0, 1.0, { if (it == 0.0) t("Off") else "${it.toInt()}%" }) { v -> Play.change { copy(reverb = v) } }
        Only(s.reverb > 0) { ChoiceRow(Icons.HOME, "Room size", "", s.room, Sound.ROOMS) { r -> Play.change { copy(room = r) } } }
        SwitchRow(Icons.HEADPHONES, "8D audio", "The music circles around your head. Made for headphones", s.orbit) { Play.change { copy(orbit = it) } }
        Only(s.orbit) { SlideRow(Icons.AGAIN, "Rotation time", "", s.orbitSeconds, 3.0, 30.0, 1.0, { tf("{0} s", it.toInt()) }) { v -> Play.change { copy(orbitSeconds = v) } } }
        Only(s.changed) { SetRow(Icons.UNDO, t("Back to normal"), t("Speed, pitch and effects as they came")) { Pill(t("Reset"), h = 36.dp, size = 13.5f) { Play.change { styled("normal") } } } }
    }
}

/** Crossfade transitions: in Settings, and in the player's sound sheet. */
@Composable
fun CrossfadeGroup(side: androidx.compose.ui.unit.Dp = 16.dp) {
    val s = Yield.set
    Group("Transitions", side = side) {
        SlideRow(Icons.CARRY, "Crossfade", "Blends the end of one song into the next", s.crossfade, 0.0, 12.0, 0.5, { if (it == 0.0) t("Off") else tf("{0} s", if (it % 1.0 == 0.0) it.toInt() else it) }) { v -> Yield.change { copy(crossfade = v) }; Play.refreshCrossfade() }
    }
}

private fun LazyListScope.playback() {
    item(key = "this") { JustThis() }
    item(key = "sound") { SoundRows() }
    item(key = "loud") {
        val s = Yield.set
        Group("Loudness") {
            SwitchRow(Icons.SAME_LEVEL, "Same loudness for every song", "Loud songs are turned down and quiet ones up, so you can leave the volume alone", s.sameLoudness) { Yield.change { copy(sameLoudness = it) } }
            Only(s.sameLoudness) { ChoiceRow(Icons.VOLUME, "Loudness level", "Quiet keeps the most punch. Loud is closest to how most songs are made", s.loudnessLevel, listOf("quiet" to "Quiet", "normal" to "Normal", "loud" to "Loud")) { Yield.change { copy(loudnessLevel = it) } } }
        }
    }
    item(key = "fade") { CrossfadeGroup() }
    item(key = "out") {
        val c = LocalContext.current
        Group("Speakers and headphones") {
            DoRow(Icons.SPEAKER, "Output device", t("The phone's own list of speakers, headphones and TVs")) { pickOutput(c) }
            SwitchRow(Icons.HEADPHONES, "Pause when headphones are unplugged", "Or switched off, instead of going on through the speakers", Yield.set.pauseOnUnplug) { Yield.change { copy(pauseOnUnplug = it) } }
        }
    }
    item(key = "tap") { Group("Song lists") { ChoiceRow(Icons.PLAY, "Tap on a song", "Play goes on through the list from there", Yield.set.tapSong, listOf("play" to "Plays it", "only" to "Plays only it", "next" to "Puts it next", "queue" to "Queues it")) { Yield.change { copy(tapSong = it) } } } }
    item(key = "stream") {
        val q = Yield.set.audioQuality
        Group("Streaming") { ChoiceRow(Icons.VOLUME, "Music quality", when (q) { "saver" -> "Opus, about 50 kbps: a third of the data. Songs kept on disk stay as they were downloaded."; "normal" -> "AAC, 128 kbps. Songs kept on disk stay as they were downloaded."; else -> "Opus, about 150 kbps: the best YouTube gives. Songs kept on disk stay as they were downloaded." }, q, listOf("high" to "High", "normal" to "Normal", "saver" to "Data saver")) { Yield.change { copy(audioQuality = it) } }
            val n = Local.lossless.size
            SwitchRow(Icons.LOSSLESS, "Lossless", when { !Yield.set.showLocal -> t("Plays your own FLAC or WAV of a song instead of the stream, and leaves it as it is. Let Yield see the music on this phone first, in Settings, Your files. YouTube itself has no lossless music"); n == 0 -> t("Plays your own FLAC or WAV of a song instead of the stream, and leaves it as it is. There are none on this phone yet. YouTube itself has no lossless music"); n == 1 -> t("Plays your own lossless file of a song instead of the stream, and leaves it as it is. You have one. YouTube itself has no lossless music"); else -> tf("Plays your own lossless files of a song instead of the stream, and leaves them as they are. You have {0}. YouTube itself has no lossless music", n) }, Yield.set.lossless) { Yield.change { copy(lossless = it) } }
        }
    }
}

// ---------------------------------------------------------------- Lyrics

@Composable
fun LyricsRows(side: androidx.compose.ui.unit.Dp = 16.dp) {
    val s = Yield.set
    val some = Play.current != null && LyricsNow.lines.isNotEmpty()
    Group("Appearance", side = side) {
        fun put(l: LyricsLook) = Yield.change { copy(lyrics = l) }
        SlideRow(Icons.TEXT_SIZE, "Text size", "", s.lyrics.size, 60.0, 160.0, 5.0, { "${it.toInt()}%" }) { put(Yield.set.lyrics.copy(size = it)) }
        SlideRow(Icons.QUEUE, "Distance between lines", "", s.lyrics.gap, 20.0, 300.0, 5.0, { "${it.toInt()}%" }) { put(Yield.set.lyrics.copy(gap = it)) }
        SlideRow(Icons.SHOW, "Blur", "On the lines not being sung", s.lyrics.blur, 0.0, 200.0, 5.0, { "${it.toInt()}%" }) { put(Yield.set.lyrics.copy(blur = it)) }
        SwitchRow(Icons.MINIMIZE, "Hide the buttons while you read", "A tap brings them back", s.barHides) { Yield.change { copy(barHides = it) } }
        Only(s.barHides) { SlideRow(Icons.CLOCK, "Hide after", "", s.barSeconds, 1.0, 15.0, 0.5, { tf("{0} s", "%.1f".format(java.util.Locale.ROOT, it)) }) { v -> Yield.change { copy(barSeconds = v) } } }
        Only(s.lyrics != LyricsLook()) { SetRow(Icons.UNDO, t("Reset to default"), t("Restores the original settings of this section")) { Pill(t("Reset"), h = 36.dp, size = 13.5f) { put(LyricsLook()) } } }
    }
    Group("Current song", side = side) {
        Only(some) {
            SetRow(Icons.CLOCK, t("Timing"), t("Nudge the lyrics when they run ahead or behind. It's remembered")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(Icons.MINIMIZE, t("The lyrics come late: show them sooner"), box = 38.dp, icon = 17.dp) { LyricsNow.shift(-0.1) }
                    Box(Modifier.tap(0.9f, t("Reset")) { LyricsNow.shift(0.0) }) { Txt(tf("{0} s", "%+.1f".format(java.util.Locale.ROOT, LyricsNow.shift)), type(14f, 700)) { it.accent } }
                    IconButton(Icons.ADD, t("The lyrics come early: show them later"), box = 38.dp, icon = 17.dp) { LyricsNow.shift(0.1) }
                }
            }
        }
        Only(some) { PickRow(Icons.GLOBE, "Lyrics source", "Wrong or badly timed? Try another place's", LyricsNow.now?.from ?: t("None")) { lyricSources() } }
    }
    Group("All songs", side = side) {
        ChoiceRow(Icons.SEARCH, "Preferred lyrics source", "Best takes whichever is timed best. Each song can have its own", s.lyricsFirst, listOf("auto" to "Best", "netease" to "NetEase", "lrclib" to "LRCLIB", "youtube" to "YouTube")) { Yield.change { copy(lyricsFirst = it) } }
        SwitchRow(Icons.TRANSLATE, "Translate lyrics", "Shown under each line. The words are sent to Google Translate, nothing else", s.translateLyrics) { Yield.change { copy(translateLyrics = it) }; LyricsNow.translate() }
        PickRow(Icons.GLOBE, "Translate to", "", Lang.all.firstOrNull { it.first == s.translateTo }?.second ?: "English") { Lang.all.map { (c, n) -> Item.Do(if (c == s.translateTo) Icons.CHECK else Icons.BLANK, n) { Yield.change { copy(translateTo = c) }; LyricsNow.translate() } } }
    }
}
@Composable private fun LyricsPage() = Column { LyricsRows() }

// ---------------------------------------------------------------- Covers

@Composable
private fun CoversPage() {
    val s = Yield.set
    val own = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) keepPicture(uri, "mix") { p -> Yield.change { copy(mixOwn = true, mixImage = p) } } }
    Column {
        val mix = Yield.home.sections.flatMap { it.items }.filter { it.kind == com.yesd3v.yieldmusic.data.TileKind.Mix }.take(3)
        Group("Mixes") {
            if (mix.isNotEmpty()) Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { for (m in mix) TileCover(m, RoundedCornerShape(12.dp), Modifier.weight(1f).aspectRatio(1f)) ; repeat(3 - mix.size) { Spacer(Modifier.weight(1f)) } }
            SwitchRow(Icons.DOTS, "Dotted", "The picture as dots in one color. Off shows it in full", s.mixDots) { Yield.change { copy(mixDots = it) } }
            SwitchRow(Icons.PALETTE, "Dynamic Color", "In the background's color, changing along with it", s.mixDynamic) { Yield.change { copy(mixDynamic = it) } }
            SwitchRow(Icons.LETTERS, "Name on the cover", "The mix's name in big letters", s.mixNames) { Yield.change { copy(mixNames = it) } }
            SwitchRow(Icons.PICTURE, "Your own picture", "One picture of yours on every mix", s.mixOwn) { if (it) own.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else Yield.change { copy(mixOwn = false) } }
        }
        Group("Playlists without a picture") {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf(Triple(0, 212, "Late night"), Triple(1, 318, "Party"), Triple(4, 38, "On the road"), Triple(5, 262, "Focus")).forEach { (st, hue, n) -> Cover("wave:$st:$hue|${t(n)}", RoundedCornerShape(11.dp), Modifier.weight(1f).aspectRatio(1f), 300) } }
            SwitchRow(Icons.DOTS, "Dotted", "Yield's covers as dots, like the mixes", s.listDots) { Yield.change { copy(listDots = it) } }
            SwitchRow(Icons.PALETTE, "Dynamic Color", "In the background's color, changing along with it", s.listDynamic) { Yield.change { copy(listDynamic = it) } }
            SwitchRow(Icons.LETTERS, "Name on the cover", "The playlist's name in big letters", s.listNames) { Yield.change { copy(listNames = it) } }
        }
        Group("Genre cards, in Explore and Search") {
            SwitchRow(Icons.DOTS, "Dotted", "Drawn in dots. Off is a plain color", s.genreDots) { Yield.change { copy(genreDots = it) } }
            SwitchRow(Icons.PALETTE, "Dynamic Color", "In the background's color instead of each genre's own", s.genreDynamic) { Yield.change { copy(genreDynamic = it) } }
            SwitchRow(Icons.GLOBE, "Icons", "A picture of the genre, like a guitar for Blues", s.genreIcons) { Yield.change { copy(genreIcons = it) } }
            SwitchRow(Icons.LETTERS, "Names", "The genre's name in big letters", s.genreNames) { Yield.change { copy(genreNames = it) } }
        }
        Group("From other apps") { SwitchRow(Icons.LAYERS, "Logo of the service on covers", "In the corner of what you brought in from Spotify, Apple Music and others", s.serviceCorner) { Yield.change { copy(serviceCorner = it) } } }
    }
}

/** A picture somebody picked is copied, so it's still there when the original is gone. */
fun keepPicture(uri: android.net.Uri, name: String, then: (String) -> Unit) = Yield.work({
    val dir = File(Store.data, "pictures").apply { mkdirs() }
    val to = File(dir, "$name-${System.currentTimeMillis()}.jpg")
    val c = Yield.context
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    c.contentResolver.openInputStream(uri).use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
    o.inSampleSize = Integer.highestOneBit((minOf(o.outWidth, o.outHeight) / 1080).coerceAtLeast(1)); o.inJustDecodeBounds = false
    val b = c.contentResolver.openInputStream(uri).use { android.graphics.BitmapFactory.decodeStream(it, null, o) } ?: error("not a picture")
    val n = minOf(b.width, b.height)
    val sq = android.graphics.Bitmap.createBitmap(b, (b.width - n) / 2, (b.height - n) / 2, n, n)
    to.outputStream().use { sq.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
    to.path
}) { r -> r.onSuccess(then).onFailure { Yield.fail(t("That picture couldn't be read"), it) } }

// ---------------------------------------------------------------- Recommendations

private fun set(f: Taste.() -> Taste) { Yield.change { copy(taste = taste.f()) }; Yield.tasteChanged() }

/** How much of what you play is each type of music. */
@Composable
fun shares(): Map<String, Double> {
    var out by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(Yield.heard.size, Yield.liked.size) {
        val (h, l, r) = Triple(Yield.heard, Yield.liked, Yield.set.taste)
        val lib = Yield.playlists.flatMap { it.tracks } + Yield.imported.values.flatten()
        fun sum(s: Map<String, Double>): Map<String, Double> { val by = HashMap<String, Double>(); for ((a, p) in s) Styles.of(a)?.let { by.merge(it, p, Double::plus) }; val all = by.values.sum().coerceAtLeast(1e-9); return by.mapValues { it.value / all } }
        Yield.work({ val s = Home.scores(h, l, lib, r.copy(styles = emptyMap())); s to sum(s) }) { g -> g.onSuccess { (s, first) -> out = first; Yield.work({ Styles.learn(s.entries.sortedByDescending { it.value }.map { it.key }, 40); sum(s) }) { x -> x.onSuccess { out = it } } } }
    }
    return out
}

private fun LazyListScope.taste() {
    item(key = "main") {
        val s = Yield.set.taste
        Group {
            SlideRow(Icons.SPARK, "Familiar or new", "How much of your mixes you haven't heard yet", s.fresh, 0.0, 100.0, 5.0, { v -> t(if (v == 0.0) "Only known" else if (v < 35) "Familiar" else if (v <= 65) "Balanced" else if (v < 100) "Mostly new" else "Only new") }) { set { copy(fresh = it) } }
            SlideRow(Icons.SORT, "Hits or deep cuts", "What everybody plays, or songs and artists fewer people know", s.depth, 0.0, 100.0, 5.0, { v -> t(if (v < 20) "Hits only" else if (v < 45) "Hits" else if (v <= 55) "Balanced" else if (v <= 80) "Deeper" else "Deep cuts") }) { set { copy(depth = it) } }
            ChoiceRow(Icons.GLOBE, "Discovery range", "Close stays with artists much like yours. Far goes on to the ones like those", s.reach, listOf("close" to "Near", "normal" to "Normal", "far" to "Far")) { set { copy(reach = it) } }
            ChoiceRow(Icons.ARTIST, "Artist repeats in a mix", "How often the same artist may appear", s.repeats, listOf("little" to "Rarely", "normal" to "Normal", "lots" to "Often")) { set { copy(repeats = it) } }
            ChoiceRow(Icons.CLOCK, "Adapts to your taste", "Quickly: this week counts most. Slowly: the last few months do", s.pace, listOf("slow" to "Slowly", "normal" to "Normal", "quick" to "Quickly")) { set { copy(pace = it) } }
            SlideRow(Icons.PLAYLIST, "Songs in a mix", "", s.mixLength.toDouble(), 15.0, 100.0, 5.0, { tf("{0} songs", it.toInt()) }) { set { copy(mixLength = it.toInt()) } }
            SwitchRow(Icons.NOTE, "Explicit songs", "Off keeps them out of mixes, radio and Explore", s.explicit) { set { copy(explicit = it) } }
        }
    }
    item(key = "ai") {
        val s = Yield.set.taste
        Group("AI music") {
            SwitchRow(Icons.NOT_INTERESTED, "Hide AI music", "Out of Search, Explore, Home, mixes and radio. In your playlists, albums and library it's gray and doesn't play", s.aiHide) { set { copy(aiHide = it) } }
            SwitchRow(Icons.NOTE, "Show the AI tag", "A small AI next to the title, like the E for explicit songs", s.aiTag) { Yield.change { copy(taste = taste.copy(aiTag = it)) } }
            SwitchRow(Icons.HELP, "Also use a community list", "People keep it by hand. It can be wrong", s.aiList) { set { copy(aiList = it) } }
            Words(t("Yield doesn't guess: it asks YouTube whether a song has its AI label. YouTube hasn't come to every song yet, so some are missing.") + if (s.aiHide || s.aiTag) Yield.aiSoFar().let { if (it.isEmpty()) "" else " $it" } else "")
        }
    }
    item(key = "styles") { StylesGroup() }
    item(key = "not") {
        Yield.set.taste
        val all = notNow()
        Group("Not interested") {
            Words(if (all.isEmpty()) t("Nothing yet. Hold a song, album, artist or mix down and open Not Interested") else tf("{0} kept out of everything Yield picks. Tap one to allow it again", all.size))
            val shown = all.filter { it.kind != Not.What.Style }
            if (shown.isNotEmpty()) Chips(shown.map { Triple(it.shown, it.detail, false) }, true) { Yield.allowAgain(shown[it]); notVersion++ }
            if (all.isNotEmpty()) Row(Modifier.padding(14.dp)) { SureButton(t("Allow all again"), t("Allow it all?"), Icons.UNDO) { Not.clear(); notVersion++; Yield.tasteChanged(); Yield.done(t("Everything can be picked again")) } }
        }
    }
    item(key = "news") {
        val s = Yield.set
        Group("New music") {
            SwitchRow(Icons.BELL, "Notify me about new music", "An album, EP or single by an artist you follow. Yield looks every few hours", s.newMusic) { Yield.change { copy(newMusic = it) }; if (it) Releases.watch() }
            Only(s.newMusic) { ChoiceRow(Icons.ARTIST, "From", "", s.newMusicFrom, listOf("followed" to "Artists I follow", "played" to "Also who I play a lot")) { Yield.change { copy(newMusicFrom = it) } } }
            DoRow(Icons.ALBUM, "New releases", t("Everything found so far, on one page")) { Yield.go(View.Releases) }
            SetRow(Icons.AGAIN, t("Check now"), "") { if (Releases.busy) Spinner(20.dp) else Pill(t("Check now"), h = 36.dp, size = 13.5f) { Releases.check(true) } }
            val who = Releases.artists.filter { it.chosen }
            if (who.isEmpty()) Words(t("You don't follow anyone yet. The bell on an artist's page does it")) else Chips(who.map { Triple(it.name, "", false) }, true) { Releases.unfollow(who[it].id) }
        }
    }
    item(key = "skipped") {
        var n by remember { mutableIntStateOf(0) }
        val all = remember(n, Yield.heard, Yield.set.taste.again) { com.yesd3v.yieldmusic.data.Habits.now.list }
        LaunchedEffect(Yield.set.taste.again) { kotlinx.coroutines.delay(400); n++ }
        if (all.isNotEmpty()) Group("Skipped too often") {
            Words(t("Yield doesn't pick these for now, because you keep skipping them. Tap one to give it another chance"))
            Chips(all.take(40).map { Triple(it.second, it.third, false) }, true) { Yield.anotherChance(all[it].first) }
        }
    }
    item(key = "from") {
        val s = Yield.set.taste
        Group("Recommendations are based on") {
            SwitchRow(Icons.PLAY, "Songs you play", "A whole song counts more than half of one", s.usePlays) { set { copy(usePlays = it) } }
            SwitchRow(Icons.NEXT, "Songs you skip", "A song you skip again and again isn't picked anymore. An artist only counts less if you skip most of their songs", s.useSkips) { set { copy(useSkips = it) } }
            SwitchRow(Icons.HEART, "Liked Songs", "", s.useLiked) { set { copy(useLiked = it) } }
            SwitchRow(Icons.PLAYLIST, "Your playlists", "", s.usePlaylists) { set { copy(usePlaylists = it) } }
            SureRow(Icons.HISTORY, "Listening history", "Kept on this phone only. It also keeps shuffle fresh", "Clear", "Forget it all?") { val old = Yield.heard; Yield.heard = emptyList(); Store.save("listening.json") { emptyList<Any>() }; val was = com.yesd3v.yieldmusic.Sync.clear(Store.now()); Yield.learnHabits(); Yield.offer(t("Listening history cleared. Tap to undo")) { Yield.heard = old; Store.save("listening.json") { old.map { it.json() } }; com.yesd3v.yieldmusic.Sync.clear(was); Yield.learnHabits() } }
        }
    }
    item(key = "home") {
        val s = Yield.set.taste
        Group("Sections on Home") {
            ChoiceRow(Icons.AGAIN, "New picks", "The round arrow on Home gets new ones any time", s.newPicks, listOf("daily" to "Every day", "start" to "Every start", "asked" to "When I ask")) { set { copy(newPicks = it) } }
            for ((k, about) in Home.ROWS) SwitchRow(Icons.LIST, k, about, k !in s.hiddenRows) { on -> Yield.change { copy(taste = taste.copy(hiddenRows = if (on) taste.hiddenRows - k else taste.hiddenRows + k)) } }
        }
    }
    item(key = "next") {
        val s = Yield.set.taste
        fun put(f: Taste.() -> Taste) = Yield.change { copy(taste = taste.f()) }
        Group("Explore and autoplay") {
            PickRow(Icons.GLOBE, "Charts", "Whose top albums and artists Explore shows", if (s.charts.length == 2) t(Explore.countryName(s.charts)) else t("Same as the system")) { (listOf("" to "Same as the system") + Explore.COUNTRIES).map { (c, n) -> Item.Do(if (c == s.charts) Icons.CHECK else Icons.BLANK, t(n)) { put { copy(charts = c) }; Yield.loadExplore() } } }
            SwitchRow(Icons.NEXT, "Keep playing", "When the queue runs out, songs picked for you go on", s.keepPlaying) { put { copy(keepPlaying = it) } }
            SwitchRow(Icons.SHUFFLE, "Fresh shuffle", "Songs you haven't heard lately come first. Off is pure chance", s.freshShuffle) { put { copy(freshShuffle = it) } }
            SwitchRow(Icons.BOLT, "Smart shuffle", "Tap shuffle twice, and songs like the ones in the list are mixed in", s.smartShuffle) { put { copy(smartShuffle = it) } }
            Only(s.smartShuffle) { ChoiceRow(Icons.SORT, "Songs mixed in", "One in every few songs comes from outside the list", "${s.smartEvery}", listOf("2" to "1 in 3", "3" to "1 in 4", "4" to "1 in 5")) { put { copy(smartEvery = it.toInt()) } } }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { SureButton(t("Back to how it came"), t("Reset it all?"), Icons.UNDO) { set { Taste(charts = charts) } } }
    }
}
private var notVersion by mutableStateOf(0)
@Composable private fun notNow(): List<Not.Entry> { notVersion; return Not.entries }

@Composable
private fun StylesGroup() {
    val share = shares()
    notVersion
    val taste = Yield.set.taste
    fun state(s: String) = if (Not.rules.style(s)) "never" else taste.styles[s] ?: "normal"
    val mine = Styles.all.filter { (share[it] ?: 0.0) >= 0.02 || state(it) in listOf("more", "less") }.sortedByDescending { share[it] ?: 0.0 }.take(8)
    Group("Types of music") {
        for (s in mine) {
            val part = share[s] ?: 0.0
            ChoiceRow(Icons.NOTE, s, if (part >= 0.005) tf("{0}% of what you play", Math.round(part * 100).coerceAtLeast(1)) else "Not in what you play", state(s), listOf("never" to "Never", "less" to "Less", "normal" to "Normal", "more" to "More")) { Yield.setStyle(s, it); notVersion++ }
        }
        Words(t("Tap any of these to leave it out of everything picked for you"))
        val others = Styles.all.filter { it !in mine }
        Chips(others.map { Triple(t(it), "", state(it) == "never") }, false) { val s = others[it]; Yield.setStyle(s, if (state(s) == "never") "normal" else "never"); notVersion++ }
    }
}

// ---------------------------------------------------------------- Your files, Import, Storage, About

@Composable
private fun LocalPage() {
    val c = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { Yield.change { copy(showLocal = true, librarySections = (librarySections + "local").distinct()) }; Yield.findLocals() } else Yield.tell(t("Without that permission Yield can't see your files")) }
    Column {
        Group {
            SwitchRow(Icons.FOLDER, "Show the music on this phone", "Songs in your phone's Music and Download folders: MP3, M4A, AAC, FLAC, OGG or WAV", Yield.set.showLocal) { on ->
                if (!on) Yield.change { copy(showLocal = false, librarySections = librarySections - "local") } else if (Local.allowed(c)) { Yield.change { copy(showLocal = true, librarySections = (librarySections + "local").distinct()) }; Yield.findLocals() } else ask.launch(Local.permission)
            }
            if (Yield.set.showLocal) DoRow(Icons.NOTE, "Your music", if (Yield.locals.size == 1) t("1 song") else tf("{0} songs", Yield.locals.size)) { Yield.go(View.Local) }
            if (Yield.set.showLocal) SetRow(Icons.AGAIN, t("Scan again"), t("After you've copied new songs to the phone")) { Pill(t("Check now"), h = 36.dp, size = 13.5f) { Yield.findLocals(); Yield.done(t("Looking for new songs")) } }
        }
    }
}

@Composable
private fun ImportPage() {
    var text by rememberSaveable { mutableStateOf("") }
    val link = remember(text) { Links.parse(text) }
    val c = LocalContext.current
    Column {
        Group {
            Column(Modifier.padding(14.dp)) {
                Field(text, t("Paste a link"), Modifier.fillMaxWidth(), 48.dp, link?.let { Icons.of(it.service, true) } ?: Icons.LINK, done = { if (link != null) { Yield.import(text); text = "" } }, tail = { if (text.isEmpty()) IconButton(Icons.DOCS, t("Paste"), box = 42.dp, icon = 19.dp) { c.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let { text = it.toString().trim() } } else IconButton(Icons.CLOSE, t("Clear"), box = 42.dp, icon = 16.dp) { text = "" } }) { text = it }
                Txt(if (link != null) t(link.describe) else if (text.isBlank()) t("Playlists and albums are added to your library. Songs play right away.") else t("That isn't a link Yield can open. Copy the share link of a playlist, album or song."), type(13.2f, 500, line = 1.4f), Modifier.padding(top = 11.dp, start = 4.dp), 4) { if (link != null) it.accent else it.subtle }
                val on = link != null
                Only(on) { Pill(t("Import"), Icons.DOWNLOAD, Modifier.fillMaxWidth().padding(top = 13.dp), true, 46.dp) { Yield.import(text); text = "" } }
            }
        }
        Group("Songs to check") {
            SwitchRow(Icons.CHECKS, "Verify songs after an import", "Each one is looked up on YouTube. You can go through the ones that may be wrong", Yield.set.importCheck) { Yield.change { copy(importCheck = it) } }
            if (Yield.doubts.any { !it.settled }) DoRow(Icons.HELP, "Review them", Yield.doubtNote) { Yield.reviewing = true }
        }
        Group("Works with") { Row(Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 12.dp), Arrangement.SpaceEvenly) { for (s in com.yesd3v.yieldmusic.data.Service.entries) Ico(Icons.of(s, true), 27.dp) { it.text.copy(alpha = 0.85f) } } ; Words(t("You can also share a link from the other app straight to Yield.")) }
    }
}

/** Which way Yield reaches YouTube and everybody else. */
@Composable
private fun ConnectionPage() {
    val s = Yield.set
    val colors = LocalColors.current
    var text by rememberSaveable { mutableStateOf(s.proxy) }
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val good = remember(text) { Way.parse(text) != null }
    fun use() {
        val at = text.trim()
        Yield.change { copy(proxy = at) }
        busy = true; said = null
        Yield.work({ Net.alive() }) { r ->
            if (Yield.set.proxy != at) return@work
            busy = false
            r.exceptionOrNull()?.let { Store.log("proxy: ${it.message}") }
            said = r.fold({ true to tf("It works: YouTube answered in {0} ms", it) }, { false to t("Nothing came back through it. Is the address right, and is the proxy running?") })
        }
    }
    Column {
        Group {
            ChoiceRow(Icons.GLOBE, "Connection method", when (s.proxyMode) { "none" -> "Whatever the phone's network says, no proxy is used"; "own" -> "YouTube, covers, lyrics and the rest are asked through the one below"; else -> "If your Wi-Fi or mobile network has a proxy, Yield uses it too" }, s.proxyMode, listOf("system" to "Same as the phone", "none" to "Directly", "own" to "Through a proxy")) { Yield.change { copy(proxyMode = it) }; said = null }
            if (s.proxyMode == "own") Column(Modifier.padding(14.dp)) {
                Field(text, "socks5://127.0.0.1:1080", Modifier.fillMaxWidth(), 48.dp, Icons.LINK, done = { if (good) use() }, tail = if (text.isNotEmpty()) ({ IconButton(Icons.CLOSE, t("Clear"), box = 42.dp, icon = 16.dp) { text = "" } }) else null) { text = it; said = null }
                val (fine, words) = said ?: (true to t(when { text.isBlank() -> "http and socks5 work. With a name and password: http://name:password@address:port"; !good -> "That isn't an address with a port, like 127.0.0.1:8080"; busy -> "Asking YouTube through it…"; text.trim() != s.proxy -> "Not in use yet"; else -> "In use" }))
                Txt(words, type(13.2f, 500, line = 1.4f), Modifier.padding(top = 11.dp, start = 4.dp), 4) { if (said == null) it.subtle else if (fine) it.accent else if (it.light) Color(0xFFD92C3C) else Color(0xFFFF6B7A) }
                Only(good && !busy) { Pill(t("Use and test it"), null, Modifier.fillMaxWidth().padding(top = 13.dp), true, 46.dp) { use() } }
            }
            if (s.proxyMode == "own") ChoiceRow(Icons.LAYERS, "Use the proxy for", "With only YouTube, covers from elsewhere, lyrics and imports go straight", if (s.proxyOnlyYoutube) "youtube" else "all", listOf("all" to "Everything", "youtube" to "Only YouTube")) { Yield.change { copy(proxyOnlyYoutube = it == "youtube") } }
        }
        Group("With a VPN") { Words(t("There's nothing to set: Yield goes through a VPN like everything else on this phone, Cloudflare's WARP and One too. YouTube trusts many of their addresses less, because thousands of people share one. If it wants a sign-in or songs don't start, let Yield go around the VPN: look for “split tunneling” or “excluded apps” in its settings and add Yield.")) }
    }
}

fun sized(b: Long): String { val mb = b / 1_048_576.0; return if (mb >= 1000) "%.1f GB".format(java.util.Locale.ROOT, mb / 1024) else "${Math.round(mb)} MB" }
private val STEPS = listOf(0, 100, 250, 300, 500, 1024, 2048, 5120, 10240, 20480)

@Composable
private fun StoragePage() {
    var sizes by remember { mutableStateOf(LongArray(3)) }
    var again by remember { mutableStateOf(0) }
    Downloads.version
    LaunchedEffect(again, Downloads.version) { Yield.work({ longArrayOf(Offline.size(), Cache.size(), File(Yield.context.cacheDir, "images").walk().filter { it.isFile }.sumOf { it.length() }) }) { r -> r.onSuccess { sizes = it } } }
    val s = Yield.set
    val colors = LocalColors.current
    val kept = Offline.count
    Column {
        Group { SwitchRow(Icons.OFFLINE, "Offline mode", "Only what's on this phone plays: downloads, your files and cached songs. Nothing is asked of the internet", s.offlineMode) { Yield.setOffline(it) } }
        Group {
            Column(Modifier.padding(17.dp)) {
                val parts = listOf(Triple("Downloads", sizes[0], 1f), Triple("Song cache", sizes[1], 0.62f), Triple("Covers", sizes[2], 0.34f))
                val all = sizes.sum()
                Row { Txt(t("On this phone"), type(15.5f, 700), Modifier.weight(1f)); Txt(sized(all), type(15f, 700)) { it.accent } }
                Spacer(Modifier.padding(top = 13.dp, bottom = 12.dp).fillMaxWidth().height(13.dp).clip(RoundedCornerShape(7.dp)).drawBehind { drawRect(colors.p.raised); var x = 0f; for ((_, b, a) in parts) { val w = size.width * b / all.coerceAtLeast(1); drawRect(colors.p.accent.copy(alpha = a), Offset(x, 0f), Size(w, size.height)); x += w } })
                for ((n, b, a) in parts) Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Spacer(Modifier.size(9.dp).drawBehind { drawCircle(colors.p.accent.copy(alpha = a)) }); Txt(t(n), type(13.5f, 500), Modifier.weight(1f).padding(start = 10.dp)) { it.subtle }; Txt(sized(b), type(13.5f, 700)) }
            }
        }
        Group("Downloads") {
            if (kept == 0) SetRow(Icons.DOWNLOAD, t("Downloaded songs"), t("None yet. Download a song from its menu, or a whole playlist with the arrow at the top of its page.")) else DoRow(Icons.DOWNLOAD, "Downloaded songs", if (kept == 1) t("1 song") else tf("{0} songs", kept)) { Yield.go(View.Downloads) }
            SwitchRow(Icons.LYRICS, "Download lyrics too", "Songs you download keep their lyrics, so they show without the internet", s.downloadLyrics) { Yield.change { copy(downloadLyrics = it) }; if (it) Downloads.lyrics() }
            if (kept > 0) SureRow(Icons.REMOVE, "Remove all downloads", "The songs stay in your playlists, and play from the internet again", "Remove all", "Remove them all?") { Downloads.remove(Offline.songs()); again++ }
        }
        Group("Song cache") {
            SetRow(Icons.HISTORY, t("Recently played songs"), if (s.cacheLimitMb <= 0) t("Off: songs are only on the phone while they play") else tf("{0} of {1} · keeps the songs you play most and the next one up", sized(sizes[1]), sized(s.cacheLimitMb * (1L shl 20)))) { SureButton(t("Clear"), t("Clear it?")) { Cache.clear(); again++; Yield.done(t("Song cache cleared")) } }
            SlideRow(Icons.STORAGE, "Maximum size", "More lets the songs you replay start instantly", STEPS.indexOfFirst { it >= s.cacheLimitMb }.coerceAtLeast(0).toDouble(), 0.0, (STEPS.size - 1).toDouble(), 1.0, { if (it == 0.0) t("Off") else sized(STEPS[it.toInt()] * (1L shl 20)) }, { again++ }) { Yield.change { copy(cacheLimitMb = STEPS[it.toInt()]) } }
            SetRow(Icons.PICTURE, t("Covers"), t("Kept on disk so pages open faster")) { SureButton(t("Clear"), t("Clear it?")) { coil3.SingletonImageLoader.get(Yield.context).let { l -> l.memoryCache?.clear(); Yield.work({ l.diskCache?.clear() }) { again++ } }; Yield.done(t("Covers cleared")) } }
        }
    }
}

@Composable
private fun AboutPage() {
    val s = Yield.set
    Column {
        Emblem()
        UpdateRows()
        Group { DoRow(Icons.HEART_FULL, "Support me on Patreon", t("Yield is free for everybody. Your support gives me more time to work on it")) { Yield.browse("https://www.patreon.com/YesDev") } }
        Group {
            DoRow(Icons.GLOBE, "Website", "yesdev.net/yield") { Yield.browse("https://yesdev.net/yield/") }
            DoRow(Icons.DOCS, "License", t("The Yield License 3.0")) { Yield.go(View.Setting("license")) }
            DoRow(Icons.DOCS, "Third-party notices", t("What Yield is built with")) { Yield.go(View.Setting("notices")) }
            DoRow(Icons.OPEN, "Open the log", t("What happened lately, for when something doesn't work")) { Yield.go(View.Setting("log")) }
            SwitchRow(Icons.NUMBERS, "Stats for nerds", "What the playing song is made of and what's done to it, in the player", s.showStats) { Yield.change { copy(showStats = it) } }
        }
        Group {
            Words(t("Music: YouTube Music. Imports read the public pages of Spotify, Apple Music, YouTube Music, Amazon Music, SoundCloud and Deezer. Charts: Apple Music."))
            Words(t("Lyrics: NetEase Cloud Music (word by word), LRCLIB and YouTube Music."))
            Words(t("Copyright © 2026 YesD3v. All rights reserved. Under the Yield License 3.0: look at the code and change it for yourself, but don't publish, rebrand or sell it. With absolutely no warranty."))
        }
    }
}

/** Yield's own card: black, with its mark all over, each one's arm reaching into the next. */
@Composable
private fun Emblem() {
    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().height(250.dp).clip(RoundedCornerShape(20.dp)).drawBehind {
        drawRect(Color(0xFF060606))
        val k = 0.36f * density
        val step = 153 * k
        val a = (Math.PI / 4).toFloat()
        clipRect {
            for (i in -14..14) for (j in -14..14) {
                val gx = i * step * 0.866f; val gy = j * step + i * step * 0.5f
                val (x, y) = center.x + gx * cos(a) - gy * sin(a) to center.y + gx * sin(a) + gy * cos(a)
                if (x < -40 * density || x > size.width + 40 * density || y < -40 * density || y > size.height + 40 * density) continue
                rotate(45f, Offset(x, y)) { mark(Rect(x - 86 * k, y - 94 * k, x + 86 * k, y + 64 * k), Color(0xFF1A1A1B)) }
            }
        }
        val black = { v: Float -> Color(0.02f, 0.02f, 0.02f, v) }
        drawRect(Brush.horizontalGradient(0f to black(0.86f), 0.45f to black(0.62f), 0.95f to black(0f)))
        drawRect(Brush.verticalGradient(0f to black(0f), 0.55f to black(0.1f), 1f to black(0.75f)))
        val r = 20.dp.toPx()
        edge(listOf(0f to Color.White.copy(alpha = 0.09f), 1f to Color.White.copy(alpha = 0.09f)), r)
        mark(Rect(24.dp.toPx(), 24.dp.toPx(), 72.dp.toPx(), 68.dp.toPx()), Color.White)
    }) {
        Column(Modifier.align(Alignment.BottomStart).padding(24.dp)) {
            Txt("Yield", type(42f, 700, true, 1.24f, 1.15f)) { Color.White }
            Txt("${t("Version")} ${BuildConfig.VERSION_NAME}", type(13.5f, 600), Modifier.padding(top = 2.dp)) { Color.White.copy(alpha = 0.78f) }
            Txt(t("A native music player. No ads, unlimited skips, no account and no tracking."), type(13.5f, 500, line = 1.4f), Modifier.padding(top = 6.dp, end = 40.dp), 3) { Color.White.copy(alpha = 0.62f) }
        }
    }
}
