// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Count
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Pace
import com.yesd3v.yieldmusic.data.Searches
import com.yesd3v.yieldmusic.data.Yt
import com.yesd3v.yieldmusic.data.Ytm
import com.yesd3v.yieldmusic.data.obj
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YouTube isn't asked for everything at once. */
class PaceTest {
    /** A playlist with 400 songs, the most that's checked by itself after an import. */
    @Test fun aLongListIsCheckedSlowly() {
        val p = Pace(Yt.SEARCHES, 90_000)
        val at = ArrayList<Long>()
        for (s in 0L until 3 * 3600) while (at.size < 400 && p.wait(s * 1000) == 0L) { p.asked(false, s * 1000); at += s }
        assertEquals("the first ones right away", Yt.SEARCHES, at.count { it == 0L })
        assertTrue("${at.count { it < 3600 }} in an hour", at.count { it < 3600 } <= Yt.SEARCHES + 40)
        assertTrue("it goes on", at.size > 100)
        // Two that waited for the same moment don't both go.
        val later = 3 * 3600_000L + 91_000
        assertEquals(listOf(0L, 90_000L), listOf(p.wait(later), p.wait(later)))
        // Refused: that's it for now, whatever there is still to check.
        p.asked(true, later)
        assertNull(p.wait(later + 1000))
        assertTrue(p.wait(later + 1_801_000) != null)
    }

    @Test fun whatWasAskedIsCounted() {
        val c = Count()
        for ((k, n, at) in listOf(Triple("search", 3, 0L), Triple("next", 5, 1_000_000L), Triple("get_transcript", 1, 2_000_000L))) repeat(n) { c.add(k, at) }
        assertEquals("9: 5 next, 3 search, 1 other", c.say(3_000_000))
        assertEquals("what's older than an hour doesn't count", 6, c.many(3_700_000))
    }

    @Test fun refusedSearchesRest() {
        val q = Searches()
        assertTrue(q.may(0) && q.may(0))
        q.said(true, 1000); q.said(true, 1000) // (both were on their way)
        assertTrue(!q.may(60_000) && q.may(62_000))
        q.said(true, 62_000)
        assertTrue("longer every time", !q.may(200_000))
        assertEquals(42_000, q.rests(200_000))
        q.said(true, 243_000)
        // Somebody taps on one song after the other for six minutes: only one search goes out.
        assertEquals(listOf(364_000L), (244_000L..600_000L step 4000).filter { n -> q.knock(Searches.TAP, n); q.may(n).also { if (it) q.said(true, n) } })
        // "Try again" is a wish of its own.
        q.knock(Searches.AGAIN, 400_000); assertTrue(!q.may(400_000))
        q.knock(Searches.AGAIN, 430_000); assertTrue(q.may(430_000))
        q.said(false, 431_000); assertTrue(q.may(432_000) && q.rests(432_000) == 0L)
    }

    @Test fun theWebsitesVersionIsTodays() {
        val day = java.time.LocalDate.of(2027, 1, 2)
        assertEquals("1.20270102.01.00", Ytm.version("WEB_REMIX", day)); assertEquals("2.20270102.00.00", Ytm.version("WEB", day))
    }

    /** A bit of everything: the best match stands on a card of its own, and what isn't an artist, an album or a playlist stays out. */
    @Test fun oneSearchFindsEverything() {
        fun nav(id: String, kind: String) = obj("browseEndpoint" to obj("browseId" to id, "browseEndpointContextSupportedConfigs" to obj("browseEndpointContextMusicConfig" to obj("pageType" to "MUSIC_PAGE_TYPE_$kind"))))
        fun words(vararg t: String) = obj("runs" to t.map { obj("text" to it) })
        fun row(title: String, about: String, id: String, kind: String) = obj("musicResponsiveListItemRenderer" to obj("flexColumns" to listOf(title, about).map { obj("musicResponsiveListItemFlexColumnRenderer" to obj("text" to words(it))) }, "navigationEndpoint" to nav(id, kind)))
        val v = obj("contents" to listOf(
            obj("musicCardShelfRenderer" to obj("title" to obj("runs" to listOf(obj("text" to "Paper Lanterns", "navigationEndpoint" to nav("UCone", "ARTIST")))), "subtitle" to words("Artist", " • ", "2M monthly audience"))),
            obj("musicShelfRenderer" to obj("contents" to listOf(
                row("Night Ferry", "Album • Paper Lanterns • 2024", "MPREb_1", "ALBUM"), row("Lantern songs", "Playlist • Somebody • 71 views", "VLPL1", "PLAYLIST"), row("Paper Lanterns", "Artist • 2M monthly audience", "UCone", "ARTIST"),
                row("Slow Harbor", "Artist • 9K subscribers", "UCtwo", "ARTIST"), row("Somebody", "Profile • @somebody", "UCthree", "USER_CHANNEL"), row("Lantern talk", "Podcast • Somebody", "MPSP1", "PODCAST_SHOW_DETAIL_PAGE"))))))
        assertEquals(listOf("Artist Paper Lanterns | 2M monthly audience", "Artist Slow Harbor | 9K subscribers", "Album Night Ferry | Album · Paper Lanterns · 2024", "Playlist Lantern songs | Somebody · 71 views"), Ytm.readAll(Json(v)).map { "${it.kind} ${it.title} | ${it.subtitle}" })
    }
}
