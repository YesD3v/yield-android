// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import kotlin.math.pow

/**
 * What you skip, and what that says. A song skipped again and again isn't picked any more. An artist only counts less when most of their songs are skipped: whoever hears one artist all day and skips a
 * few songs still gets that artist. It's worked out from the history on this phone, and stays there. (The desktop's `habits.rs` does the same.)
 */
class Habits(private val songs: Map<String, Pair<String, String>> = emptyMap(), /** How much an artist is still picked: 1 is as usual, 0 not at all. */ private val artists: Map<String, Pair<Double, String>> = emptyMap()) {
    fun artist(name: String) = artists[name.lowercase()]?.first ?: 1.0

    /** Whether Yield leaves it out of what it picks. */
    fun out(s: Track): Boolean {
        if (songs.isEmpty() && artists.isEmpty()) return false
        val key = Not.titleKey(s.title, s.artist)
        if (key in songs) return true
        // (An artist who counts half: half of their songs, and always the same ones.)
        val left = artist(main(s.artist))
        return left < 1 && (key.hashCode() and 0x7FFFFFFF) % 100 >= left * 100
    }

    /** What's left out, for Settings: what it's allowed again by, its name, and whose song it is. */
    val list: List<Triple<String, String, String>> get() = songs.map { Triple(it.key, it.value.first, it.value.second) }.sortedBy { it.second.lowercase() } + artists.filter { it.value.first <= 0.3 }.map { Triple(it.key, it.value.second, "") }.sortedBy { it.second.lowercase() }

    fun more(than: Habits) = songs.keys.any { it !in than.songs } || artists.any { (k, v) -> v.first < than.artist(k) }

    companion object {
        @Volatile var now = Habits()
        /** After this many days a skip or a play counts half as much, so everything gets another chance some day. */
        private const val LIFE = 120.0
        /** From here on a song isn't picked. */
        private const val ENOUGH = 1.7
        private fun main(artist: String) = names(artist).firstOrNull()?.lowercase() ?: ""
        private fun signal(l: Listen) = if (l.fraction >= 0.8) 1.0 else if (l.fraction >= 0.4) 0.5 else if (l.seconds < 30) -1.0 else -0.35

        /** Looks for a certain song: one after the other, a few seconds each. That says little about the ones on the way. */
        private fun searching(heard: List<Listen>): Set<Int> {
            val out = HashSet<Int>()
            var from = 0
            for (n in 0..heard.size) { if (heard.getOrNull(n)?.let { it.seconds <= 6 && it.fraction < 0.4 } == true) continue; if (n - from >= 4) out += from until n; from = n + 1 }
            return out
        }

        private class Count(val title: String, val artist: String) { var skips = 0.0; var plays = 0.0 }

        /** `heard` has the newest first. `again`: what was allowed once more, and when; skips from before that are forgotten. */
        fun learn(heard: List<Listen>, liked: List<Track>, again: Map<String, String>): Habits {
            val songs = HashMap<String, Count>()
            val searching = searching(heard)
            heard.forEachIndexed { n, l ->
                val key = Not.titleKey(l.title, l.artist)
                fun forgiven(k: String) = again[k]?.let { it > l.at } == true
                val s = signal(l) * 0.5.pow(daysSince(l.at) / LIFE) * if (n in searching) 0.3 else 1.0
                val c = songs.getOrPut(key) { Count(l.title, l.artist) }
                if (s > 0) c.plays += s else if (!forgiven(key) && !forgiven(main(l.artist))) c.skips -= s
            }
            val loved = liked.mapTo(HashSet()) { Not.titleKey(it.title, it.artist) }
            class Sum(val name: String) { var skips = 0.0; var plays = 0.0; var n = 0 }
            val artists = HashMap<String, Sum>()
            for ((key, c) in songs) artists.getOrPut(main(c.artist)) { Sum(names(c.artist).firstOrNull() ?: "") }.apply {
                // (One song that's skipped ten times is still only one song.)
                skips += (c.skips - c.plays * 0.5).coerceIn(0.0, 1.0); plays += c.plays
                if (c.skips > 0.5 && c.skips > c.plays && key !in loved) n++
            }
            for (s in liked) artists[main(s.artist)]?.let { it.plays += 3 }
            return Habits(songs.filter { (k, c) -> c.skips - c.plays * 0.8 >= ENOUGH && k !in loved }.mapValues { it.value.title to it.value.artist },
                artists.filter { (k, a) -> a.n >= 3 && k.isNotEmpty() }.mapValues { (_, a) -> (1 - (a.skips / (a.skips + a.plays + 1) - 0.45) / 0.35).coerceIn(0.0, 1.0) to a.name }.filterValues { it.first < 1 })
        }
    }
}
