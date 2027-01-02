// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.*
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.play.PlaybackService
import java.io.IOException

enum class Got { None, Busy, Paused, All }

/** Downloading songs to play without the internet: one queue for all of it, with one notice that fills up as it goes. */
@Stable
object Downloads {
    private const val AT_ONCE = 3 // quick enough, and YouTube doesn't mind
    private const val GIVE_UP_AFTER = 5 // failures in a row: it's the connection, not the songs

    private val queue = ArrayDeque<Track>()
    /** How far along each one is. */
    val active = mutableStateMapOf<String, Float>()
    private val pending = HashSet<String>()
    private val retry = ArrayList<Track>()
    private var name: String? = null
    private var single = false
    private var total = 0
    private var finished = 0
    private var failed = 0
    private var inARow = 0
    private var workers = 0
    private var number = 0L
    private var why: Throwable? = null
    @Volatile private var run = 0
    var on by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    /** Goes up whenever what's downloaded, or on its way, changes. */
    var version by mutableIntStateOf(0)
        private set

    /** What's still to come is kept, so closing Yield doesn't lose it. */
    private fun note() = Store.save(WAITING) { (queue + retry).distinctBy { it.key }.map { it.json() } }
    private const val WAITING = "downloads-waiting.json"

    /** After a start: what was still to come the last time, and what a backup only brought the names of. Both are only offered. */
    fun wake() {
        val left = Track.list(Store.load(WAITING)).filter { can(it) && !Offline.has(it.key) }
        val lost = Offline.lost.filter(::can)
        Offline.lost = emptyList()
        if (on) return
        if (lost.isNotEmpty()) Yield.offer(tf("{0} downloaded songs didn't come along to this phone. Download them again?", lost.size)) { add(lost, null) }
        else if (left.isNotEmpty()) Yield.offer(tf("{0} downloads weren't finished. Go on?", left.size)) { add(left, null) }
    }

    private fun can(t: Track) = t.localPath == null && t.title.isNotBlank()
    fun coming(key: String): Boolean { version; return key in pending }
    fun has(key: String): Boolean { version; return Offline.has(key) }

    /** Whether a page's songs are downloaded, or on their way. */
    fun state(songs: List<Track>): Got {
        version
        var any = false
        var all = true
        for (s in songs) if (can(s)) { if (s.key in pending) return if (paused) Got.Paused else Got.Busy; any = true; all = all && Offline.has(s.key) }
        return if (any && all) Got.All else Got.None
    }
    /** How much of these is in (0..1). */
    fun part(songs: List<Track>): Float { version; val c = songs.filter(::can); return if (c.isEmpty()) 0f else c.sumOf { s -> if (Offline.has(s.key)) 1.0 else (active[s.key] ?: 0f).toDouble() }.toFloat() / c.size }

    /** Downloads songs to keep, skipping the ones that are. `name` is the list they're from. */
    fun add(songs: List<Track>, from: String?) {
        val want = songs.filter { can(it) && !Offline.has(it.key) && it.key !in pending }.distinctBy { it.key }
        if (want.isEmpty()) {
            val coming = songs.any { it.key in pending }
            if (coming && paused) return resume()
            return Yield.done(t(if (coming) "Already downloading" else if (songs.any(::can)) "Already downloaded" else "Nothing here to download"))
        }
        if (!on) {
            on = true; paused = false; total = 0; finished = 0; failed = 0; inARow = 0; retry.clear(); why = null; number = Yield.number()
            single = from == null && want.size == 1
            name = if (single) want[0].title else from
        } else if (name != from || single) { name = null; single = false }
        total += want.size
        for (s in want) { pending += s.key; queue += s }
        version++
        resume()
        MainActivity.askToNotify()
    }

    fun resume() {
        if (!on) return
        if (paused) {
            paused = false
            inARow = 0
            failed -= retry.size
            for (s in retry) if (pending.add(s.key)) queue += s
            retry.clear()
        }
        repeat((AT_ONCE - workers).coerceAtMost(queue.size)) { workers++; next(run) }
        version++
        show()
        PlaybackService.downloading(true)
        note()
    }

    fun pause() {
        if (!on || paused) return
        val words = if (single) t("Download paused") else tf("Download paused, {0} of {1} songs done", finished, total)
        hold()
        Yield.offer(words) { resume() }
    }
    private fun hold() { paused = true; run++; workers = 0; Yield.drop(number); version++; PlaybackService.downloading(false) }

    /** Calls off the downloads of these songs. The ones that are done stay. */
    fun cancel(songs: List<Track>) {
        val keys = songs.mapTo(HashSet()) { it.key }
        val gone = pending.count { it in keys }
        queue.removeAll { it.key in keys }
        failed -= retry.count { it.key in keys }
        retry.removeAll { it.key in keys }
        pending.removeAll(keys)
        total -= gone
        if (pending.isNotEmpty()) name = null // what's left isn't the whole list
        version++
        Yield.drop(number)
        over()
        Yield.done(t("Download cancelled"))
    }

    private fun next(r: Int) {
        if (r != run) return
        val s = queue.removeFirstOrNull()
        if (s == null) { workers--; return over() }
        active[s.key] = 0f
        val words = Yield.set.downloadLyrics
        Yield.work({
            var said = 0L
            val stop = { r != run || s.key !in pending }
            val part = { p: Float -> val now = System.currentTimeMillis(); if (now - said > 200) { said = now; Yield.later(0) { if (active.containsKey(s.key)) active[s.key] = p; show() } }; Unit }
            // (A long list takes its time: whoever asks YouTube for hundreds of songs at once is turned away.)
            while (!stop()) { val w = Yt.pace(s); if (w <= 0) break; Thread.sleep(w.coerceAtMost(500)) }
            try { Offline.download(s, stop, part) } catch (e: Exception) { if (stop() || Net.offline) throw e; Thread.sleep(3000); Offline.download(s, stop, part) }
            // A song that plays without the internet has its lyrics then too.
            if (words) LyricsFinder.fetchToKeep(s)
        }) { got -> came(s, got.exceptionOrNull(), r) }
    }

    private fun came(s: Track, e: Throwable?, r: Int) {
        active.remove(s.key)
        val wanted = s.key in pending
        if (e == null) { pending -= s.key; finished++; inARow = 0 }
        else if (!wanted) {} // cancelled
        else if (r != run) queue.addFirst(s) // paused: first in line when it goes on
        else {
            Store.log("download: ${s.title}: ${e.message}")
            pending -= s.key
            failed++; inARow++; why = e
            retry += s
            // Offline, refused or out of space: the rest would only fail the same way. It waits for you.
            if (inARow >= GIVE_UP_AFTER) { hold(); Yield.fail(tf("Download paused at {0} of {1} songs", finished, total), e); return }
        }
        version++
        if (r == run) next(r)
        note()
        show()
    }

    private fun over() {
        if (workers > 0 || queue.isNotEmpty() || paused && retry.isNotEmpty() || !on) return
        on = false; paused = false
        val (d, f, n) = Triple(finished, failed, name)
        pending.clear()
        retry.clear()
        note()
        Yield.drop(number)
        version++
        PlaybackService.downloading(false)
        if (d + f == 0) return // everything was called off
        val what = n?.let { "“$it”" }
        if (f == 0) Yield.done(tf("Downloaded {0}", what ?: if (d == 1) t("1 song") else tf("{0} songs", d)))
        else Yield.fail(if (total == 1) tf("Couldn't download {0}", what ?: t("the song")) else tf("{0} of {1} songs couldn't be downloaded", f, total), why)
    }

    /** Keeps the notice up to date. Anything else that's said goes first, and it comes back after. */
    fun show() {
        if (!on || paused || total == 0) return
        val at = (finished + failed + 1).coerceAtMost(total)
        val words = if (name != null && single) tf("Downloading “{0}”", name) else if (name != null) tf("Downloading “{0}”: {1} of {2}", name, at, total) else tf("Downloading {0} of {1} songs", at, total)
        Yield.standing(number, words, ((finished + failed + active.values.sum()) / total.coerceAtLeast(1)).coerceIn(0f, 0.99f)) { pause() }
    }

    fun remove(songs: List<Track>) {
        val had = songs.filter { Offline.has(it.key) }
        had.forEach { Offline.remove(it.key); LyricsFinder.dropKept(it) }
        version++
        if (had.size == 1) Yield.done(tf("Removed the download of “{0}”", had[0].title)) else if (had.isNotEmpty()) Yield.done(tf("Removed {0} downloads", had.size))
    }

    /** Another app's downloads are being copied. */
    private var bringing = false
    /** Something is on its way that Yield has to stay awake for. */
    val busy get() = on && !paused || bringing

    /** Takes over what another app has downloaded: a copy of every file, so that app can go afterwards. */
    fun bring(all: List<HandOver.Got>) {
        val want = all.filter { !Offline.has(it.song.key) }.distinctBy { it.song.key }
        if (want.isEmpty()) return Yield.done(t("Your library is here"))
        fun words(i: Int) = tf("Bringing your downloads along: {0} of {1}", i, want.size)
        val n = Yield.working(words(1))
        val now = System.currentTimeMillis()
        var why: Throwable? = null
        bringing = true
        PlaybackService.downloading(true)
        Yield.work({
            want.withIndex().count { (i, g) ->
                Yield.later(0) { Yield.progress(n, words(i + 1), i.toFloat() / want.size) }
                // (The newest first, as they were.)
                runCatching { Offline.take(g.song, g.size, now - i * 1000L) { Yield.context.contentResolver.openInputStream(Uri.parse(g.from)) ?: throw IOException("there's nothing there") } }
                    .onFailure { why = it; Store.log("brought along: ${g.song.title}: ${it.message}") }.isSuccess
            }
        }) { r ->
            val here = r.getOrDefault(0)
            bringing = false
            if (!busy) PlaybackService.downloading(false)
            version++
            Yield.drop(n)
            if (here == want.size) Yield.done(if (here == 1) t("Your library is here, with 1 downloaded song") else tf("Your library is here, with {0} downloaded songs", here))
            else Yield.fail(tf("Your library is here, but {0} of {1} downloaded songs couldn't come along", want.size - here, want.size), why)
            // A song that plays without the internet has its lyrics then too.
            if (Yield.set.downloadLyrics) Yield.later(5000) { lyrics() }
        }
    }

    /** A list came in anew, and another service has other numbers for its songs: what was downloaded of them still is. */
    fun follow(was: List<Track>, now: List<Track>) { if (Offline.follow(was, now) { k -> Yield.everySong.any { it.key == k } }) version++ }

    /** The lyrics of songs that were downloaded without them. */
    fun lyrics() {
        val want = Offline.songs().filter { it.duration > 1 && !LyricsFinder.isKept(it) }
        if (want.isEmpty() || Yield.cutOff) return
        val n = Yield.working(tf("Downloading lyrics: {0} of {1}", 1, want.size))
        Yield.work<Int>({ want.withIndex().count { (i, s) -> if (Net.gone) false else { Yield.later(0) { Yield.progress(n, tf("Downloading lyrics: {0} of {1}", i + 1, want.size), i.toFloat() / want.size) }; LyricsFinder.fetchToKeep(s) } } }) { r ->
            Yield.drop(n)
            Yield.done(tf("Lyrics downloaded for {0} of {1} songs", r.getOrDefault(0), want.size))
        }
    }

    /** The menu's part about downloads, for songs of which some may be downloaded or on their way. */
    fun items(songs: List<Track>, from: String?): List<Item> = buildList {
        val coming = songs.filter { it.key in pending }
        val kept = songs.filter { Offline.has(it.key) }
        if (coming.isNotEmpty()) {
            add(if (paused) Item.Do(Icons.DOWNLOAD, t("Resume download")) { resume() } else Item.Do(Icons.PAUSE, t("Pause download")) { pause() })
            add(Item.Do(Icons.CLOSE, t("Cancel download")) { cancel(coming) })
        } else if (songs.count(::can) > kept.size) add(Item.Do(Icons.DOWNLOAD, t("Download")) { Downloads.add(songs, from) })
        if (kept.size == 1 && songs.size == 1) add(Item.Do(Icons.OFFLINE, t("Remove download")) { Downloads.remove(kept) })
        else if (kept.isNotEmpty()) add(Item.Sure(Icons.OFFLINE, if (kept.size == 1) t("Remove 1 download") else tf("Remove {0} downloads", kept.size), t("Sure? Tap again to remove")) { Downloads.remove(kept) })
    }
}
