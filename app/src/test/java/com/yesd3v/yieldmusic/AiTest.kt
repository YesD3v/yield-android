// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Ai
import com.yesd3v.yieldmusic.data.Ai.Says
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Taste
import com.yesd3v.yieldmusic.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What counts as made with AI: only what YouTube says, and never what it didn't answer. */
class AiTest {
    private fun song(video: String, artist: String) = Track("A song", "Name of $artist", youtubeId = video, artistId = artist, albumId = "album of $artist")
    private val list = Json.parse(File("src/main/assets/ai-artists.json").readBytes())["artists"].list.mapNotNull { it.str }

    @Test fun whatYouTubeSays() {
        fun of(badges: String) = Json.parse("""{"currentVideoEndpoint": {"watchEndpoint": {"videoId": "RyVRsPHyXfw"}}, "playerOverlays": {"playerOverlayRenderer": $badges}}""")
        val ai = of("""{"subtitleBadges": [{"musicInlineBadgeRenderer": {"label": {"runs": [{"text": "AI"}]}}}]}""")
        assertEquals(true, Ai.read(ai, "RyVRsPHyXfw"))
        assertEquals(true, Ai.read(of("""{"subtitleBadges": [{"musicInlineBadgeRenderer": {"onTap": {"elementsCommand": {"showActionSheetCommand": {"sheetId": "ai_label"}}}, "label": {"runs": [{"text": "KI"}]}}}]}"""), "RyVRsPHyXfw"))
        assertEquals(false, Ai.read(of("{}"), "RyVRsPHyXfw"))
        assertEquals(false, Ai.read(of("""{"subtitleBadges": [{"musicInlineBadgeRenderer": {"label": {"runs": [{"text": "E"}]}}}]}"""), "RyVRsPHyXfw"))
        // Another song, or nothing: that's no answer, and never "not AI".
        assertNull(Ai.read(ai, "J7p4bzqLvCw"))
        assertNull(Ai.read(Json.parse("{}"), "RyVRsPHyXfw"))
    }

    @Test fun whoCounts() {
        val k = Ai.Known(own = { listOf("UClisted") })
        // The list only counts when it's wanted.
        assertNull(k.song(song("v0", "UClisted"), "v0"))
        k.wanted = true
        assertEquals(Says.List, k.song(song("v0", "UClisted"), "v0"))
        assertNull(k.song(song("v0", "UChuman"), "v0"))
        k.wanted = false
        assertNull(k.song(song("v0", "UClisted"), "v0"))
        // One or two songs with a label are only these songs. From three on it's the artist.
        listOf("a", "b", "c").forEachIndexed { n, v ->
            assertTrue(k.learn(song(v, "UCband"), v, true, 100))
            assertEquals(Says.YouTube, k.song(song(v, "UCband"), v))
            assertEquals(if (n == 2) Says.Others else null, k.song(song("z", "UCband").copy(albumId = "another"), "z"))
            // On the same album two are enough, but not for somebody else's song on it.
            assertEquals(if (n >= 1) Says.Others else null, k.song(song("z", "UCband"), "z"))
            assertNull(k.song(song("z", "UChuman").copy(albumId = "album of UCband"), "z"))
        }
        assertTrue(k.named("name of ucband") && !k.named("Somebody"))
        assertTrue(k.album("album of UCband", false) && !k.album("album of UChuman", true))
        // YouTube has no label for this one: then it isn't, and nothing is concluded for the others any more.
        assertFalse(k.learn(song("z", "UCband"), "z", false, 100))
        assertNull(k.song(song("z", "UCband"), "z"))
        assertNull(k.song(song("y", "UCband"), "y"))
        assertFalse(k.album("album of UCband", false))
        assertEquals(Says.YouTube, k.song(song("a", "UCband"), "a"))
        // A single has only one song.
        k.learn(song("s", "UCone"), "s", true, 100)
        assertTrue(!k.album("album of UCone", false) && k.album("album of UCone", true))
        // All of it is still known after a restart.
        val again = Ai.Known(Json.parse(Json.write(k.json())))
        assertEquals(3 to 1, again.songs("UCband"))
        assertEquals(Says.YouTube, again.song(song("a", "UCband"), "a"))
        assertFalse(again.asks("z", song("z", "UCband"), 100))
        // What somebody said isn't, isn't.
        again.fine += "UCband"
        assertNull(again.song(song("a", "UCband"), "a"))
        assertNull(Ai.Known(Json.parse(Json.write(again.json()))).song(song("a", "UCband"), "a"))
    }

    @Test fun whatIsAsked() {
        val k = Ai.Known()
        fun asks(v: String, artist: String, today: Int) = k.asks(v, song(v, artist), today)
        assertTrue(asks("v", "UCa", 100))
        k.learn(song("v", "UCa"), "v", false, 100)
        assertFalse(asks("v", "UCa", 100))
        assertTrue(asks("v", "UCa", 100 + Ai.AGAIN))
        // Asked again, it isn't counted twice. Three songs without a label: the others of that artist needn't be asked for.
        k.learn(song("v", "UCa"), "v", false, 130)
        assertEquals(0 to 1, k.songs("UCa"))
        for (v in listOf("w", "x")) k.learn(song(v, "UCa"), v, false, 130)
        assertTrue(!asks("y", "UCa", 130) && asks("y", "UCb", 130))
        // A song that doesn't know the artist's channel goes by the name.
        assertFalse(k.asks("y", song("y", "UCa").copy(artistId = null), 130))
        assertTrue(k.asks("y", song("y", "UCb").copy(artistId = null), 130))
        // Nor after five that all have it.
        for (n in 1..5) { assertTrue(asks("y", "UCb", 130)); k.learn(song("b$n", "UCb"), "b$n", true, 130) }
        assertFalse(asks("y", "UCb", 130))
    }

    @Test fun whatWasLookedForComesFirst() {
        val (k, line) = Ai.Known() to Ai.Line()
        fun put(v: String, artist: String, lookedFor: Boolean) { line.seen += v; line.waiting.add(0, Ai.Wait(v, song(v, artist), lookedFor)) }
        fun next() = line.next(k, 1000, 100)?.video
        put("own1", "UCa", false); put("own2", "UCa", false); put("own3", "UCb", false); put("found1", "UCc", true); put("found2", "UCc", true); put("found3", "UCd", true)
        // One of each artist at a time, what was looked for before the rest.
        assertEquals(listOf("found3", "found2", "own3", "own2", null), List(5) { next() })
        line.flying.clear()
        // An artist whose songs say enough isn't asked about any more.
        for (v in listOf("c1", "c2", "c3")) k.learn(song(v, "UCc"), v, false, 100)
        assertEquals("own1", next())
        assertTrue(line.waiting.isEmpty())
        // Your own songs never take all of it: there's room left for what's looked for.
        line.flying.clear()
        line.asked.clear(); repeat(Ai.OWN) { line.asked += 1000L to false }
        put("own4", "UCe", false); put("found4", "UCf", true)
        assertEquals("found4", next())
        assertTrue(next() == null && "own4" !in line.seen)
        line.asked.clear(); repeat(Ai.MOST) { line.asked += 1000L to true }
        put("found5", "UCg", true)
        assertTrue(next() == null && !line.open(true, 1000))
        assertEquals(30, line.wait(61_000))
        assertTrue(line.open(true, 31 * 60_000L) && line.wait(31 * 60_000L) == null)
    }

    /** The numbers are the desktop's, so a file from there is understood. */
    @Test fun theSameFileAsOnTheDesktop() {
        assertEquals("14695981039346656037", Ai.hash("").toULong().toString())
        assertEquals("12638187200555641996", Ai.hash("a").toULong().toString())
        val k = Ai.Known(Json.parse("""{"made":{"RyVRsPHyXfw":{"artist":"UCx","name":"X","album":null}},"not":{"12638187200555641996":20814},"none":{},"fine":[],"artists":[],"listed":0}"""))
        assertEquals(Says.YouTube, k.song(song("RyVRsPHyXfw", "UCx"), "RyVRsPHyXfw"))
        assertFalse(k.asks("a", song("a", "UCz"), 20815))
    }

    @Test fun theListIsRight() { assertTrue(list.size > 700 && list.all { it.length == 24 && it.startsWith("UC") }) }

    @Test fun settingsStay() {
        assertTrue(Taste.read(Json(null)).let { it.aiHide && it.aiTag && !it.aiList })
        val t = Taste(aiHide = false, aiTag = false, aiList = true)
        assertEquals(t, Taste.read(Json.parse(Json.write(t.json()))))
    }

    @Test fun madeStaysWhenNotNoneAndSeenAreBounded() {
        val k = Ai.Known()
        val labeled = song("aiVideo1", "UCai")
        assertTrue(k.learn(labeled, "aiVideo1", true, 100))
        for (i in 0 until 8_050) k.learn(Track("Song $i", "Artist $i", artistId = "UC$i", albumId = "AL$i"), "vid$i", false, 100 + (i % 10))
        assertTrue("aiVideo1" in k.made)
        assertEquals(Says.YouTube, k.song(labeled, "aiVideo1"))
        assertTrue(k.not.size <= 6000)
        assertTrue(k.none.size <= 8000)

        val line = Ai.Line()
        val active = "waitingVideo"
        line.see(active)
        line.waiting.add(Ai.Wait(active, song(active, "UCactive"), true))
        for (i in 0 until 2_100) line.see("seen$i")
        assertTrue(line.seen.size <= 2000)
        assertTrue(active in line.seen)
    }
}
