// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** The music services Yield can bring music in from (each logo belongs to its service). */
enum class Service(val title: String, val color: Long) {
    Spotify("Spotify", 0xFF1ED760), Apple("Apple Music", 0xFFFA3C55), YouTube("YouTube Music", 0xFFFF3B3B), Amazon("Amazon Music", 0xFF25D1DA), SoundCloud("SoundCloud", 0xFFFF6A22), Deezer("Deezer", 0xFFA74BFF);
    companion object {
        fun of(k: Kind) = when (k) {
            Kind.Playlist, Kind.Album -> Spotify
            Kind.YouTubePlaylist, Kind.MusicAlbum, Kind.MusicPlaylist -> YouTube
            Kind.ApplePlaylist, Kind.AppleAlbum -> Apple
            Kind.SoundCloudPlaylist -> SoundCloud
            Kind.DeezerPlaylist, Kind.DeezerAlbum -> Deezer
            Kind.AmazonPlaylist, Kind.AmazonAlbum -> Amazon
        }
    }
}

/** An address of a playlist, an album, a song or an artist. */
sealed class Link(val service: Service) {
    class Spotify(val kind: String, val id: String) : Link(Service.Spotify)
    class Playlist(val id: String) : Link(Service.YouTube)
    class Album(val id: String) : Link(Service.YouTube)
    class Channel(val id: String) : Link(Service.YouTube)
    class Video(val id: String) : Link(Service.YouTube)
    class Deezer(val kind: String, val id: String) : Link(Service.Deezer)
    /** On music.apple.com; a song on an album's page has its number as well. */
    class Apple(val kind: String, val url: String, val song: String) : Link(Service.Apple)
    class Amazon(val kind: String, val url: String) : Link(Service.Amazon)
    class SoundCloud(val kind: String, val url: String) : Link(Service.SoundCloud)
    class Short(val url: String) : Link(if ("spotify" in url) Service.Spotify else if ("soundcloud" in url) Service.SoundCloud else Service.Deezer)

    val describe: String get() = when (this) {
        is Spotify -> when (kind) { "playlist" -> "Spotify playlist"; "album" -> "Spotify album"; else -> "Spotify song" }
        is Playlist -> "YouTube Music playlist"
        is Album -> "YouTube Music album"
        is Channel -> "YouTube Music artist"
        is Video -> "YouTube Music song"
        is Amazon -> when (kind) { "playlist" -> "Amazon Music playlist. Amazon shows visitors its first 50 songs, so up to 50 come in."; "album" -> "Amazon Music album"; else -> "Amazon Music song" }
        is Deezer -> "Deezer link"
        is Apple -> when (kind) { "playlist" -> "Apple Music playlist. Apple shows visitors its first 50 songs, so up to 50 come in."; "album" -> "Apple Music album"; else -> "Apple Music song" }
        is SoundCloud -> if (kind == "playlist") "SoundCloud playlist. SoundCloud only shows visitors its first few songs, so those come in." else "SoundCloud song"
        is Short -> "Share link"
    }
}

/**
 * Public playlists, albums and songs from Spotify, Apple Music, YouTube Music, Amazon Music, SoundCloud and Deezer, without any account.
 * Spotify's embed page gives the first 100 songs; the token it hands every visitor reads the rest (an undocumented door: if it closes, the
 * first 100 stay).
 */
object Links {
    private fun ok(s: String) = s.length >= 8 && s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    /** This very address, or one that belongs to it. */
    private fun String.isOf(name: String) = this == name || endsWith(".$name")
    /** What songs and lists are called there: nothing that leads anywhere else. */
    private fun plain(id: String) = id.isNotEmpty() && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    fun parse(said: String): Link? {
        // (Share menus put words around the address.)
        val text = Regex("(https?://\\S+|spotify:\\S+)").find(said)?.value ?: said.trim()
        if (text.startsWith("spotify:")) return text.split(':').let { if (it.size == 3 && it[1] in setOf("playlist", "album", "track") && plain(it[2])) Link.Spotify(it[1], it[2]) else null }
        val rest = text.removePrefix("https://").removePrefix("http://")
        if ('/' !in rest) return null
        val host = rest.substringBefore('/').lowercase()
        val path = rest.substringAfter('/').substringBefore('?').substringBefore('#')
        val query = rest.substringAfter('?', "").substringBefore('#')
        fun arg(name: String) = query.split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.let(Net::unescape)?.ifEmpty { null }
        val parts = path.split('/').filter { it.isNotEmpty() && !it.startsWith("intl-") && it != "embed" }
        if (host == "spotify.link" || host == "link.deezer.com" || host == "deezer.page.link" || host == "on.soundcloud.com") return Link.Short(text)
        if (host.isOf("spotify.com")) return if (parts.size >= 2 && parts[0] in setOf("playlist", "album", "track") && plain(parts[1])) Link.Spotify(parts[0], parts[1]) else null
        if (host.isOf("deezer.com")) {
            val at = parts.indexOfFirst { it == "playlist" || it == "album" || it == "track" }
            return if (at >= 0 && at + 1 < parts.size && plain(parts[at + 1])) Link.Deezer(parts[at], parts[at + 1]) else null
        }
        if (host == "music.apple.com" || host == "geo.music.apple.com" || host == "itunes.apple.com") {
            // /us/playlist/name/pl.xxx, /us/album/name/123 (?i=456 for one song), /us/song/name/456
            val r = if (parts.firstOrNull()?.length == 2) parts.drop(1) else parts
            if (r.size < 2) return null
            val url = "https://music.apple.com/${path.trim('/')}"
            val last = r.last()
            val number = last.all { it.isDigit() }
            return when {
                r[0] == "playlist" && last.startsWith("pl.") -> Link.Apple("playlist", url, "")
                r[0] == "album" && number -> arg("i")?.let { Link.Apple("song", url, it) } ?: Link.Apple("album", url, "")
                r[0] == "song" && number -> Link.Apple("song", url, last)
                else -> null
            }
        }
        if (host.isOf("soundcloud.com")) {
            val url = "https://soundcloud.com/${path.trim('/')}"
            if (parts.size == 3 && parts[1] == "sets") return Link.SoundCloud("playlist", url)
            if (parts.size == 2 && parts[0] !in setOf("discover", "search", "you", "charts", "stream") && parts[1] !in setOf("sets", "tracks", "albums", "likes", "reposts", "popular-tracks", "followers", "following"))
                return Link.SoundCloud("song", url)
            return null
        }
        if (market(host) != null) {
            val id = parts.getOrNull(1)?.takeIf(::ok) ?: return null
            val song = arg("trackAsin")?.takeIf(::ok)
            return when (parts[0]) {
                "albums" -> if (song != null) Link.Amazon("song", "https://$host/tracks/$song") else Link.Amazon("album", "https://$host/albums/$id")
                "tracks" -> Link.Amazon("song", "https://$host/tracks/$id")
                "playlists", "user-playlists" -> Link.Amazon("playlist", "https://$host/${parts[0]}/$id")
                else -> null
            }
        }
        // (YouTube's own links lead to the same videos and lists.)
        if (host == "youtu.be") return parts.firstOrNull()?.takeIf(::plain)?.let { Link.Video(it) }
        if (host.isOf("youtube.com") && host != "music.youtube.com") when (parts.firstOrNull()) {
            "shorts", "live" -> return parts.getOrNull(1)?.takeIf(::plain)?.let { Link.Video(it) }
            "watch", "playlist" -> {}
            else -> return null
        }
        if (host.isOf("youtube.com")) return when (parts.firstOrNull()) {
            "watch" -> arg("v")?.let { Link.Video(it) }
            "playlist" -> arg("list")?.let { Link.Playlist(it) }
            "channel" -> parts.getOrNull(1)?.let { Link.Channel(it) }
            "browse" -> parts.getOrNull(1)?.let { if (it.startsWith("MPRE")) Link.Album(it) else if (it.startsWith("UC")) Link.Channel(it) else Link.Playlist(it) }
            else -> null
        }
        return null
    }

    /** What a link leads to, as a page. `progress` hears how many songs are in, of how many. */
    fun open(link: Link, progress: (Int, Int) -> Unit = { _, _ -> }): Page = when (link) {
        is Link.Spotify -> spotify(link.kind, link.id, progress)
        is Link.Playlist -> Ytm.playlist(link.id, 5000)
        is Link.Album -> Ytm.album(link.id)
        is Link.Channel -> Ytm.artist(link.id)
        is Link.Video -> one(Yt.video(link.id))
        is Link.Deezer -> deezer(link.kind, link.id)
        is Link.Apple -> apple(link.kind, link.url, link.song)
        is Link.Amazon -> amazon(link.kind, link.url)
        is Link.SoundCloud -> soundcloud(link.kind, link.url)
        is Link.Short -> {
            val (at, status, page) = Net.follow(link.url)
            val full = landed(at, page)
            if (full != null) open(full, progress)
            else if (status >= 400 && status != 404) throw Trouble.Status(status)
            else other("that share link doesn't lead to a playlist, album or song")
        }
    }

    /** Where a share link leads: [at] is the address it ends up at, [page] what's there. */
    fun landed(at: String, page: String): Link? {
        parse(at)?.takeIf { it !is Link.Short }?.let { return it }
        // (It's an artist or so. What else is on that page isn't what was shared.)
        if (at.startsWith("https://www.deezer.com/") || at.startsWith("https://soundcloud.com/")) return null
        // Spotify's stays where it is, and its page says where to go.
        return Regex("https://(?:open\\.spotify\\.com|www\\.deezer\\.com|soundcloud\\.com)/[^\"'<&\\\\ ]*").findAll(page).firstNotNullOfOrNull { parse(it.value) }
    }

    // ---------------------------------------------------------------- Spotify

    @Volatile private var token: String? = null

    fun embed(kind: String, id: String): Json {
        val html = Net.text("https://open.spotify.com/embed/$kind/$id")
        val json = html.substringAfter("<script id=\"__NEXT_DATA__\" type=\"application/json\">", "null").substringBefore("</script>")
        val state = runCatching { Json.parse(json) }.getOrDefault(Json(null)).at("/props/pageProps/state")
        state.at("/settings/session/accessToken").str?.let { token = it }
        return state.at("/data/entity").takeIf { !it.isNull } ?: other("Couldn't read that Spotify $kind. Is it public?")
    }

    private fun picture(e: Json): String? {
        val all = (e["coverArt"]["sources"].list + e["visualIdentity"]["image"].list).mapNotNull { (it["maxWidth"].int ?: it["width"].int ?: 0) to (it["url"].str ?: return@mapNotNull null) }.sortedBy { it.first }
        return (all.firstOrNull { it.first in 200..700 } ?: all.lastOrNull())?.second
    }

    private fun isTrack(t: Json) = t["entityType"].str.let { it == null || it == "track" }
    private fun spotifyTrack(t: Json, album: String, image: String?) = Track(
        title = t["title"].str ?: "", artist = (t["subtitle"].str ?: "").replace('\u00a0', ' '), album = album, image = image, duration = (t["duration"].num ?: 0.0) / 1000,
        spotifyId = t["uri"].str?.substringAfterLast(':'), explicit = t["isExplicit"].bool,
    )

    /** The first songs of a playlist (up to a hundred), from its embed page alone. */
    fun embedSongs(id: String): List<Track> = embed("playlist", id)["trackList"].list.filter(::isTrack).map { spotifyTrack(it, "", null) }

    private fun spotify(kind: String, id: String, progress: (Int, Int) -> Unit): Page {
        val e = embed(kind, id)
        val name = e["name"].str ?: e["title"].str ?: ""
        val image = picture(e)
        if (kind == "track") return one(Track(title = name, artist = e["artists"].list.mapNotNull { it["name"].str }.joinToString(", "), duration = (e["duration"].num ?: 0.0) / 1000, image = image, spotifyId = id, explicit = e["isExplicit"].bool))
        val album = kind == "album"
        var songs = e["trackList"].list.filter(::isTrack).map { spotifyTrack(it, if (album) name else "", if (album) image else null) }
        // Undocumented: without it, the first 100 stay.
        if (!album) try { songs = songs + rest(id, songs, progress) } catch (x: Exception) { Store.log("spotify: only the first ${songs.size} songs: ${x.message}") }
        return list(id, name, e["subtitle"].str ?: "", image, if (album) Kind.Album else Kind.Playlist, songs)
    }

    private fun backend(url: String): Json {
        for (wait in intArrayOf(0, 2, 4, 8)) {
            Thread.sleep(wait * 1000L)
            try {
                return Net.json(url, "Authorization" to "Bearer ${token ?: other("no token")}", "Accept" to "application/json")
            } catch (e: Trouble.Status) { if (e.code != 429) throw e }
        }
        throw Trouble.Status(429)
    }

    /** The songs of a long playlist past the ones that are here. */
    private fun rest(id: String, have: List<Track>, progress: (Int, Int) -> Unit): List<Track> {
        if (have.size < 95) return emptyList()
        val uris = ArrayList<String>()
        while (true) {
            val v = backend("https://spclient.wg.spotify.com/playlist/v2/playlist/$id?from=${uris.size}&length=500")
            val items = v.at("/contents/items").list
            items.mapNotNullTo(uris) { it["uri"].str }
            if (items.isEmpty() || v.at("/contents/truncated").bool != true) break
        }
        val here = have.mapNotNullTo(HashSet()) { it.spotifyId }
        val missing = uris.filter { it.startsWith("spotify:track:") }.map { it.removePrefix("spotify:track:") }.filter { it !in here }
        val pool = Executors.newFixedThreadPool(8)
        try {
            val out = ArrayList<Track>()
            for (part in missing.chunked(48)) {
                out += part.map { pool.submit<Track?> { runCatching { details(it) }.getOrNull() } }.mapNotNull { it.get() }
                progress(have.size + out.size, have.size + missing.size)
            }
            return out
        } finally { pool.shutdown() }
    }

    /** Spotify's ids are base 62; its backend wants the number in hex. */
    private fun hexId(id: String): String {
        val n = id.fold(BigInteger.ZERO) { n, c -> n * BigInteger.valueOf(62) + BigInteger.valueOf(when (c) { in '0'..'9' -> c - '0'; in 'a'..'z' -> c - 'a' + 10; else -> c - 'A' + 36 }.toLong()) }
        return n.toString(16).padStart(32, '0')
    }

    private fun details(id: String): Track {
        val v = backend("https://spclient.wg.spotify.com/metadata/4/track/${hexId(id)}?market=from_token")
        val covers = v.at("/album/cover_group/image").list
        return Track(title = v["name"].str ?: "", artist = v["artist"].list.mapNotNull { it["name"].str }.joinToString(", "), album = v["album"]["name"].str ?: "", duration = (v["duration"].num ?: 0.0) / 1000,
            image = (covers.firstOrNull { it["size"].str == "DEFAULT" } ?: covers.firstOrNull())?.get("file_id")?.str?.let { "https://i.scdn.co/image/$it" }, spotifyId = id, explicit = v["explicit"].bool == true)
    }

    // ---------------------------------------------------------------- covers of Spotify's songs

    private const val MAX_COVERS = 4000
    private val coverOrder = LinkedHashMap<String, Boolean>(64, 0.75f, true)
    val covers: ConcurrentHashMap<String, String> by lazy {
        ConcurrentHashMap<String, String>().apply {
            synchronized(coverOrder) {
                Store.load("covers.json").map.forEach { (k, v) -> if (v is String) { put(k, v); coverOrder[k] = true } }
                trimCovers(this)
            }
        }
    }
    private fun trimCovers(map: ConcurrentHashMap<String, String>) {
        if (coverOrder.size <= MAX_COVERS) return
        val it = coverOrder.keys.iterator()
        while (coverOrder.size > MAX_COVERS && it.hasNext()) { val k = it.next(); it.remove(); map.remove(k) }
    }
    /** Covers another device of the same person has found already. */
    fun learn(j: Json) {
        val m = covers
        synchronized(coverOrder) {
            j.map.forEach { (k, v) -> if (v is String && v.startsWith("https://") && m.putIfAbsent(k, v) == null) coverOrder[k] = true }
            trimCovers(m)
        }
        Store.save("covers.json") { m.toMap() }
    }

    /** A song's cover: its own, or the one found for it. */
    fun cover(t: Track): String? = t.image ?: t.spotifyId?.let { id -> covers[id]?.also { synchronized(coverOrder) { coverOrder[id] } } }

    fun findCover(id: String): String? {
        covers[id]?.let { synchronized(coverOrder) { coverOrder[id] }; return it }
        val u = Net.json("https://open.spotify.com/oembed?url=https://open.spotify.com/track/$id")["thumbnail_url"].str ?: return null
        val m = covers
        synchronized(coverOrder) { m[id] = u; coverOrder[id] = true; trimCovers(m) }
        Store.save("covers.json") { m.toMap() }
        return u
    }

    // ---------------------------------------------------------------- Apple Music and SoundCloud (their web pages' own data)

    /** What stands between two pieces of a page. */
    private fun between(html: String, from: String, to: String): String? {
        val a = html.indexOf(from)
        if (a < 0) return null
        val b = html.indexOf(to, a + from.length)
        return if (b < 0) null else html.substring(a + from.length, b)
    }

    private fun data(html: String, from: String, to: String) = runCatching { Json.parse(between(html, from, to)!!) }.getOrDefault(Json(null))

    fun unescapeHtml(s: String) = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&#x3D;", "=").replace("&#x60;", "`").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")

    private fun appleArt(v: Json, size: Int) = v.at("/dictionary/url").str?.replace("{w}", "$size")?.replace("{h}", "$size")?.replace("{f}", "jpg")

    private fun apple(kind: String, url: String, song: String): Page {
        val html = Net.text(url)
        if (kind == "song" && "/album/" !in url) {
            val v = data(html, "<script id=schema:song type=\"application/ld+json\">", "</script>")
            if (v["name"].isNull) other("Couldn't read that Apple Music song.")
            val by = v["audio"]["byArtist"][0]["name"].str ?: v["audio"]["byArtist"]["name"].str ?: ""
            return one(Track(title = unescapeHtml(v["name"].str ?: ""), artist = unescapeHtml(by), album = unescapeHtml(v["audio"]["inAlbum"]["name"].str ?: ""), duration = isoSpan(v["timeRequired"].str ?: ""),
                image = v["image"].str?.replace("1200x630bb", "300x300bb")))
        }
        val sections = data(html, "<script type=\"application/json\" id=\"serialized-server-data\">", "</script>").at("/data/0/data/sections")
        if (sections.isNull) other("Couldn't read that Apple Music page. Is it public?")
        val header = sections.list.firstOrNull { it["itemKind"].str == "containerDetailHeaderLockup" }?.get("items")?.get(0) ?: Json(null)
        val items = sections.list.filter { it["itemKind"].str == "trackLockup" }.flatMap { it["items"].list }
        val name = header["title"].str ?: "Apple Music"
        val onAlbum = "/album/" in url
        fun read(t: Json) = Track(title = t["title"].str ?: "", artist = t["artistName"].str ?: t.at("/subtitleLinks/0/title").str ?: "", album = t.at("/tertiaryLinks/0/title").str ?: if (onAlbum) name else "",
            duration = (t["duration"].num ?: 0.0) / 1000, image = appleArt(t["artwork"], 300) ?: if (onAlbum) appleArt(header["artwork"], 300) else null, explicit = t["showExplicitBadge"].bool)
        if (kind == "song") return items.firstOrNull { it.at("/contentDescriptor/identifiers/storeAdamID").v?.toString() == song }?.let { one(read(it)) } ?: other("Couldn't find that song on its Apple Music album.")
        return list(url, name, header.at("/subtitleLinks/0/title").str ?: "Apple Music", appleArt(header["artwork"], 600), if (onAlbum) Kind.AppleAlbum else Kind.ApplePlaylist, items.filter { it["isDisabled"].bool != true }.map(::read))
    }

    private fun soundcloud(kind: String, url: String): Page {
        val v = data(Net.text(url), "window.__sc_hydration = ", ";</script>")
        val d = v.list.firstOrNull { it["hydratable"].str == if (kind == "song") "sound" else "playlist" }?.get("data") ?: other("Couldn't read that SoundCloud page. Is it public?")
        fun art(v: Json) = v.str?.replace("-large.", "-t500x500.")
        fun read(t: Json) = Track(title = t["title"].str ?: "",
            // The artist the uploader named, if any; otherwise whoever uploaded it.
            artist = t.at("/publisher_metadata/artist").str?.ifEmpty { null } ?: t.at("/user/username").str ?: "", album = t.at("/publisher_metadata/album_title").str ?: "",
            duration = (t["full_duration"].num ?: t["duration"].num ?: 0.0) / 1000, image = art(t["artwork_url"]) ?: art(t["user"]["avatar_url"]))
        if (kind == "song") return one(read(d))
        // The page has the details of the first few songs only; the rest are bare numbers.
        val songs = d["tracks"].list.filter { it["title"].str != null }.map(::read)
        return list(url, d["title"].str ?: "SoundCloud", d.at("/user/username").str ?: "SoundCloud", art(d["artwork_url"]) ?: songs.firstOrNull()?.image, Kind.SoundCloudPlaylist, songs)
    }

    /** Amazon Music's shops: the end of the address, the shop's number and its country. */
    private fun market(host: String): Pair<String, String>? = when (host.removePrefix("music.amazon.").takeIf { it != host }) {
        "com" -> "ATVPDKIKX0DER" to "US"; "ca" -> "A2EUQ1WTGCTBG2" to "CA"; "co.uk" -> "A1F83G8C2ARO7P" to "GB"; "de" -> "A1PA6795UKMFR9" to "DE"; "fr" -> "A13V1IB3VIYZZH" to "FR"
        "it" -> "APJ6JRA9NG5V4" to "IT"; "es" -> "A1RKKUPIHCS9HS" to "ES"; "co.jp" -> "A1VC38T7YXB528" to "JP"; "com.au" -> "A39IBJ37TRP1C6" to "AU"; "com.br" -> "A2Q3Y263D00KWC" to "BR"
        "com.mx" -> "A1AM78C64UM0Y8" to "MX"; "in" -> "A21TJRUUN4KGV" to "IN"
        else -> null
    }

    /** Amazon Music's player for other websites: it lists what's on a playlist or an album, for anyone. */
    private fun amazon(kind: String, url: String): Page {
        val host = url.removePrefix("https://").substringBefore('/')
        val (shop, country) = market(host) ?: ("ATVPDKIKX0DER" to "US")
        return readAmazon(Net.text("https://$host/embed/${url.substringAfterLast('/')}/?marketplaceId=$shop&musicTerritory=$country"), kind, url)
            ?: other("Couldn't read that Amazon Music page. Is it public, and from your country's Amazon?")
    }

    private fun readAmazon(html: String, kind: String, url: String): Page? {
        fun words(s: String) = unescapeHtml(s).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        // What a link in a piece of the page says: the text between its tags.
        fun said(part: String, from: String) = part.indexOf(from).takeIf { it >= 0 }?.let { between(part.substring(it), ">", "</a>") }?.let(::words)
        // ".../I/61Ul._SY96_.jpg": the size is part of the name.
        fun art(u: String, size: Int) = u.lastIndexOf("._").takeIf { it >= 0 && "%7C" !in u }?.let { "${u.substring(0, it)}._SY${size}_.jpg" } ?: u
        val head = html.substring(html.indexOf("class=\"headerDetails\"").also { if (it < 0) return null })
        val name = said(head, "id=\"contentTitle\"") ?: return null
        val image = html.indexOf("headerImg").takeIf { it >= 0 }?.let { between(html.substring(it), "<img src=\"", "\"") }?.let { art(words(it), 600) }
        val by = between(head, "class=\"headerMetaData grey truncate\">", "class=\"invertedControls\"")?.let { said(it, "<a ") } ?: ""
        val songs = html.split("<li class=\"trackItem").drop(1).mapNotNull { part ->
            fun link(from: String) = part.indexOf(from).takeIf { it >= 0 }?.let { said(part.substring(it), "<a ") }
            val title = link("trackListTitle") ?: return@mapNotNull null
            Track(title = title.removeSuffix("[Explicit]").trim(), artist = link("trackListArtist")?.ifEmpty { null } ?: by, album = if (kind == "album") name else "",
                image = between(part, "background-image: url('", "'")?.let { art(words(it), 300) } ?: image.takeIf { kind != "playlist" }, explicit = title.endsWith("[Explicit]"))
        }
        if (songs.isEmpty()) return if (kind == "song") one(Track(title = name.removeSuffix("[Explicit]").trim(), artist = by, image = image, explicit = name.endsWith("[Explicit]"))) else null
        if (kind == "song") return one(songs[0])
        return list(url, name, by.ifEmpty { "Amazon Music" }, image, if (kind == "album") Kind.AmazonAlbum else Kind.AmazonPlaylist, songs)
    }

    /** "PT3M25S" in seconds. */
    private fun isoSpan(s: String): Double {
        var all = 0.0
        var n = ""
        for (c in s.removePrefix("PT")) {
            val unit = when (c) { 'H' -> 3600; 'M' -> 60; 'S' -> 1; else -> { n += c; continue } }
            all += (n.toDoubleOrNull() ?: 0.0) * unit
            n = ""
        }
        return all
    }

    /** A single song, as a page. */
    private fun one(t: Track) = Page(t.title, t.artist, image = t.image, songs = listOf(t))
    private fun list(id: String, name: String, owner: String, image: String?, kind: Kind, songs: List<Track>) = Page(name, owner, image = image, songs = songs, collection = Collection(id, name, owner, image, kind))

    // ---------------------------------------------------------------- Deezer

    private fun deezer(kind: String, id: String): Page {
        val v = Net.json("https://api.deezer.com/$kind/$id")
        if (!v["error"].isNull) other("Deezer doesn't show that one. Is it public?")
        val name = v["title"].str ?: ""
        fun cover(v: Json) = v["cover_big"].str ?: v["picture_big"].str
        fun read(t: Json) = Track(title = t["title"].str ?: "", artist = t["artist"]["name"].str ?: "", album = if (kind == "album") name else t["album"]["title"].str ?: "", duration = t["duration"].num ?: 0.0,
            explicit = t["explicit_lyrics"].bool, image = cover(t["album"]) ?: cover(v))
        if (kind == "track") return one(read(v))
        val songs = ArrayList(v.at("/tracks/data").list.map(::read))
        val total = v["nb_tracks"].int ?: 0
        while (songs.size < total) {
            val found = Net.json("https://api.deezer.com/$kind/$id/tracks?index=${songs.size}&limit=100")["data"].list.map(::read)
            if (found.isEmpty()) break
            songs += found
        }
        return list("deezer:$id", name, (if (kind == "album") v["artist"]["name"].str else v["creator"]["name"].str) ?: "", cover(v), if (kind == "album") Kind.DeezerAlbum else Kind.DeezerPlaylist, songs)
    }

    /** The address a collection has on the web. */
    fun address(c: Collection): String? = when (c.kind) {
        Kind.Playlist -> if (':' in c.id) null else "https://open.spotify.com/playlist/${c.id}" // (what someone likes there has no address)
        Kind.Album -> "https://open.spotify.com/album/${c.id}"
        Kind.YouTubePlaylist -> "https://www.youtube.com/playlist?list=${c.id}"
        Kind.MusicAlbum -> "https://music.youtube.com/browse/${c.id}"
        Kind.MusicPlaylist -> "https://music.youtube.com/playlist?list=${c.id.removePrefix("VL")}"
        Kind.DeezerPlaylist, Kind.DeezerAlbum -> "https://www.deezer.com/${if (c.kind.isAlbum) "album" else "playlist"}/${c.id.removePrefix("deezer:")}"
        else -> c.id.takeIf { it.startsWith("http") }
    }

    /** The link a kept collection came from. */
    fun of(c: Collection): Link = when (c.kind) {
        Kind.Playlist -> Link.Spotify("playlist", c.id)
        Kind.Album -> Link.Spotify("album", c.id)
        Kind.YouTubePlaylist, Kind.MusicPlaylist -> Link.Playlist(c.id)
        Kind.MusicAlbum -> Link.Album(c.id)
        Kind.DeezerPlaylist, Kind.DeezerAlbum -> Link.Deezer(if (c.kind.isAlbum) "album" else "playlist", c.id.removePrefix("deezer:"))
        Kind.ApplePlaylist, Kind.AppleAlbum -> Link.Apple(if (c.kind.isAlbum) "album" else "playlist", c.id, "")
        Kind.SoundCloudPlaylist -> Link.SoundCloud("playlist", c.id)
        Kind.AmazonPlaylist, Kind.AmazonAlbum -> Link.Amazon(if (c.kind.isAlbum) "album" else "playlist", c.id)
    }

    /** Where a song is on the web, for sharing. */
    fun address(t: Track): String = t.spotifyId?.let { "https://open.spotify.com/track/$it" } ?: (t.youtubeId ?: Yt.known(t))?.let { "https://music.youtube.com/watch?v=$it" }
        ?: "https://music.youtube.com/search?q=${Net.escape("${t.artist} ${t.title}")}"
}
