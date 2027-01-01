// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.people
import com.yesd3v.yieldmusic.data.titleKey
import org.junit.Assert.assertEquals
import org.junit.Test

/** Everybody on a song counts by themselves for Home, wherever the song is from. */
class NamesTest {
    private fun of(artist: String, spotify: Boolean) = people(Track(title = "", artist = artist, spotifyId = "1".takeIf { spotify })).joinToString("|")

    @Test fun everybodyOnASong() {
        assertEquals("Tyler, The Creator|Kali Uchis", of("Tyler, The Creator, Kali Uchis", true))
        assertEquals("Kruder & Dorfmeister|June", of("Kruder & Dorfmeister, June", true)) // (on Spotify that's one name)
        assertEquals("Kanye West|JAY-Z|Big Sean", of("Kanye West, JAY-Z & Big Sean", false))
    }

    @Test fun theSameSongFromBoth() =
        assertEquals(titleKey("Empire State Of Mind", "JAY-Z & Alicia Keys"), titleKey("Empire State Of Mind (feat. Alicia Keys)", "JAY-Z, Alicia Keys"))
}
