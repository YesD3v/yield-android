// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture

/** An album in the spotlight. */
@Immutable
data class Spot(val tile: Tile, val kind: String, val out: String, val style: String)

/** A list of what's hot. */
@Immutable
class Hot(val id: String, val name: String, val playlist: String, val style: String)

/**
 * Explore: an album you may like in the spotlight, what's hot with a list per type of music, and rows that go on sideways. The charts are
 * the same for everyone; what's put first goes by what you play.
 */
object Explore {
    /** An album on Apple Music's chart: what it's called, who made it, its cover and its date (days since 1970). */
    class ChartAlbum(val title: String, val artist: String, val kind: String, val style: String?, val released: Long?, val art: String?, val place: Int) {
        fun json() = obj("title" to title, "artist" to artist, "kind" to kind, "style" to style, "released" to released, "art" to art, "place" to place)
        fun tile(size: Int, date: Boolean): Tile {
            // ".../100x100bb.jpg" says how big.
            val image = art?.takeIf { '/' in it }?.let { "${it.substringBeforeLast('/')}/${size}x${size}bb.${it.substringAfterLast('.')}" }
            val d = released?.takeIf { date }?.let { LocalDate.ofEpochDay(it) }
            return Tile(TileKind.Named, title, if (d != null) "$artist · ${tf("{0} {1}", t(MONTHS[d.monthValue - 1].take(3)), d.dayOfMonth)}" else artist, image, by = artist)
        }
        companion object { fun read(j: Json) = ChartAlbum(j["title"].str ?: "", j["artist"].str ?: "", j["kind"].str ?: "Album", j["style"].str, j["released"].long, j["art"].str, j["place"].int ?: 0) }
    }

    /** What Explore was last made from, kept on disk so it's there at once the next time. */
    class Data(val built: Long, val country: String, val albums: List<ChartAlbum>, val artists: List<Tile>, val moods: List<Tile>) {
        fun json() = obj("built" to built, "country" to country, "albums" to albums.map { it.json() }, "artists" to artists.map { it.json() }, "moods" to moods.map { it.json() })
        val isEmpty get() = albums.isEmpty() && artists.isEmpty() && moods.isEmpty()
        companion object { fun read(j: Json) = Data(j["built"].long ?: 0, j["country"].str ?: "", j["albums"].list.map(ChartAlbum::read), j["artists"].list.map(Tile::read), j["moods"].list.map(Tile::read)) }
    }

    @Immutable
    class Shown(val spots: List<Spot> = emptyList(), val rows: List<Section> = emptyList(), val lists: List<Hot> = LISTS)

    val LISTS = listOf(
        Hot("hits", "Hits", "37i9dQZF1DXcBWIGoYBM5M", ""), Hot("new", "New this week", "37i9dQZF1DX4JAvHpjipBk", ""), Hot("hiphop", "Hip-hop", "37i9dQZF1DX0XUsuxWHRQd", "Hip-hop"),
        Hot("pop", "Pop", "37i9dQZF1DWUa8ZRTfalHk", "Pop"), Hot("rnb", "R&B", "37i9dQZF1DX4SBhb3fqCJd", "R&B and soul"), Hot("rock", "Rock", "37i9dQZF1DXcF6B6QPhFDv", "Rock"),
        Hot("alternative", "Alternative", "37i9dQZF1DX82GYcclJ3Ug", "Alternative"), Hot("dance", "Dance", "37i9dQZF1DX4dyzvuaRJ0n", "Dance"), Hot("latin", "Latin", "37i9dQZF1DX10zKzsJ2jva", "Latin"),
        Hot("country", "Country", "37i9dQZF1DX1lVhptIYRda", "Country"), Hot("afrobeats", "Afrobeats", "37i9dQZF1DWYkaDif7Ztbp", "Afrobeats"), Hot("kpop", "K-pop", "37i9dQZF1DX9tPFwDMOaN1", "K-pop"),
        Hot("metal", "Metal", "37i9dQZF1DWTcqUzwhNmKv", "Metal"), Hot("dancehall", "Dancehall", "37i9dQZF1DXan38dNVDdl4", "Reggae"), Hot("punjabi", "Punjabi", "37i9dQZF1DX5cZuAHLNjGz", "Indian"),
        Hot("global", "Global 50", "37i9dQZEVXbMDoHDwVN2tF", ""),
    )

    /** The countries Settings offers, besides the phone's own. */
    val COUNTRIES = listOf(
        "us" to "the United States", "gb" to "the United Kingdom", "ca" to "Canada", "au" to "Australia", "fr" to "France", "de" to "Germany", "es" to "Spain", "it" to "Italy", "nl" to "the Netherlands",
        "be" to "Belgium", "ch" to "Switzerland", "se" to "Sweden", "no" to "Norway", "dk" to "Denmark", "pl" to "Poland", "pt" to "Portugal", "br" to "Brazil", "mx" to "Mexico", "ar" to "Argentina",
        "co" to "Colombia", "jp" to "Japan", "kr" to "South Korea", "in" to "India", "ng" to "Nigeria", "za" to "South Africa", "tr" to "Türkiye",
    )
    fun country(chosen: String) = if (chosen.length == 2) chosen.lowercase() else java.util.Locale.getDefault().country.lowercase().ifEmpty { "us" }
    fun countryName(code: String) = COUNTRIES.firstOrNull { it.first == code }?.second ?: java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH).ifEmpty { code }

    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val NOISE = listOf("lullab", "white noise", "brown noise", "pink noise", "green noise", "rain sound", "sleep", "meditation", "relaxing", "study music", "calm baby", "sounds of nature")
    /** Played all night by people asleep, not listened to. */
    private fun isNoise(s: String) = s.lowercase().let { l -> NOISE.any { it in l } }

    /** The hundred most played albums in a country, the most played first. */
    private fun albums(country: String): List<ChartAlbum> {
        val out = ArrayList<ChartAlbum>()
        for (a in Net.json("https://rss.applemarketingtools.com/api/v2/$country/music/most-played/100/albums.json").at("/feed/results").list) {
            var title = a["name"].str?.trim() ?: continue
            val artist = a["artistName"].str?.trim() ?: continue
            if (title.isEmpty() || artist.isEmpty() || isNoise(title) || isNoise(artist)) continue
            val kind = if (title.endsWith(" - Single")) "Single" else if (title.endsWith(" - EP")) "EP" else "Album"
            title = title.removeSuffix(" - Single").removeSuffix(" - EP")
            out += ChartAlbum(title, artist, kind, a["genres"].list.filter { it["genreId"].str != "34" }.firstNotNullOfOrNull { g -> g["genreId"].str?.let(Styles::byNumber) ?: g["name"].str?.let(Styles::match) },
                a["releaseDate"].str?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() }, a["artworkUrl100"].str, out.size + 1)
        }
        return out
    }

    private fun came(released: Long?): String {
        val r = released ?: return ""
        val date = LocalDate.ofEpochDay(r)
        val n = Store.today - r
        return when {
            n < 0 -> t("Out soon"); n == 0L -> t("Out today"); n == 1L -> t("Out yesterday"); n < 14 -> tf("Out {0} days ago", n); n < 75 -> tf("Out {0} weeks ago", n / 7)
            date.year == LocalDate.now(ZoneOffset.UTC).year -> tf("Out in {0}", t(MONTHS[date.monthValue - 1]))
            else -> tf("From {0}", date.year)
        }
    }

    /** The charts of a country. What couldn't be had stays as it was in `old`. */
    fun fetch(country: String, old: Data?): Data {
        fun <T> soon(work: () -> List<T>) = CompletableFuture.supplyAsync { runCatching(work).getOrDefault(emptyList()) }
        val (a, b, c) = Triple(soon { albums(country) }, soon { Ytm.topArtists(country) }, soon { Ytm.moods() })
        val (albums, artists, moods) = Triple(a.get(), b.get(), c.get())
        val whole = albums.isNotEmpty() && artists.isNotEmpty() && moods.isNotEmpty()
        return Data(if (whole) Store.seconds else 0, country, albums.ifEmpty { if (old?.country == country) old.albums else emptyList() }, artists.ifEmpty { old?.artists ?: emptyList() }, moods.ifEmpty { old?.moods ?: emptyList() })
    }

    /** Puts it in order: how much of what's played is of which type of music, as far as the charts know the artists. */
    fun arrange(all: Data, heard: List<Listen>, home: Home): Shown {
        val not = Not.rules
        val albums = all.albums.filter { !not.style(it.style) && !not.tile(it.tile(100, false)) }
        val plays = HashMap<String, Double>()
        for (l in heard.take(600)) for (a in l.artist.split(',')) plays.merge(a.trim().lowercase(), l.fraction, Double::plus)
        fun by(s: String) = s.split(',', '&').map { it.trim().lowercase() }
        val shares = HashMap<String, Double>()
        for (a in albums) if (a.style != null) shares.merge(a.style, by(a.artist).sumOf { plays[it] ?: 0.0 }, Double::plus)
        val total = shares.values.sum().coerceAtLeast(0.001)
        shares.replaceAll { _, v -> v / total }
        val similar = home.similar.mapTo(HashSet()) { it.lowercase() }
        fun age(a: ChartAlbum) = a.released?.let { (Store.today - it).coerceAtLeast(0) } ?: 9999
        fun fit(a: ChartAlbum): Double {
            val who = by(a.artist)
            return 0.2 + 2.4 * (shares[a.style] ?: 0.0) + (if (who.any { it in plays }) 1.1 else if (who.any { it in similar }) 0.7 else 0.0) + 0.7 * (1 - a.place / 100.0) + (if (age(a) <= 14) 0.35 else if (age(a) <= 45) 0.15 else 0.0)
        }
        val best = albums.filter { it.kind != "Single" }.sortedByDescending(::fit)
        val recent = best.filter { age(it) <= 75 }
        val front = (if (recent.size >= 3) recent else best).take(6)
        val place = t(countryName(all.country))
        val rows = ArrayList<Section>()
        fun row(title: String, subtitle: String, items: List<Tile>, double: Boolean = false) { if (items.size >= 3) rows += Section(title, subtitle, items, double = double) }
        row("New albums", "Out lately, the ones that fit you first", recent.filter { a -> front.none { it.place == a.place } }.map { it.tile(300, true) })
        row("From artists like yours", "This year's releases by artists you don't play yet", home.fresh.filter { !not.tile(it) })
        row("Top albums", tf("Most played in {0} right now", place), albums.map { it.tile(300, false) })
        row("Top artists", tf("Most played in {0} right now", place), all.artists.filter { !not.tile(it) })
        row("Moods & genres", "", all.moods.filter { !not.tile(it) }, true)
        fun rank(h: Hot) = when { h.id == "hits" -> 0; h.id == "new" -> 1; h.style.isNotEmpty() -> 2; else -> 3 }
        return Shown(front.map { Spot(it.tile(600, false), t(it.kind), came(it.released), it.style?.let(::t) ?: "") }, rows, LISTS.sortedWith(compareBy({ rank(it) }, { -(shares[it.style] ?: 0.0) })))
    }
}
