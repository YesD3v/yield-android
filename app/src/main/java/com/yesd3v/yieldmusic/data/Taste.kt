// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Which type of music an artist makes. Everything Yield picks for you goes by it; what you open or search for yourself isn't touched. */
object Styles {
    /** Every type of music told apart, the biggest first. */
    val all = listOf(
        "Hip-hop", "Pop", "R&B and soul", "Rock", "Alternative", "Dance", "Latin", "Country", "Afrobeats", "K-pop", "Metal", "Reggae", "Folk", "Jazz", "Blues",
        "Classical", "Gospel", "Indian", "J-pop", "Soundtracks", "Ambient", "Holiday", "Kids", "World",
    )

    /** Words in a genre's name, the more telling ones first ("Christian Rap" is gospel, "Latin Jazz" is Latin). */
    private val WORDS = listOf(
        "K-pop" to "k-pop|kpop|korean", "J-pop" to "j-pop|jpop|j-rock|anime|japan|kayokyoku|enka", "Gospel" to "christian|gospel|worship|praise",
        "Holiday" to "holiday|christmas", "Kids" to "children|kids|family|lullab|sing-along", "Soundtracks" to "soundtrack|score|musicals|video game|bande originale",
        "Latin" to "latin|reggaeton|mexican|música|salsa|bachata|cumbia|bolero|tejano|flamenco|brazil|sertanejo|mpb|samba|pagode|corrido|urbano",
        "Afrobeats" to "afro|africa|amapiano|highlife|alté", "Reggae" to "reggae|dancehall|caribbean|soca|lovers rock|ska",
        "Indian" to "india|bollywood|punjabi|tamil|telugu|hindi|bhojpuri|haryanvi|devotional|ghazal|sufi|malayalam|kannada|marathi|bengali|urdu|desi",
        "Hip-hop" to "hip-hop|hip hop|rap|drill|grime", "Metal" to "metal", "Alternative" to "alternative|indie|punk|emo|grunge|new wave|goth|shoegaze|college rock|britpop",
        "Country" to "country|bluegrass|americana|honky", "R&B and soul" to "r&b|soul|funk|motown|disco|doo wop", "Jazz" to "jazz|bop|swing|big band|ragtime|dixieland",
        "Blues" to "blues", "Classical" to "classical|opera|orchestra|baroque|chamber|choral|symphon|renaissance|minimalism",
        "Folk" to "folk|singer/songwriter|songwriter|acoustic|celtic", "Ambient" to "new age|ambient|meditation|healing|relax|nature|environmental|instrumental|easy listening",
        "Dance" to "dance|electro|électro|house|techno|trance|dubstep|drum|jungle|bass|garage|breakbeat|downtempo|rave|edm", "Rock" to "rock|surf|psychedelic",
        "Pop" to "pop|adult contemporary|vocal|chanson|schlager|variété", "World" to "world|worldwide|monde|arabic|turkish|middle east|polynesian|francophone|fado|russian",
    ).map { it.first to it.second.split('|') }

    /** Apple's own numbers for its genres (their names come in each country's language). */
    fun byNumber(id: String): String? = when (id) {
        "18" -> "Hip-hop"; "14", "23" -> "Pop"; "15" -> "R&B and soul"; "21" -> "Rock"; "20" -> "Alternative"; "17", "7" -> "Dance"; "12", "1122" -> "Latin"; "6" -> "Country"
        "51" -> "K-pop"; "1153" -> "Metal"; "24" -> "Reggae"; "10" -> "Folk"; "11" -> "Jazz"; "2" -> "Blues"; "5", "9" -> "Classical"; "22" -> "Gospel"; "1262" -> "Indian"
        "27", "28", "29", "30" -> "J-pop"; "16" -> "Soundtracks"; "13", "25" -> "Ambient"; "8" -> "Holiday"; "4" -> "Kids"; "19" -> "World"
        else -> null
    }

    /** The type of music a genre's name belongs to; null if it isn't one (a mood, say). */
    fun match(genre: String): String? = genre.lowercase().let { g -> WORDS.firstOrNull { w -> w.second.any { it in g } }?.first }

    private const val NEGATIVE_TTL_MS = 6 * 3600_000L
    private val pool = ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "styles").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }

    /** Artist to (type, when it was asked); the type is empty when Apple doesn't know the artist. */
    private val known: ConcurrentHashMap<String, Pair<String, String>> by lazy {
        ConcurrentHashMap<String, Pair<String, String>>().apply { Store.load("artist-styles.json").map.forEach { (k, v) -> Json(v).let { put(k, (it["Style"].str ?: "") to (it["AtUtc"].str ?: "")) } } }
    }
    @Volatile private var restUntil = 0L

    private fun first(artist: String) = artist.substringBefore(',').trim()
    internal fun fresh(entry: Pair<String, String>, now: Long = System.currentTimeMillis()) =
        entry.first.isNotEmpty() || now - runCatching { Instant.parse(entry.second).toEpochMilli() }.getOrDefault(0L) < NEGATIVE_TTL_MS

    /** What's remembered of the (first) artist, without asking anyone. */
    fun of(artist: String): String? = synchronized(known) { known[first(artist).lowercase()]?.first?.takeIf { it in all } }

    /** Neither YouTube nor Spotify says it on its public pages, so Apple Music's public search is asked, once per artist. */
    fun lookUp(artist: String): String? {
        val name = first(artist)
        val key = name.lowercase()
        if (key.isEmpty() || key == "various artists" || key == "unknown artist") return null
        val had = synchronized(known) { known[key] }
        if (had != null && fresh(had) || restUntil > System.currentTimeMillis()) return had?.first?.takeIf { it in all }
        val v = try {
            Net.json("https://itunes.apple.com/search?media=music&entity=musicArtist&country=us&limit=5&term=${Net.escape(name)}")
        } catch (e: Trouble) {
            if (e is Trouble.Status && (e.code == 403 || e.code == 429)) restUntil = System.currentTimeMillis() + 120_000 // too many at once: later
            return null
        }
        val found = v["results"].list
        // The artist with that very name; failing that, whatever the search thinks is closest.
        val hit = found.firstOrNull { squash(it["artistName"].str ?: "") == squash(name) } ?: found.firstOrNull()
        val genre = hit?.get("primaryGenreName")?.str
        val style = hit?.get("primaryGenreId")?.long?.let { byNumber("$it") } ?: genre?.let { match(it) ?: "World" }
        synchronized(known) {
            if (known.size >= 3000) known.entries.sortedBy { it.value.second }.take(200).forEach { known.remove(it.key) }
            known[key] = (style ?: "") to Store.now()
        }
        return style
    }

    /** Looks up the ones that aren't known yet, unhurried. */
    fun learn(artists: List<String>, most: Int) {
        val now = System.currentTimeMillis()
        val wanted = synchronized(known) { artists.filter { val e = known[first(it).lowercase()]; e == null || !fresh(e, now) }.take(most) }
        if (wanted.isEmpty()) return
        for (pair in wanted.chunked(2)) {
            pair.map { a -> pool.submit { lookUp(a) } }.forEach { runCatching { it.get() } }
            if (Net.offline || restUntil > System.currentTimeMillis()) break
            Thread.sleep(160)
        }
        val snapshot = synchronized(known) { known.toMap() }
        Store.save("artist-styles.json") { snapshot.mapValues { obj("Style" to it.value.first, "AtUtc" to it.value.second) } }
    }
}

/** What you're not interested in. */
object Not {
    /** Stored by number. */
    enum class What { Song, Artist, Album, Style, Tile }

    data class Entry(
        val kind: What, /** What it's recognized by. */ val key: String, val name: String, /** For the list in Settings: whose song or album it is. */ val detail: String = "",
        /** A song's own id as well, so it's known by that too. */ val id: String? = null, val at: String = "",
    ) {
        fun same(o: Entry) = kind == o.kind && key.equals(o.key, true)
        val shown get() = if (kind == What.Style) t(name) else name
        /** What it's called when devices tell each other. */
        val called get() = "${kind.ordinal}|${key.lowercase()}"
        fun json() = obj("Kind" to kind.ordinal, "Key" to key, "Name" to name, "Detail" to detail, "Id" to id, "AtUtc" to at)
    }

    /** "artist|title", without "(feat. …)" and other extras, so other versions of a song count too. */
    fun titleKey(title: String, artist: String): String {
        var s = title
        s.indexOfAny(charArrayOf('(', '[')).let { if (it > 0) s = s.substring(0, it) }
        s.indexOf(" - ").let { if (it > 0) s = s.substring(0, it) }
        return "${artist.substringBefore(',').trim()}|${s.trim()}".lowercase()
    }

    private fun artistKey(a: String) = a.trim().lowercase()
    private val EXTRA = Regex("(?i)\\s*[(\\[][^)\\]]*[)\\]]|\\s+-\\s+(single|ep)$")

    /** "artist|album", editions of an album counting as the same one. */
    private fun albumKey(album: String, artist: String) =
        "${split(artist).firstOrNull()?.lowercase() ?: ""}|${EXTRA.replace(album, "").trim().ifEmpty { album }.lowercase()}"

    private val ONE_ACT = Regex("(?i)tyler, the creator|earth, wind & fire|crosby, stills(,| &) nash( & young)?|emerson, lake & palmer|peter, paul (&|and) mary|blood, sweat & tears|simon & garfunkel|(daryl )?hall & (john )?oates|mumford & sons|macklemore & ryan lewis|iron & wine|brooks & dunn|above & beyond|angus & julia stone|sam & dave|ike & tina turner|captain & tennille|belle & sebastian|matt & kim|marina & the diamonds|coheed & cambria")
    private val FEAT = Regex("(?i)\\s+(?:feat|ft)\\.?\\s+")
    private val ON_THEIR_OWN = listOf("weeknd", "game", "kid laroi", "chainsmokers", "alchemist", "neptunes", "notorious", "roots", "black eyed peas", "lonely island", "neighbourhood", "1975", "marías", "avalanches")

    /** Everyone credited on a song: "A, B & C" is three artists ("Tyler, The Creator" is one, and so is "Bob Marley & The Wailers"). */
    fun split(artists: String): List<String> {
        if (artists.none { it == ',' || it == '&' } && !artists.contains(" f", true)) return listOfNotNull(artists.trim().ifEmpty { null })
        val text = FEAT.replace(ONE_ACT.replace(artists) { it.value.replace(',', '\u0001').replace('&', '\u0002') }, ",")
        // In a list the "&" before the last name is only an "and". Between two names it may be one act's, unless the second is somebody in their own right.
        val list = ',' in text
        val out = ArrayList<String>()
        for (part in text.split(',')) {
            val names = ArrayList<String>()
            for (piece in part.split(" & ")) {
                val p = piece.trim().lowercase()
                val theirs = p.startsWith("the ") && ON_THEIR_OWN.none { p.startsWith(it, 4) } || listOf("his ", "her ", "friends").any { p.startsWith(it) }
                if (!list && theirs && names.isNotEmpty()) names[names.size - 1] = "${names.last()} & $piece" else names += piece
            }
            for (n in names) {
                val name = n.replace('\u0001', ',').replace('\u0002', '&').trim()
                if (name.isNotEmpty() && out.none { it.equals(name, true) }) out += name
            }
        }
        return out
    }

    private fun tileKey(i: Tile): String {
        val kind = when (i.kind) {
            TileKind.Track -> "Track"; TileKind.Mix -> "Mix"; TileKind.Album -> "MusicAlbum"; TileKind.Artist -> "MusicArtist"; TileKind.Playlist -> "MusicPlaylist"
            TileKind.Category -> "MusicCategory"; TileKind.SpotAlbum -> "Album"; TileKind.SpotArtist -> "Artist"; TileKind.Named -> "NamedAlbum"
        }
        return "$kind:${i.id ?: i.title}"
    }

    /** "Album · Kanye West · 2007" */
    private fun byWhom(i: Tile) = i.by.ifEmpty { i.subtitle.split(" · ").firstOrNull { it != "Album" && it != "Single" && it != "EP" && it.toIntOrNull() == null } ?: "" }

    /** Everything turned down, as sets to look things up in. It doesn't change, so any thread may use it. */
    class Rules(entries: List<Entry>, old: Set<String>) {
        private fun of(k: What) = entries.filter { it.kind == k }.mapTo(HashSet()) { if (k == What.Style || k == What.Tile) it.key else it.key.lowercase() }
        private val entries = entries
        private val songs = of(What.Song).apply { addAll(old); entries.mapNotNullTo(this) { it.id } }
        private val artists = of(What.Artist)
        private val albums = of(What.Album)
        private val styles = of(What.Style)
        private val tiles = of(What.Tile)
        /** The main artists of the songs turned down: each one counts against them a little. */
        val songArtists = entries.filter { it.kind == What.Song }.mapNotNull { split(it.detail).firstOrNull() }

        val hasStyles get() = styles.isNotEmpty()
        fun style(s: String?) = s != null && s in styles
        /** The artist, or the type of music they make (as far as that's known). */
        fun artist(a: String) = artistKey(a) in artists || hasStyles && style(Styles.of(a))
        private fun anyone(a: String) = artists.isNotEmpty() && split(a).any { artistKey(it) in artists }
        private fun album(album: String, artist: String) = albums.isNotEmpty() && album.isNotEmpty() && albumKey(album, artist) in albums
        /** Whether anything about the song was turned down: itself, anyone on it, its album or its type of music. */
        fun song(s: Track) = songs.isNotEmpty() && (s.key in songs || titleKey(s.title, s.artist) in songs) || album(s.album, s.artist) || anyone(s.artist) || hasStyles && style(Styles.of(s.artist))
        fun tile(i: Tile): Boolean = tileKey(i) in tiles || Ai.hides(i) || when (i.kind) {
            TileKind.Track -> i.song?.let(::song) ?: false
            TileKind.Artist, TileKind.SpotArtist -> artist(i.title)
            TileKind.Album, TileKind.SpotAlbum, TileKind.Named -> byWhom(i).let { by -> album(i.title, by) || anyone(by) || hasStyles && style(Styles.of(by)) }
            TileKind.Category -> style(Styles.match(i.title))
            else -> false
        }
    }

    private var old: Set<String> = emptySet()
    @Volatile var entries: List<Entry> = emptyList()
        private set
    @Volatile var rules = Rules(emptyList(), emptySet())
        private set

    private fun read(j: Json) = j["Entries"].list.map { Entry(What.entries[(it["Kind"].int ?: 0).coerceIn(0, 4)], it["Key"].str ?: "", it["Name"].str ?: "", it["Detail"].str ?: "", it["Id"].str, it["AtUtc"].str ?: "") } to j["Songs"].list.mapNotNullTo(HashSet<String>()) { it.str }
    fun open() {
        val (e, s) = read(Store.load("not-interested.json"))
        entries = e
        old = s
        rules = Rules(entries, old)
    }
    fun json() = obj("Entries" to entries.map { it.json() }, "Songs" to old.toList())
    /** What somebody turned down on another device of theirs is turned down here, too. */
    fun bring(j: Json) { val (e, s) = read(j); change(entries + e.filter { x -> x.key.isNotEmpty() && entries.none { it.same(x) } }, old + s) }
    /** One thing that was turned down on another device, or allowed again. */
    fun one(called: String, j: Json) {
        val new = if (j.isNull) null else read(Json(obj("Entries" to listOf(j.v)))).first.firstOrNull()?.takeIf { it.called == called }
        change(listOfNotNull(new) + entries.filter { it.called != called })
    }
    /** Only that, and nothing else. */
    fun put(j: Json) { val (e, s) = read(j); change(e, s) }

    private fun change(to: List<Entry>, songs: Set<String> = old) {
        entries = to
        old = songs
        rules = Rules(to, songs)
        Store.save("not-interested.json") { obj("Entries" to to.map { it.json() }, "Songs" to songs) }
    }

    fun add(e: Entry) = change(listOf(e.copy(at = Store.now())) + entries.filter { !it.same(e) })
    fun remove(e: Entry) = entries.filter { !it.same(e) }.let { left -> change(left, if (left.none { it.kind == What.Song && it.id == null }) emptySet() else old) }
    fun clear() = change(emptyList(), emptySet())

    private fun style(artist: String) = Styles.of(artist)?.let { Entry(What.Style, it, it) }

    /** What can be turned down about a song: itself, everyone on it, its album, and its type of music if that's known. */
    fun about(s: Track): List<Entry> = buildList {
        add(Entry(What.Song, titleKey(s.title, s.artist), s.title, s.artist, s.key))
        split(s.artist).take(5).forEach { add(Entry(What.Artist, artistKey(it), it)) }
        if (s.album.isNotEmpty() && s.album != "YouTube") add(Entry(What.Album, albumKey(s.album, s.artist), s.album, s.primaryArtist))
        style(s.artist)?.let(::add)
    }

    fun about(i: Tile): List<Entry> = when (i.kind) {
        TileKind.Track -> i.song?.let(::about) ?: emptyList()
        TileKind.Artist, TileKind.SpotArtist -> listOfNotNull(Entry(What.Artist, artistKey(i.title), i.title), style(i.title))
        TileKind.Album, TileKind.SpotAlbum, TileKind.Named -> byWhom(i).let { by ->
            listOf(Entry(What.Album, albumKey(i.title, by), i.title, by)) + split(by).take(4).map { Entry(What.Artist, artistKey(it), it) } + listOfNotNull(style(by))
        }
        TileKind.Category -> listOfNotNull(Styles.match(i.title)?.let { Entry(What.Style, it, it) })
        TileKind.Mix, TileKind.Playlist -> listOf(Entry(What.Tile, tileKey(i), i.title, if (i.kind == TileKind.Mix) "Mix" else "Playlist"))
    }
}

/** How Home, mixes and what plays next are picked (Settings, Recommendations). As it comes, everything is in the middle. */
data class Taste(
    val fresh: Double = 50.0, val depth: Double = 50.0, val reach: String = "normal", val repeats: String = "normal", val pace: String = "normal", val explicit: Boolean = true,
    val mixLength: Int = 30, val usePlays: Boolean = true, val useSkips: Boolean = true, val useLiked: Boolean = true, val usePlaylists: Boolean = true,
    /** Types of music to play more or less of: "more" or "less". (None at all is a thing turned down.) */
    val styles: Map<String, String> = emptyMap(), val hiddenRows: List<String> = emptyList(), val newPicks: String = "daily", val charts: String = "",
    val keepPlaying: Boolean = true, val freshShuffle: Boolean = true, val smartShuffle: Boolean = true, val smartEvery: Int = 2,
    /** What's made with AI: kept out of what Yield finds, marked in the library, and the ones of artists on a list as well. */
    val aiHide: Boolean = true, val aiTag: Boolean = true, val aiList: Boolean = false,
    /** Songs and artists that were skipped too often and got another chance, and when. */
    val again: Map<String, String> = emptyMap(),
) {
    /** The part of a mix that's new to you: 40% as it comes. */
    val share get() = if (fresh <= 50) fresh / 50 * 0.4 else 0.4 + (fresh - 50) / 50 * 0.6
    fun by(what: String, low: Double, high: Double, usual: Double) = when (what) { "close", "slow", "little" -> low; "far", "quick", "lots" -> high; else -> usual }
    val perNewArtist get() = by(repeats, 1.0, 5.0, 2.0).toInt()
    fun perArtist(size: Int) = if (repeats == "little") maxOf(size / 8, 2) else Int.MAX_VALUE
    /** How much a song counts for its place in an artist's most played ones (0 is the top one). */
    fun popularity(rank: Int): Double {
        val bend = if (depth <= 50) 1 + (50 - depth) / 50 * 1.3 else 1 - (depth - 50) / 50 * 1.7
        return Math.pow(1 / (1 + 0.35 * rank), bend)
    }
    fun fame(listeners: Long) = if (depth == 50.0 || listeners <= 0) 1.0 else Math.pow(listeners / 2e6, (50 - depth) / 50 * 0.35).coerceIn(0.15, 6.0)
    fun allows(s: Track) = (explicit || s.explicit != true) && !Not.rules.song(s) && !Ai.hides(s) && !(useSkips && Habits.now.out(s))
    /** More, less or as usual of an artist, by the type of music they make; 0 if that or the artist was turned down. */
    fun weight(artist: String): Double = if (Not.rules.artist(artist)) 0.0 else (if (useSkips) Habits.now.artist(artist) else 1.0) * when (Styles.of(artist)?.let { styles[it] }) { "more" -> 3.0; "less" -> 0.3; else -> 1.0 }
    /** Only then do the artists' types of music have to be known. */
    val byStyle get() = styles.isNotEmpty() || Not.rules.hasStyles

    fun json() = obj("Fresh" to fresh, "Depth" to depth, "Reach" to reach, "Repeats" to repeats, "Pace" to pace, "Explicit" to explicit, "MixLength" to mixLength, "UsePlays" to usePlays,
        "UseSkips" to useSkips, "UseLiked" to useLiked, "UsePlaylists" to usePlaylists, "Styles" to styles, "HiddenRows" to hiddenRows, "NewPicks" to newPicks, "Charts" to charts,
        "KeepPlaying" to keepPlaying, "FreshShuffle" to freshShuffle, "SmartShuffle" to smartShuffle, "SmartEvery" to smartEvery, "AiHide" to aiHide, "AiTag" to aiTag, "AiList" to aiList, "Again" to again)

    companion object {
        fun read(j: Json): Taste {
            val d = Taste()
            return Taste(j["Fresh"].num ?: d.fresh, j["Depth"].num ?: d.depth, j["Reach"].str ?: d.reach, j["Repeats"].str ?: d.repeats, j["Pace"].str ?: d.pace, j["Explicit"].bool ?: true,
                j["MixLength"].int ?: d.mixLength, j["UsePlays"].bool ?: true, j["UseSkips"].bool ?: true, j["UseLiked"].bool ?: true, j["UsePlaylists"].bool ?: true,
                j["Styles"].map.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap(), j["HiddenRows"].list.mapNotNull { it.str }, j["NewPicks"].str ?: d.newPicks, j["Charts"].str ?: "",
                j["KeepPlaying"].bool ?: true, j["FreshShuffle"].bool ?: true, j["SmartShuffle"].bool ?: true, j["SmartEvery"].int ?: 2, j["AiHide"].bool ?: true, j["AiTag"].bool ?: true, j["AiList"].bool ?: false,
                j["Again"].map.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap())
        }
    }
}
