// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Change
import com.yesd3v.yieldmusic.data.Habits
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Ledger
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Nearby
import com.yesd3v.yieldmusic.data.Seal
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.Wire
import com.yesd3v.yieldmusic.data.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Devices that keep each other alike: what changed when, how they find each other, and with the desktop. */
class SyncTest {
    private class One(name: String, vararg has: Pair<String, String>, weight: Long) {
        val has = sortedMapOf(*has)
        val ledger = Ledger(name, name).also { it.notice(now(), 0, weight) }
        fun now() = has.map { (k, v) -> k to (v.hashCode().toLong() or 1) }
        fun set(k: String, v: String?, at: Long) { if (v == null) has -= k else has[k] = v; ledger.notice(now(), at) }
        fun get(from: One, since: Long): Long {
            for (g in listOf(false, true)) for (n in from.ledger.since(since, g)) {
                val c = Change(n.c.k, n.c.t, n.c.d, if (n.gone) null else n.c.v ?: from.has[n.c.k])
                if (!ledger.isNews(c)) continue
                if (c.v == null) has -= c.k else has[c.k] = c.v as String
                ledger.take(c, has[c.k]?.let { it.hashCode().toLong() or 1 } ?: 0)
            }
            return from.ledger.seq
        }
    }

    @Test fun theLaterChangeCountsWhoeverWasAway() {
        val (a, b) = One("a", "look/Look" to "glass", "like/1" to "x", weight = 2) to One("b", "look/Look" to "halftone", "like/2" to "x", weight = 1)
        b.get(a, 0); a.get(b, 0)
        assertEquals(a.has, b.has)
        assertEquals("glass", a.has["look/Look"]) // (the one that asked has its look on both)
        val (sa, sb) = a.ledger.seq to b.ledger.seq
        val noon = 1_798_632_180_000
        b.set("look/Look", "halftone", noon - 1); a.set("look/Look", "halftone", noon); b.set("look/Look", "glass", noon + 7 * 3_600_000)
        a.set("like/1", null, noon); b.set("like/9", "x", noon)
        b.get(a, sa); a.get(b, sb)
        assertEquals(a.has, b.has)
        assertEquals(listOf("like/2", "like/9", "look/Look"), a.has.keys.toList())
        assertEquals("glass", a.has["look/Look"])
        val n = a.ledger.seq to b.ledger.seq
        a.get(b, sb); b.get(a, sa); a.ledger.notice(a.now(), noon * 2)
        assertEquals(n, a.ledger.seq to b.ledger.seq)
        // It comes back from its file the same.
        val back = Ledger.read(Json.parse(Json.write(a.ledger.json())), noon)
        assertFalse(back.notice(a.now(), noon * 2))
        assertEquals(a.ledger.time("like/9"), back.time("like/9"))
    }

    @Test fun whatCantBeUsedIsPassedOn() {
        val l = Ledger("phone", "p")
        l.take(Change("look/BarSize", 9_000_000, "pc", 120.0), null)
        assertFalse(l.notice(emptyList(), 99_000_000))
        assertEquals(120.0, l.since(0, true)[0].c.v)
        val back = Ledger.read(Json.parse(Json.write(l.json())), 0)
        assertEquals(120.0, (back.since(0, true)[0].c.v as Number).toDouble(), 0.0)
    }

    private fun here(port: Int, other: Int, from: String = "") = InetAddress.getByName("127.0.0.1").let { Nearby.Around(listOf(it to listOf(InetSocketAddress(it, other))), port, it, "yield-attach", from) }
    private fun <T> LinkedBlockingQueue<T>.next(secs: Long) = poll(secs, TimeUnit.SECONDS)

    @Test fun theyFindEachOtherAndComeBack() {
        val key = Seal.random(32)
        val (a, b) = LinkedBlockingQueue<Wire.Event>() to LinkedBlockingQueue<Wire.Event>()
        fun one(port: Int, other: Int, to: LinkedBlockingQueue<Wire.Event>, k: ByteArray = key) = Wire({ here(port, other) }, listOf(Wire.Peer(k, null, false)), port) { to += it }
        val x = one(48531, 48532, a)
        var y = one(48532, 48531, b)
        val name = (a.next(8) as Wire.Event.Up).pair
        assertEquals(Wire.nameOf(key), name)
        assertTrue(b.next(8) is Wire.Event.Up)
        Thread.sleep(300)
        val long = "x".repeat(300_000)
        for (n in 0 until 10) assertTrue(x.say(name, obj("n" to n, "long" to long)))
        for (n in 0 until 10) { var e = b.next(5); while (e !is Wire.Event.Said) { assertNotNull(e); e = b.next(5) }; assertEquals(n, e.j["n"].int) }
        y.stop()
        var e = a.next(5); while (e !is Wire.Event.Down) { assertNotNull(e); e = a.next(5) }
        y = one(48532, 48531, b)
        assertTrue(a.next(10) is Wire.Event.Up)
        x.stop(); y.stop()
        // Somebody with another key hears nothing.
        val c = LinkedBlockingQueue<Wire.Event>()
        val (p, q) = one(48533, 48534, c) to one(48534, 48533, c, Seal.random(32))
        assertEquals(null, c.next(3))
        p.stop(); q.stop()
    }

    @Test fun wireQuietPausesDiscoveryUntilWoken() {
        val lo = InetAddress.getByName("127.0.0.1")
        val sink = DatagramSocket(InetSocketAddress(lo, 0)).apply { soTimeout = 200 }
        val w = Wire({ here(48535, sink.localPort) }, listOf(Wire.Peer(Seal.random(32), null, false)), 48535) {}
        try {
            val buf = DatagramPacket(ByteArray(1500), 1500)
            // Initial discovery packet arrives.
            sink.receive(buf)
            w.quiet(true)
            Thread.sleep(100)
            while (true) { try { sink.receive(buf) } catch (_: SocketTimeoutException) { break } }
            sink.soTimeout = 450
            val timedOut = try { sink.receive(buf); false } catch (_: SocketTimeoutException) { true }
            assertTrue(timedOut)
            w.quiet(false)
            sink.soTimeout = 2000
            sink.receive(buf)
            assertTrue(String(buf.data, 0, buf.length).contains("yield-sync"))
        } finally {
            w.stop()
            sink.close()
        }
    }

    private fun at(days: Long) = java.time.Instant.now().minusSeconds(days * 86_400).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
    private fun heard(who: String, what: String, secs: Double, days: Long = 0) = Listen("$who|$what".lowercase(), null, what, who, null, at(days), secs / 200, secs)

    @Test fun skipsSayWhatSomebodyDoesntLike() {
        fun of(all: List<Listen>) = Habits.learn(all, emptyList(), emptyMap())
        fun song(who: String, what: String) = Track(what, who)
        val twice = of(listOf(heard("A", "One", 9.0), heard("B", "Two", 12.0), heard("A", "Other", 200.0, 1), heard("A", "One", 11.0, 2)))
        assertTrue(twice.out(song("A", "One (Live)"))); assertFalse(twice.out(song("B", "Two"))); assertFalse(twice.out(song("A", "Other")))
        assertFalse(of(listOf(heard("A", "One", 9.0, 60), heard("A", "One", 9.0, 61))).out(song("A", "One")))
        // One artist all day, and a few of their songs skipped.
        val ye = of((0 until 60).map { heard("Ye", "Song ${it % 20}", 200.0, it / 6L) }.flatMapIndexed { n, l -> if (n % 7 == 0) listOf(heard("Ye", "Skip ${n / 7 % 4}", 8.0), l) else listOf(l) })
        assertEquals(1.0, ye.artist("Ye"), 0.0); assertTrue(ye.out(song("Ye", "Skip 1"))); assertFalse(ye.out(song("Ye", "A new one")))
        // An artist whose songs are all skipped goes, and can come back.
        val no = (0 until 5).flatMap { listOf(heard("No", "Song $it", 15.0, 1), heard("Yes", "Good", 200.0, 1)) }
        assertTrue(of(no).out(song("No", "Never heard"))); assertEquals(1.0, of(no).artist("yes"), 0.0)
        assertEquals(1.0, Habits.learn(no, emptyList(), mapOf("no" to at(0))).artist("no"), 0.0)
    }

    /** The phone's side of it against the real desktop app: YIELD_DESKTOP=1, and that one runs on this PC (YIELD_NEARBY=48601,48602). */
    @Test fun withTheDesktop() {
        assumeTrue(System.getenv("YIELD_DESKTOP") != null)
        val asked = LinkedBlockingQueue<Nearby.Event>()
        val talk = Nearby.receive(here(48642, 48641, "phone"), Nearby.Who("the phone", "android")) { asked += it }
        var e = asked.next(30)
        while (e !is Nearby.Event.Got) { assertNotNull(e); if (e is Nearby.Event.Met) { println("asked: ${e.who} ${e.number}"); talk.answer(true) }; e = asked.next(30) }
        val j = Json.parse(e.package_)
        assertEquals(1, j["attach"].int)
        val key = Seal.bytes(j["key"].str!!)!!
        val all = LinkedBlockingQueue<Wire.Event>()
        val w = Wire({ here(48622, 48621) }, listOf(Wire.Peer(key, null, false)), 48622) { all += it }
        val name = Wire.nameOf(key)
        fun on(b: Boolean) = listOf(b, 2)
        val got = HashMap<String, Json>()
        var plays = 0
        var now: Json? = null
        val until = System.nanoTime() + 20_000_000_000
        var said = false
        while (System.nanoTime() < until) {
            when (val x = all.next(1)) {
                is Wire.Event.Up -> w.say(name, obj("hello" to obj("v" to 1, "id" to "the-phone", "name" to "the phone", "system" to "android", "epoch" to "e1", "have" to obj("epoch" to "", "library" to 0, "look" to 0),
                    "switch" to obj("library" to on(true), "remote" to on(true), "look" to on(true)), "now" to System.currentTimeMillis(), "heard" to emptyList<Long>())))
                is Wire.Event.Said -> {
                    x.j["changes"]["list"].list.forEach { c -> got[c["k"].str!!] = c["v"] }
                    plays += x.j["plays"].size
                    if (!x.j["now"].isNull) now = x.j["now"]
                }
                else -> {}
            }
            if (!said && plays > 0 && got.size > 100) {
                said = true
                val t = System.currentTimeMillis()
                val song = Track("From the phone", "Somebody", "An album", 100.0, youtubeId = "abcdefghijk")
                val first = got.keys.first { it.startsWith("like/") }
                w.say(name, obj("changes" to obj("group" to "library", "list" to listOf(Change("like/${song.key}", t, "the-phone", song.json()).json(), Change(first, t, "the-phone", null).json()), "upto" to 2)))
                w.say(name, obj("changes" to obj("group" to "look", "list" to listOf(Change("look/Look", t, "the-phone", "halftone").json(), Change("look/PhoneCover", t, "the-phone", 80.0).json()), "upto" to 2)))
                w.say(name, obj("plays" to listOf(heard("Somebody", "From the phone", 200.0).json())))
                w.say(name, obj("do" to "add", "songs" to listOf(song.json()), "next" to false))
                w.say(name, obj("do" to "volume", "to" to 0.25))
            }
        }
        println("got ${got.size} things: ${got.keys.groupingBy { it.substringBefore('/') }.eachCount()}; plays $plays; now ${now?.get("song")?.get("Title")?.str} volume ${now?.get("volume")?.num}, queue ${now?.get("queue")?.size}")
        assertTrue(said); assertTrue("like/" in got.keys.joinToString()); assertEquals("glass", got["look/Look"]?.str)
        assertEquals(0.25, now!!["volume"].num!!, 0.001); assertEquals("From the phone", now["queue"][0]["song"]["Title"].str)
        w.stop()
    }
}
