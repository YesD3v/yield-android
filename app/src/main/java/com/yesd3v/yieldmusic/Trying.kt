// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.ui.Sheet
import kotlinx.coroutines.launch

/**
 * For trying things out, in versions that aren't released: goes straight to a page or changes a setting, asked from a computer the phone is
 * plugged into. "page:appearance", "tab:library", "player:1", "set:Look=halftone", "import:https://…", "query:…", several with ";".
 */
object Trying {
    fun go(all: String) { for (one in all.split(';')) runCatching { one(one.substringBefore(':'), one.substringAfter(':')) }.onFailure { android.util.Log.e("Yield", "try $one", it) } }

    private fun one(what: String, v: String) {
        when (what) {
            "page" -> Yield.go(View.Setting(v))
            "shelf" -> Yield.go(View.Shelf(v))
            "liked" -> Yield.go(View.Liked)
            "down" -> Yield.go(View.Downloads)
            "at" -> Yield.go(View.At(v))
            "artist" -> Yield.go(View.NamedArtist(v), name = v)
            "tab" -> { Yield.player = false; Yield.menu = null; Yield.stacks.values.forEach { it.clear() }; Tab.entries.first { it.name.equals(v, true) }.let { if (it != Yield.tab) Yield.pick(it) } }
            "player" -> { Sheet.mode = v.toInt(); Yield.player = true }
            "close" -> { Yield.player = false; Yield.menu = null; Sheet.sound = false; Sheet.words = false; Yield.editor = null; Yield.credits = null; Yield.wrong = null }
            "sheet" -> when (v) { "sound" -> Sheet.sound = true; "words" -> Sheet.words = true; "list" -> Yield.edit(null); "credits" -> Yield.credits = Play.current; "wrong" -> Play.current?.let(Yield::findOthers); "menu" -> Play.current?.let { Yield.menu(it) } }
            "set" -> { val (k, x) = v.substringBefore('=') to v.substringAfter('='); Yield.change { Settings.read(Json(json() + (k to (x.toBooleanStrictOrNull() ?: x.toDoubleOrNull() ?: x)))) } }
            "import" -> Yield.import(v)
            "query" -> { Yield.searching = true; Yield.search(v, true) }
            "play" -> Play.toggle()
            "video" -> Yield.work({ v.split("+").map { com.yesd3v.yieldmusic.data.Yt.video(it) } }) { r -> r.onSuccess { Play.list(it, 0, false) }.onFailure { android.util.Log.e("Yield", "try video", it) } }
            "seek" -> Play.seek(v.toDouble())
            "skip" -> Play.skip(true)
            "like" -> Play.current?.let(Yield::toggleLike)
            // "ai:0,2": these songs of the open page count as made with AI, for pictures. Nothing of it is kept.
            "ai" -> { v.split(',').mapNotNull { it.toIntOrNull() }.forEach { n -> (Yield.top?.songs ?: Yield.everySong).getOrNull(n)?.let(com.yesd3v.yieldmusic.data.Ai::pretend) }; com.yesd3v.yieldmusic.data.Ai.found() }
            "updates" -> { Updates.list = "$v/releases"; Updates.files = "$v/files/"; Updates.look(true) }
            "update" -> Updates.pretend(v)
            "clock" -> Yield.scope.launch { // how often the player says where it is, and how even that is made
                val (raw, even) = ArrayList<Long>() to ArrayList<Double>()
                repeat(90) { raw += com.yesd3v.yieldmusic.play.Engine.player.currentPosition; even += Play.position; kotlinx.coroutines.delay(20) }
                val steps = even.zipWithNext { a, b -> (b - a) * 1000 }
                android.util.Log.i("Yield", "clock: ${raw.distinct().size} different ones of 90, longest wait ${raw.groupingBy { it }.eachCount().values.max() * 20} ms; evened out: ${"%.0f".format(steps.min())} to ${"%.0f".format(steps.max())} ms a step")
                android.util.Log.i("Yield", "heard: ${com.yesd3v.yieldmusic.play.Heard.state()}")
                val (was, s) = com.yesd3v.yieldmusic.ui.Pulse.frame to FloatArray(2048)
                kotlinx.coroutines.delay(500)
                val got = com.yesd3v.yieldmusic.play.Heard.read(s)
                android.util.Log.i("Yield", "pulse: ${com.yesd3v.yieldmusic.ui.Pulse.frame - was} frames in half a second, read $got, strength ${kotlin.math.sqrt(s.sumOf { (it * it).toDouble() } / s.size)}, ${com.yesd3v.yieldmusic.ui.Pulse.state()}")
            }
            "scrub" -> { Sheet.scrub = v.toDouble() }
            // Everything it keeps is replaced by what a computer put into its folder on the phone's storage. Only in a copy that isn't the one in use.
            "seed" -> if (BuildConfig.APPLICATION_ID != "com.yesd3v.yield") {
                val from = java.io.File(Yield.context.getExternalFilesDir(null), "seed")
                val to = com.yesd3v.yieldmusic.data.Store.data
                com.yesd3v.yieldmusic.data.Store.settle()
                from.listFiles()?.forEach { it.copyTo(java.io.File(to, it.name), true) }
                android.os.Process.killProcess(android.os.Process.myPid())
            }
            "home" -> { // what Home is made from, and what it became
                val songs = Yield.playlists.flatMap { it.tracks } + Yield.imported.values.flatten()
                android.util.Log.i("Yield", "home: ${Yield.heard.size} listens, ${Yield.liked.size} liked, ${Yield.playlists.size} playlists, kept ${Yield.set.collections.map { it.id to (Yield.imported[it.id]?.size ?: -1) }}, ${songs.size} songs in them; ${com.yesd3v.yieldmusic.data.Home.scores(Yield.heard, Yield.liked, songs, Yield.set.taste).entries.sortedByDescending { it.value }.take(6)}")
                android.util.Log.i("Yield", "home: day ${Yield.home.day}, rows ${Yield.home.sections.map { it.title to it.items.size }}, hidden ${Yield.set.taste.hiddenRows}, busy ${Yield.homeBusy}, ready ${Yield.ready}, cut off ${Yield.cutOff}; ${Yield.set.taste}")
                if (v == "new") Yield.buildHome(kotlin.random.Random.nextLong())
            }
            "sync" -> Sync.pretend(v)
            "full" -> { Yield.player = v != "off"; Yield.later(900) { Yield.full = v != "off"; if (v == "wide") com.yesd3v.yieldmusic.ui.turn(true) } }
            "buttons" -> Yield.choosing = v != "off"
            "devices" -> com.yesd3v.yieldmusic.ui.openDevices()
            "say" -> Yield.done(v)
            "work" -> Yield.working(v)
            "fail" -> Yield.fail(v)
        }
    }
}
