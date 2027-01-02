// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

/** One change, the way it's sent. Without a value the thing is gone. */
class Change(val k: String, val t: Long, val d: String, val v: Any?) {
    fun json() = if (v == null) obj("k" to k, "t" to t, "d" to d) else obj("k" to k, "t" to t, "d" to d, "v" to v)
    companion object { fun read(j: Json) = Change(j["k"].str ?: "", j["t"].long ?: 0, j["d"].str ?: "", j["v"].v) }
}

/**
 * What changed when, for devices that keep each other up to date. Everything there is has a name ("like/…", "look/Look"), and the last change of each is remembered: when it was, and on which device.
 * Whoever was away gets what came since. Of two changes to the same thing the later one counts, no matter which of them arrives first. The desktop's `ledger.rs` does the same.
 */
class Ledger(me: String = "", /** Another one as soon as this ledger began anew: then everybody gets all of it again. */ var epoch: String = "") {
    /** When (thousandths of a second since 1970), on which device (its place in `who`), the how manieth change that was here, and what it looked like (0: it's gone). `v`: this device can't use it, but the others can. */
    private class Stamp(var t: Long, var d: Int, var s: Long, var h: Long, var v: Any? = null)
    var seq = 0L
        private set
    private var clock = 0L
    private val who = arrayListOf(me)
    private val all = HashMap<String, Stamp>()

    /** (Never earlier than what's known already, even if this clock is behind.) */
    private fun tick(now: Long): Long { clock = maxOf(now, clock + 1); return clock }
    /** Settings are never gone, only different. */
    private fun stays(k: String) = k.startsWith("look/") || k.startsWith("taste/")

    /** Compares with how everything is now. `first`: it's all from before there was a ledger, and weighs this much against the other device's. Returns whether anything is different. */
    fun notice(now: List<Pair<String, Long>>, at: Long, first: Long? = null): Boolean {
        val before = seq
        val time = if (first == null && now.any { (k, h) -> all[k]?.h != h }) tick(at) else clock
        now.forEachIndexed { n, (k, h) ->
            val s = all[k]
            if (s != null && s.h == h) return@forEachIndexed
            // (It wasn't usable here, and now it is: nobody changed it.)
            if (s?.v != null) { s.h = h; s.v = null; return@forEachIndexed }
            all[k] = Stamp(if (first == null) time else if (k.startsWith("like/")) LONG_AGO + (now.size - n) else first, 0, ++seq, h)
        }
        val here = now.mapTo(HashSet()) { it.first }
        val gone = all.filter { (k, s) -> s.h != 0L && s.v == null && !stays(k) && k !in here }.keys.toList()
        if (gone.isNotEmpty()) { val t = tick(at); for (k in gone) all[k] = Stamp(t, 0, ++seq, 0) }
        return seq != before
    }

    /** Everything of these is from this moment, the way it is here. */
    fun touch(at: Long, keys: (String) -> Boolean) { val t = tick(at); for ((k, s) in all) if (keys(k)) { s.t = t; s.d = 0; s.s = ++seq } }
    /** The same for what has no time of its own yet: this device's look goes first when that's turned on here. */
    fun weigh(weight: Long, keys: (String) -> Boolean) { for ((k, s) in all) if (s.t < LONG_AGO && s.t < weight && keys(k)) { s.t = weight; s.d = 0; s.s = ++seq } }

    fun isNews(c: Change): Boolean { val s = all[c.k] ?: return true; return c.t > s.t || c.t == s.t && c.d > who[s.d] }

    /** It was taken over, and this is what it looks like here now (0: it's gone; null: it can't be used here). */
    fun take(c: Change, h: Long?) {
        if (c.d !in who) who += c.d
        clock = maxOf(clock, c.t)
        all[c.k] = Stamp(c.t, who.indexOf(c.d), ++seq, h ?: if (c.v != null) 1 else 0, if (h == null) c.v else null)
    }

    class News(val s: Long, val c: Change, val gone: Boolean)
    /** What came after the change with this number, oldest first. (The value is only in it if it's just passed on.) */
    fun since(n: Long, look: Boolean) = all.filter { (k, s) -> s.s > n && k.startsWith("look/") == look }.map { (k, s) -> News(s.s, Change(k, s.t, who[s.d], s.v), s.h == 0L) }.sortedBy { it.s }
    /** What came from others while this device couldn't use it yet: an older Yield passed it on, and now it knows what it is. */
    fun unused(kind: String) = all.filter { (k, s) -> s.v != null && k.startsWith(kind) }.keys.map { it.removePrefix(kind) }
    fun time(k: String) = all[k]?.t ?: 0

    fun json() = obj("epoch" to epoch, "seq" to seq, "clock" to clock, "who" to who.toList(), "all" to all.mapValues { (_, s) -> if (s.v == null) listOf(s.t, s.d, s.s, s.h) else listOf(s.t, s.d, s.s, s.h, s.v) })

    companion object {
        /** The things of before there was a ledger have times from here on: older than any real one. (Liked songs keep their order.) */
        const val LONG_AGO = 1_000_000L
        /** After this long, what's gone is forgotten. */
        private const val FORGET = 180 * 86_400_000L

        fun read(j: Json, now: Long) = Ledger(epoch = j["epoch"].str ?: "").apply {
            seq = j["seq"].long ?: 0; clock = j["clock"].long ?: 0
            j["who"].list.mapNotNull { it.str }.takeIf { it.isNotEmpty() }?.let { who.clear(); who += it }
            for ((k, v) in j["all"].map) Json(v).let { s -> all[k] = Stamp(s[0].long ?: 0, (s[1].int ?: 0).coerceIn(who.indices), s[2].long ?: 0, s[3].long ?: 0, s[4].v) }
            all.values.removeAll { it.h == 0L && it.t + FORGET < now }
        }
    }
}
