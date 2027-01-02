// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.Immutable
import com.yesd3v.yieldmusic.play.Fx

@Immutable
data class LyricsLook(val size: Double = 100.0, val gap: Double = 100.0, val blur: Double = 100.0) {
    fun json() = obj("Size" to size, "Gap" to gap, "Blur" to blur)
    companion object { fun read(j: Json) = LyricsLook(j["Size"].num ?: 100.0, j["Gap"].num ?: 100.0, j["Blur"].num ?: 100.0) }
}

/** A color theme: Yield's, or one of your own. */
@Immutable
data class ColorTheme(val id: String = "", val name: String = "", val main: String = "", val second: String = "", val isOwn: Boolean = false) {
    fun json() = obj("Id" to id, "Name" to name, "Main" to main, "Second" to second, "IsOwn" to isOwn)
    companion object { fun read(j: Json) = ColorTheme(j["Id"].str ?: "", j["Name"].str ?: "", j["Main"].str ?: "", j["Second"].str ?: "", j["IsOwn"].bool ?: false) }
}

@Immutable
data class EqCurve(val name: String, val gains: List<Double>) {
    fun json() = obj("Name" to name, "Gains" to gains)
    companion object { fun read(j: Json) = EqCurve(j["Name"].str ?: "", five(j["Gains"].list.map { it.num ?: 0.0 })) }
}

/** The desktop has ten bands: what they'd be at the phone's five. */
fun five(gains: List<Double>): List<Double> {
    if (gains.size == 5) return gains
    if (gains.size != 10) return List(5) { 0.0 }
    return listOf(60.0, 230.0, 910.0, 3600.0, 14000.0).map { hz ->
        val at = (kotlin.math.log2(hz / 31.25)).coerceIn(0.0, 9.0) // (each of theirs is twice the one before)
        val i = at.toInt().coerceAtMost(8)
        (Math.round((gains[i] + (gains[i + 1] - gains[i]) * (at - i)) * 2) / 2.0).coerceIn(-12.0, 12.0)
    }
}

/** Speed, pitch, effects and the equalizer: the ones for every song, or one song's own. */
@Immutable
data class Sound(
    val speed: Double = 1.0, val semitones: Double = 0.0, val pitchFollows: Boolean = false, val reverb: Double = 0.0, val room: String = "hall", val orbit: Boolean = false,
    val orbitSeconds: Double = 10.0, val eqEnabled: Boolean = false, val eqGains: List<Double> = List(5) { 0.0 },
) {
    /** Which of the usual edits this is, or "own". */
    val style: String get() {
        val plain = semitones == 0.0 && !orbit
        return when {
            plain && speed == 1.0 && reverb == 0.0 -> "normal"
            plain && pitchFollows && speed == 0.85 && reverb == 0.0 -> "slowed"
            plain && pitchFollows && speed == 0.85 && reverb == 35.0 -> "slowedreverb"
            plain && pitchFollows && speed == 1.25 && reverb == 0.0 -> "nightcore"
            else -> "own"
        }
    }
    val changed get() = speed != 1.0 || pitchFollows || semitones != 0.0 || reverb != 0.0 || orbit
    fun styled(to: String) = when (to) {
        "slowed" -> copy(speed = 0.85, pitchFollows = true, reverb = 0.0, semitones = 0.0, orbit = false)
        "slowedreverb" -> copy(speed = 0.85, pitchFollows = true, reverb = 35.0, semitones = 0.0, orbit = false)
        "nightcore" -> copy(speed = 1.25, pitchFollows = true, reverb = 0.0, semitones = 0.0, orbit = false)
        else -> copy(speed = 1.0, pitchFollows = false, reverb = 0.0, semitones = 0.0, orbit = false)
    }
    fun json() = obj("Speed" to speed, "Semitones" to semitones, "PitchFollows" to pitchFollows, "Reverb" to reverb, "Room" to room, "Orbit" to orbit, "OrbitSeconds" to orbitSeconds, "EqEnabled" to eqEnabled, "EqGains" to eqGains)
    companion object {
        val STYLES = listOf("normal" to "Normal", "slowed" to "Slowed", "slowedreverb" to "Slowed + reverb", "nightcore" to "Nightcore")
        val ROOMS = listOf("room" to "A room", "hall" to "A hall", "space" to "Huge")
        fun read(j: Json): Sound { val d = Sound(); return Sound(j["Speed"].num ?: 1.0, j["Semitones"].num ?: 0.0, j["PitchFollows"].bool ?: false, j["Reverb"].num ?: 0.0, j["Room"].str ?: d.room, j["Orbit"].bool ?: false, j["OrbitSeconds"].num ?: d.orbitSeconds,
            j["EqEnabled"].bool ?: false, five(j["EqGains"].list.map { it.num ?: 0.0 })) }
    }
}

/** Every setting. The names in the file are the desktop's, so settings can be carried over; what only the desktop knows stays as it is. */
@Immutable
data class Settings(
    // the look
    val look: String = "glass", val lookColorMode: String = "cover", val lookColor: String = "#DFF5CB", val lightMode: String = "dark", val language: String = "windows",
    val backdropTint: Double = 50.0, val backdropBrightness: Double = 50.0, val homeVisual: String = "wave", /** What stands next to the playing song in lists. */ val playingMark: String = "wave",
    // the sound
    val audioQuality: String = "high", val sound: Sound = Sound(), val sameLoudness: Boolean = false, val loudnessLevel: String = "normal", val pauseOnUnplug: Boolean = true, val crossfade: Double = 0.0,
    // lyrics
    val lyrics: LyricsLook = LyricsLook(), val translateLyrics: Boolean = false, val translateTo: String = "en", val lyricsFirst: String = "auto", /** Whether the player's buttons go while you read. */ val barHides: Boolean = true, val barSeconds: Double = 4.0,
    /** How big the cover is in the player, in percent of the most there's room for. */ val coverSize: Double = 100.0,
    // the library
    val recentSearches: List<String> = emptyList(), val recentTiles: List<Tile> = emptyList(), val collections: List<Collection> = emptyList(), val pinned: List<String> = emptyList(), val pinnedSongs: List<Track> = emptyList(),
    /** Albums that are only in the Library because of your songs, and were taken out of it: an album's key and one of its artists'. */ val hidden: List<String> = emptyList(),
    val libraryOrder: String = "added", val libraryList: Boolean = false, val librarySections: List<String> = SECTIONS.filter { it != "local" }, val libraryAll: List<String> = SECTIONS,
    val taste: Taste = Taste(), val hotList: String? = null, val welcomed: Boolean = false,
    // covers
    val mixDots: Boolean = true, val mixDynamic: Boolean = false, val mixNames: Boolean = true, val listDots: Boolean = false, val listDynamic: Boolean = false, val listNames: Boolean = true, val mixOwn: Boolean = false, val mixImage: String? = null,
    val genreDots: Boolean = true, val genreIcons: Boolean = true, val genreNames: Boolean = true, val genreDynamic: Boolean = false, val serviceCorner: Boolean = true,
    // colors
    val themeId: String? = null, val ownThemes: List<ColorTheme> = emptyList(), val backdropMode: String = "album", val backdropColor1: String = "#3A2A8C", val backdropColor2: String = "#0E0B22", val backdropMotion: Boolean = false,
    // playing
    val tapSong: String = "play", val eqOwn: List<EqCurve> = emptyList(), val offlineMode: Boolean = false, val downloadLyrics: Boolean = true, val importCheck: Boolean = true, /** The song cache, in MB. 0 keeps none. */ val cacheLimitMb: Int = 300,
    val newMusic: Boolean = true, val newMusicFrom: String = "followed", val showStats: Boolean = false, val showLocal: Boolean = false,
    val updatesAuto: Boolean = false, val skippedUpdate: String? = null,
    /** How the internet is reached: "system", "none" or "own"; that one's address; and whether only YouTube goes through it. */ val proxyMode: String = "system", val proxy: String = "", val proxyOnlyYoutube: Boolean = false,
    /** Your own lossless files are played instead of the stream of the same song, and left as they are. */ val lossless: Boolean = false,
    /** Whether there is a circle behind play: "auto" (not on Liquid Glass), "circle" or "plain". */ val playLook: String = "auto",
    /** The buttons at the lower end of the player, in their order. */ val playerButtons: List<String> = listOf("lyrics", "sound", "speakers", "devices", "sleep", "queue"),
    val rest: Map<String, Any?> = emptyMap(),
) {
    val halftone get() = look == "halftone"
    val plainPlay get() = playLook == "plain" || playLook != "circle" && !halftone

    val fx get() = Fx(sound.speed.coerceIn(0.5, 2.0), sound.semitones.coerceIn(-12.0, 12.0), sound.pitchFollows, (sound.reverb / 100).coerceIn(0.0, 1.0), when (sound.room) { "room" -> 0; "space" -> 2; else -> 1 },
        sound.orbit, sound.orbitSeconds.coerceIn(3.0, 30.0), sound.eqEnabled, sound.eqGains.map { it.coerceIn(-12.0, 12.0) }, sameLoudness, when (loudnessLevel) { "quiet" -> -19.0; "loud" -> -11.0; else -> -14.0 })

    fun json(): Map<String, Any?> = LinkedHashMap(rest).apply {
        putAll(sound.json())
        putAll(obj("Look" to look, "LookColorMode" to lookColorMode, "LookColor" to lookColor, "LightMode" to lightMode, "Language" to language, "BackdropTint" to backdropTint, "BackdropBrightness" to backdropBrightness,
            "HomeVisual" to homeVisual, "PlayingMark" to playingMark, "AudioQuality" to audioQuality, "SameLoudness" to sameLoudness, "LoudnessLevel" to loudnessLevel, "PauseOnUnplug" to pauseOnUnplug, "Crossfade" to crossfade,
            "CinemaLyrics" to lyrics.json(), "TranslateLyrics" to translateLyrics, "TranslateTo" to translateTo, "LyricsFirst" to lyricsFirst, "CinemaBarHides" to barHides, "PhoneBarSeconds" to barSeconds, "PhoneCover" to coverSize,
            "RecentSearches" to recentSearches, "RecentTiles" to recentTiles.map { it.json() }, "SavedCollections" to collections.map { it.json() }, "PinnedLibrary" to pinned, "PinnedSongs" to pinnedSongs.map { it.json() }, "HiddenAlbums" to hidden,
            "PhoneLibraryOrder" to libraryOrder, "LibraryList" to libraryList, "LibrarySections" to librarySections, "LibrarySectionOrder" to libraryAll, "Taste" to taste.json(), "HotList" to hotList, "Welcomed" to welcomed,
            "MixDots" to mixDots, "MixDynamic" to mixDynamic, "MixNames" to mixNames, "ListDots" to listDots, "ListDynamic" to listDynamic, "ListNames" to listNames, "MixOwn" to mixOwn, "MixImage" to mixImage,
            "GenreDots" to genreDots, "GenreIcons" to genreIcons, "GenreNames" to genreNames, "GenreDynamic" to genreDynamic, "ServiceCorner" to serviceCorner, "ThemeId" to themeId, "OwnThemes" to ownThemes.map { it.json() },
            "BackdropMode" to backdropMode, "BackdropColor1" to backdropColor1, "BackdropColor2" to backdropColor2, "BackdropMotion" to backdropMotion, "DoubleClick" to tapSong, "EqOwn" to eqOwn.map { it.json() },
            "OfflineMode" to offlineMode, "DownloadLyrics" to downloadLyrics, "ImportCheck" to importCheck, "CacheLimitMb" to cacheLimitMb, "NewMusic" to newMusic, "NewMusicFrom" to newMusicFrom, "ShowStats" to showStats, "ShowLocal" to showLocal, "UpdatesAuto" to updatesAuto, "SkippedUpdate" to skippedUpdate,
            "ProxyMode" to proxyMode, "Proxy" to proxy, "ProxyOnlyYoutube" to proxyOnlyYoutube, "Lossless" to lossless, "PlayLook" to playLook, "PhoneButtons" to playerButtons))
    }

    companion object {
        /** What the Library can show, top to bottom. */
        /** What can be in the player's bar, and how many of them fit next to each other. */
        val BUTTONS = listOf("lyrics", "sound", "speakers", "devices", "sleep", "queue", "full", "playlist", "radio", "download", "share")
        const val MOST_BUTTONS = 7
        val SECTIONS = listOf("playlists", "artists", "albums", "songs", "downloads", "local")

        fun read(j: Json): Settings {
            val d = Settings()
            fun s(k: String, or: String) = j[k].str ?: or
            fun b(k: String, or: Boolean) = j[k].bool ?: or
            fun n(k: String, or: Double) = j[k].num ?: or
            fun l(k: String) = j[k].list.mapNotNull { it.str }
            val all = l("LibrarySectionOrder").filter { it in SECTIONS }.let { it + SECTIONS.filter { x -> x !in it } }
            return Settings(
                s("Look", d.look), s("LookColorMode", d.lookColorMode), s("LookColor", d.lookColor), s("LightMode", d.lightMode), s("Language", d.language), n("BackdropTint", 50.0), n("BackdropBrightness", 50.0),
                s("HomeVisual", d.homeVisual).let { if (it == "circle") "wave" else it }, s("PlayingMark", d.playingMark), s("AudioQuality", d.audioQuality), Sound.read(j), b("SameLoudness", false), s("LoudnessLevel", d.loudnessLevel), b("PauseOnUnplug", true), n("Crossfade", 0.0).coerceIn(0.0, 12.0),
                LyricsLook.read(j["CinemaLyrics"]), b("TranslateLyrics", false), s("TranslateTo", d.translateTo), s("LyricsFirst", d.lyricsFirst), b("CinemaBarHides", true), n("PhoneBarSeconds", d.barSeconds), n("PhoneCover", 100.0),
                l("RecentSearches"), j["RecentTiles"].list.map(Tile::read), j["SavedCollections"].list.map(Collection::read), l("PinnedLibrary"), Track.list(j["PinnedSongs"]), l("HiddenAlbums"), s("PhoneLibraryOrder", d.libraryOrder), b("LibraryList", false),
                if (j["LibrarySections"].isNull) d.librarySections else l("LibrarySections"), all, Taste.read(j["Taste"]), j["HotList"].str, b("Welcomed", false),
                b("MixDots", true), b("MixDynamic", false), b("MixNames", true), b("ListDots", false), b("ListDynamic", false), b("ListNames", true), b("MixOwn", false), j["MixImage"].str,
                b("GenreDots", true), b("GenreIcons", true), b("GenreNames", true), b("GenreDynamic", false), b("ServiceCorner", true), j["ThemeId"].str, j["OwnThemes"].list.map(ColorTheme::read),
                s("BackdropMode", d.backdropMode), s("BackdropColor1", d.backdropColor1), s("BackdropColor2", d.backdropColor2), b("BackdropMotion", false), s("DoubleClick", d.tapSong), j["EqOwn"].list.map(EqCurve::read),
                b("OfflineMode", false), b("DownloadLyrics", true), b("ImportCheck", true), j["CacheLimitMb"].int ?: d.cacheLimitMb, b("NewMusic", true), s("NewMusicFrom", d.newMusicFrom), b("ShowStats", false), b("ShowLocal", false), b("UpdatesAuto", false), j["SkippedUpdate"].str,
                s("ProxyMode", d.proxyMode), s("Proxy", ""), b("ProxyOnlyYoutube", false), b("Lossless", false), s("PlayLook", d.playLook), if (j["PhoneButtons"].isNull) d.playerButtons else l("PhoneButtons").filter { it in BUTTONS }.distinct().take(MOST_BUTTONS),
                j.map,
            )
        }
    }
}
