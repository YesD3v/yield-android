// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.obj
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.play.LyricsNow
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.Repeat

/**
 * What the app shows, and what its buttons do: this phone's player, or the one of a device that's controlled from here ([Sync.drive]). Every page asks this one and not [Play], so the whole app is a remote
 * as soon as another device is picked. What's only about the sound of this phone (the equalizer, the sleep timer, the notification) stays with [Play].
 */
object Stage {
    /** Another device is controlled. */
    val far get() = Sync.driving != null
    private val now get() = Sync.driving?.let { Sync.there[it] }
    private fun order(what: String, vararg more: Pair<String, Any?>) { Sync.driving?.let { Sync.order(it, what, *more) } }
    /** Shown at once, until the other one says how it is. */
    private fun guess(f: (Sync.Now) -> Sync.Now) { Sync.driving?.let { Sync.guess(it, f) } }

    val current: Track? get() = if (far) now?.song else Play.current
    val playing get() = if (far) now?.playing ?: false else Play.playing
    val busy get() = if (far) now != null && !Sync.reaches else Play.busy
    val length get() = if (far) now?.length ?: 0.0 else Play.length
    val position get() = if (far) now?.position ?: 0.0 else Play.position
    val buffered get() = if (far) 0.0 else Play.buffered
    val shuffle get() = if (far) (now?.shuffle ?: 0) > 0 else Play.shuffle
    val smart get() = if (far) now?.shuffle == 2 else Play.smart
    val repeat get() = if (far) Repeat.entries.getOrElse(now?.repeat ?: 0) { Repeat.Off } else Play.repeat
    val volume get() = now?.volume ?: 0f
    val version get() = if (far) Sync.jumps else Play.version
    val jumps get() = Sync.jumps + Play.jumps
    val looking get() = !far && Play.looking

    // ---------------------------------------------------------------- the keys

    fun toggle() { if (far) { guess { it.copy(playing = !it.playing) }; order("toggle") } else Play.toggle() }
    fun pause() { if (!far) Play.pause() else if (playing) { guess { it.copy(playing = false) }; order("pause") } }
    fun skip() { if (far) order("next") else Play.skip(true) }
    fun previous() { if (far) order("previous") else Play.previous() }
    fun seek(to: Double) { if (far) { guess { it.copy(at = to.coerceAtLeast(0.0)) }; order("seek", "at" to to.coerceAtLeast(0.0)) } else Play.seek(to) }
    fun toggleShuffle() { if (far) { guess { it.copy(shuffle = if (it.shuffle == 0) 1 else 0) }; order("shuffle") } else Play.toggleShuffle() }
    fun cycleRepeat() { if (far) { guess { it.copy(repeat = (it.repeat + 1) % 3) }; order("repeat") } else Play.cycleRepeat() }
    private var told = 0L
    /** (Told while the finger moves, but not with every dot of it.) */
    fun loud(to: Float, done: Boolean) {
        guess { it.copy(volume = to) }
        val t = android.os.SystemClock.elapsedRealtime()
        if (done || t - told > 120) { told = t; order("volume", "to" to to.toDouble()) }
    }

    /** Whether the song that's on is a liked one. It's that device's library that counts. */
    fun isLiked(s: Track) = now?.takeIf { it.song?.key == s.key }?.liked ?: Yield.isLiked(s)
    fun toggleLike(s: Track) { if (now?.song?.key == s.key) { guess { it.copy(liked = !it.liked) }; order("like", "key" to s.key) } else Yield.toggleLike(s) }

    // ---------------------------------------------------------------- starting something

    fun staysSilent(s: Track) = Play.staysSilent(s)

    /** Starts a list of songs; null lets shuffle pick the first. */
    fun list(all: List<Track>, start: Int?, picked: Boolean) { if (far) send(all, start, null, picked) else Play.list(all, start, picked) }
    fun all(songs: List<Track>, shuffled: Boolean) { if (far) send(songs, if (shuffled) null else 0, shuffled, false) else Play.all(songs, shuffled) }
    fun tapped(songs: List<Track>, at: Int) {
        if (!far) return Play.tapped(songs, at)
        val s = songs.getOrNull(at)?.takeIf { !staysSilent(it) } ?: return
        when (Yield.set.tapSong) { "only" -> list(listOf(s), 0, true); "next" -> queue(listOf(s), true); "queue" -> queue(listOf(s), false); else -> list(songs, at, false) }
    }
    /** (Of a very long list the songs around the one that was tapped.) */
    private const val MOST = 3000
    private fun send(all: List<Track>, at: Int?, shuffled: Boolean?, picked: Boolean) {
        if (all.isEmpty()) return
        val from = ((at ?: 0) - 300).coerceAtLeast(0).coerceAtMost((all.size - MOST).coerceAtLeast(0))
        val part = all.subList(from, (from + MOST).coerceAtMost(all.size))
        val first = at?.let { (it - from).coerceIn(part.indices) }
        if (first != null) {
            val s = part[first]
            guess { it.copy(song = s, cover = Links.cover(s), liked = Yield.isLiked(s), playing = true, at = 0.0, length = s.duration, queue = part.drop(first + 1).take(60).mapIndexed { n, x -> Sync.Next(x, false, first + 1 + n) }) }
        }
        order("start", "songs" to part.map(Sync::taken), "at" to first, "shuffled" to shuffled, "picked" to picked)
    }
    /** (Found here, and then started wherever that is.) */
    fun radio(s: Track) = Play.radio(s)
    fun artistMix(r: Pair<String?, String?>) = Play.artistMix(r)

    // ---------------------------------------------------------------- the queue

    fun coming(max: Int = Int.MAX_VALUE): List<Play.Coming> = if (far) (now?.queue ?: emptyList()).take(max).map { Play.Coming(it.song, it.queued, it.at) } else Play.coming(max)
    val history: List<Track> get() = if (far) emptyList() else Play.history
    fun isFound(c: Play.Coming) = !far && Play.isFound(c)
    fun isPick(t: Track) = !far && Play.isPick(t)

    fun queue(all: List<Track>, next: Boolean) { Sync.driving?.let { Sync.add(all, it, next) } ?: Play.queue(all, next) }
    fun play(c: Play.Coming) { if (far) { guess { it.copy(song = c.song, cover = Links.cover(c.song), at = 0.0, length = c.song.duration, playing = true) }; order("go", "queued" to c.queued, "at" to c.at) } else Play.play(c) }
    fun takeOut(c: Play.Coming) { if (far) { guess { n -> n.copy(queue = n.queue.filterNot { it.queued == c.queued && it.at == c.at }) }; order("take", "queued" to c.queued, "at" to c.at) } else Play.takeOut(c) }
    fun move(from: Int, to: Int) {
        if (!far) return Play.move(from, to)
        guess { n -> if (from in n.queue.indices && to in n.queue.indices) n.copy(queue = n.queue.toMutableList().apply { add(to, removeAt(from)) }) else n }
        order("move", "from" to from, "to" to to)
    }
    fun clear() { if (far) { guess { it.copy(queue = emptyList()) }; order("clear") } else Play.clear() }

    /** Something else is on, or another device is controlled: the words have to be the right ones. */
    fun turned() { current?.let { LyricsNow.load(it, length) } ?: LyricsNow.forget() }
}
