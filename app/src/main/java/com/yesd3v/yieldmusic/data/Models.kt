// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.Immutable

/** One of a song's artists. */
@Immutable
data class Credit(val name: String, val id: String? = null)

/** A song. The saved shapes stay as they are on the desktop, so a library can be carried over. */
@Immutable
data class Track(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    /** In seconds; 0 when it isn't known. */
    val duration: Double = 0.0,
    val spotifyId: String? = null,
    /** null when unknown. */
    val explicit: Boolean? = null,
    val image: String? = null,
    val youtubeId: String? = null,
    /** A song from your own files. */
    val localPath: String? = null,
    val artistId: String? = null,
    val albumId: String? = null,
    /** Everyone on it, where the service says so by name; otherwise empty, and `everyone` reads them out of `artist`. */
    val artists: List<Credit> = emptyList(),
    /** "496M plays", in lists of an artist's songs. */
    val plays: String = "",
) {
    /** Who a song is, the same across playlists. */
    val key: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when {
            localPath != null -> "file:${localPath.lowercase()}"
            spotifyId != null -> "sp:$spotifyId"
            youtubeId != null && album == "YouTube" -> "yt:$youtubeId"
            else -> "$artist|$title".lowercase()
        }
    }
    val everyone: List<Credit> get() = artists.ifEmpty { names(artist).mapIndexed { n, name -> Credit(name, artistId.takeIf { n == 0 }) } }
    val primaryArtist get() = artist.substringBefore(',').trim()
    val durationText get() = if (duration > 0) clock(duration) else ""

    fun json(): Map<String, Any?> = LinkedHashMap<String, Any?>().apply {
        put("Title", title); put("Artist", artist); put("Album", album); put("Duration", span(duration))
        put("SpotifyId", spotifyId); put("IsExplicit", explicit); put("ImageUrl", image); put("YouTubeId", youtubeId)
        put("LocalPath", localPath); put("ArtistId", artistId); put("AlbumId", albumId)
        if (artists.isNotEmpty()) put("Artists", artists.map { obj("Name" to it.name, "Id" to it.id) })
    }

    companion object {
        fun read(j: Json) = Track(
            title = j["Title"].str ?: "", artist = j["Artist"].str ?: "", album = j["Album"].str ?: "", duration = span(j["Duration"].str),
            spotifyId = j["SpotifyId"].str, explicit = j["IsExplicit"].bool, image = j["ImageUrl"].str, youtubeId = j["YouTubeId"].str,
            localPath = j["LocalPath"].str, artistId = j["ArtistId"].str, albumId = j["AlbumId"].str,
            artists = j["Artists"].list.map { Credit(it["Name"].str ?: "", it["Id"].str) },
        )
        fun list(j: Json) = j.list.map(::read)
    }
}

/** Lengths are saved as "00:03:12.3450000". */
fun span(seconds: Double): String {
    val ms = Math.round(seconds.coerceAtLeast(0.0) * 1000)
    val main = "%02d:%02d:%02d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60)
    return if (ms % 1000 > 0) main + ".%03d0000".format(java.util.Locale.ROOT, ms % 1000) else main
}
fun span(text: String?): Double = text?.split(':')?.fold(0.0) { t, p -> t * 60 + (p.toDoubleOrNull() ?: 0.0) } ?: 0.0

fun clock(seconds: Double): String {
    val t = seconds.coerceAtLeast(0.0).toLong()
    fun two(n: Long) = if (n < 10) "0$n" else "$n"
    return if (t >= 3600) "${t / 3600}:${two(t / 60 % 60)}:${two(t % 60)}" else "${t / 60}:${two(t % 60)}"
}

/** Names with a comma or an "&" in them that are one artist. */
private val ONE = listOf(
    "tyler, the creator", "earth, wind & fire", "simon & garfunkel", "hall & oates", "daryl hall & john oates", "mumford & sons", "above & beyond", "chase & status",
    "crosby, stills, nash & young", "crosby, stills & nash", "emerson, lake & palmer", "blood, sweat & tears", "peter, paul & mary", "iron & wine", "angus & julia stone",
    "macklemore & ryan lewis", "now, now", "belle & sebastian", "she & him", "sam & dave", "coheed & cambria", "brooks & dunn",
)

/** "A, B & C feat. D" as its names. `marks`: what may be between them. */
fun names(line: String, marks: List<String> = listOf(", ", " & ", " feat. ", " ft. ")): List<String> {
    val out = ArrayList<String>()
    var rest = line.trim()
    while (rest.isNotEmpty()) {
        val low = rest.lowercase()
        val from = if (low.length != rest.length) 0 else ONE.firstOrNull { low.startsWith(it) && !(rest.getOrNull(it.length)?.isLetterOrDigit() ?: false) }?.length ?: 0
        var cut: Pair<Int, Int>? = null
        for (m in marks) {
            var at = low.indexOf(m, from)
            while (m == " & " && at >= 0 && low.substring(at + 3).let { it.startsWith("the ") || it.startsWith("his ") || it.startsWith("her ") }) at = low.indexOf(m, at + 1)
            if (at >= 0 && (cut == null || at < cut.first)) cut = at to m.length
        }
        val name = (cut?.let { rest.substring(0, it.first) } ?: rest).trim().trimEnd(',')
        if (name.isNotEmpty() && out.none { it.equals(name, true) }) out += name
        rest = cut?.let { rest.substring(it.first + it.second) }?.trim() ?: ""
    }
    return out
}

/** Where a saved playlist or album is from. Stored by number. */
enum class Kind(val n: Int) {
    Playlist(1), Album(2), YouTubePlaylist(4), MusicAlbum(8), MusicPlaylist(16), ApplePlaylist(32), AppleAlbum(64), SoundCloudPlaylist(128),
    DeezerPlaylist(256), DeezerAlbum(512), AmazonPlaylist(1024), AmazonAlbum(2048);
    val isAlbum get() = this == Album || this == MusicAlbum || this == AppleAlbum || this == DeezerAlbum || this == AmazonAlbum
    companion object { fun of(n: Int?) = entries.firstOrNull { it.n == n } ?: Playlist }
}

/** A playlist or album somewhere else, kept in the library. */
@Immutable
data class Collection(val id: String = "", val name: String = "", val owner: String = "", val image: String? = null, val kind: Kind = Kind.Playlist, val added: String? = null) {
    fun json() = obj("Id" to id, "Name" to name, "Owner" to owner, "ImageUrl" to image, "Kind" to kind.n, "Added" to added)
    companion object { fun read(j: Json) = Collection(j["Id"].str ?: "", j["Name"].str ?: "", j["Owner"].str ?: "", j["ImageUrl"].str, Kind.of(j["Kind"].int), j["Added"].str) }
}

/** A playlist of your own. */
@Immutable
data class UserPlaylist(
    val id: String = "", val name: String = "", val description: String = "", val author: String = "", val coverPath: String? = null, val coverUrl: String? = null,
    val tracks: List<Track> = emptyList(), val created: String? = null,
) {
    val cover: String get() {
        val own = coverPath ?: coverUrl ?: tracks.firstNotNullOfOrNull { it.image }
        return if (own == null) Presets.forId(id, name) else if (own.startsWith("wave:")) "$own|$name" else own
    }
    fun json() = obj("Id" to id, "Name" to name, "Description" to description, "Author" to author, "CoverPath" to coverPath, "CoverUrl" to coverUrl, "Tracks" to tracks.map { it.json() }, "Created" to created)
    companion object {
        fun read(j: Json) = UserPlaylist(j["Id"].str ?: "", j["Name"].str ?: "", j["Description"].str ?: "", j["Author"].str ?: "", j["CoverPath"].str, j["CoverUrl"].str, Track.list(j["Tracks"]), j["Created"].str)
    }
}

enum class TileKind { Track, Mix, Album, Artist, Playlist, Category, /** An album on Spotify, an artist on Spotify, and an album known by its name only. */ SpotAlbum, SpotArtist, Named }

/** Something to tap on a page: an album, an artist, a playlist, a mood, a mix or a song. */
@Immutable
data class Tile(
    val kind: TileKind = TileKind.Track, val title: String = "", val subtitle: String = "", val image: String? = null, val id: String? = null, val params: String? = null,
    /** A mix's songs, or the row a song plays on through. */
    val tracks: List<Track> = emptyList(), val index: Int = 0, val color: Int? = null,
    /** Who it's by, where the line under it says more than that. */
    val by: String = "", val description: String = "",
    /** The letters on a mix's cover: "MIX|1", "KANYE\nWEST". */
    val coverText: String = "",
) {
    val song get() = tracks.getOrNull(index)
    /** The same thing keeps its place in a list when the list changes. */
    val key get() = "$kind:${id ?: song?.key ?: title}:$index"
    fun json() = obj("kind" to kind.name, "title" to title, "subtitle" to subtitle, "image" to image, "id" to id, "params" to params, "tracks" to tracks.map { it.json() },
        "index" to index, "color" to color, "by" to by, "description" to description, "cover_text" to coverText)
    companion object {
        fun read(j: Json) = Tile(TileKind.entries.firstOrNull { it.name == j["kind"].str } ?: TileKind.Track, j["title"].str ?: "", j["subtitle"].str ?: "", j["image"].str, j["id"].str, j["params"].str,
            Track.list(j["tracks"]), j["index"].int ?: 0, j["color"].long?.toInt(), j["by"].str ?: "", j["description"].str ?: "", j["cover_text"].str ?: "")
        fun of(t: Track, row: List<Track>, index: Int) = Tile(TileKind.Track, t.title, t.artist, t.image, tracks = row, index = index)
    }
}

@Immutable
data class Section(
    val title: String = "", val subtitle: String = "", val items: List<Tile> = emptyList(), val moreId: String? = null, val moreParams: String? = null,
    /** Every tile on show, in lines, instead of one row that goes on sideways. */
    val wrap: Boolean = false,
    /** Two lines of tiles that go on sideways together. */
    val double: Boolean = false,
) {
    fun json() = obj("title" to title, "subtitle" to subtitle, "items" to items.map { it.json() }, "more_id" to moreId, "more_params" to moreParams, "wrap" to wrap, "double" to double)
    companion object {
        fun read(j: Json) = Section(j["title"].str ?: "", j["subtitle"].str ?: "", j["items"].list.map(Tile::read), j["more_id"].str, j["more_params"].str, j["wrap"].bool ?: false, j["double"].bool ?: false)
    }
}

/** A page: a playlist, an album, an artist, a genre... */
@Immutable
data class Page(
    val title: String = "", val subtitle: String = "", val description: String = "", val image: String? = null, val banner: String? = null, val year: String = "",
    val songs: List<Track> = emptyList(), val songsTitle: String = "", val allSongsId: String? = null, val sections: List<Section> = emptyList(), val collection: Collection? = null,
    val isArtist: Boolean = false, val bio: String = "", val bioFromWikipedia: Boolean = false,
    /** ("73.9M", "monthly listeners") */
    val numbers: List<Pair<String, String>> = emptyList(),
    val radio: Pair<String?, String?>? = null,
)

/** A play, as it's remembered. */
@Immutable
data class Listen(val key: String, val spotifyId: String?, val title: String, val artist: String, val image: String?, val at: String, val fraction: Double, val seconds: Double) {
    fun json() = obj("Key" to key, "SpotifyId" to spotifyId, "Title" to title, "Artist" to artist, "ImageUrl" to image, "AtUtc" to at, "Fraction" to fraction, "Seconds" to seconds)
    companion object {
        fun read(j: Json) = Listen(j["Key"].str ?: "", j["SpotifyId"].str, j["Title"].str ?: "", j["Artist"].str ?: "", j["ImageUrl"].str, j["AtUtc"].str ?: "", j["Fraction"].num ?: 0.0, j["Seconds"].num ?: 0.0)
    }
}

/** Whether it's read from right to left, by its first letter, as Unicode has it. (null: there's no letter in it.) */
fun rtl(s: String): Boolean? {
    for (c in s) when (Character.getDirectionality(c)) {
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
    }
    return null
}

/** Letters and digits only, in lower case: how names are compared. */
fun squash(s: String): String = buildString(s.length) { for (c in s) if (c.isLetterOrDigit()) append(c.lowercaseChar()) }

/** "Song (feat. X) - Remastered 2011" gives "Song". */
fun cleanTitle(title: String): String {
    var t = title
    t.indexOf(" - ").let { if (it > 0) t = t.substring(0, it) }
    t.indexOfAny(charArrayOf('(', '[')).let { if (it > 0) t = t.substring(0, it) }
    return t.trim()
}
