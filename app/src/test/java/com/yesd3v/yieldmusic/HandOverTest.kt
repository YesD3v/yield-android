// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A library as another app writes it: every kind of thing it can have in it. */
class HandOverTest {
    private fun song(id: String, title: String, artist: String, ms: Long = 200_000) = """{"v":"$id","t":"$title","a":"$artist","al":"An album","d":$ms,"i":"https://example.com/$id.jpg","e":true,"ai":"UCartist","ali":"MPREalbum"}"""
    private val library = """{
        "liked":[${song("aaaaaaaaaaa", "Flashing Lights", "Kanye West, Dwele", 237_000)},${song("bbbbbbbbbbb", "Kill Bill", "SZA")},${song("short", "Broken", "Nobody")}],
        "saved":[
            {"k":"Playlist","t":"Road trip","s":"Playlist • someone • 2 songs","id":"sp:playlist:37i9dQZF1DXcBWIGoYBM5M","p":null,"i":"https://example.com/p.jpg","c":null,"x":0,"tr":[${song("ccccccccccc", "One", "A")},${song("ddddddddddd", "Two", "B")}]},
            {"k":"Album","t":"Graduation","s":"Album • Kanye West • 2007","id":"sp:album:4SZko61aMnmgvNhfhgTuD3","tr":[${song("eeeeeeeeeee", "Stronger", "Kanye West")}]},
            {"k":"Album","t":"After Hours","s":"Album • The Weeknd • 2020","id":"MPREb_abc","tr":null},
            {"k":"Playlist","t":"Hits","s":"YouTube Music","id":"VLPLabc"},
            {"k":"Artist","t":"Daft Punk","s":"Artist","id":"UCdaft","i":"https://example.com/d.jpg"},
            {"k":"Radio","t":"A radio","s":"","id":"RDabc"}],
        "playlists":[{"id":"my:1234567890ab","n":"Late nights","c":1764600000000,"e":[
            {"k":"Track","t":"Two","x":1,"tr":[${song("ccccccccccc", "One", "A")},${song("ddddddddddd", "Two", "B")}]},
            {"k":"Album","t":"All of it","tr":[${song("eeeeeeeeeee", "Stronger", "Kanye West")},${song("ddddddddddd", "Two", "B")}]},
            {"k":"Artist","t":"Somebody","id":"UCx"}]}],
        "history":[{"t":${song("aaaaaaaaaaa", "Flashing Lights", "Kanye West, Dwele", 237_000)},"at":1766500000000,"ms":118500},{"t":${song("bbbbbbbbbbb", "Kill Bill", "SZA")},"at":1766400000000,"ms":400000}]}"""

    private val shelf = HandOver.read(Json.parse(library.encodeToByteArray()))

    @Test fun likedSongsComeInTheirOrder() {
        assertEquals(listOf("Flashing Lights", "Kill Bill"), shelf.liked.map { it.title }) // (what isn't a song that can be played stays away)
        val s = shelf.liked[0]
        assertEquals(listOf("aaaaaaaaaaa", "Kanye West", 237.0, true), listOf(s.youtubeId, s.primaryArtist, s.duration, s.explicit))
    }

    @Test fun savedListsKeepWhereTheyAreFrom() {
        assertEquals(listOf(Kind.Playlist, Kind.Album, Kind.MusicAlbum, Kind.MusicPlaylist), shelf.kept.map { it.first.kind })
        assertEquals(listOf("37i9dQZF1DXcBWIGoYBM5M", "4SZko61aMnmgvNhfhgTuD3", "MPREb_abc", "VLPLabc"), shelf.kept.map { it.first.id })
        assertEquals(listOf(2, 1, 0, 0), shelf.kept.map { it.second.size })
        assertEquals(listOf("Kanye West", "The Weeknd"), shelf.kept.subList(1, 3).map { it.first.owner })
        assertTrue(shelf.kept.zipWithNext().all { (a, b) -> a.first.added!! >= b.first.added!! }) // the newest first, as they were
        assertEquals(listOf("Daft Punk"), shelf.artists.map { it.name })
    }

    @Test fun playlistsBringTheirSongs() {
        val p = shelf.playlists.single()
        assertEquals("Late nights", p.name)
        assertEquals(listOf("Two", "Stronger"), p.tracks.map { it.title }) // one song out of a list, a whole album, and nothing twice
    }

    @Test fun whatWasPlayedCounts() {
        assertEquals(listOf(0.5, 1.0), shelf.heard.map { it.fraction })
        assertEquals("2025-12-23T14:26:40Z", shelf.heard[0].at)
        assertEquals(listOf("liked songs", "playlists", "saved albums and lists", "artists", "songs you've played"), shelf.parts.map { it.second })
    }

    @Test fun nothingInItIsNothing() {
        assertTrue(HandOver.read(Json.parse("{}".encodeToByteArray())).empty)
        assertTrue(HandOver.read(Json.parse("[1,2]".encodeToByteArray())).empty)
    }
}
