// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.Collection
import com.yesd3v.yieldmusic.data.ColorTheme
import com.yesd3v.yieldmusic.data.Covers
import com.yesd3v.yieldmusic.data.EqCurve
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Nearby
import com.yesd3v.yieldmusic.data.Not
import com.yesd3v.yieldmusic.data.Seal
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.UserPlaylist
import com.yesd3v.yieldmusic.data.Yt
import com.yesd3v.yieldmusic.data.obj
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.SongPref
import com.yesd3v.yieldmusic.play.Stats
import com.yesd3v.yieldmusic.ui.THEMES
import java.io.File

/**
 * Everything Yield knows about somebody, taken along to another device of theirs: over the Wi-Fi ([Nearby]), or as a file. One piece of JSON, the same as the desktop's (`carry.rs`).
 * Songs themselves aren't in it, only which ones they are; nor what belongs to a device. Where it arrives, nothing is taken away: what's new is added to what's there.
 */
@Stable
object Carry {
    private const val FORMAT = "yield-data"
    /** Pictures of playlists that are files here go along if they aren't larger than this, and as many as fit in that. */
    private const val PICTURE = 3 shl 20
    private const val PICTURES = 24 shl 20

    /** What there can be in a package, as it's called there and on the screen. */
    val KINDS = listOf("liked" to "Liked songs", "playlists" to "Playlists", "saved" to "Saved albums and playlists", "following" to "Artists you follow", "history" to "Plays in your history", "settings" to "Settings and look")

    /** The settings that go along. (What isn't here belongs to the phone, or only remembers something.) Lists of one's own grow, the others are replaced. */
    val TAKEN = listOf("Look", "PlayLook", "PhoneButtons", "LookColorMode", "LookColor", "LightMode", "Language", "BackdropTint", "BackdropBrightness", "BackdropMode", "BackdropColor1", "BackdropColor2", "BackdropMotion", "HomeVisual", "PlayingMark", "ThemeId",
        "AudioQuality", "SameLoudness", "LoudnessLevel", "PauseOnUnplug", "Crossfade", "Lossless", "Speed", "Semitones", "PitchFollows", "Reverb", "Room", "Orbit", "OrbitSeconds", "EqEnabled", "EqGains",
        "CinemaLyrics", "TranslateLyrics", "TranslateTo", "LyricsFirst", "CinemaBarHides", "PhoneBarSeconds", "PhoneCover", "LibraryList", "PhoneLibraryOrder", "LibrarySections", "LibrarySectionOrder", "Taste", "HotList",
        "MixDots", "MixDynamic", "MixNames", "ListDots", "ListDynamic", "ListNames", "GenreDots", "GenreIcons", "GenreNames", "GenreDynamic", "ServiceCorner", "DoubleClick", "DownloadLyrics", "ImportCheck", "NewMusic", "NewMusicFrom", "ShowStats")
    val GROWING = listOf("OwnThemes", "EqOwn", "RecentSearches")
    private val RANGES = mapOf("BackdropTint" to 0.0..100.0, "BackdropBrightness" to 0.0..100.0, "Crossfade" to 0.0..12.0, "Speed" to 0.5..2.0, "Semitones" to -12.0..12.0, "Reverb" to 0.0..100.0, "OrbitSeconds" to 3.0..30.0, "PhoneBarSeconds" to 1.0..15.0, "PhoneCover" to 50.0..100.0)

    fun me() = Nearby.Who(runCatching { android.provider.Settings.Global.getString(Yield.context.contentResolver, "device_name") }.getOrNull()?.ifBlank { null } ?: Build.MODEL ?: "Yield", "android")

    // ---------------------------------------------------------------- where it stands

    sealed class Step {
        data object Rest : Step()
        /** This one sends: it looks, one is picked, both show the number, and off it goes. */
        data class Looking(val all: List<Nearby.Device> = emptyList()) : Step()
        data class Picked(val who: Nearby.Who) : Step()
        data class Met(val who: Nearby.Who, val number: String) : Step()
        data class Sending(val who: Nearby.Who, val part: Float) : Step()
        data class Sent(val who: Nearby.Who) : Step()
        /** This one receives. */
        data object Waiting : Step()
        data class Asked(val who: Nearby.Who, val number: String, val what: List<Pair<String, Int>>) : Step()
        data class Getting(val who: Nearby.Who, val part: Float) : Step()
        /** A file was opened: what's in it, and when it was made. */
        class Opened(val who: Nearby.Who, val made: String, val what: List<Pair<String, Int>>, val pack: Json) : Step()
        /** It's all here: what of it was new. */
        data class Here(val new: List<Pair<String, Int>>) : Step()
        data class Failed(val why: String) : Step()
    }
    var step by mutableStateOf<Step>(Step.Rest)
    /** Whether the settings and the look are wanted, too. */
    var withSettings by mutableStateOf(true)
    private var talk: Nearby.Talk? = null
    private var number = 0
    private var lock: android.net.wifi.WifiManager.MulticastLock? = null

    // ---------------------------------------------------------------- what's in it

    /** How much of what there is. (`j` is what the other one says about it.) */
    fun counts(j: Json) = KINDS.mapNotNull { (k, name) -> j[k].int?.takeIf { it > 0 }?.let { name to it } }
    /** The same for a whole package. */
    fun about(j: Json): Map<String, Any?> = obj("liked" to j["library"]["liked"].size, "playlists" to j["library"]["playlists"].size, "saved" to j["library"]["saved"].size, "following" to j["library"]["following"].size,
        "history" to j["listening"]["history"].size, "settings" to if (j["settings"].map.isEmpty()) 0 else 1)

    /** Everything there is to take along. */
    fun pack(): Map<String, Any?> {
        val pictures = LinkedHashMap<String, String>()
        var room = PICTURES
        for (p in (Yield.playlists.mapNotNull { it.coverPath } + listOfNotNull(Yield.set.mixImage)).filter { !Covers.isDrawn(it) && '|' !in it }) {
            val b = runCatching { File(p).takeIf { it.isFile && it.length() <= PICTURE }?.readBytes() }.getOrNull()?.takeIf { it.size <= room } ?: continue
            room -= b.size
            pictures[p] = Seal.text(b)
        }
        val s = Yield.set
        val all = s.json()
        val me = me()
        return obj("format" to FORMAT, "version" to 1, "made" to Store.now(), "from" to obj("name" to me.name, "system" to me.system, "yield" to BuildConfig.VERSION_NAME),
            "library" to obj("liked" to Yield.liked.map { it.json() }, "playlists" to Yield.playlists.map { it.json() }, "saved" to s.collections.map { it.json() }, "tracks" to Yield.imported.mapValues { e -> e.value.map { it.json() } },
                "pinned" to s.pinned, "away" to s.hidden, "order" to emptyList<String>(), "following" to Releases.artists.map { it.json() }),
            "listening" to obj("history" to Yield.heard.map { it.json() }, "stats" to Stats.json(), "not_interested" to Not.json()),
            "songs" to obj("own" to Play.prefsJson(), "picked" to Yt.picked.toMap(), "matches" to Yt.matched(), "loudness" to Yt.loud(), "covers" to Links.covers.toMap()),
            "settings" to all.filterKeys { it in TAKEN || it in GROWING }, "phone" to obj("pinned" to s.pinnedSongs.map { it.json() }, "recent" to s.recentTiles.map { it.json() }),
            "mix" to s.mixImage.takeIf { s.mixOwn }, "pictures" to pictures)
    }

    // ---------------------------------------------------------------- taking it over

    /** A picture's address, if it's one that works everywhere. */
    fun picture(url: String?) = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") || Covers.isDrawn(it) }
    /** Songs as they came. One that was a file over there is looked for like any other, unless that file is here too. */
    fun songs(j: Json) = Track.list(j).filter { it.title.isNotBlank() || it.spotifyId != null }.map { s -> s.copy(image = picture(s.image), localPath = s.localPath?.takeIf { it.startsWith("/") && runCatching { File(it).exists() }.getOrDefault(false) }) }
    /** The songs that aren't there yet come after the ones that are. */
    fun added(mine: List<Track>, theirs: List<Track>): List<Track> { val have = mine.mapTo(HashSet()) { it.key }; return mine + theirs.filter { have.add(it.key) } }

    /** These settings with the ones that came along on. What this phone doesn't know, or what makes no sense, stays out. */
    fun taken(s: Settings, came: Json): Settings {
        val all = LinkedHashMap(s.json())
        for (k in TAKEN) {
            val new = came[k].v ?: continue
            val now = all[k]
            all[k] = when {
                new is Number && (now is Number || now == null) -> RANGES[k]?.let { new.toDouble().coerceIn(it) } ?: new
                new is String && (now is String || now == null) -> if (k == "ThemeId" && new != "dynamic" && (THEMES.map { it.id } + came["OwnThemes"].list.map { it["Id"].str } + s.ownThemes.map { it.id }).none { it == new }) continue else new
                new is Boolean && now is Boolean || new is List<*> && now is List<*> -> new
                new is Map<*, *> && now is Map<*, *> -> now + new
                else -> continue
            }
        }
        val n = Settings.read(Json(all))
        fun <T, K> grown(mine: List<T>, theirs: List<T>, key: (T) -> K): List<T> { val have = mine.mapTo(HashSet(), key); return mine + theirs.filter { have.add(key(it)) } }
        return n.copy(ownThemes = grown(s.ownThemes, came["OwnThemes"].list.filter { it.isObject }.map(ColorTheme::read).filter { it.id.isNotEmpty() }) { it.id },
            eqOwn = grown(s.eqOwn, came["EqOwn"].list.filter { it.isObject }.map(EqCurve::read)) { it.name }, recentSearches = grown(s.recentSearches, came["RecentSearches"].list.mapNotNull { it.str }) { it }.take(8))
    }

    /** A picture that came along becomes a file, called after what's in it. */
    fun keepPicture(text: String?): String? {
        val b = text?.let(Seal::bytes)?.takeIf { it.size in 4..PICTURE } ?: return null
        fun begins(vararg x: Int) = x.withIndex().all { (i, v) -> b[i].toInt() and 255 == v }
        val end = if (begins(0x89, 0x50, 0x4E, 0x47)) "png" else if (begins(0xFF, 0xD8)) "jpg" else if (begins(0x52, 0x49, 0x46, 0x46)) "webp" else return null
        val f = File(File(Store.data, "pictures").apply { mkdirs() }, Seal.sha256(b).take(8).joinToString("") { "%02x".format(it) } + ".$end")
        if (!f.exists()) f.writeBytes(b)
        return f.path
    }

    /** What a package brings, read and made safe: off the screen's thread. */
    private class Brought(val liked: List<Track>, val playlists: List<UserPlaylist>, val saved: List<Collection>, val tracks: Map<String, List<Track>>, val following: List<Releases.Followed>, val heard: List<Listen>, val mix: String?, val j: Json)
    private fun read(j: Json): Brought {
        val (lib, pictures) = j["library"] to j["pictures"]
        fun file(p: String?) = p?.let { if (Covers.isDrawn(it)) it else keepPicture(pictures[it].str) }
        return Brought(songs(lib["liked"]), lib["playlists"].list.map { p -> UserPlaylist.read(p).copy(tracks = songs(p["Tracks"])) }.filter { it.id.isNotEmpty() }.map { it.copy(coverPath = file(it.coverPath), coverUrl = picture(it.coverUrl)) },
            lib["saved"].list.map(Collection::read).filter { it.id.isNotEmpty() }.map { it.copy(image = picture(it.image)) }, lib["tracks"].map.mapValues { songs(Json(it.value)) },
            lib["following"].list.map(Releases::read).filter { it.id.isNotEmpty() }.map { it.copy(image = picture(it.image)) }, j["listening"]["history"].list.map(Listen::read).filter { it.at.isNotEmpty() }.map { it.copy(image = picture(it.image)) },
            file(j["mix"].str), j)
    }

    /** Everything as it was before something was added, to put it back. */
    private class Before(val at: String, val set: Settings, val library: Yield.Library, val artists: List<Releases.Followed>, val stats: Json, val prefs: Map<String, SongPref>, val not: Json)
    private var before: Before? = null

    private fun take(j: Json) {
        val settings = withSettings
        val was = Before(Store.now(), Yield.set, Yield.library, Releases.artists, Json(Stats.json()), Play.prefs, Json(Not.json()))
        Yield.work({
            // (On the disk too: whatever goes wrong, it's not lost. It can be opened like any other.)
            val now = pack()
            Store.save("before-moving.json") { now }
            read(j)
        }) { r ->
            val b = r.getOrElse { step = Step.Failed(t("What came couldn't be read")); Store.log("carry: $it"); return@work }
            before = was
            val new = LinkedHashMap<String, Any?>()
            val l = Yield.library
            val liked = added(l.liked, b.liked)
            var lists = 0
            val playlists = l.playlists.map { p -> val x = b.playlists.firstOrNull { it.id == p.id } ?: return@map p; val t = added(p.tracks, x.tracks); if (t.size > p.tracks.size) lists++; p.copy(tracks = t) } + b.playlists.filter { x -> l.playlists.none { it.id == x.id } }.also { lists += it.size }
            val saved = b.saved.filter { c -> Yield.set.collections.none { it.id == c.id } }
            val heard = (l.heard + b.heard).distinctBy { it.key + it.at }.sortedByDescending { it.at }.take(2000)
            val follow = b.following.filter { a -> Releases.artists.none { it.id == a.id } }
            new["liked"] = liked.size - l.liked.size; new["playlists"] = lists; new["saved"] = saved.size; new["following"] = follow.count { it.chosen }
            val have = l.heard.mapTo(HashSet()) { it.key + it.at }
            new["history"] = b.heard.distinctBy { it.key + it.at }.count { it.key + it.at !in have }
            Yield.library = Yield.Library(liked, playlists, l.imported + b.tracks.filter { (k, v) -> v.size > (l.imported[k]?.size ?: 0) }, heard)
            Releases.bring(follow)
            Not.bring(j["listening"]["not_interested"])
            Stats.bring(j["listening"]["stats"])
            Play.bringPrefs(j["songs"]["own"])
            Yt.learn(j["songs"]["matches"], j["songs"]["picked"], j["songs"]["loudness"])
            Links.learn(j["songs"]["covers"])
            Yield.change {
                val mine = copy(collections = collections + saved, pinned = (pinned + j["library"]["pinned"].list.mapNotNull { it.str }).distinct(), hidden = (hidden + j["library"]["away"].list.mapNotNull { it.str }).distinct(), pinnedSongs = added(pinnedSongs, songs(j["phone"]["pinned"])))
                if (!settings) mine else taken(mine, j["settings"]).let { if (b.mix != null) it.copy(mixOwn = true, mixImage = b.mix) else it }
            }
            fun words(s: Settings) = Json.write(s.json().filterKeys { it in TAKEN || it in GROWING })
            new["settings"] = if (settings && words(Yield.set) != words(was.set)) 1 else 0
            Yield.libraryIsNew()
            step = Step.Here(counts(Json(new)))
            Yield.done(t("Everything is here"))
        }
    }

    private fun putBack() {
        val b = before ?: return
        before = null
        // (What was played since then stays.)
        val since = Yield.heard.filter { it.at > b.at }
        Yield.library = b.library.copy(heard = since + b.library.heard)
        Releases.put(b.artists); Not.put(b.not); Stats.put(b.stats); Play.putPrefs(b.prefs)
        Yield.change { b.set }
        Yield.libraryIsNew()
        step = Step.Rest
        Yield.done(t("Everything is back how it was"))
    }

    // ---------------------------------------------------------------- over the Wi-Fi

    private fun begin(s: Step): Int {
        stop()
        // (Without it some phones don't pass on calls that go to everybody.)
        lock = runCatching { Yield.context.getSystemService(android.net.wifi.WifiManager::class.java)?.createMulticastLock("yield")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        step = s
        return number
    }
    /** Whoever looks or waits stops that. */
    fun stop() { ended(); number++; step = Step.Rest }
    private fun ended() { talk?.stop(); talk = null; runCatching { lock?.release() }; lock = null }

    fun send() {
        val n = begin(Step.Looking())
        Yield.work({ Json.write(pack()).encodeToByteArray().let { it to about(Json.parse(it)) } }) { r ->
            val (b, about) = r.getOrElse { step = Step.Failed(it.message ?: ""); return@work }
            if (n == number) talk = Nearby.send(Nearby.Around.real(), me(), about, b) { e -> Yield.later(0) { said(n, e) } }
        }
    }
    fun receive() { val n = begin(Step.Waiting); talk = Nearby.receive(Nearby.Around.real(), me()) { e -> Yield.later(0) { said(n, e) } } }
    fun pick(d: Nearby.Device) { talk?.pick(d); step = Step.Picked(d.who) }

    /** Yes or no to what's asked: whether it may come, whether a file is taken over, and whether that stays. */
    fun answer(yes: Boolean) {
        when (val s = step) {
            is Step.Asked -> { talk?.answer(yes); step = if (yes) Step.Getting(s.who, 0f) else Step.Waiting }
            is Step.Opened -> if (yes) take(s.pack) else step = Step.Rest
            is Step.Here -> if (yes) { before = null; step = Step.Rest } else putBack()
            else -> step = Step.Rest
        }
    }

    private fun said(n: Int, e: Nearby.Event) {
        if (n != number) return
        val now = step
        val who = when (now) { is Step.Picked -> now.who; is Step.Met -> now.who; is Step.Sending -> now.who; is Step.Asked -> now.who; is Step.Getting -> now.who; else -> Nearby.Who() }
        when (e) {
            is Nearby.Event.Found -> if (now is Step.Looking) step = Step.Looking(e.all)
            is Nearby.Event.Met -> step = if (now is Step.Picked) Step.Met(e.who, e.number) else Step.Asked(e.who, e.number, counts(e.about))
            Nearby.Event.Allowed -> step = Step.Sending(who, 0f)
            is Nearby.Event.Part -> step = if (now is Step.Getting) Step.Getting(who, e.of) else Step.Sending(who, e.of)
            Nearby.Event.Sent -> { ended(); step = Step.Sent(who); Yield.done(tf("Everything is on {0} now", who.name)) }
            is Nearby.Event.Got -> {
                ended()
                Yield.work({ Json.parse(e.package_) }) { r -> r.getOrNull()?.takeIf { it["format"].str == FORMAT }?.let(::take) ?: run { step = Step.Failed(t("What came couldn't be read")) } }
            }
            is Nearby.Event.Failed -> {
                ended()
                step = Step.Failed(when (e.why) {
                    Nearby.Why.No -> tf("{0} said no", who.name)
                    Nearby.Why.Gone -> if (who.name.isEmpty()) t("The other device went away") else tf("{0} went away or can't be reached", who.name)
                    Nearby.Why.Other -> t("The two didn't understand each other. Is Yield up to date on both?")
                    Nearby.Why.Network -> t("Yield can't use your network")
                })
            }
        }
    }

    /** Off that page nobody could say yes: it isn't waited or looked for any more. (What's under way goes on.) */
    fun left() { if (step is Step.Looking || step is Step.Waiting || step is Step.Picked || step is Step.Met || step is Step.Asked) stop() }

    // ---------------------------------------------------------------- as a file

    fun save(to: Uri) = Yield.work({ val b = Json.write(pack()).encodeToByteArray(); Yield.context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(b) } }) { r ->
        r.onSuccess { Yield.done(t("Saved. Open it in Yield on any device")) }.onFailure { Yield.fail(t("The file couldn't be written"), it) }
    }.let {}

    fun open(from: Uri) = Yield.work({
        val b = Yield.context.contentResolver.openInputStream(from)!!.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val room = ByteArray(1 shl 16)
            while (true) { val n = s.read(room); if (n < 0) break; out.write(room, 0, n); if (out.size() > Nearby.MOST) error("too big") }
            out.toByteArray()
        }
        // (Some editors put a mark in front of a text.)
        opened(Json.parse(if (b.size > 2 && b[0].toInt() == -17 && b[1].toInt() == -69 && b[2].toInt() == -65) b.copyOfRange(3, b.size) else b))!!
    }) { r -> step = r.getOrElse { Step.Failed(t("That file isn't Yield's data")) } }.let {}
    fun opened(j: Json): Step? {
        if (j["format"].str != FORMAT) return null
        val from = j["from"]
        return Step.Opened(Nearby.Who(from["name"].str?.let(Nearby::plain) ?: "", from["system"].str ?: ""), j["made"].str?.take(10) ?: "", counts(Json(about(j))), j)
    }
}
