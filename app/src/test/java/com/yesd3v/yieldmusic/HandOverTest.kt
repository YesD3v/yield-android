// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Kind
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Sound
import com.yesd3v.yieldmusic.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A library as another app writes it: every kind of thing it can have in it. */
class HandOverTest {
    @get:Rule val folder = TemporaryFolder()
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

    // What only some libraries have: playlists with whole lists in them, downloads, and how the app was set up.
    private val more = """{
        "liked":[${song("aaaaaaaaaaa", "Flashing Lights", "Kanye West, Dwele", 237_000)}],
        "saved":[{"k":"Playlist","t":"Hits","s":"Playlist • YouTube Music","id":"VLPLabc","i":"https://example.com/h.jpg","tr":[${song("bbbbbbbbbbb", "Kill Bill", "SZA")}]}],
        "playlists":[
            {"id":"my:outer","n":"Everything","c":1764600000000,"e":[
                {"k":"Track","t":"One","x":0,"tr":[${song("ccccccccccc", "One", "A")}]},
                {"k":"Album","t":"Graduation","s":"Album • Kanye West • 2007","id":"MPREb_x","i":"https://example.com/g.jpg"},
                {"k":"Playlist","t":"Inner","id":"my:inner"},
                {"k":"Radio","t":"One Radio","s":"A","id":"m:ccccccccccc:","tr":[${song("ddddddddddd", "Two", "B")}]},
                {"k":"Radio","t":"SZA Radio","id":"a:UCsza"},
                {"k":"Playlist","t":"Liked Songs","id":"liked"},
                {"k":"Artist","t":"Daft Punk","id":"UCdaft"},
                {"k":"Category","t":"Rock","id":"FEx"}]},
            {"id":"my:inner","n":"Inner","c":1764600000000,"e":[
                {"k":"Track","t":"Three","x":0,"tr":[${song("eeeeeeeeeee", "Three", "C")}]},
                {"k":"Playlist","t":"Everything","id":"my:outer"},
                {"k":"Playlist","t":"Downloads","id":"downloads"}]}],
        "downloads":[
            {"t":${song("fffffffffff", "Four", "D")},"u":"content://other.app/songs/fffffffffff.audio","n":4000000},
            {"t":${song("ggggggggggg", "Five", "E")},"u":"content://somebody.else/songs/ggggggggggg.audio","n":1},
            {"t":${song("hhhhhhhhhhh", "Six", "F")},"u":"file:///data/data/x","n":1}],
        "settings":{"look":"halftone","colorMode":"theme","color":"#ff7a6b","brightness":0.8,"eq":true,"gains":[6,4,0,0,-20]},
        "hiddenSongs":["aaaaaaaaaaa","kanyewest|flashinglights","ab|cdefghij"],
        "hiddenItems":["Artist:UCx","artist:somebody","Album:MPREb_y","Mix:abc","Playlist:VLPLz"]}"""
    private val full = HandOver.read(Json.parse(more.encodeToByteArray()), "other.app")

    @Test fun listsInAPlaylistKeepTheirPlace() {
        val p = full.playlists.first { it.id == "outer" }
        // What's known right away; the playlist that holds this one, and what can't be played, don't add anything.
        assertEquals(listOf("One", "Three", "Four", "Two", "Flashing Lights"), p.tracks.map { it.title })
        val parts = full.open.getValue("outer")
        assertEquals(listOf("One", "MPREb_x", "Three", "Four", "Two", "a:UCsza", "Flashing Lights", "UCdaft"), parts.map { it.list?.id ?: it.radio ?: it.artist ?: it.songs.single().title })
        assertEquals(listOf(Kind.MusicAlbum, "Kanye West"), parts[1].list!!.let { listOf(it.kind, it.owner) })
        // The other way round it's the same: each of the two holds the other one's songs, once.
        assertEquals(listOf("Three", "One", "Two", "Flashing Lights", "Four"), full.playlists.first { it.id == "inner" }.tracks.map { it.title })
    }

    @Test fun songsAddedToSomeoneElsesPlaylistStay() {
        val p = full.playlists.first { it.id == "VLPLabc" }
        assertEquals(listOf("Hits", "Kill Bill", "https://example.com/h.jpg"), listOf(p.name, p.tracks.single().title, p.coverUrl))
        assertEquals(listOf("VLPLabc", null), full.open.getValue("VLPLabc").map { it.list?.id }) // its own songs come first
        assertTrue(full.kept.isEmpty())
    }

    @Test fun filesOnlyComeFromWhereTheLibraryIs() {
        assertEquals(listOf("content://other.app/songs/fffffffffff.audio"), full.files.map { it.from })
        assertEquals(4_000_000L, full.files.single().size)
    }

    @Test fun settingsCountWhereNothingWasChanged() {
        val s = full.ways!!.on(Settings())
        assertEquals(listOf("halftone", "theme", "#FF7A6B", "coral", 80.0), listOf(s.look, s.lookColorMode, s.lookColor, s.themeId, s.backdropBrightness))
        assertEquals(true to listOf(6.0, 4.0, 0.0, 0.0, -12.0), s.sound.eqEnabled to s.sound.eqGains)
        // Whoever has set Yield up already keeps that.
        val mine = Settings(backdropBrightness = 30.0, sound = Sound(eqGains = listOf(1.0, 0.0, 0.0, 0.0, 0.0)))
        assertEquals(mine, full.ways!!.on(mine))
        // A color of one's own becomes a theme of one's own.
        val own = HandOver.Ways("halftone", "#123456", 50.0, false, List(5) { 0.0 }).on(Settings())
        assertEquals(listOf("#123456", true, "#123456"), listOf(own.lookColor, own.ownThemes.single().isOwn, own.ownThemes.single().main))
        assertEquals(own.themeId, own.ownThemes.single().id)
        // The way it comes is nothing to bring along.
        assertNull(HandOver.read(Json.parse("""{"settings":{"look":"glass","colorMode":"theme","color":"#FF7A6B","brightness":0.5,"eq":false,"gains":[0,0,0,0,0]}}""")).ways)
        assertTrue(HandOver.read(Json.parse("""{"settings":{"look":"glass"}}""")).empty)
    }

    @Test fun whatWasTurnedDownIsKnownByNumber() {
        Store.open(folder.newFolder("data"), folder.newFolder("local"))
        assertEquals(listOf("Song:aaaaaaaaaaa", "Artist:UCx", "Album:MPREb_y", "Playlist:VLPLz"), full.not)
        assertEquals(listOf("Flashing Lights", "Kanye West, Dwele"), HandOver.named("Song:aaaaaaaaaaa", full).let { listOf(it.name, it.detail) })
        assertEquals(listOf("liked songs", "playlists", "downloaded songs", "your settings"), full.parts.map { it.second })
    }

    @Test fun oneSongIsOneSongEverywhere() {
        val s = HandOver.read(Json.parse("""{
            "liked":[{"v":"aaaaaaaaaaa","t":"Flashing Lights (feat. Dwele)","a":"Kanye West & Dwele","al":"","d":0}],
            "downloads":[{"t":${song("aaaaaaaaaaa", "Flashing Lights", "Kanye West, Dwele", 237_000)},"u":"content://a/songs/x.audio","n":5}],
            "history":[{"t":{"v":"aaaaaaaaaaa","t":"Flashing lights","a":"Kanye West"},"at":1766500000000,"ms":118500}]}"""))
        assertEquals(setOf("kanye west, dwele|flashing lights"), setOf(s.liked.single().key, s.files.single().song.key, s.heard.single().key))
        assertEquals(0.5, s.heard.single().fraction, 0.001) // (its length is known from the others)
    }
}
