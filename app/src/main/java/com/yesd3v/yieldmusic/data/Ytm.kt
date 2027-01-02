// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

/**
 * YouTube Music, through the API its own website uses: search, artists, albums, playlists, charts, moods and radio. No account and
 * no key. Songs from here play the exact upload it lists.
 */
object Ytm {
    private const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
    private const val ARTISTS = "EgWKAQIgAWoKEAkQBRAKEAMQBA=="
    private const val ALBUMS = "EgWKAQIYAWoKEAkQBRAKEAMQBA=="
    private const val FEATURED = "EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ="
    private const val COMMUNITY = "EgeKAQQoAEABagoQCRAFEAoQAxAE"

    fun post(endpoint: String, body: Map<String, Any?>): Json = web("music.youtube.com", endpoint, "WEB_REMIX", body)

    /**
     * Who YouTube's websites take this app for: a number out of their first answer, which a browser sends back with every question after that. Without it every question looks
     * like somebody else's first one, and a connection with many of those is turned away sooner. It's kept for the next start, for a week.
     */
    private var guest: String? = null
    private var looked = false
    @Synchronized
    private fun guest(): String? {
        if (!looked) { looked = true; val j = Store.load("web-visitor.json"); if (System.currentTimeMillis() - (j["at"].long ?: 0) in 0..7 * 86_400_000L) guest = j["v"].str?.ifEmpty { null } }
        return guest
    }
    @Synchronized
    private fun guest(now: String?) { guest = now; if (now != null) { val j = obj("at" to System.currentTimeMillis(), "v" to now); Store.save("web-visitor.json") { j } } }

    /** What was searched for lately: the same words again aren't another question. */
    private val had = object : LinkedHashMap<String, Pair<Long, List<Any>>>(16, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, List<Any>>>) = size > 96 }
    fun <T : Any> lately(words: String, ask: () -> List<T>): List<T> {
        val now = System.nanoTime() / 1_000_000_000
        @Suppress("UNCHECKED_CAST")
        synchronized(had) { had[words]?.takeIf { now - it.first < 6 * 3600 } }?.let { return it.second as List<T> }
        return ask().also { if (it.isNotEmpty()) synchronized(had) { had[words] = now to it } }
    }

    /** Asks one of YouTube's websites something, as a browser does: in the website's version of today. Which country that's from isn't said: YouTube goes by the connection, and "US" for everybody was wrong for most. */
    fun web(host: String, endpoint: String, client: String, body: Map<String, Any?>): Json {
        val me = guest()
        val who = obj("clientName" to client, "clientVersion" to version(client, java.time.LocalDate.now(java.time.ZoneOffset.UTC)), "hl" to "en") + if (me != null) mapOf("visitorData" to me) else emptyMap()
        try {
            val answer = Net.post("https://$host/youtubei/v1/$endpoint?prettyPrint=false", body + ("context" to obj("client" to who)), "Origin" to "https://$host")
            if (me == null) answer.at("/responseContext/visitorData").str?.ifEmpty { null }?.let(::guest)
            return answer
        } catch (e: Trouble.Status) {
            // (One that isn't welcome any more isn't kept for a week.)
            if (e.code == 403 && me != null) guest(null)
            throw e
        }
    }

    fun version(client: String, day: java.time.LocalDate) = day.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE).let { if (client == "WEB") "2.$it.00.00" else "1.$it.01.00" }

    private fun browseRaw(id: String, params: String? = null) =
        post("browse", if (params.isNullOrEmpty()) obj("browseId" to id) else obj("browseId" to id, "params" to Net.unescape(params)))

    // ---------------------------------------------------------------- reading its answers

    fun text(v: Json): String = v["simpleText"].str ?: v["runs"].list.joinToString("") { it["text"].str ?: "" }

    fun duration(s: String): Double? {
        val parts = s.trim().split(':')
        if (parts.size !in 2..3 || parts.any { p -> p.isEmpty() || p.any { it !in '0'..'9' } }) return null
        return parts.fold(0.0) { t, p -> t * 60 + p.toDouble() }
    }

    /** The same picture in another size (Google's servers make any). */
    fun sized(url: String, size: Int): String {
        if ("googleusercontent.com" !in url && "ggpht.com" !in url) return url
        val at = url.lastIndexOf('=')
        if (at < 0) return url
        val (head, tail) = url.substring(0, at) to url.substring(at)
        val rest = tail.substringAfter('-', "")
        if (tail.startsWith("=w")) return "$head=w$size-h$size" + rest.substringAfter('-', "").let { if (it.isEmpty()) "" else "-$it" }
        if (tail.startsWith("=s")) return if (rest.isEmpty()) "$head=s$size" else "$head=s$size-$rest"
        return url
    }

    private fun image(v: Json, size: Int): String? {
        val url = v.find("thumbnails")?.list?.lastOrNull()?.get("url")?.str ?: return null
        return sized(if (url.startsWith("//")) "https:$url" else url, size)
    }

    /** A picture that's much wider than it's high. */
    private fun wide(v: Json): String? {
        val all = v.find("thumbnails")?.list.orEmpty().mapNotNull { t ->
            val (w, h) = (t["width"].num ?: return@mapNotNull null) to (t["height"].num ?: return@mapNotNull null)
            if (h > 0 && w / h >= 1.7) w to (t["url"].str ?: return@mapNotNull null) else null
        }.sortedBy { it.first }
        return (all.firstOrNull { it.first >= 1080 } ?: all.lastOrNull())?.second
    }

    private fun browseId(nav: Json) = nav.at("/browseEndpoint/browseId").str
    private fun pageType(nav: Json) = nav.at("/browseEndpoint/browseEndpointContextSupportedConfigs/browseEndpointContextMusicConfig/pageType").str ?: ""

    /** Splits runs at the " • " between them. */
    private fun segments(runs: Json): List<List<Json>> {
        val out = arrayListOf<MutableList<Json>>(ArrayList())
        for (r in runs.list) if (r["text"].str?.trim() == "•") out += ArrayList<Json>() else out.last() += r
        return out.filter { it.isNotEmpty() }
    }

    private fun joined(seg: List<Json>) = seg.joinToString("") { it["text"].str ?: "" }.trim()

    /** The artists in a piece of a line, each with their page. */
    private fun credits(seg: List<Json>): List<Credit> {
        // (Some have no page, and are only words between the others: then the line itself says who's there.)
        if (seg.any { it["navigationEndpoint"].isNull && (it["text"].str ?: return@any false).trim() !in setOf(",", "&", "", "and") }) return emptyList()
        return seg.filter { pageType(it["navigationEndpoint"]).let { k -> k == "MUSIC_PAGE_TYPE_ARTIST" || k == "MUSIC_PAGE_TYPE_USER_CHANNEL" } }
            .mapNotNull { Credit(it["text"].str?.trim() ?: return@mapNotNull null, browseId(it["navigationEndpoint"])) }
    }

    private fun firstId(seg: List<Json>) = seg.firstNotNullOfOrNull { browseId(it["navigationEndpoint"]) }
    private val COUNTS = setOf("like", "likes", "plays", "views", "play", "view")
    private fun isCount(s: String) = s.trim().substringAfterLast(' ') in COUNTS
    private fun isYear(s: String) = s.length == 4 && s.all { it in '0'..'9' }

    /** What an album's own page knows about every one of its songs. */
    private class Around(val artist: String = "", val artistId: String? = null, val album: String = "", val albumId: String? = null, val cover: String? = null)

    private fun toTrack(kind: String, n: Json, around: Around): Track? {
        if (kind == "musicTwoRowItemRenderer") {
            val id = n.at("/navigationEndpoint/watchEndpoint/videoId").str ?: return null
            val segs = segments(n["subtitle"]["runs"])
            val seg = segs.firstOrNull { s -> s.any { pageType(it["navigationEndpoint"]) == "MUSIC_PAGE_TYPE_ARTIST" } } ?: segs.firstOrNull() ?: emptyList()
            return Track(title = text(n["title"]), artist = joined(seg), image = image(n["thumbnailRenderer"], 300), youtubeId = id, artistId = firstId(seg), artists = credits(seg))
        }
        if (kind != "musicResponsiveListItemRenderer") return null
        val id = n.at("/playlistItemData/videoId").str
            ?: n.at("/overlay/musicItemThumbnailOverlayRenderer/content/musicPlayButtonRenderer/playNavigationEndpoint/watchEndpoint/videoId").str ?: return null
        val cols = n["flexColumns"].list
        if (cols.isEmpty() || browseId(n["navigationEndpoint"]) != null) return null // an artist, an album or a playlist
        fun col(c: Json) = c["musicResponsiveListItemFlexColumnRenderer"]["text"]
        var artist: String? = null
        var album: String? = null
        var loose: String? = null
        var artistId: String? = null
        var albumId: String? = null
        var artists = emptyList<Credit>()
        var length = 0.0
        var plays = ""
        for (c in 1 until cols.size) for (seg in segments(col(cols[c])["runs"])) {
            val words = joined(seg)
            if (words.isEmpty()) continue
            val kinds = seg.map { pageType(it["navigationEndpoint"]) }
            val d = duration(words)
            if ("MUSIC_PAGE_TYPE_ARTIST" in kinds || "MUSIC_PAGE_TYPE_USER_CHANNEL" in kinds) {
                if (artist == null) {
                    artistId = seg.firstOrNull { pageType(it["navigationEndpoint"]) == "MUSIC_PAGE_TYPE_ARTIST" }?.let { browseId(it["navigationEndpoint"]) }
                    artists = credits(seg)
                    artist = words
                }
            } else if ("MUSIC_PAGE_TYPE_ALBUM" in kinds) {
                albumId = firstId(seg)
                album = words
            } else if (d != null) length = d
            else if (words.endsWith(" plays")) plays = words
            else if (words != "Song" && words != "Video" && words != "Episode" && !isCount(words) && !isYear(words) && c == 1 && loose == null) loose = words
        }
        for (f in n["fixedColumns"].list) duration(text(f["musicResponsiveListItemFixedColumnRenderer"]["text"]))?.let { length = it }
        return Track(
            title = text(col(cols[0])), artist = artist ?: loose ?: around.artist, album = album ?: around.album, duration = length,
            explicit = n["badges"].findAll("iconType").any { it.str == "MUSIC_EXPLICIT_BADGE" }, image = image(n["thumbnail"], 300) ?: around.cover, youtubeId = id,
            artistId = if (artist == null) around.artistId else artistId, albumId = if (album == null) around.albumId else albumId, artists = artists, plays = plays,
        )
    }

    /** Yield's own cover for a playlist made by YouTube itself (its charts, its moods and genres). */
    private fun ownCover(id: String, title: String, by: String): String? {
        val chart = "YouTube Charts" in by || id.startsWith("VLPL4fGSI1pDJn")
        val own = chart || id.startsWith("VLRDCLAK") || "YouTube Music" in by
        return if (own && title.isNotEmpty()) "${if (chart) "chart" else "list"}:$id|$title" else null
    }

    private fun tileKind(nav: Json) = when (pageType(nav)) {
        "MUSIC_PAGE_TYPE_ALBUM" -> TileKind.Album
        "MUSIC_PAGE_TYPE_ARTIST" -> TileKind.Artist
        "MUSIC_PAGE_TYPE_PLAYLIST" -> TileKind.Playlist
        else -> null
    }

    private fun toTile(kind: String, n: Json): Tile? {
        val nav = n["navigationEndpoint"]
        return when (kind) {
            "musicNavigationButtonRenderer" -> {
                val to = n["clickCommand"]["browseEndpoint"]
                val name = text(n["buttonText"])
                Tile(TileKind.Category, name, image = "genre:$name", id = to["browseId"].str ?: return null, params = to["params"].str, color = n.at("/solid/leftStripeColor").long?.toInt())
            }
            "musicTwoRowItemRenderer" -> {
                val id = browseId(nav) ?: return null
                val (title, subtitle) = text(n["title"]) to text(n["subtitle"]).replace(" • ", " · ")
                Tile(tileKind(nav) ?: return null, title, subtitle, ownCover(id, title, subtitle) ?: image(n["thumbnailRenderer"], 400), id)
            }
            "musicResponsiveListItemRenderer" -> {
                fun col(i: Int) = text(n["flexColumns"][i]["musicResponsiveListItemFlexColumnRenderer"]["text"])
                Tile(tileKind(nav) ?: return null, col(0), about(col(1)), image(n["thumbnail"], 400), browseId(nav) ?: return null)
            }
            else -> null
        }
    }

    /** "Artist • 206M monthly audience": what it is can be seen. ("Album" stays: it may be a single.) */
    private fun about(sub: String): String {
        val parts = sub.split(" • ")
        return (if (parts.size > 1 && (parts[0] == "Artist" || parts[0] == "Playlist")) parts.drop(1) else parts).joinToString(" · ")
    }

    /** What's inside each entry of a list ({"musicTwoRowItemRenderer": {...}}). */
    private fun items(contents: Json) = contents.list.mapNotNull { e -> e.map.entries.firstOrNull()?.let { it.key to Json(it.value) } }

    /** Rows of tiles, in the order they're on the page. */
    private fun sections(v: Json): List<Section> {
        val shelves = ArrayList<Pair<String, Json>>()
        fun walk(v: Any?) {
            when (v) {
                is Map<*, *> -> for ((k, x) in v) when (k) {
                    "musicCarouselShelfRenderer", "gridRenderer" -> shelves += (k as String) to Json(x)
                    "musicShelfRenderer", "musicPlaylistShelfRenderer" -> {}
                    else -> walk(x)
                }
                is List<*> -> v.forEach(::walk)
            }
        }
        walk(v.v)
        return shelves.mapNotNull { (key, shelf) ->
            val h = shelf["header"]
            val header = h["musicCarouselShelfBasicHeaderRenderer"].takeIf { !it.isNull } ?: h["gridHeaderRenderer"]
            val more = header.at("/moreContentButton/buttonRenderer/navigationEndpoint/browseEndpoint").takeIf { !it.isNull } ?: header.at("/title/runs/0/navigationEndpoint/browseEndpoint")
            val tiles = ArrayList<Tile>()
            val songs = ArrayList<Track>()
            for ((k, n) in items(shelf["contents"].takeIf { !it.isNull } ?: shelf["items"])) {
                val tile = toTile(k, n)
                if (tile != null) tiles += tile else toTrack(k, n, Around())?.let { songs += it }
            }
            // Songs play on through their row.
            songs.forEachIndexed { i, t -> tiles += Tile.of(t, songs, i) }
            if (tiles.isEmpty()) null else Section(text(header["title"]), items = tiles, wrap = key == "gridRenderer",
                moreId = more["browseId"].str?.takeIf { !it.startsWith("FEmusic_moods_and_genres_category") }, moreParams = more["params"].str)
        }
    }

    private fun rows(list: Json, around: Around = Around()) = items(list).mapNotNull { (k, n) -> toTrack(k, n, around) }

    // ---------------------------------------------------------------- search

    private fun searchRaw(query: String, filter: String) = post("search", obj("query" to query, "params" to filter))

    fun searchSongs(query: String): List<Track> =
        searchRaw(query, SONGS).findAll("musicResponsiveListItemRenderer").mapNotNull { toTrack("musicResponsiveListItemRenderer", it, Around()) }.take(30)

    private fun askTiles(query: String, filter: String, kind: TileKind, max: Int): List<Tile> =
        searchRaw(query, filter).findAll("musicResponsiveListItemRenderer").mapNotNull { toTile("musicResponsiveListItemRenderer", it) }.filter { it.kind == kind }.distinctBy { it.id }.take(max)
    private fun searchTiles(query: String, filter: String, kind: TileKind, max: Int): List<Tile> = try { askTiles(query, filter, kind, max) } catch (_: Trouble) { emptyList() }

    /**
     * A bit of everything with one question: the artists, albums and playlists that fit best, the best one of all first among its kind.
     * (Each kind on its own, with more of it, is a question of its own, and playlists are two.)
     */
    fun searchAll(query: String): List<Tile> = readAll(post("search", obj("query" to query)))
    fun readAll(v: Json): List<Tile> {
        // (That one stands on a card.)
        val card = v.find("musicCardShelfRenderer")?.let { c -> c["title"]["runs"][0]["navigationEndpoint"].let { nav -> tileKind(nav)?.let { k -> browseId(nav)?.let { id -> Tile(k, text(c["title"]), about(text(c["subtitle"])), image(c["thumbnail"], 400), id) } } } }
        val all = (listOfNotNull(card) + v.findAll("musicResponsiveListItemRenderer").mapNotNull { toTile("musicResponsiveListItemRenderer", it) }).distinctBy { it.id }
        return listOf(TileKind.Artist to 6, TileKind.Album to 12, TileKind.Playlist to 12).flatMap { (k, most) -> all.filter { it.kind == k }.take(most) }
    }
    /** All there is of one kind. */
    fun search(query: String, kind: TileKind): List<Tile> = when (kind) {
        TileKind.Artist -> askTiles(query, ARTISTS, kind, 12)
        TileKind.Album -> askTiles(query, ALBUMS, kind, 16)
        else -> (askTiles(query, FEATURED, TileKind.Playlist, 10) + community(query)).distinctBy { it.id }
    }

    fun searchArtists(query: String) = searchTiles(query, ARTISTS, TileKind.Artist, 12)
    fun searchAlbums(query: String) = searchTiles(query, ALBUMS, TileKind.Album, 16)
    fun searchPlaylists(query: String) = (searchTiles(query, FEATURED, TileKind.Playlist, 10) + community(query)).distinctBy { it.id }
    /** Playlists made by listeners. */
    fun community(query: String) = searchTiles(query, COMMUNITY, TileKind.Playlist, 16)

    /** The artist with this name. */
    fun findArtist(name: String) = best(lately("artists ${name.lowercase()}") { searchArtists(name) }, name)
    /** The same, for their page: when nothing answers, that's said, and not that there's no such artist. */
    fun theArtist(name: String) = best(lately("artists ${name.lowercase()}") { askTiles(name, ARTISTS, TileKind.Artist, 12) }, name)
    private fun best(found: List<Tile>, name: String) = found.firstOrNull { squash(it.title) == squash(name) } ?: found.firstOrNull()

    /** An album title without edition tags: "(Deluxe Edition)", "[Explicit]", " - Remastered". */
    private fun albumBase(title: String): String {
        var depth = 0
        val out = buildString { for (c in title) when (c) { '(', '[' -> depth++; ')', ']' -> depth = maxOf(depth - 1, 0); else -> if (depth == 0) append(c) } }
        return squash(out.substringBefore(" - "))
    }

    /** The album with this title by this artist. Never one that only contains the name: "Yeezus 2" isn't "Yeezus". */
    fun findAlbum(album: String, artist: String): Tile? {
        val who = squash(artist)
        val found = searchAlbums("$artist $album").filter { who.isEmpty() || who in squash(it.subtitle) }
        val base = albumBase(album)
        return found.firstOrNull { squash(it.title) == squash(album) } ?: found.firstOrNull { base.isNotEmpty() && albumBase(it.title) == base }
    }

    // ---------------------------------------------------------------- pages

    /** The rows of an artist's page, and nothing else. */
    fun releases(channel: String) = sections(browseRaw(channel))

    fun artist(channel: String): Page {
        val v = browseRaw(channel)
        val header = v["header"]["musicImmersiveHeaderRenderer"].takeIf { !it.isNull } ?: v["header"]["musicVisualHeaderRenderer"]
        val listeners = text(header["monthlyListenerCount"]).substringBefore(' ')
        val subscribers = text(header["subscriptionButton"]["subscribeButtonRenderer"]["subscriberCountText"])
        val watch = header.at("/startRadioButton/buttonRenderer/navigationEndpoint/watchEndpoint")
        val title = text(header["title"])
        val story = text(header["description"])
        val views = v.find("musicDescriptionShelfRenderer")?.let { text(it["subheader"]) }.orEmpty().substringBefore(' ')
        val shelf = v.find("musicShelfRenderer")
        val rows = sections(v)
        val shown = rows.flatMap { it.items }.mapNotNullTo(HashSet()) { it.id }
        // (That's a search, so only when there haven't been many.)
        val made = (if (title.isEmpty() || !Yt.mayLookAside()) emptyList() else community(title)).filter { it.id != null && it.id !in shown }
        return Page(
            title = title,
            subtitle = if (listeners.isNotEmpty()) "$listeners monthly listeners" else if (subscribers.isNotEmpty()) "$subscribers subscribers" else "Artist",
            bio = story.substringBefore("From Wikipedia (").trim(), bioFromWikipedia = "From Wikipedia" in story,
            numbers = listOf(listeners to "monthly listeners", subscribers to "subscribers", views to "views").filter { it.first.isNotEmpty() },
            image = image(v["microformat"], 544) ?: image(header["thumbnail"], 544), banner = wide(header["thumbnail"]), isArtist = true,
            radio = if (watch.isNull) null else watch["videoId"].str to watch["playlistId"].str,
            collection = Collection(id = channel),
            songsTitle = shelf?.let { text(it["title"]) } ?: "",
            allSongsId = shelf?.let { it.at("/title/runs/0/navigationEndpoint/browseEndpoint/browseId").str ?: it.at("/bottomEndpoint/browseEndpoint/browseId").str },
            songs = shelf?.let { rows(it["contents"], Around(artist = title, artistId = channel)) } ?: emptyList(),
            sections = if (made.isEmpty()) rows else rows + Section("Community playlists", "Made by listeners", made),
        )
    }

    private fun pageHeader(v: Json) = v.find("musicResponsiveHeaderRenderer") ?: v.find("musicDetailHeaderRenderer") ?: Json(null)
    private fun headerWords(header: Json): String {
        val d = text(header["description"]["musicDescriptionShelfRenderer"]["description"]).ifEmpty { text(header["description"]) }
        return if (d.length > 400) d.take(400).trimEnd() + "…" else d
    }

    fun album(id: String): Page {
        val v = browseRaw(id)
        val header = pageHeader(v)
        val by = text(header["straplineTextOne"])
        val title = text(header["title"])
        val cover = image(header["thumbnail"], 544)
        val around = Around(by, header["straplineTextOne"]["runs"].list.firstNotNullOfOrNull { browseId(it["navigationEndpoint"]) }, title, id, image(header["thumbnail"], 300))
        val songs = v.find("musicShelfRenderer")?.let { rows(it["contents"], around) } ?: emptyList()
        if (title.isEmpty() && songs.isEmpty()) other("YouTube Music doesn't have that album")
        return Page(title, by, headerWords(header), cover, year = text(header["subtitle"]).split(" • ").firstOrNull { isYear(it.trim()) }?.trim() ?: "", songs = songs, sections = sections(v),
            collection = Collection(id, title, by, cover, Kind.MusicAlbum))
    }

    /** A playlist, all of its songs (up to `max`). `part` is told what's there after each page, so the first songs show at once. */
    fun playlist(id: String, max: Int, part: ((Page) -> Unit)? = null): Page {
        val vl = if (id.startsWith("VL")) id else "VL$id"
        val v = browseRaw(vl)
        val header = pageHeader(v)
        val owner = text(header["straplineTextOne"]).ifEmpty { text(header["subtitle"]).split(" • ").getOrNull(1) ?: "YouTube Music" }
        val title = text(header["title"])
        val shelf = v.find("musicPlaylistShelfRenderer") ?: v.find("musicShelfRenderer") ?: Json(null)
        fun next(list: Json) = list.list.lastOrNull()?.at("/continuationItemRenderer/continuationEndpoint/continuationCommand/token")?.str
        val songs = ArrayList(rows(shelf["contents"]))
        val cover = image(header["thumbnail"], 544)
        fun page() = Page(title, owner, headerWords(header), cover, songs = songs.toList(), collection = Collection(vl, title, owner, cover, Kind.MusicPlaylist))
        var token = next(shelf["contents"]) ?: shelf.at("/continuations/0/nextContinuationData/continuation").str
        while (token != null && songs.size < max) {
            part?.invoke(page())
            val more = post("browse", obj("continuation" to token))
            val list = more.at("/onResponseReceivedActions/0/appendContinuationItemsAction/continuationItems").takeIf { !it.isNull } ?: more.at("/continuationContents/musicPlaylistShelfContinuation/contents")
            val found = rows(list)
            if (found.isEmpty()) break
            songs += found
            token = next(list) ?: more.at("/continuationContents/musicPlaylistShelfContinuation/continuations/0/nextContinuationData/continuation").str
        }
        if (title.isEmpty() && songs.isEmpty()) other("that playlist is empty or private")
        return page()
    }

    /** Any page made of rows (a mood, new releases, all of an artist's albums). */
    fun browse(id: String, params: String? = null) = browseRaw(id, params).let { v -> Page(v.find("musicHeaderRenderer")?.let { text(it["title"]) } ?: "", sections = sections(v)) }

    fun moods() = browse("FEmusic_moods_and_genres").sections.flatMap { it.items }.filter { it.kind == TileKind.Category }.distinctBy { it.title }

    /** The forty artists played most in a country right now, the first one the most. */
    fun topArtists(country: String) = sections(post("browse", obj("browseId" to "FEmusic_charts", "formData" to obj("selectedValues" to listOf(country.uppercase())))))
        .flatMap { it.items }.filter { it.kind == TileKind.Artist }.distinctBy { it.id }

    /** Songs like this one (or an artist's mix), as YouTube Music's own "Up next" builds it. */
    fun radio(video: String?, list: String?, max: Int): List<Track> {
        val body = obj("playlistId" to (list ?: "RDAMVM${video ?: ""}"), "params" to "wAEB").toMutableMap()
        if (video != null) body["videoId"] = video
        var v = post("next", body)
        val out = LinkedHashMap<String, Track>()
        for (n in 0 until 3) {
            v.findAll("playlistPanelVideoRenderer").mapNotNull(::panelTrack).forEach { out.putIfAbsent(it.youtubeId!!, it) }
            val token = (v.find("nextRadioContinuationData") ?: v.find("nextContinuationData"))?.get("continuation")?.str
            if (token == null || out.size >= max) break
            v = post("next", obj("continuation" to token))
        }
        return out.values.take(max)
    }

    private fun panelTrack(n: Json): Track? {
        var t = Track(title = text(n["title"]), youtubeId = n["videoId"].str ?: return null, duration = duration(text(n["lengthText"])) ?: 0.0, image = image(n, 300))
        for (seg in segments(n["longBylineText"]["runs"])) {
            val kind = seg.map { pageType(it["navigationEndpoint"]) }.firstOrNull { it.isNotEmpty() } ?: ""
            val words = joined(seg)
            if (kind == "MUSIC_PAGE_TYPE_ALBUM") t = t.copy(albumId = firstId(seg), album = words)
            else if (t.artist.isEmpty() && (kind == "MUSIC_PAGE_TYPE_ARTIST" || kind.isEmpty() && !isYear(words) && !isCount(words))) t = t.copy(artistId = firstId(seg), artist = words, artists = credits(seg))
        }
        return if (t.artist.isEmpty()) t.copy(artist = text(n["shortBylineText"])) else t
    }
}
