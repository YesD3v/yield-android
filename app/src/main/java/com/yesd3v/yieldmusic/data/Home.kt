// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Home, built from what you play with public pages only.
 *
 * Taste: each artist gets a score from your plays (a full listen counts, a quick skip counts against), likes and library, with older plays
 * fading out. Neighbourhood: short random walks with restarts from your top artists over "Fans also like" (Pixie, Eksombatchai et al.,
 * WWW 2018); an artist reached from several of yours counts more. Songs: each artist's most popular ones, weighted by how close the artist
 * is. The walks are seeded by the date, so it changes once a day.
 *
 * Artists come from Spotify's public pages where a song has its id, and from YouTube Music's where it doesn't.
 */
data class Home(
    /** The day it was made, counted from 1970. */
    val day: Long = 0, val sections: List<Section> = emptyList(),
    /** This year's releases by artists close to yours, for Explore. */
    val fresh: List<Tile> = emptyList(),
    /** The artists closest to yours that you don't play yet. */
    val similar: List<String> = emptyList(),
) {
    val isToday get() = day == Store.today

    /** Every mix's songs: what "My Mix" plays. */
    val myMix: List<Track> get() = sections.flatMap { it.items }.filter { it.kind == TileKind.Mix }.flatMap { it.tracks }.distinctBy { it.key }

    fun json() = obj("day" to day, "sections" to sections.map { it.json() }, "fresh" to fresh.map { it.json() }, "similar" to similar)

    companion object {
        fun read(j: Json) = Home(j["day"].long ?: 0, j["sections"].list.map(Section::read), j["fresh"].list.map(Tile::read), j["similar"].list.mapNotNull { it.str })

        /** Home's rows, for Settings: (the name it's hidden by, what's in it). */
        val ROWS = listOf(
            "Your Mixes" to "Discover Mix and your Daily Mixes", "Songs you might like" to "New songs, one by one",
            "More mixes for you" to "On Repeat, Rewind and a mix for each of your top artists", "New from artists you follow" to "Their albums and singles, as they come out",
            "New releases for you" to "From artists you listen to", "Your top artists" to "Who you play most", "Artists you might like" to "Who fans of your favourites listen to",
            "Recently played" to "Your last songs",
        )

        /** `quick`: from your own artists' pages only, for when there's nothing to show yet. */
        fun build(heard: List<Listen>, liked: List<Track>, library: List<Track>, rules: Taste, seed: Long, quick: Boolean = false): Home = Builder(heard, liked, library, rules, seed, quick).build()

        /** How much you listen to each artist: the same score Home is built from. */
        fun scores(heard: List<Listen>, liked: List<Track>, library: List<Track>, rules: Taste): Map<String, Double> = learn(heard, liked, library, rules).artists.values.associate { it.name to it.points }
    }
}

// ---------------------------------------------------------------- artists, from public pages

private class ArtistRef(val id: String, val name: String, val image: String?) {
    fun json() = obj("Id" to id, "Name" to name, "ImageUrl" to image)
    companion object { fun read(j: Json) = ArtistRef(j["Id"].str ?: "", j["Name"].str ?: "", j["ImageUrl"].str) }
}

private class Release(val id: String, val name: String, val type: String, val year: Int, val image: String?) {
    fun json() = obj("Id" to id, "Name" to name, "Type" to type, "Year" to year, "ImageUrl" to image)
    companion object { fun read(j: Json) = Release(j["Id"].str ?: "", j["Name"].str ?: "", j["Type"].str ?: "", j["Year"].int ?: 0, j["ImageUrl"].str) }
}

private class ArtistPage(val id: String, val name: String, val image: String?, val listeners: Long, val top: List<Track>, val related: List<ArtistRef>, val releases: List<Release>, val fetched: String) {
    fun json() = obj("Id" to id, "Name" to name, "ImageUrl" to image, "MonthlyListeners" to listeners, "TopTracks" to top.map { it.json() }, "Related" to related.map { it.json() },
        "Releases" to releases.map { it.json() }, "FetchedUtc" to fetched)
    companion object {
        fun read(j: Json) = ArtistPage(j["Id"].str ?: "", j["Name"].str ?: "", j["ImageUrl"].str, j["MonthlyListeners"].long ?: 0, Track.list(j["TopTracks"]), j["Related"].list.map(ArtistRef::read),
            j["Releases"].list.map(Release::read), j["FetchedUtc"].str ?: "")
    }
}

private val homePool = ThreadPoolExecutor(12, 12, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "home").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }.apply { allowCoreThreadTimeOut(true) }

/** Needed for a few seconds a day: read when Home is built, and let go of right after. */
private class Artists {
    val pages = ConcurrentHashMap<String, ArtistPage>().apply { Store.load("home-artists.json").map.forEach { (k, v) -> put(k, ArtistPage.read(Json(v))) } }
    private val credits = Lru<String, List<ArtistRef>>(2000).apply { Store.load("spotify-track-artists.json").map.forEach { (k, v) -> put(k, Json(v).list.map(ArtistRef::read)) } }
    /** Pages fetched before this are asked for again. */
    private val fresh = ago(7)

    private fun ago(days: Long) = LocalDate.now(ZoneOffset.UTC).minusDays(days).toString()

    fun save() {
        val old = ago(30)
        val kept = pages.filterValues { it.fetched >= old }
        Store.save("home-artists.json") { kept.mapValues { it.value.json() } }
        Store.save("spotify-track-artists.json") { credits.snapshot().mapValues { c -> c.value.map { it.json() } } }
    }

    /** Gets these, a few at a time. Ones that can't be had stay as they were. `yours`: with more of their songs than an artist's page has. */
    fun get(ids: List<String>, yours: Boolean) {
        val want = ids.filter { (pages[it]?.fetched ?: "") < fresh }
        if (want.isEmpty()) return
        want.map { id ->
            homePool.submit {
                try { pages[id] = if (id.startsWith("UC")) fromMusic(id, yours) else fromSpotify(id) } catch (e: Exception) { Store.log("home: artist $id: ${e.message}") }
            }
        }.forEach { it.get() }
    }

    fun credits(song: String): List<ArtistRef> = credits[song] ?: try {
        Links.embed("track", song)["artists"].list.mapNotNull { ArtistRef(idOf(it["uri"]) ?: return@mapNotNull null, it["name"].str ?: return@mapNotNull null, null) }.also { credits[song] = it }
    } catch (_: Exception) { emptyList() }

    /** YouTube Music's page of an artist, in the same shape. */
    private fun fromMusic(id: String, yours: Boolean): ArtistPage {
        val p = Ytm.artist(id)
        val year = LocalDate.now().year
        val songs = p.allSongsId?.takeIf { yours }?.let { runCatching { Ytm.playlist(it, 20).songs }.getOrNull() }?.take(20) ?: p.songs
        return ArtistPage(id, p.title, p.image, listeners(p.numbers.firstOrNull()?.first), songs,
            p.sections.filter { s -> s.items.all { it.kind == TileKind.Artist } }.flatMap { it.items }.mapNotNull { ArtistRef(it.id ?: return@mapNotNull null, it.title, it.image) },
            p.sections.filter { s -> s.items.all { it.kind == TileKind.Album } }.flatMap { it.items }.mapNotNull { i ->
                val said = i.subtitle.split(" · ").firstNotNullOfOrNull { it.trim().toIntOrNull() } ?: return@mapNotNull null
                if (said < year - 1) null else Release(i.id ?: return@mapNotNull null, i.title, if ("Single" in i.subtitle || "Singles" == i.title) "SINGLE" else if ("EP" in i.subtitle) "EP" else "ALBUM", said, i.image)
            }, Store.now())
    }

    private fun listeners(s: String?): Long {
        val n = s?.trimEnd('K', 'M', 'B')?.toDoubleOrNull() ?: return 0
        return (n * when (s.last()) { 'K' -> 1e3; 'M' -> 1e6; 'B' -> 1e9; else -> 1.0 }).toLong()
    }

    private fun fromSpotify(id: String): ArtistPage {
        val html = Net.text("https://open.spotify.com/artist/$id", "Accept-Language" to "en")
        val raw = html.substringAfter("id=\"initialState\"", "").substringAfter('>', "").substringBefore("</script>").trim()
        val json = runCatching { Json.parse(if (raw.startsWith("{")) raw.encodeToByteArray() else java.util.Base64.getMimeDecoder().decode(raw)) }.getOrNull() ?: other("Spotify's artist page changed")
        val a = json["entities"]["items"]["spotify:artist:$id"]
        if (a.isNull) other("no artist on that page")
        fun items(v: Json) = v["items"].list
        val d = a["discography"]
        val popular = items(d["topTracks"]).map { it["track"] }.mapNotNull { t ->
            Track(title = t["name"].str ?: "", artist = items(t["artists"]).mapNotNull { it["profile"]["name"].str }.joinToString(", "), album = t["albumOfTrack"]["name"].str ?: "",
                spotifyId = idOf(t["uri"]) ?: return@mapNotNull null, explicit = t["contentRating"]["label"].str == "EXPLICIT", image = picture(t["albumOfTrack"]["coverArt"]["sources"]))
        }
        fun first(v: Json) = items(v).map { it["releases"]["items"][0] }
        val releases = (listOf(d["latest"]) + items(d["popularReleasesAlbums"]) + first(d["albums"]) + first(d["singles"])).mapNotNull { r ->
            Release(idOf(r["uri"]) ?: return@mapNotNull null, r["name"].str ?: "", r["type"].str ?: "", r["date"]["year"].int ?: 0, picture(r["coverArt"]["sources"]))
        }.distinctBy { it.id }
        // The widget has the top ten (the page only five) and their lengths; the page has their covers.
        val all = runCatching { Links.embed("artist", id)["trackList"].list }.getOrDefault(emptyList())
        val top = if (all.isEmpty()) popular else all.mapNotNull { t ->
            val song = idOf(t["uri"]) ?: return@mapNotNull null
            val p = popular.firstOrNull { it.spotifyId == song } ?: Track(spotifyId = song)
            p.copy(title = t["title"].str ?: p.title, artist = t["subtitle"].str?.replace('\u00a0', ' ') ?: p.artist, duration = (t["duration"].num ?: 0.0) / 1000, explicit = t["isExplicit"].bool ?: p.explicit)
        }
        return ArtistPage(id, a["profile"]["name"].str ?: "", picture(a["visuals"]["avatarImage"]["sources"]), a["stats"]["monthlyListeners"].long ?: 0, top,
            items(a["relatedContent"]["relatedArtists"]).mapNotNull { ArtistRef(idOf(it["uri"]) ?: return@mapNotNull null, it["profile"]["name"].str ?: "", picture(it["visuals"]["avatarImage"]["sources"])) }, releases, Store.now())
    }

    private fun picture(sources: Json): String? {
        val all = sources.list.mapNotNull { (it["width"].int ?: 0) to (it["url"].str ?: return@mapNotNull null) }.sortedBy { it.first }
        return (all.firstOrNull { it.first in 250..400 } ?: all.lastOrNull())?.second
    }
    private fun idOf(uri: Json) = uri.str?.substringAfterLast(':')
}

// ---------------------------------------------------------------- helpers

/** Dice that fall the same way for the same seed. */
class Dice(private var s: Long) {
    fun next(): Double {
        s += -0x61c8864680b583ebL
        var z = s
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return ((z xor (z ushr 31)) ushr 11).toDouble() / (1L shl 53)
    }
    fun jitter() = 0.85 + next() * 0.3
}

/** Who's on a song, one by one. (Spotify only has commas between them: an "&" there is part of a name.) */
internal fun people(s: Track) = if (s.spotifyId != null) names(s.artist, listOf(", ")) else s.everyone.map { it.name }
/** A song whatever its edition: "artist|title" without what's in brackets. */
internal fun titleKey(title: String, artist: String) = "${names(artist).firstOrNull() ?: ""}|${cleanTitle(title)}".lowercase()
private val Track.nameKey get() = titleKey(title, artist)

fun songOf(l: Listen): Track {
    val video = l.key.removePrefix("yt:").takeIf { it != l.key }
    return Track(title = l.title, artist = l.artist, album = if (video != null) "YouTube" else "", image = l.image, spotifyId = l.spotifyId, localPath = l.key.removePrefix("file:").takeIf { it != l.key }, youtubeId = video)
}

private fun namesIn(songs: List<Track>) = songs.map { it.primaryArtist }.distinctBy { it.lowercase() }.take(3).joinToString(", ")

/** Never two songs by the same artist in a row, when that can be avoided. */
fun spread(songs: List<Track>): List<Track> {
    val left = songs.toMutableList()
    val out = ArrayList<Track>(left.size)
    while (left.isNotEmpty()) {
        val last = out.lastOrNull()?.primaryArtist?.lowercase()
        out += left.removeAt(left.indexOfFirst { it.primaryArtist.lowercase() != last }.coerceAtLeast(0))
    }
    return out
}

/** Songs you know and new ones in turn, so that `share` of them are new from start to finish. */
private fun blend(known: List<Track>, fresh: List<Track>, share: Double): List<Track> {
    var i = 0
    var j = 0
    val seen = HashSet<String>()
    val out = ArrayList<Track>()
    while (true) {
        val (left, right) = (i < known.size && share < 1) to (j < fresh.size && share > 0)
        if (!left && !right) return out
        val next = if (right && (!left || j + 1 <= share * (i + j + 1) + 1e-9)) fresh[j++] else known[i++]
        if (seen.add(next.nameKey)) out += next
    }
}

private fun notTooMany(songs: List<Track>, most: Int): List<Track> {
    val count = HashMap<String, Int>()
    return songs.filter { count.merge(it.primaryArtist.lowercase(), 1, Int::plus)!! <= most }
}

fun daysSince(iso: String): Double = runCatching { (System.currentTimeMillis() - Instant.parse(if (iso.endsWith("Z")) iso else iso + "Z").toEpochMilli()) / 86_400_000.0 }.getOrDefault(9999.0).coerceAtLeast(0.0)

/** An artist's name as the letters on a mix's cover: long names on two lines, broken near the middle. */
private fun coverLines(artist: String): String {
    val name = artist.uppercase().replace("|", "")
    if (name.length <= 7) return name
    val at = name.indices.filter { name[it] == ' ' }.minByOrNull { Math.abs(it - name.length / 2) } ?: return name
    return name.substring(0, at) + "\n" + name.substring(at + 1)
}

private class Scored(val name: String, var points: Double = 0.0)

private class Known {
    val artists = HashMap<String, Scored>()
    val tracks = HashMap<String, Double>()
    val info = LinkedHashMap<String, Track>()
    val artistNames = HashSet<String>()
    val keys = HashSet<String>()
    val titles = HashSet<String>()

    fun credit(who: List<String>, weight: Double) {
        // The main artist gets full credit, featured ones half; a skip only counts against the main one.
        who.forEachIndexed { i, a -> artists.getOrPut(a.lowercase()) { Scored(a) }.points += if (i == 0) weight else weight.coerceAtLeast(0.0) * 0.5 }
    }
    fun know(s: Track) {
        titles += s.nameKey
        people(s).forEach { artistNames += it.lowercase() }
        if (keys.add(s.key)) info[s.key] = s
    }
    fun isNew(t: Track) = t.key !in keys && t.nameKey !in titles
    /** Songs you know by these artists, the ones you play and like most first. */
    fun by(who: Set<String>, rules: Taste, dice: Dice, most: Int): List<Track> =
        info.entries.filter { (_, s) -> people(s).any { it.lowercase() in who } && rules.allows(s) }.map { (k, s) -> (tracks[k] ?: 0.0) + 0.2 to s }.filter { it.first > 0 }
            .map { it.first * dice.jitter() to it.second }.sortedByDescending { it.first }.take(most).map { it.second }
}

private fun learn(heard: List<Listen>, liked: List<Track>, library: List<Track>, rules: Taste): Known {
    val known = Known()
    val life = rules.by(rules.pace, 75.0, 6.0, 21.0)
    // How much of each artist is skipped: a skip counts that much against them. (Nearly nothing for the one you hear all day.)
    val shares = HashMap<String, IntArray>()
    fun main(l: Listen) = people(songOf(l)).firstOrNull()?.lowercase() ?: ""
    for (l in heard) shares.getOrPut(main(l)) { IntArray(2) }[if (l.fraction < 0.4 && l.seconds < 30) 0 else 1]++
    for (l in heard) {
        val signal = if (l.fraction >= 0.8) 1.0 else if (l.fraction >= 0.4) 0.5 else if (l.seconds < 30) -0.4 else 0.1
        if (if (signal > 0) rules.usePlays else rules.useSkips) {
            val w = signal * 0.5.pow(daysSince(l.at) / life)
            known.credit(people(songOf(l)), if (w < 0) w * 1.6 * (shares[main(l)]?.let { it[0].toDouble() / (it[0] + it[1]) } ?: 1.0) else w)
            known.tracks.merge(l.key, w, Double::plus)
        }
        known.know(songOf(l))
    }
    for (s in liked) {
        if (rules.useLiked) { known.credit(people(s), 1.5); known.tracks.merge(s.key, 1.5, Double::plus) }
        known.info.remove(s.key); known.keys.remove(s.key) // (the liked copy knows more about the song than a play does)
        known.know(s)
    }
    for (s in library) {
        if (rules.usePlaylists) known.credit(people(s), 0.1)
        known.know(s)
    }
    // Each song you turned down counts a little against its artist.
    for (a in Not.rules.songArtists) known.credit(listOf(a), -0.6)
    return known
}

// ---------------------------------------------------------------- putting it together

private class Builder(val heard: List<Listen>, val liked: List<Track>, val library: List<Track>, val rules: Taste, seed: Long, val quick: Boolean) {
    val known = learn(heard, liked, library, rules)
    val dice = Dice(seed)
    val size = rules.mixLength.coerceIn(10, 100)
    val artists = Artists()

    fun walk(seeds: List<ArtistRef>): Map<String, Double> {
        val weights = seeds.indices.map { 1 / sqrt(it + 1.0) }
        val total = weights.sum()
        val (stop, near) = rules.by(rules.reach, 0.62, 0.16, 0.35) to rules.by(rules.reach, 0.6, 0.1, 0.3)
        val boosted = HashMap<String, Double>()
        seeds.forEachIndexed { n, seed ->
            val visits = HashMap<String, Int>()
            var at = seed.id
            for (step in 0 until (6000 * weights[n] / total).toInt()) {
                var page = artists.pages[at]
                if (page == null || page.related.isEmpty() || dice.next() < stop) page = artists.pages[seed.id]
                if (page == null || page.related.isEmpty()) break
                // The most similar come first: likelier next steps.
                val all = page.related
                var r = dice.next() * all.indices.sumOf { 1 / (1 + near * it) }
                var next = all.last()
                for (i in all.indices) { r -= 1 / (1 + near * i); if (r <= 0) { next = all[i]; break } }
                visits.merge(next.id, 1, Int::plus)
                at = next.id
            }
            for ((id, n2) in visits) boosted.merge(id, sqrt(n2.toDouble()), Double::plus)
        }
        return boosted.mapValues { it.value * it.value }
    }

    fun mix(title: String, subtitle: String, about: String, cover: String, songs: List<Track>, image: String?) =
        Tile(TileKind.Mix, title, subtitle, image ?: songs.firstNotNullOfOrNull { it.image }, tracks = songs, description = about, coverText = cover)

    fun build(): Home {
        if (rules.byStyle) Styles.learn(known.artists.values.filter { it.points > 0 }.sortedByDescending { it.points }.take(60).map { it.name }, 60)
        for (a in known.artists.values) if (a.points > 0) a.points *= rules.weight(a.name)
        val home = Home(Store.today)
        if (known.artists.isEmpty()) return home

        // Your top artists: their ids come from one of your songs by each.
        val seeds = ArrayList<ArtistRef>()
        val favourites = known.artists.entries.filter { it.value.points > 0 }.sortedByDescending { it.value.points }.take(24)
        // (All at once, so the ones below only have to be looked at.)
        favourites.take(16).mapNotNull { (name, _) -> known.info.values.filter { it.spotifyId != null }.map { it to people(it).indexOfFirst { n -> n.lowercase() == name } }.filter { it.second >= 0 }.minByOrNull { it.second.coerceAtMost(1) }?.first?.spotifyId }
            .distinct().map { id -> homePool.submit { artists.credits(id) } }.forEach { runCatching { it.get() } }
        for ((name, _) in favourites) {
            if (seeds.size >= 12) break
            fun place(s: Track) = people(s).indexOfFirst { it.lowercase() == name }
            val songs = known.info.values.filter { place(it) >= 0 }
            val spotify = songs.filter { it.spotifyId != null }.minByOrNull { place(it).coerceAtMost(1) }?.spotifyId
            val found = spotify?.let { id -> artists.credits(id).firstOrNull { it.name.lowercase() == name } }
                ?: songs.firstNotNullOfOrNull { s -> s.everyone.firstOrNull { it.name.lowercase() == name && it.id?.startsWith("UC") == true } }?.let { ArtistRef(it.id!!, it.name, null) }
                ?: runCatching { Ytm.findArtist(name)?.takeIf { squash(it.title) == squash(name) }?.let { ArtistRef(it.id!!, it.title, it.image) } }.getOrNull()
            if (found != null && seeds.none { it.id == found.id }) seeds += found
        }
        artists.get(seeds.map { it.id }, true)
        seeds.retainAll { artists.pages.containsKey(it.id) }
        if (seeds.isEmpty()) throw Trouble.Down("no artist's page answered")

        // Walk "Fans also like", looking up the most promising unknown artists in between.
        // (Fewer on YouTube Music: that's where the songs come from too, and it shouldn't be asked too much.)
        val budget = if (quick) 0 else rules.by(rules.reach, 24.0, 60.0, 40.0).toInt().let { n -> if (seeds.all { it.id.startsWith("UC") }) n * 3 / 5 else n }
        var fetched = 0
        var scores = emptyMap<String, Double>()
        for (round in 0 until 3) {
            scores = walk(seeds)
            val ahead = scores.entries.filter { !artists.pages.containsKey(it.key) }.sortedByDescending { it.value }.take((budget - fetched) / (3 - round)).map { it.key }
            if (ahead.isEmpty()) break
            fetched += ahead.size
            artists.get(ahead, false)
        }
        if (fetched > 0) scores = walk(seeds)
        val yours = seeds.mapNotNull { artists.pages[it.id] }
        if (rules.byStyle) Styles.learn(scores.entries.sortedByDescending { it.value }.mapNotNull { artists.pages[it.key]?.name }.take(70), 70)
        val near = scores.entries.filter { s -> seeds.none { it.id == s.key } }.mapNotNull { (id, p) ->
            val page = artists.pages[id]?.takeIf { it.name.lowercase() !in known.artistNames } ?: return@mapNotNull null
            val points = p * rules.fame(page.listeners) * rules.weight(page.name).pow(2)
            if (points > 0) points to page else null
        }.sortedByDescending { it.first }

        // ---- Your Mixes: a discovery mix, then Daily Mixes around your top artists
        val best = near.firstOrNull()?.first ?: 1.0
        val finds = near.take(maxOf(size * 2 / rules.perNewArtist, 40)).flatMap { (score, page) ->
            page.top.filter(known::isNew).mapIndexed { rank, t -> rules.popularity(rank) to t }.filter { rules.allows(it.second) }.sortedByDescending { it.first }.take(rules.perNewArtist)
                .map { (likely, s) -> score / best * likely * dice.jitter() to s }
        }
        val discover = spread(finds.sortedByDescending { it.first }.map { it.second }.distinctBy { it.nameKey }.take(size))
        val mixes = ArrayList<Tile>()
        if (discover.isNotEmpty()) mixes += mix("Discover Mix", tf("New to you: {0}", namesIn(discover)),
            t("Songs you haven't played by artists that fans of your favourites listen to. New picks every day."), "DISCOVER", discover, null)
        // Artists that list each other as similar share a mix.
        val groups = ArrayList<MutableList<ArtistPage>>()
        for (p in yours) {
            fun like(a: ArtistPage, b: ArtistPage) = a.related.any { it.id == b.id }
            val g = groups.firstOrNull { g -> g.any { like(it, p) || like(p, it) } }
            if (g != null) g += p else if (groups.size < 5) groups += arrayListOf(p)
        }
        var number = 1
        for (group in groups) {
            val own = known.by(group.mapTo(HashSet()) { it.name.lowercase() }, rules, dice, size)
            // Their popular songs, then their closest neighbours'.
            val new = ArrayList<Pair<Double, Track>>()
            for (p in group) p.top.forEachIndexed { r, t -> new += rules.popularity(r) * 2 to t }
            for (p in group.flatMap { it.related.take(size / 5) }.distinctBy { it.id }.mapNotNull { artists.pages[it.id] }) {
                val close = 1 + ln(1 + (scores[p.id] ?: 0.0))
                new += p.top.mapIndexed { r, t -> rules.popularity(r) * close / 10 * rules.weight(p.name) to t }.sortedByDescending { it.first }.take(3)
            }
            val fresh = new.filter { known.isNew(it.second) }.map { it.first * dice.jitter() to it.second }.sortedByDescending { it.first }.map { it.second }.filter(rules::allows).take(size)
            val songs = notTooMany(blend(own, fresh, rules.share), rules.perArtist(size)).take(size)
            if (songs.size < 8) continue
            val featured = (group.map { it.name } + group.flatMap { it.related.take(2) }.map { it.name }).filter { rules.weight(it) > 0 }.distinctBy { it.lowercase() }.take(3)
            mixes += mix("Daily Mix $number", tf("{0} and more", featured.joinToString(", ")), tf("{0}, with songs you love and some you haven't heard yet.", group.joinToString(", ") { it.name }),
                "MIX|$number", spread(songs), group[0].image)
            number++
        }
        fun tiles(songs: List<Track>) = songs.mapIndexed { i, s -> Tile.of(s, songs, i) }
        val sections = ArrayList<Section>()
        fun row(title: String, subtitle: String, items: List<Tile>) { if (items.isNotEmpty()) sections += Section(title, subtitle, items) }

        // ---- More mixes: what you can't stop playing, what you haven't played in a while, one per top artist
        val own = (liked + library).associateBy { it.key }
        fun from(l: Listen) = own[l.key] ?: songOf(l)
        val recent = heard.filter { daysSince(it.at) <= 30 }
        val more = ArrayList<Tile>()
        if (rules.usePlays) {
            val repeat = recent.filter { it.fraction >= 0.5 || it.seconds >= 90 }.groupBy { it.key }.values.filter { it.size >= 2 }.sortedByDescending { it.size }.map { from(it[0]) }
                .filter(rules::allows).distinctBy { it.nameKey }.take(size)
            if (repeat.size >= 8) more += mix("On Repeat", namesIn(repeat), t("The songs you've played the most this past month, your number one first."), "ON\nREPEAT", repeat, null)
        }
        val lately = recent.mapTo(HashSet()) { titleKey(it.title, it.artist) }
        val old = if (rules.usePlays) heard.filter { it.fraction >= 0.8 && daysSince(it.at) > 30 }.map(::from) else emptyList()
        val rewind = notTooMany(((if (rules.useLiked) liked else emptyList()) + old).filter { it.nameKey !in lately && rules.allows(it) }.distinctBy { it.nameKey }.sortedBy { dice.next() }, rules.perArtist(size)).take(size)
        if (rewind.size >= 8) spread(rewind).let { more += mix("Rewind", namesIn(it), t("Songs you love that you haven't played in over a month."), "REWIND", it, null) }
        // A mix named after an artist has a little more that's new in it than a Daily Mix.
        val share = if (rules.share > 0 && rules.share < 1) minOf(rules.share + 0.15, 1.0) else rules.share
        for (page in yours.take(6)) {
            val mine = known.by(setOf(page.name.lowercase()), rules, dice, size).map { own[it.key] ?: it }
            val popular = page.top.filter { known.isNew(it) && rules.allows(it) }
            val similar = page.related.take(maxOf(size / 3, 8)).mapNotNull { artists.pages[it.id] }.flatMap { p ->
                p.top.mapIndexed { r, t -> r to t }.filter { known.isNew(it.second) }.map { (r, t) -> rules.popularity(r) * dice.jitter() * rules.weight(p.name) to t }.filter { it.first > 0 && rules.allows(it.second) }
                    .sortedByDescending { it.first }.take(2)
            }.sortedByDescending { it.first }.map { it.second }
            // Two of theirs, then three like them, and so on.
            val (a, b) = popular.iterator() to similar.iterator()
            val new = ArrayList<Track>()
            while (a.hasNext() || b.hasNext()) {
                repeat(2) { if (a.hasNext()) new += a.next() }
                repeat(3) { if (b.hasNext()) new += b.next() }
            }
            val songs = blend(mine, new, share).take(size)
            if (songs.size < 8) continue
            val others = page.related.filter { rules.weight(it.name) > 0 }.take(2).joinToString(", ") { it.name }
            more += mix("${page.name} Mix", if (others.isEmpty()) t("Their songs, and some like them") else tf("With {0} and more", others),
                tf("{0}: the songs you know, the ones you might not, and artists their fans listen to.", page.name), coverLines(page.name), spread(songs), page.image)
        }

        // Every mix gets its cover: its own picture first, a song's when another mix already has that one.
        val shown = HashSet<String>()
        fun covered(group: List<Tile>): List<Tile> {
            val used = ArrayList<Double>()
            return group.map { m ->
                val found = (listOfNotNull(m.image) + m.tracks.mapNotNull { it.image }).distinct().filter { it !in shown }.take(5).firstNotNullOfOrNull { u -> Covers.hueOf(u)?.let { u to it } }
                val hue = Covers.pickHue(found?.second, used)
                found?.let { shown += it.first }
                m.copy(image = "dots:${Math.round(hue)}|${found?.first ?: ""}")
            }
        }
        row("Your Mixes", "Built from what you play, new every day", covered(mixes))
        row("Songs you might like", "Based on the artists you listen to", tiles(discover.take(16)))
        row("More mixes for you", "Made by Yield around your favourites", covered(more))

        // ---- New releases from your artists (this year and last): albums before singles, two from each
        val year = LocalDate.now(ZoneOffset.UTC).year
        fun release(r: Release, by: String) = Tile(if (r.id.startsWith("MPRE")) TileKind.Album else TileKind.SpotAlbum, r.name,
            "${when (r.type) { "SINGLE" -> "Single"; "EP" -> "EP"; else -> "Album" }} · $by · ${r.year}", r.image, r.id, by = by)
        val seen = HashSet<String>()
        row("New releases for you", "From artists you listen to", yours.flatMapIndexed { rank, p ->
            p.releases.filter { it.year >= year - 1 && seen.add(it.id) }.sortedWith(compareBy({ -it.year }, { it.type == "SINGLE" })).take(2).map { Triple(-it.year, rank, release(it, p.name)) }
        }.sortedWith(compareBy({ it.first }, { it.second })).take(16).map { it.third })
        fun face(p: ArtistPage, sub: String) = Tile(if (p.id.startsWith("UC")) TileKind.Artist else TileKind.SpotArtist, p.name, sub, p.image, p.id)
        row("Your top artists", "", yours.map { face(it, t("Artist")) })
        row("Artists you might like", "Fans of your favourites listen to them", near.take(20).map { (_, p) ->
            face(p, yours.firstOrNull { s -> s.related.any { it.id == p.id } }?.let { tf("Fans of {0} like them", it.name) } ?: t("Suggested for you"))
        })
        row("Recently played", "", tiles(heard.filter { it.seconds >= 20 }.distinctBy { it.key }.take(20).map(::from)))
        artists.save()

        return home.copy(
            // Tiles you turned down stay off Home (what you played recently is history, so it stays).
            sections = sections.map { s -> if (s.title == "Recently played") s else s.copy(items = s.items.filter { !Not.rules.tile(it) }) }.filter { it.items.isNotEmpty() },
            fresh = near.take(50).mapNotNull { (_, p) -> p.releases.filter { it.year == year }.minByOrNull { when (it.type) { "ALBUM" -> 0; "EP" -> 1; else -> 2 } }?.let { release(it, p.name) } }.filter { !Not.rules.tile(it) }.take(24),
            similar = near.take(80).map { it.second.name },
        )
    }
}
