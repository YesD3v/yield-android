// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Link
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Lru
import com.yesd3v.yieldmusic.data.LyricsFinder
import com.yesd3v.yieldmusic.data.Net
import com.yesd3v.yieldmusic.data.Offline
import com.yesd3v.yieldmusic.data.Once
import com.yesd3v.yieldmusic.data.Signal
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.Way
import com.yesd3v.yieldmusic.data.Ways
import com.yesd3v.yieldmusic.play.Line
import com.yesd3v.yieldmusic.play.Stretch
import com.yesd3v.yieldmusic.play.downmix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

/** What an audit of December 2026 found: each of these went wrong before. */
class AuditTest {
    @get:Rule val folder = TemporaryFolder()

    /** S2: a link somebody cut off in the middle of a "%2F" crashed Yield. */
    @Test fun brokenLinksDoNoHarm() {
        assertEquals("%", Net.unescape("%"))
        assertEquals("a%2", Net.unescape("a%2"))
        assertEquals("a b", Net.unescape("a%20b"))
        for (l in listOf("https://music.youtube.com/watch?v=%", "https://music.apple.com/us/album/x/123?i=%zz", "https://music.amazon.com/albums/B0ABCDEFGH?trackAsin=%", "spotify:track:%", "https://"))
            Links.parse(l) // (nothing is thrown)
    }

    /** S7 and B11. */
    @Test fun onlyRealAddressesCount() {
        assertNull(Links.parse("https://evilspotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))
        assertNull(Links.parse("https://open.spotify.com/playlist/..%2F..%2Fme"))
        assertNull(Links.parse("https://notyoutube.com/watch?v=abcdefghijk"))
        assertTrue(Links.parse("https://open.spotify.com/intl-de/album/4LH4d3cOWNNsVw41Gqt2kv?si=x") is Link.Spotify)
        for (l in listOf("https://youtu.be/ila-hAUXR5U?si=abc", "https://www.youtube.com/watch?v=ila-hAUXR5U", "https://m.youtube.com/watch?v=ila-hAUXR5U&t=4", "https://www.youtube.com/shorts/ila-hAUXR5U", "https://music.youtube.com/watch?v=ila-hAUXR5U"))
            assertEquals(l, "ila-hAUXR5U", (Links.parse(l) as? Link.Video)?.id)
        assertTrue(Links.parse("https://www.youtube.com/playlist?list=PLabc_123") is Link.Playlist)
        assertNull(Links.parse("https://www.youtube.com/feed/subscriptions"))
    }

    /** B2: a backup brings the list of downloads to a new phone, but not the songs. */
    @Test fun whatIsntHereIsntDownloaded() {
        Store.open(folder.newFolder("data"), folder.newFolder("local"))
        for (s in Offline.songs()) Offline.remove(s.key)
        val here = Track("Flashing Lights", "Kanye West", "Graduation", 237.0, youtubeId = "aaaaaaaaaaa")
        val gone = Track("Empire State of Mind", "JAY-Z", "The Blueprint 3", 276.0, youtubeId = "bbbbbbbbbbb")
        Offline.take(here, 0, 1_000_000L) { (byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(100)).inputStream() }
        Offline.take(gone, 0, 2_000_000L) { (byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(100)).inputStream() }
        Store.settle()
        File(Offline.find(gone.key)!!).delete()
        Offline.open()
        assertTrue(Offline.has(here.key))
        assertFalse(Offline.has(gone.key))
        assertEquals(listOf("Empire State of Mind"), Offline.lost.map { it.title })
        Store.settle()
        assertEquals(1, Store.load("downloads.json").map.size)
        Offline.remove(here.key)
    }

    /** S3: every list holds the next one twice. Thirty of them would have been a billion parts. */
    @Test fun listsInListsAreTakenApartOnce() {
        val n = 30
        val lists = (0 until n).joinToString(",") { i ->
            val inside = if (i + 1 < n) """{"k":"Playlist","id":"my:${i + 1}"},{"k":"Playlist","id":"my:${i + 1}"}""" else """{"k":"Track","id":"x","x":0,"tr":[{"v":"aaaaaaaaaaa","t":"Stronger","a":"Kanye West"}]}"""
            """{"id":"my:$i","n":"List $i","e":[$inside]}"""
        }
        val since = System.nanoTime()
        val shelf = HandOver.read(Json.parse("""{"playlists":[$lists]}"""), "x")
        assertTrue("it took ${(System.nanoTime() - since) / 1_000_000} ms", System.nanoTime() - since < 3_000_000_000)
        assertEquals(n, shelf.playlists.size)
        assertTrue(shelf.playlists.all { p -> p.tracks.map { it.title } == listOf("Stronger") })
    }

    /** B12. */
    @Test fun aLineSungTwiceIsThereTwice() {
        val l = LyricsFinder.parseLrc("[00:01.00][00:21.00]Hum it back to me\n[00:11.00]Row until the morning\n")
        assertEquals(listOf(1.0 to "Hum it back to me", 11.0 to "Row until the morning", 21.0 to "Hum it back to me"), l.filter { !it.isBreak }.map { it.time to it.text })
    }

    /** B9: in the middle is where the voices are. */
    @Test fun surroundKeepsItsMiddle() {
        fun of(vararg v: Float) = downmix(v.size) { v[it] }
        val (l, r) = of(0f, 0f, 1f, 0f, 0f, 0f)
        assertTrue(l == r && l > 0.3f)
        assertTrue(of(1f, 0f, 0f, 0f, 0f, 0f).let { it.first > 0.5f && it.second == 0f })
        assertTrue(of(0f, 0f, 0f, 0f, 1f, 0f).let { it.first > 0.3f && it.second == 0f }) // behind, left
        assertTrue(of(0f, 0f, 0f, 1f).let { it.first == 0f && it.second > 0.3f })
    }

    /** B10: the last moment of a song at another speed. */
    @Test fun nothingIsMissingAtTheEnd() {
        for (speed in listOf(0.85, 1.25)) {
            val rate = 44100
            val s = Stretch(rate)
            val song = Line()
            for (i in 0 until rate * 2) { val v = sin(i * 0.05).toFloat(); song.push(v, v) }
            val out = FloatArray(4096)
            var n = 0
            while (true) { val k = s.read(out, out.size, speed, 1.0, song, true); n += k; if (k < out.size) break }
            val long = n / 2.0 / rate
            assertTrue("$speed: $long", abs(long - 2 / speed) < 0.02)
        }
    }

    /** A user's log on 2026-12-31: a weak Wi-Fi told of its signal every second, and each time counted as the internet being back. */
    @Test fun aWeakWifiDoesntFlicker() {
        var now = 1_000L
        val s = Signal { now }
        assertFalse(s.on)
        s.available(); s.can(true, false)
        assertTrue(s.on)
        assertTrue(s.news() != null)
        repeat(50) { now += 700; s.can(true, false); assertNull(s.news()) } // (said once)
        // Nothing answers: that's no internet, however often the signal changes.
        assertEquals(Signal.SHORT, s.letDown(false))
        assertFalse(s.on)
        repeat(15) { now += 900; s.can(true, false); assertFalse(s.on) }
        now += 2_000
        assertTrue(s.on) // it gets another try
        assertEquals(2 * Signal.SHORT, s.letDown(false))
        repeat(9) { now += Signal.LONG + 1; s.letDown(false) }
        assertTrue(s.letDown(false) <= Signal.LONG)
        // Something answers, or Android gets through: it's back at once.
        s.answered(); assertTrue(s.on)
        s.letDown(false); assertFalse(s.on); s.can(true, true); assertTrue(s.on)
        assertEquals(0L, s.letDown(true)); assertTrue(s.on) // (a server that's down isn't the internet)
        s.blocked(true); assertFalse(s.on); s.blocked(false); assertTrue(s.on)
        s.lost(); assertFalse(s.on)
    }

    /** Looks at real pages: only when asked to (YIELD_LIVE=1). */
    @Test fun artistsOpen() {
        org.junit.Assume.assumeTrue(System.getenv("YIELD_LIVE") == "1")
        for (name in listOf("Kankan", "Kodak Black", "4zz")) {
            val id = com.yesd3v.yieldmusic.data.Ytm.theArtist(name)?.id
            val p = com.yesd3v.yieldmusic.data.Ytm.artist(id!!)
            println("$name: $id, ${p.title}, ${p.subtitle}, ${p.songs.size} songs, ${p.sections.map { it.title to it.items.size }}")
            assertTrue(name, p.title.isNotEmpty() && (p.songs.isNotEmpty() || p.sections.isNotEmpty()))
            Thread.sleep(700)
        }
    }

    @Test fun proxiesAreReadTheWaysPeopleWriteThem() {
        assertEquals(Way(false, "127.0.0.1", 8080), Way.parse("127.0.0.1:8080"))
        assertEquals(Way(true, "127.0.0.1", 1080), Way.parse(" socks5://127.0.0.1:1080/ "))
        assertEquals(Way(false, "example.com", 3128, "me", "se:cr@t"), Way.parse("http://me:se%3Acr%40t@example.com:3128"))
        assertEquals(Way(false, "example.com", 3128, "me", "secret"), Way.parse("example.com:3128:me:secret"))
        for (no in listOf("", "example.com", "http://example.com", "ftp://example.com:21", "example.com:0", "example.com:99999", "a b:80", "://:1", "example.com:80:me")) assertNull(no, Way.parse(no))
        assertEquals("example.com:3128", "${Way.parse("http://me:secret@example.com:3128")}") // (no password in what's shown or logged)
        val only = Ways("own", Way(true, "127.0.0.1", 1080), true)
        fun goes(w: Ways, u: String) = w.select(java.net.URI(u)).single().type()
        assertEquals(java.net.Proxy.Type.SOCKS, goes(only, "https://rr3---sn-4g5e6nzz.googlevideo.com/x"))
        assertEquals(java.net.Proxy.Type.DIRECT, goes(only, "https://lrclib.net/api"))
        assertEquals(java.net.Proxy.Type.DIRECT, goes(only, "https://notyoutube.com/"))
        assertEquals(java.net.Proxy.Type.DIRECT, goes(Ways("none", Way(true, "127.0.0.1", 1080), false), "https://www.youtube.com/"))
    }

    /** A stand-in for a proxy answers for a name that isn't anywhere: it only works if the proxy is asked for it. */
    @Test fun requestsGoThroughTheProxy() {
        val l = java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val t = kotlin.concurrent.thread {
            repeat(2) { n ->
                l.accept().use { s ->
                    val r = s.getInputStream().bufferedReader()
                    val head = generateSequence { r.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    asked += head
                    s.getOutputStream().write((if (n == 0) "HTTP/1.1 407 Who are you\r\nProxy-Authenticate: Basic realm=\"x\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" else "HTTP/1.1 200 OK\r\nContent-Length: 7\r\nConnection: close\r\n\r\nthrough").encodeToByteArray())
                }
            }
        }
        try {
            Net.use("own", "http://me:secret@127.0.0.1:${l.localPort}", false)
            assertTrue(Net.proxied)
            assertEquals("through", Net.text("http://nowhere.invalid/x"))
            t.join(5000)
            assertTrue("$asked", asked.any { it.startsWith("GET http://nowhere.invalid/x") } && asked.any { it == "Proxy-Authorization: Basic bWU6c2VjcmV0" })
        } finally { Net.use("system", "", false); l.close() }
    }

    @Test fun losslessFilesTakeTheRightPlace() {
        val mine = Track("Flashing Lights (feat. Dwele)", "Kanye West", "Graduation", 237.5, localPath = "content://media/1")
        fun it(title: String, by: String, long: Double) = Track(title, by, "", long, youtubeId = "aaaaaaaaaaa")
        com.yesd3v.yieldmusic.data.Local.run {
            pretend(listOf(mine)); wanted = true
            try {
                assertEquals("content://media/1", better(it("Flashing Lights", "Kanye West, Dwele", 238.0)))
                assertNull(better(it("Flashing Lights (Live)", "Kanye West", 237.0)))
                assertNull(better(it("Flashing Lights", "Lil Wayne", 237.0)))
                assertNull(better(it("Flashing Lights", "Kanye West", 260.0)))
                assertEquals("FLAC", lossless(it("Flashing Lights", "Kanye West", 237.0)))
                wanted = false
                assertNull(better(it("Flashing Lights", "Kanye West", 238.0)))
            } finally { wanted = false; pretend(emptyList()) }
        }
    }

    @Test fun onceSweepsExpiredAndLruEvictsLeastRecentlyUsed() {
        var calls = 0
        val once = Once<String, Int>(40L)
        assertEquals(1, once.get("k") { ++calls })
        assertEquals(1, once.get("k") { ++calls })
        assertEquals(1, once.ready("k"))
        for (i in 0 until 35) once.get("p$i") { i }
        Thread.sleep(60)
        assertNull(once.ready("k"))
        assertEquals(2, once.get("k") { ++calls }) // triggers sweep too
        assertNull(once.ready("p0"))

        val lru = Lru<String, Int>(3)
        lru["a"] = 1; lru["b"] = 2; lru["c"] = 3
        assertEquals(1, lru["a"]) // bumps "a", leaving "b" eldest
        lru["d"] = 4
        assertNull(lru["b"])
        assertEquals(setOf("a", "c", "d"), lru.snapshot().keys)
        assertEquals(1, lru.putIfAbsent("a", 99))
        assertEquals(1, lru["a"])
        // Overwriting an existing key updates its value and bumps recency; "d" is now eldest.
        lru["c"] = 30
        lru["e"] = 5
        assertEquals(30, lru["c"])
        assertEquals(1, lru["a"])
        assertNull(lru["d"])
    }

    @Test fun onceRemovesFailedCallsSoRetryRuns() {
        var calls = 0
        val once = Once<String, Int>(5000L)
        assertTrue(runCatching { once.get("boom") { calls++; error("fail") } }.isFailure)
        assertNull(once.ready("boom"))
        assertEquals(42, once.get("boom") { calls++; 42 })
        assertEquals(2, calls)
    }
}
