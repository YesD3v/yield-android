// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Link
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Nearby
import com.yesd3v.yieldmusic.data.Nearby.Event
import com.yesd3v.yieldmusic.data.Seal
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.five
import com.yesd3v.yieldmusic.data.obj
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Everything taken along to another device: sealed, found, merged, and with the desktop. */
class CarryTest {
    @get:Rule val folder = TemporaryFolder()

    // ---------------------------------------------------------------- sealed

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun twoAgreeAndNobodyElseDoes() {
        val (a, b) = Seal.Key() to Seal.Key()
        val (pa, pb) = a.public to b.public
        val (na, nb) = Seal.random(16) to Seal.random(16)
        val (x, y) = Seal.agree(a, pb, pa to na, pb to nb) to Seal.agree(b, pa, pa to na, pb to nb)
        assertEquals(x.number, y.number)
        assertTrue(Regex("\\d{3} \\d{3}").matches(x.number))
        val said = "everything".encodeToByteArray()
        val sealed = x.first.close(said)
        assertArrayEquals(said, y.first.open(sealed))
        // The same again isn't the next one, and what was changed isn't anything.
        assertThrows(Exception::class.java) { y.first.open(sealed) }
        val more = x.second.close(said).also { it[3] = (it[3] + 1).toByte() }
        assertThrows(Exception::class.java) { y.second.open(more) }
        // A point beside the curve is no key.
        assertThrows(Exception::class.java) { Seal.Key().with(pb.copyOf().also { it[64] = (it[64] + 1).toByte() }) }
    }

    @Test fun derivedAsTheStandardSays() {
        // RFC 5869, its first example: one block of what comes out, with its own salt and secret.
        val out = Seal.derive(hex("000102030405060708090a0b0c"), hex("0b".repeat(22)), String(hex("7071727374"), Charsets.ISO_8859_1))
        assertEquals(32, out.size)
        assertArrayEquals(out, Seal.derive(hex("000102030405060708090a0b0c"), hex("0b".repeat(22)), "pqrst"))
    }

    // ---------------------------------------------------------------- finding each other

    private class Heard { val all = LinkedBlockingQueue<Event>(); val tell: (Event) -> Unit = { all.put(it) }
        fun next(seconds: Long = 12, ok: (Event) -> Boolean): Event { while (true) { val e = all.poll(seconds, TimeUnit.SECONDS) ?: error("nothing happened"); if (ok(e)) return e; check(e !is Event.Failed) { "$e" } } } }
    private fun me(name: String) = Nearby.Who(name, "android")

    @Test fun oneWaitsAndTheOtherFindsIt() {
        val pack = ByteArray(300_000) { (it * 7 % 251).toByte() }
        val (a, b) = Heard() to Heard()
        val r = Nearby.receive(Nearby.Around.here(48421, 48422), me("the phone"), a.tell)
        val s = Nearby.send(Nearby.Around.here(48422, 48421), me("the\u202E other\n"), obj("liked" to 3), pack, b.tell)
        val d = (b.next { it is Event.Found && it.all.isNotEmpty() } as Event.Found).all.single()
        assertEquals("the phone", d.who.name)
        s.pick(d)
        val asked = a.next { it is Event.Met } as Event.Met
        assertEquals("the other" to 3, asked.who.name to asked.about["liked"].int)
        assertEquals(asked.number, (b.next { it is Event.Met } as Event.Met).number)
        r.answer(true)
        assertArrayEquals(pack, (a.next { it is Event.Got } as Event.Got).package_)
        b.next { it is Event.Sent }
    }

    /** The page was open a moment ago, and opens again before the one before it has let go of its door. */
    @Test fun whoLooksAgainAtOnceIsFoundAllTheSame() {
        val b = Heard()
        fun at(a: Int, b: Int, who: String) = Nearby.Around.here(a, b).let { Nearby.Around(it.homes, a, it.any, "yield-attach", who) }
        val before = Nearby.receive(at(48427, 48428, "one"), me("the phone")) {}
        Thread.sleep(300)
        val r = Nearby.receive(at(48427, 48428, "one"), me("the phone")) {}
        Thread.sleep(200)
        before.stop()
        val s = Nearby.send(at(48428, 48427, "two"), me("the other"), emptyMap(), ByteArray(0), b.tell)
        assertEquals("the phone", (b.next { it is Event.Found && it.all.isNotEmpty() } as Event.Found).all.single().who.name)
        r.stop(); s.stop()
    }

    @Test fun noMeansNo() {
        val (a, b) = Heard() to Heard()
        val r = Nearby.receive(Nearby.Around.here(48423, 48424), me("the phone"), a.tell)
        val s = Nearby.send(Nearby.Around.here(48424, 48423), me("the other"), emptyMap(), ByteArray(0), b.tell)
        s.pick((b.next { it is Event.Found && it.all.isNotEmpty() } as Event.Found).all.single())
        a.next { it is Event.Met }
        r.answer(false)
        assertEquals(Event.Failed(Nearby.Why.No), b.next { it is Event.Failed })
        assertNull(a.all.poll(500, TimeUnit.MILLISECONDS)) // it goes on waiting
        r.stop()
    }

    // ---------------------------------------------------------------- what's taken over

    @Test fun onlyWhatMakesSenseIsTaken() {
        val s = Settings(proxy = "http://mine", cacheLimitMb = 77, recentSearches = listOf("mbdtf"), themeId = "mint")
        val n = Carry.taken(s, Json.parse("""{"Look":"halftone","BackdropTint":900,"Language":7,"Proxy":"http://theirs","CacheLimitMb":1,"MixDots":"no","ThemeId":"nobodys","EqEnabled":true,
            "EqGains":[0,2,4,6,8,10,8,6,4,2],"RecentSearches":["kanye","mbdtf"],"OwnThemes":[{"Id":"7","Name":"Dusk","Main":"#112233","Second":"#445566","IsOwn":true},7],"Taste":{"Fresh":61.0},"MiniWidth":300}"""))
        assertEquals(listOf("halftone", 100.0, "windows", "http://mine", 77, true, "mint"), listOf(n.look, n.backdropTint, n.language, n.proxy, n.cacheLimitMb, n.mixDots, n.themeId))
        assertEquals(listOf(true, 5, listOf("mbdtf", "kanye"), listOf("Dusk"), 61.0), listOf(n.sound.eqEnabled, n.sound.eqGains.size, n.recentSearches, n.ownThemes.map { it.name }, n.taste.json()["Fresh"]))
        assertEquals("7", Carry.taken(s, Json.parse("""{"ThemeId":"7","OwnThemes":[{"Id":"7","Name":"Dusk","Main":"#112233","Second":"#445566"}]}""")).themeId)
        assertEquals(n.json(), Carry.taken(n, Json(n.json())).json())
        // Every setting goes along, belongs to the phone, or goes another way.
        val stays = setOf("Welcomed", "OfflineMode", "CacheLimitMb", "ShowLocal", "UpdatesAuto", "SkippedUpdate", "ProxyMode", "Proxy", "ProxyOnlyYoutube")
        val otherwise = setOf("SavedCollections", "PinnedLibrary", "PinnedSongs", "HiddenAlbums", "RecentTiles", "MixOwn", "MixImage")
        for (k in Settings().json().keys) assertEquals(k, 1, listOf(k in Carry.TAKEN, k in Carry.GROWING, k in stays, k in otherwise).count { it })
    }

    @Test fun crossfadeClampsAndCarriesOver() {
        assertEquals(0.0, Settings.read(Json.parse("{}")).crossfade, 0.0)
        assertEquals(0.0, Settings.read(Json.parse("""{"Crossfade":-5}""")).crossfade, 0.0)
        assertEquals(12.0, Settings.read(Json.parse("""{"Crossfade":20}""")).crossfade, 0.0)
        assertEquals(4.5, Settings.read(Json.parse("""{"Crossfade":4.5}""")).crossfade, 0.0)
        assertEquals(4.5, Settings.read(Json(Settings(crossfade = 4.5).json())).crossfade, 0.0)
        assertEquals(12.0, Carry.taken(Settings(), Json.parse("""{"Crossfade":25}""")).crossfade, 0.0)
        assertEquals(0.0, Carry.taken(Settings(crossfade = 6.0), Json.parse("""{"Crossfade":-2}""")).crossfade, 0.0)
    }

    @Test fun tenBandsAsFive() {
        assertEquals(List(5) { 3.0 }, five(List(10) { 3.0 }))
        assertEquals(listOf(12.0, 0.0, 0.0, 0.0, 0.0), five(listOf(20.0, 20.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)))
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0, 5.0), five(listOf(1.0, 2.0, 3.0, 4.0, 5.0)))
    }

    @Test fun nothingLeadsToSomebodysServer() {
        val mine = folder.newFile("a.mp3").path.replace('\\', '/').substringAfter(':')
        val all = Carry.songs(Json.parse("""[{"Title":"a","LocalPath":"//evil/share/a.mp3","ImageUrl":"\\\\evil\\a.png"},{"Title":"b","ImageUrl":"https://i.scdn.co/b"},{"Title":""},{"SpotifyId":"gone"},{"Title":"c","LocalPath":"$mine"}]"""))
        assertEquals(listOf("a", "b", "", "c"), all.map { it.title })
        assertEquals(listOf(null, "https://i.scdn.co/b"), all.take(2).map { it.image })
        assertEquals(listOf(null, null, null, mine), all.map { it.localPath })
        Store.open(folder.newFolder("data"), folder.newFolder("local"))
        assertNull(Carry.keepPicture(Seal.text("MZ no picture".encodeToByteArray())))
        assertNotNull(Carry.keepPicture(Seal.text(byteArrayOf(-119, 0x50, 0x4E, 0x47, 1)))?.takeIf { it.endsWith(".png") && File(it).length() == 5L })
        assertNull(Carry.opened(Json.parse("""{"format":"something"}""")))
    }

    // ---------------------------------------------------------------- share links

    @Test fun shareLinksLeadWhereTheyEndUp() {
        // The page of a Deezer playlist names the one who made it first: that isn't what was shared.
        val list = Links.landed("https://www.deezer.com/en/playlist/1234567890?host=66", "\"https://www.deezer.com/en/profile/987654321\"") as Link.Deezer
        assertEquals("playlist" to "1234567890", list.kind to list.id)
        assertNull(Links.landed("https://www.deezer.com/en/artist/687?host=1", "\"https://www.deezer.com/en/album/1\""))
        assertNull(Links.landed("https://www.deezer.com/deezer-links-404", "\"https://www.deezer.com/search/\""))
        val s = Links.landed("https://spotify.app.link/aB3dE5fG7hJ?_p=c2", "\"https://open.spotify.com/\" \"https://open.spotify.com/playlist/0aB1cD2eF3gH4iJ5kL6mN7?si=s1\"") as Link.Spotify
        assertEquals("0aB1cD2eF3gH4iJ5kL6mN7", s.id)
    }

    // ---------------------------------------------------------------- with the desktop

    /** With a real desktop Yield on this PC, if there's one to try: YIELD_PC is its program, YIELD_PC_LIBRARY a copy of a library it may use. */
    @Test fun withTheDesktop() {
        val exe = System.getenv("YIELD_PC")
        assumeTrue(exe != null)
        fun pc(data: String?, ports: String, vararg steps: String) = ProcessBuilder(listOf(exe, "--shot", folder.newFile().path + ".png", "1180x820", "1", "settings=carry") + steps).redirectErrorStream(true)
            .apply { environment().putAll(mapOf("YIELD_DATA_DIR" to data, "YIELD_OFFSCREEN" to "calm", "YIELD_NEARBY" to ports)) }.start()
        // The desktop sends, the phone gets it.
        val a = Heard()
        val r = Nearby.receive(Nearby.Around.here(48431, 48432), me("Pixel 6"), a.tell)
        val one = pc(System.getenv("YIELD_PC_LIBRARY"), "48432,48431", "data=send", "data=until,found", "data=pick", "data=until,met", "data=until,sent")
        val asked = try { a.next(35) { it is Event.Met } as Event.Met } catch (e: IllegalStateException) { one.destroy(); error(one.inputStream.readBytes().decodeToString()) }
        println("asked by ${asked.who}, ${asked.number}: ${Carry.counts(asked.about)}")
        r.answer(true)
        val pack = (a.next { it is Event.Got } as Event.Got).package_
        val said = one.inputStream.readBytes().decodeToString()
        assertTrue(said, "${asked.who.name} ".isNotBlank() && "at sent" in said)
        val step = Carry.opened(Json.parse(pack)) as Carry.Step.Opened
        println("the desktop's package: ${pack.size} bytes, ${step.what}")
        assertEquals(Carry.counts(asked.about), step.what)
        assertTrue(Carry.songs(step.pack["library"]["liked"]).isNotEmpty())
        assertFalse(Carry.taken(Settings(), step.pack["settings"]) == Settings())
        // The phone sends, a new desktop gets it: the very same, so everything has to arrive.
        val new = folder.newFolder("pc")
        File(new, "settings.json").writeText("""{"Welcomed":true,"LastVersion":"2099.1.1","Volume":0,"DiscordRpc":false,"UpdatesAuto":false,"OfflineMode":true}""")
        val b = Heard()
        val s = Nearby.send(Nearby.Around.here(48433, 48434), me("Pixel 6"), Carry.about(step.pack), pack, b.tell)
        val two = pc(new.path, "48434,48433", "data=receive", "data=until,asked", "data=yes", "data=until,here")
        s.pick((b.next(35) { it is Event.Found && it.all.isNotEmpty() } as Event.Found).all.single())
        val number = (b.next { it is Event.Met } as Event.Met).number
        b.next { it is Event.Sent }
        val told = two.inputStream.readBytes().decodeToString()
        println("$number | $told")
        assertTrue(told, "at here" in told)
        assertEquals(step.pack["library"]["liked"].size, Json.parse(File(new, "liked.json").readBytes()).size)
    }
}
