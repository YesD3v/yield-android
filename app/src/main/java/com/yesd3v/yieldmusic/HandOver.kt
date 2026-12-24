// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.content.Intent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.Collection
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Kind
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.UserPlaylist
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import java.io.ByteArrayOutputStream
import java.time.Instant

/** A library that another app hands over: what's in it is shown first, and nothing is touched before it's confirmed. What's here already stays as it is. */
@Stable
object HandOver {
    const val ACTION = "com.yesd3v.yield.LIBRARY"
    private const val MOST = 64 shl 20

    class Shelf(val liked: List<Track>, val playlists: List<UserPlaylist>, val kept: List<Pair<Collection, List<Track>>>, val artists: List<Releases.Followed>, val heard: List<Listen>) {
        val empty get() = liked.isEmpty() && playlists.isEmpty() && kept.isEmpty() && artists.isEmpty() && heard.isEmpty()
        /** What it says about itself: the kinds there are some of. */
        val parts get() = listOf(liked.size to "liked songs", playlists.size to "playlists", kept.size to "saved albums and lists", artists.size to "artists", heard.size to "songs you've played").filter { it.first > 0 }
    }
    var offered by mutableStateOf<Shelf?>(null)

    fun take(i: Intent) {
        val from = i.data ?: return
        val c = Yield.context
        Yield.work({
            c.contentResolver.openInputStream(from)!!.use { s ->
                val out = ByteArrayOutputStream()
                val b = ByteArray(1 shl 16)
                while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > MOST) error("too big") }
                read(Json.parse(out.toByteArray()))
            }
        }) { r -> r.onSuccess { if (it.empty) Yield.tell(t("There's nothing in that library")) else offered = it }.onFailure { Yield.fail(t("That library couldn't be read"), it) } }
    }

    private fun song(j: Json): Track? {
        val id = j["v"].str?.takeIf { it.length == 11 } ?: return null
        return Track(j["t"].str?.ifEmpty { null } ?: return null, j["a"].str ?: "", j["al"].str ?: "", (j["d"].num ?: 0.0) / 1000, null, j["e"].bool, j["i"].str?.ifEmpty { null }, id, null, j["ai"].str?.ifEmpty { null }, j["ali"].str?.ifEmpty { null })
    }
    private fun at(ms: Double?) = Instant.ofEpochSecond(((ms ?: 0.0) / 1000).toLong().coerceAtLeast(0)).toString()
    /** "Album • Kanye West • 2007": whose it is. */
    private fun owner(s: String) = s.split(" • ", " · ").map { it.trim() }.firstOrNull { it.isNotEmpty() && it !in setOf("Album", "Single", "EP", "Playlist") && it.toIntOrNull() == null && !it[0].isDigit() } ?: ""

    fun read(j: Json): Shelf {
        val now = System.currentTimeMillis()
        val kept = ArrayList<Pair<Collection, List<Track>>>()
        val artists = ArrayList<Releases.Followed>()
        j["saved"].list.forEachIndexed { n, s ->
            val (id, name) = (s["id"].str?.ifEmpty { null } ?: return@forEachIndexed) to (s["t"].str ?: "")
            val songs = s["tr"].list.mapNotNull(::song)
            val added = at((now - n * 1000L).toDouble()) // the newest first, as they were
            fun keep(id: String, kind: Kind) = kept.add(Collection(id, name, owner(s["s"].str ?: ""), s["i"].str?.ifEmpty { null }, kind, added) to songs)
            when {
                id.startsWith("sp:playlist:") -> keep(id.removePrefix("sp:playlist:"), Kind.Playlist)
                id.startsWith("sp:album:") -> keep(id.removePrefix("sp:album:"), Kind.Album)
                s["k"].str == "Album" && id.startsWith("MPRE") -> keep(id, Kind.MusicAlbum)
                s["k"].str == "Playlist" -> keep(id, Kind.MusicPlaylist)
                s["k"].str == "Artist" && id.startsWith("UC") -> artists += Releases.Followed(id, name, s["i"].str?.ifEmpty { null }, true)
            }
        }
        // A playlist could hold more than songs there: of what's in it, the songs come along.
        val own = j["playlists"].list.mapNotNull { p ->
            val songs = p["e"].list.flatMap { e -> val all = e["tr"].list.mapNotNull(::song); if (e["k"].str == "Track") all.drop(e["x"].int ?: 0).take(1) else if (e["k"].str == "Album" || e["k"].str == "Playlist") all else emptyList() }
            UserPlaylist(p["id"].str?.removePrefix("my:")?.ifEmpty { null } ?: return@mapNotNull null, p["n"].str ?: "", tracks = songs.distinctBy { it.key }, created = at(p["c"].num))
        }
        val heard = j["history"].list.mapNotNull { l ->
            val (s, ms) = (song(l["t"]) ?: return@mapNotNull null) to (l["ms"].num ?: 0.0)
            Listen(s.key, null, s.title, s.artist, s.image, at(l["at"].num), if (s.duration > 0) (ms / 1000 / s.duration).coerceIn(0.0, 1.0) else 1.0, ms / 1000)
        }
        return Shelf(j["liked"].list.mapNotNull(::song), own, kept, artists, heard)
    }

    fun bring() {
        val s = offered ?: return
        offered = null
        Yield.bring(s)
        Yield.done(tf("Your library is here: {0}", s.parts.take(2).joinToString(", ") { "${it.first} ${t(it.second)}" }))
    }
}
