// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.content.Intent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.Collection
import com.yesd3v.yieldmusic.data.ColorTheme
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Kind
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Not
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Tile
import com.yesd3v.yieldmusic.data.TileKind
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.UserPlaylist
import com.yesd3v.yieldmusic.data.Yt
import com.yesd3v.yieldmusic.data.Ytm
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.ui.THEMES
import com.yesd3v.yieldmusic.ui.themed
import java.io.ByteArrayOutputStream
import java.time.Instant

/** A library that another app hands over: what's in it is shown first, and nothing is touched before it's confirmed. What's here already stays as it is. */
@Stable
object HandOver {
    val ACTION = "${BuildConfig.APPLICATION_ID}.LIBRARY"
    private const val MOST = 64 shl 20
    private const val OF_A_RADIO = 50

    /** A song that app has downloaded: where its file is, and how big that is. */
    class Got(val song: Track, val from: String, val size: Long)

    /** A stretch of a playlist: songs, or something they have to be fetched from first (a list, an artist, a radio). */
    class Part(val songs: List<Track> = emptyList(), val list: Collection? = null, val artist: String? = null, val radio: String? = null) {
        /** The songs of it. Blocks where they have to be fetched. */
        fun get(): List<Track> = when {
            list != null -> Links.open(Links.of(list)).songs
            artist != null -> Ytm.artist(artist).songs
            radio != null -> radio(radio)
            else -> songs
        }
    }

    /** How that app looked and sounded, as far as it wasn't how it came. */
    data class Ways(val look: String, val color: String?, val brightness: Double, val eq: Boolean, val gains: List<Double>) {
        /** These settings with it. It only counts where nothing was changed here yet. */
        fun on(s: Settings): Settings {
            val d = Settings()
            var n = s
            if (s.look == d.look && s.lookColorMode == d.lookColorMode && s.backdropMode == d.backdropMode && s.backdropBrightness == d.backdropBrightness) {
                n = n.copy(look = look, backdropBrightness = brightness)
                if (color != null) {
                    val theme = THEMES.firstOrNull { it.main.equals(color, true) } ?: ColorTheme("brought", t("My theme"), color, "#101012", true)
                    n = (if (theme.isOwn) n.copy(ownThemes = n.ownThemes.filter { it.id != theme.id } + theme) else n).themed(theme)
                }
            }
            if (!s.sound.eqEnabled && s.sound.eqGains.all { it == 0.0 }) n = n.copy(sound = n.sound.copy(eqEnabled = eq, eqGains = gains))
            return n
        }
    }

    class Shelf(
        val liked: List<Track>, val playlists: List<UserPlaylist>, val kept: List<Pair<Collection, List<Track>>>, val artists: List<Releases.Followed>, val heard: List<Listen>,
        val files: List<Got> = emptyList(), /** The playlists with parts that have to be fetched, by their id: everything they're made of, in order. */ val open: Map<String, List<Part>> = emptyMap(),
        val ways: Ways? = null, /** What somebody isn't interested in: "Song:", "Artist:", "Album:" or "Playlist:", and its number. */ val not: List<String> = emptyList(),
    ) {
        val empty get() = parts.isEmpty()
        /** What it says about itself: the kinds there are some of. */
        val parts get() = listOf(liked.size to "liked songs", playlists.size to "playlists", kept.size to "saved albums and lists", artists.size to "artists", heard.distinctBy { it.key }.size to "songs you've played",
            files.size to "downloaded songs", (if (ways != null || not.isNotEmpty()) 1 else 0) to "your settings").filter { it.first > 0 }
        /** Every song in it by its video, to know one by name. */
        val songs by lazy { (liked + playlists.flatMap { it.tracks } + kept.flatMap { it.second } + files.map { it.song }).filter { it.youtubeId != null }.associateBy { it.youtubeId!! } }
    }
    var offered by mutableStateOf<Shelf?>(null)

    fun take(i: Intent) {
        // (Only what another app hands out itself: never a file it only names.)
        val from = i.data?.takeIf { it.scheme == "content" && !it.authority.isNullOrEmpty() } ?: return
        val c = Yield.context
        Yield.work({
            c.contentResolver.openInputStream(from)!!.use { s ->
                val out = ByteArrayOutputStream()
                val b = ByteArray(1 shl 16)
                while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > MOST) error("too big") }
                read(Json.parse(out.toByteArray()), from.authority)
            }
        }) { r -> r.onSuccess { if (it.empty) Yield.tell(t("There's nothing in that library")) else offer(it) }.onFailure { Yield.fail(t("That library couldn't be read"), it) } }
    }
    /** Not before what's here already is read: it goes in beside that. */
    private fun offer(s: Shelf) { if (Yield.ready) offered = s else Yield.later(100) { offer(s) } }

    private fun told(j: Json): Track? {
        val id = j["v"].str?.takeIf { it.length == 11 } ?: return null
        return Track(j["t"].str?.ifEmpty { null } ?: return null, j["a"].str ?: "", j["al"].str ?: "", (j["d"].num ?: 0.0) / 1000, null, j["e"].bool, j["i"].str?.ifEmpty { null }, id, null, j["ai"].str?.ifEmpty { null }, j["ali"].str?.ifEmpty { null })
    }
    /** How much is known about a song. */
    private fun much(t: Track) = (if (t.album.isNotEmpty()) 4 else 0) + (if (t.duration > 0) 2 else 0) + (if (t.image != null) 2 else 0) + (if (t.artistId != null) 1 else 0)
    private fun at(ms: Double?) = Instant.ofEpochSecond(((ms ?: 0.0) / 1000).toLong().coerceAtLeast(0)).toString()
    /** "Album • Kanye West • 2007": whose it is. */
    private fun owner(s: String) = s.split(" • ", " · ").map { it.trim() }.firstOrNull { it.isNotEmpty() && it !in setOf("Album", "Single", "EP", "Playlist") && it.toIntOrNull() == null && !it[0].isDigit() } ?: ""

    /** The album or playlist an entry stands for: one from Spotify ("sp:album:…"), or one on YouTube Music. */
    private fun list(e: Json, added: String): Collection? {
        val id = e["id"].str?.ifEmpty { null } ?: return null
        val (own, kind) = when {
            id.startsWith("sp:playlist:") -> id.removePrefix("sp:playlist:") to Kind.Playlist
            id.startsWith("sp:album:") -> id.removePrefix("sp:album:") to Kind.Album
            e["k"].str == "Album" && id.startsWith("MPRE") -> id to Kind.MusicAlbum
            e["k"].str == "Playlist" -> id to Kind.MusicPlaylist
            else -> return null
        }
        return Collection(own, e["t"].str ?: "", owner(e["s"].str ?: ""), e["i"].str?.ifEmpty { null }, kind, added)
    }

    /** More things than anybody has in one playlist. */
    private const val MANY = 20_000

    /** `host`: the only place its files may be at (the one the library itself came from). */
    fun read(j: Json, host: String? = null): Shelf {
        val now = System.currentTimeMillis()
        // One song can be in there many times, told a little differently each time. Here it's one song: the way that says most about it.
        val known = HashMap<String, Track>()
        for (l in listOf(j["liked"].list, j["downloads"].list.map { it["t"] }, j["playlists"].list.flatMap { it["e"].list }.flatMap { it["tr"].list }, j["saved"].list.flatMap { it["tr"].list }, j["history"].list.map { it["t"] }))
            for (s in l) told(s)?.let { t -> val was = known[t.youtubeId!!]; if (was == null || much(t) > much(was)) known[t.youtubeId] = t }
        fun song(j: Json) = told(j)?.let { known[it.youtubeId] }
        val liked = j["liked"].list.mapNotNull(::song)
        val files = j["downloads"].list.mapNotNull { d -> Got(song(d["t"]) ?: return@mapNotNull null, d["u"].str?.takeIf { host == null || it.startsWith("content://$host/") } ?: return@mapNotNull null, d["n"].long ?: 0) }
        val kept = ArrayList<Pair<Collection, List<Track>>>()
        val artists = ArrayList<Releases.Followed>()
        val own = ArrayList<UserPlaylist>()
        val open = HashMap<String, List<Part>>()

        // A playlist can hold more than songs there: whole albums and playlists, artists and radios. What's in those belongs to it.
        val theirs = j["playlists"].list.associateBy { it["id"].str ?: "" }
        // Each of them is taken apart once, however many hold it: with twenty that each hold the next one twice it would be a million times.
        val apart = HashMap<String, List<Part>>()
        fun parts(e: Json, inside: Set<String>): List<Part> {
            val (kind, id) = (e["k"].str ?: "") to (e["id"].str ?: "")
            val all = e["tr"].list.mapNotNull(::song)
            return when {
                kind == "Track" -> listOf(Part(listOfNotNull(song(e["tr"][e["x"].int ?: 0]))))
                kind == "Category" -> emptyList()
                id in theirs -> if (id in inside) emptyList() else apart[id] ?: run {
                    val seen = java.util.IdentityHashMap<Part, Unit>()
                    theirs.getValue(id)["e"].list.asSequence().flatMap { parts(it, inside + id) }.filter { seen.put(it, Unit) == null }.take(MANY).toList().also { apart[id] = it }
                }
                id == "liked" -> listOf(Part(liked))
                id == "downloads" -> listOf(Part(files.map { it.song }))
                all.isNotEmpty() -> listOf(Part(all))
                kind == "Artist" -> if (id.startsWith("UC")) listOf(Part(artist = id)) else emptyList()
                kind == "Radio" -> if (id.startsWith("m:") || id.startsWith("a:")) listOf(Part(radio = id)) else emptyList()
                else -> list(e, at(now.toDouble()))?.let { listOf(Part(list = it)) } ?: emptyList()
            }
        }
        fun mine(p: UserPlaylist, parts: List<Part>) {
            own += p.copy(tracks = parts.flatMap { it.songs }.distinctBy { it.key })
            if (parts.any { it.list != null || it.artist != null || it.radio != null }) open[p.id] = parts
        }
        for (p in j["playlists"].list) {
            val id = p["id"].str ?: continue
            mine(UserPlaylist(id.removePrefix("my:").ifEmpty { continue }, p["n"].str ?: "", created = at(p["c"].num)), p["e"].list.asSequence().flatMap { parts(it, setOf(id)) }.take(MANY).toList())
        }

        j["saved"].list.forEachIndexed { n, s ->
            val added = at((now - n * 1000L).toDouble()) // the newest first, as they were
            val songs = s["tr"].list.mapNotNull(::song)
            val c = list(s, added)
            if (c == null) { val id = s["id"].str ?: ""; if (s["k"].str == "Artist" && id.startsWith("UC")) artists += Releases.Followed(id, s["t"].str ?: "", s["i"].str?.ifEmpty { null }, true) }
            // One of YouTube Music's with songs somebody put after its own: together they're a playlist of theirs.
            else if (c.kind == Kind.MusicPlaylist && songs.isNotEmpty()) mine(UserPlaylist(c.id, c.name, coverUrl = c.image, created = added), listOf(Part(list = c), Part(songs)))
            else kept += c to songs
        }

        val heard = j["history"].list.mapNotNull { l ->
            val (s, ms) = (song(l["t"]) ?: return@mapNotNull null) to (l["ms"].num ?: 0.0)
            Listen(s.key, null, s.title, s.artist, s.image, at(l["at"].num), if (s.duration > 0) (ms / 1000 / s.duration).coerceIn(0.0, 1.0) else 1.0, ms / 1000)
        }
        val not = j["hiddenSongs"].list.mapNotNull { it.str }.filter { it.length == 11 && '|' !in it }.map { "Song:$it" } +
            j["hiddenItems"].list.mapNotNull { it.str }.filter { it.substringBefore(':') in setOf("Artist", "Album", "Playlist") }
        return Shelf(liked, own, kept, artists, heard, files, open, ways(j["settings"]), not)
    }

    private fun ways(j: Json): Ways? {
        val half = j["look"].str == "halftone"
        val gains = j["gains"].list.map { (it.num ?: 0.0).coerceIn(-12.0, 12.0) }.let { if (it.size == 5) it else List(5) { 0.0 } }
        val w = Ways(if (half) "halftone" else "glass", j["color"].str?.takeIf { half && j["colorMode"].str == "theme" && it.length == 7 && it[0] == '#' }, ((j["brightness"].num ?: 0.5) * 100).coerceIn(0.0, 100.0), j["eq"].bool ?: false, gains)
        return w.takeIf { it != Ways("glass", null, 50.0, false, List(5) { 0.0 }) }
    }

    /** "m:video:list", or "a:artist". */
    private fun radio(id: String): List<Track> {
        if (id.startsWith("a:")) return Ytm.artist(id.substring(2)).let { a -> a.radio?.let { Ytm.radio(it.first, it.second, OF_A_RADIO) }?.ifEmpty { null } ?: a.songs }
        val (video, list) = id.removePrefix("m:").split(':', limit = 2).let { it[0].ifEmpty { null } to it.getOrNull(1)?.ifEmpty { null } }
        return Ytm.radio(video, list, OF_A_RADIO)
    }

    /** What somebody isn't interested in, by its name: it comes by number only. Blocks where that has to be looked up. */
    fun named(what: String, s: Shelf): Not.Entry {
        val id = what.substringAfter(':')
        return when (what.substringBefore(':')) {
            "Song" -> Not.about(s.songs[id] ?: Yt.video(id))
            "Artist" -> Not.about(Tile(TileKind.Artist, if (id.startsWith("UC")) Ytm.artist(id).title else id))
            "Album" -> Ytm.album(id).let { Not.about(Tile(TileKind.Album, it.title, by = it.subtitle)) }
            else -> Not.about(Tile(TileKind.Playlist, Ytm.playlist(id, 1).title, id = id))
        }.first()
    }

    fun bring() {
        val s = offered ?: return
        offered = null
        Yield.bring(s)
        if (s.files.isEmpty()) Yield.done(t("Your library is here")) else Downloads.bring(s.files)
    }
}
