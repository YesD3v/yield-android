// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Cache
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Offline
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Songs whose files come from another app: copied under Yield's own names, and only if they're whole. */
class OfflineTest {
    @get:Rule val folder = TemporaryFolder()
    private val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(5000) { it.toByte() }
    private val m4a = byteArrayOf(0, 0, 0, 24) + "ftypdash".encodeToByteArray() + ByteArray(3000) { (it * 3).toByte() }
    private fun song(title: String, id: String?, artist: String = "Kanye West, Dwele") = Track(title, artist, "Graduation", 200.0, youtubeId = id)
    private val dir get() = File(Store.data, "Offline")

    @Before fun open() { Store.open(folder.newFolder("data"), folder.newFolder("local")); for (s in Offline.songs()) Offline.remove(s.key) }

    @Test fun filesGetTheirOwnNames() {
        val (a, b) = song("Flashing Lights", "aaaaaaaaaaa") to song("Stronger", "bbbbbbbbbbb")
        Offline.take(a, webm.size.toLong(), 2_000_000L) { webm.inputStream() }
        Offline.take(b, 0, 1_000_000L) { m4a.inputStream() }
        assertEquals(setOf("aaaaaaaaaaa.webm", "bbbbbbbbbbb.m4a"), dir.list()!!.toSet()) // (and nothing half done is left)
        assertArrayEquals(webm, File(Offline.find(a.key)!!).readBytes())
        assertEquals(listOf("Flashing Lights", "Stronger"), Offline.songs().map { it.title }) // the newest first, as they were
        Store.settle()
        assertEquals("bbbbbbbbbbb.m4a", Store.load("downloads.json")[b.key]["file"].str)
    }

    @Test fun whatIsNotWholeStaysAway() {
        fun fails(t: Track, size: Long, bytes: ByteArray) = try { Offline.take(t, size, 0) { bytes.inputStream() }; false } catch (_: IOException) { true }
        assertTrue(fails(song("Cut short", "ccccccccccc"), webm.size + 1L, webm))
        assertTrue(fails(song("A web page", "ddddddddddd"), 0, "<html>no</html>".encodeToByteArray()))
        assertTrue(fails(song("Empty", "eeeeeeeeeee"), 0, ByteArray(0)))
        assertTrue(fails(song("No number", null), 0, webm))
        assertEquals(0, Offline.count)
        assertEquals(0, dir.list()?.size ?: 0)
    }

    /** An imported playlist is read again from where it's from, and its songs have that service's numbers then. */
    @Test fun theSameSongsUnderOtherNamesStayDownloaded() {
        val (a, b) = song("Flashing Lights", "aaaaaaaaaaa") to song("Empire State Of Mind (feat. Alicia Keys)", "bbbbbbbbbbb", "JAY-Z & Alicia Keys")
        for (s in listOf(a, b)) Offline.take(s, 0, 0) { webm.inputStream() }
        val now = listOf(Track("Flashing Lights", "Kanye West, Dwele", spotifyId = "one"), Track("Empire State Of Mind", "JAY-Z, Alicia Keys", spotifyId = "two"), Track("Stronger", "Kanye West", spotifyId = "three"))
        assertTrue(Offline.follow(listOf(a, b), now) { it == b.key }) // the second one is a liked song as well
        assertEquals(listOf(true, true, false), now.map { Offline.has(it.key) })
        assertEquals(listOf(false, true), listOf(a, b).map { Offline.has(it.key) })
        assertFalse(Offline.follow(listOf(a, b), now) { false })
        // Both names stand for one song: it's listed once, and is still there without its second name...
        assertEquals(listOf("Flashing Lights", "Empire State Of Mind (feat. Alicia Keys)"), Offline.songs().map { it.title }.sortedByDescending { it })
        assertEquals(2, Offline.count)
        Offline.remove(now[1].key)
        assertTrue(File(Offline.find(b.key)!!).exists())
        // ...but not the other way round.
        assertTrue(Offline.follow(listOf(b), now) { true })
        Offline.remove(b.key)
        assertNull(Offline.find(now[1].key))
        assertEquals(listOf("aaaaaaaaaaa.webm"), dir.list()!!.toList())
        // It's remembered like that.
        Store.settle()
        assertEquals(setOf(now[0].key), Store.load("downloads.json").map.keys)
    }

    @Test fun cacheTrimAndClearPruneNamesAndStaleParts() {
        val songsDir = File(Store.local, "songs").apply { mkdirs() }
        try {
            Cache.limit = 10_000L
            File(songsDir, "aaaaaaaaaaa.webm").apply { writeBytes(webm); setLastModified(1_000_000L) }
            File(songsDir, "bbbbbbbbbbb.webm").apply { writeBytes(webm); setLastModified(2_000_000L) }
            val stalePart = File(songsDir, "stale.webm.part").apply { writeBytes(byteArrayOf(1, 2)); setLastModified(System.currentTimeMillis() - 120_000L) }
            val freshPart = File(songsDir, "fresh.webm.part").apply { writeBytes(byteArrayOf(1, 2)); setLastModified(System.currentTimeMillis()) }
            Cache.remember("aaaaaaaaaaa", song("Flashing Lights", "aaaaaaaaaaa"))
            Cache.remember("bbbbbbbbbbb", song("Stronger", "bbbbbbbbbbb"))
            assertEquals(listOf("Stronger", "Flashing Lights"), Cache.songs().map { it.title })

            Cache.limit = webm.size.toLong()
            assertFalse(File(songsDir, "aaaaaaaaaaa.webm").exists())
            assertTrue(File(songsDir, "bbbbbbbbbbb.webm").exists())
            assertFalse(stalePart.exists())
            assertTrue(freshPart.exists())
            assertEquals(listOf("Stronger"), Cache.songs().map { it.title })
            Store.settle()
            assertEquals(setOf("bbbbbbbbbbb"), Store.load("cached-songs.json").map.keys)

            Cache.clear()
            assertTrue(songsDir.listFiles()?.isEmpty() ?: true)
            assertTrue(Cache.songs().isEmpty())
            Store.settle()
            assertTrue(Store.load("cached-songs.json").map.isEmpty())
        } finally {
            Cache.clear()
            Cache.limit = 0L
        }
    }

    @Test fun cacheTrimPrunesSavedNamesWhenUnloaded() {
        val songsDir = File(Store.local, "songs").apply { mkdirs() }
        try {
            Cache.limit = 10_000L
            File(songsDir, "aaaaaaaaaaa.webm").apply { writeBytes(webm); setLastModified(1_000_000L) }
            File(songsDir, "bbbbbbbbbbb.webm").apply { writeBytes(webm); setLastModified(2_000_000L) }
            Cache.remember("aaaaaaaaaaa", song("Flashing Lights", "aaaaaaaaaaa"))
            Cache.remember("bbbbbbbbbbb", song("Stronger", "bbbbbbbbbbb"))
            Store.settle()
            // Simulate cold start before Cache.names is lazily loaded.
            Cache::class.java.getDeclaredField("_names").apply { isAccessible = true }.set(Cache, null)
            Cache.limit = webm.size.toLong()
            Store.settle()
            assertEquals(setOf("bbbbbbbbbbb"), Store.load("cached-songs.json").map.keys)
        } finally {
            Cache.clear()
            Cache.limit = 0L
        }
    }

    @Test fun cacheSizeExcludesPartFiles() {
        val songsDir = File(Store.local, "songs").apply { mkdirs() }
        try {
            File(songsDir, "aaaaaaaaaaa.webm").writeBytes(webm)
            File(songsDir, "aaaaaaaaaaa.webm.part").writeBytes(ByteArray(1234))
            assertEquals(webm.size.toLong(), Cache.size())
        } finally {
            Cache.clear()
            Cache.limit = 0L
        }
    }
}
