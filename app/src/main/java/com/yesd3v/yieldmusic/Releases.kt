// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.*
import java.time.LocalDate

/** Following artists: their pages on YouTube Music are looked at now and then, and what wasn't there before is news. */
@Stable
object Releases {
    /** `chosen`: you follow them; otherwise they're watched because you play them a lot. `seen`: what they had out already. */
    data class Followed(val id: String, val name: String, val image: String?, val chosen: Boolean, val seen: Set<String> = emptySet(), val checked: String = "") {
        fun json() = obj("Id" to id, "Name" to name, "ImageUrl" to image, "IsChosen" to chosen, "Seen" to seen, "CheckedUtc" to checked)
    }
    data class Found(val id: String, val title: String, val kind: String, val artist: String, val artistId: String, val image: String?, val found: String) {
        fun json() = obj("Id" to id, "Title" to title, "Kind" to kind, "Artist" to artist, "ArtistId" to artistId, "ImageUrl" to image, "FoundUtc" to found)
    }

    var artists by mutableStateOf<List<Followed>>(emptyList())
        private set
    /** What came out lately, the latest first. */
    var found by mutableStateOf<List<Found>>(emptyList())
        private set
    var busy by mutableStateOf(false)
        private set
    private var checked = ""

    fun read(j: Json) = Followed(j["Id"].str ?: "", j["Name"].str ?: "", j["ImageUrl"].str, j["IsChosen"].bool ?: false, j["Seen"].list.mapNotNullTo(HashSet()) { s -> s.str }, j["CheckedUtc"].str ?: "")
    fun open() {
        val j = Store.load("releases.json")
        artists = j["Artists"].list.map(::read)
        found = j["Found"].list.map { Found(it["Id"].str ?: "", it["Title"].str ?: "", it["Kind"].str ?: "Album", it["Artist"].str ?: "", it["ArtistId"].str ?: "", it["ImageUrl"].str, it["FoundUtc"].str ?: "") }
        checked = j["CheckedUtc"].str ?: ""
    }
    private fun save() = Store.save("releases.json") { obj("Artists" to artists.map { it.json() }, "Found" to found.map { it.json() }, "CheckedUtc" to checked) }

    /** What's new on an artist's page since the last look. The first look only remembers. */
    fun compare(a: Followed, sections: List<Section>, now: String): Pair<Followed, List<Found>> {
        val day = runCatching { LocalDate.parse(now.take(10)) }.getOrDefault(LocalDate.now())
        val seen = HashSet(a.seen)
        val out = ArrayList<Found>()
        for (i in sections.filter { "Album" in it.title || "Single" in it.title }.flatMap { it.items }) {
            val id = i.id?.takeIf { i.kind == TileKind.Album } ?: continue
            val title = "t:${squash(i.title)}"
            val known = id in seen || title in seen
            seen += id; seen += title
            // An old record that's only new to the page isn't news.
            val lately = "${day.year}" in i.subtitle || day.monthValue <= 2 && "${day.year - 1}" in i.subtitle
            if (known || a.seen.isEmpty() || !lately) continue
            out += Found(id, i.title, if ("Single" in i.subtitle) "Single" else if ("EP" in i.subtitle) "EP" else "Album", a.name, a.id, i.image, now)
        }
        return a.copy(seen = seen, checked = now) to out
    }

    fun tile(f: Found) = Tile(TileKind.Album, f.title, "${f.artist} · ${t(f.kind)}", f.image, f.id, by = f.artist)
    fun follows(id: String?) = artists.any { it.id == id && it.chosen }

    /** The bell on an artist's page. */
    fun toggle(o: Open) {
        val page = o.page?.takeIf { it.isArtist } ?: return
        val id = page.collection?.id ?: return
        if (follows(id)) {
            artists = artists.filter { it.id != id }
            Yield.tell(tf("You won’t hear about {0}’s new music any more", page.title))
        } else {
            val a = artists.firstOrNull { it.id == id }?.copy(chosen = true) ?: Followed(id, page.title, page.image, true)
            // What's out already is remembered right away: the next thing is new.
            artists = listOf(compare(a, page.sections, Store.now()).first) + artists.filter { it.id != id }
            Yield.change { copy(newMusic = true) }
            Yield.done(tf("You’ll hear when {0} has something new", page.title))
        }
        save()
    }
    fun bring(new: List<Followed>) { artists = artists + new.filter { n -> artists.none { it.id == n.id } }; save() }
    fun put(all: List<Followed>) { artists = all; save() }
    fun unfollow(id: String) { artists = artists.filter { it.id != id }; save() }

    /** Every few hours. */
    fun watch() { if (Yield.inFront && Yield.set.newMusic && !Yield.cutOff && daysSince(checked) > 8.0 / 24) check(false) }

    fun check(asked: Boolean) {
        if (busy) return
        busy = true
        val (was, heard, played) = Triple(artists, Yield.heard, Yield.set.newMusicFrom == "played")
        Yield.work({
            var all = was
            if (played) {
                // The artists you've played most in the last two months are watched as well, if that's wanted.
                val names = heard.filter { it.fraction > 0.4 && daysSince(it.at) < 60 }.mapNotNull { Not.split(it.artist).firstOrNull() }.groupingBy { it }.eachCount().filter { it.value >= 4 }.entries.sortedByDescending { it.value }.take(12).map { it.key }
                all = all.filter { a -> a.chosen || names.any { it.equals(a.name, true) } } + names.filter { n -> all.none { it.name.equals(n, true) } }.filter { Yt.mayLookAside() }.mapNotNull { n -> Ytm.findArtist(n)?.takeIf { it.title.equals(n, true) }?.let { Followed(it.id!!, it.title, it.image, false) } }
            } else all = all.filter { it.chosen }
            val fresh = ArrayList<Found>()
            var failed = 0
            val now = all.sortedBy { it.checked }.map { a ->
                if (failed >= 3) a else try { compare(a, Ytm.releases(a.id), Store.now()).also { fresh += it.second; failed = 0; Thread.sleep(400) }.first } catch (_: Trouble) { failed++; a }
            }
            Triple(now, fresh, failed >= 3)
        }) { r ->
            busy = false
            val (now, fresh, down) = r.getOrNull() ?: return@work
            // (Someone may have been followed or let go of in the meantime.)
            artists = now.filter { a -> !a.chosen || artists.any { it.id == a.id } } + artists.filter { a -> a.chosen && now.none { it.id == a.id } }
            found = fresh + found.filter { f -> daysSince(f.found) < 120 && fresh.none { it.id == f.id } }
            if (!down) checked = Store.now()
            save()
            if (fresh.isNotEmpty()) {
                val who = fresh.map { it.artist }.distinct()
                val line = when { fresh.size == 1 -> tf("New from {0}: “{1}”", fresh[0].artist, fresh[0].title); who.size == 1 -> tf("{0} new releases from {1}", fresh.size, who[0]); who.size == 2 -> tf("New music from {0} and {1}", who[0], who[1]); else -> tf("New music from {0}, {1} and {2} more", who[0], who[1], who.size - 2) }
                Yield.offer(line) { Yield.go(if (fresh.size == 1) View.Album(fresh[0].id) else View.Releases) }
            } else if (asked) if (artists.isEmpty()) Yield.tell(t("Follow an artist first, with the bell on their page")) else if (down) Yield.fail(t("Couldn't look for new music")) else Yield.done(t("Nothing new since the last time"))
        }
    }

    /** Takes something out of the news. It stays known, so it doesn't come back. */
    fun ignore(id: String) {
        val was = found
        val gone = found.firstOrNull { it.id == id } ?: return
        found = found.filter { it.id != id }
        save()
        Yield.offer(tf("“{0}” won't be shown here. Tap to undo", gone.title)) { found = was; save() }
    }

    /** Home's row of what came out in the last month. */
    val row: Section? get() = found.filter { daysSince(it.found) < 30 }.map(::tile).takeIf { it.isNotEmpty() }?.let { Section("New from artists you follow", "As it comes out", it) }
}
