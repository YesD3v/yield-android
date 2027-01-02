// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.play

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class Repeat { Off, All, One }

/** What was set for one song only. */
data class SongPref(val title: String, val artist: String, val sound: Sound? = null, /** How much later its lyrics show, in milliseconds. */ val shift: Int = 0, val from: String? = null) {
    fun json() = obj("Title" to title, "Artist" to artist, "Sound" to sound?.json(), "LyricsShift" to shift, "LyricsFrom" to from)
    val empty get() = sound == null && shift == 0 && from == null
    companion object { fun read(j: Json) = SongPref(j["Title"].str ?: "", j["Artist"].str ?: "", j["Sound"].takeIf { !it.isNull }?.let(Sound::read), j["LyricsShift"].int ?: 0, j["LyricsFrom"].str) }
}

/** The queue, and what's playing. */
@Stable
@OptIn(UnstableApi::class)
object Play : Engine.Listener {
    /** The list that plays, the order it does in, and how far along that is. */
    private var list = ArrayList<Track>()
    private var order = ArrayList<Int>()
    private var at = -1
    /** What was queued by hand: it goes first. */
    private var queued = ArrayList<Track>()
    private var before = ArrayList<Track>()
    /** Songs smart shuffle mixed in. */
    private var picks = HashSet<String>()
    /** From here on, the list's songs were found for you. */
    private var pickedFrom = Int.MAX_VALUE
    private var exhausted = false
    private var finding: Job? = null
    private var wanted = false
    private var failures = 0
    private var tries = 0
    private var again = false
    private var heardOne: Track? = null
    private var resumeAt = 0.0
    private var loaded = false
    private var cachedContext: List<Map<String, Any?>>? = null
    private var cachedOrder: List<Int>? = null
    private var cachedUpNext: List<Map<String, Any?>>? = null
    private var cachedHistory: List<Map<String, Any?>>? = null
    private var cachedPicks: List<Int>? = null
    private var cachedCurrentTrack: Track? = null
    private var cachedCurrentJson: Map<String, Any?>? = null

    var current by mutableStateOf<Track?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** It's being fetched. */
    var busy by mutableStateOf(false)
        private set
    var length by mutableStateOf(0.0)
        private set
    var shuffle by mutableStateOf(false)
        private set
    /** It came with a list's own shuffle button, so it's for that list only. The player's button leaves it on for every list. */
    private var shuffleOnce = false
    var smart by mutableStateOf(false)
        private set
    var repeat by mutableStateOf(Repeat.Off)
        private set
    /** Goes up whenever what comes next changes. */
    var version by mutableIntStateOf(0)
        private set
    /** Songs like the playing one are being looked for, for after it. */
    var looking by mutableStateOf(false)
        private set
    var sleepAt by mutableStateOf<Long?>(null)
        private set
    /** Pause when this song is over. */
    var sleepAfter by mutableStateOf(false)

    var prefs by mutableStateOf<Map<String, SongPref>>(emptyMap())
        private set
    val pref get() = current?.let { prefs[it.key] }

    private var controller: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    /**
     * Opens the player and listens to it. The service comes through here as well: Android may start that one first, all by itself (after it closed
     * Yield, or for a headphone's button), and then nobody would hear what the player says.
     */
    fun player() {
        Engine.open(Yield.context)
        if (Engine.listener !== this) { Engine.listener = this; sound() }
    }
    /** Opens the player and the service that keeps it going in the background. */
    private fun wake() {
        player()
        if (controller == null) controller = MediaController.Builder(Yield.context, SessionToken(Yield.context, ComponentName(Yield.context, PlaybackService::class.java))).buildAsync()
    }
    /** The service was stopped (Yield was swiped away). */
    fun asleep() { controller?.let { MediaController.releaseFuture(it) }; controller = null }

    val position: Double get() = if (Engine.ready && loaded) Engine.position else resumeAt
    val buffered: Double get() = if (Engine.ready && loaded) Engine.player.bufferedPosition / 1000.0 else 0.0

    // ---------------------------------------------------------------- starting something

    /** Why a song doesn't play, and where that can be changed. */
    private fun sayAi() = Yield.offer("${t("Made with AI, so it doesn't play")}  ·  ${t("Settings")}") { Yield.go(com.yesd3v.yieldmusic.View.Setting("taste")) }
    /** Whether a song that was tapped doesn't play, and then it's said why. */
    fun staysSilent(s: Track) = Ai.hides(s).also { if (it) sayAi() }
    /** The songs that play: made with AI, they're passed over. */
    private fun withoutAi(songs: List<Track>) = if (!Ai.hidesAny) songs else songs.filter { !Ai.hides(it) }.also { if (it.isEmpty() && songs.isNotEmpty()) sayAi() }
    /** The song that has only just started turns out to be made with AI: on to the next one, or it's quiet. (One that's been on for a while may end.) */
    fun passOver() { if (current?.let(Ai::hides) == true && playing && position < 15) giveWay() }
    private fun giveWay() { sayAi(); if (peek()?.let(Ai::hides) == false) skip(true) else stopHere() }

    /** Starts a list of songs; null lets shuffle pick the first. `picked`: it was found for you. */
    fun list(all: List<Track>, start: Int?, picked: Boolean) {
        val songs = withoutAi(all)
        if (songs.isEmpty()) return
        val from = start?.let { i -> if (songs.size == all.size) i else all.take(i).count { !Ai.hides(it) }.let { if (it < songs.size) it else 0 } }
        // A song was picked out of a list: what's under it comes next.
        if (from != null && shuffleOnce) { shuffle = false; smart = false; shuffleOnce = false }
        list = ArrayList(songs)
        queued.clear()
        picks.clear()
        cachedContext = null
        cachedPicks = null
        cachedUpNext = null
        pickedFrom = if (picked) 1 else Int.MAX_VALUE
        exhausted = false
        val first = from?.coerceAtMost(list.size - 1) ?: if (shuffle) fresh(list.indices.toList())[0] else 0
        arrange(first)
        start(list[first], 0.0, false)
        if (smart && shuffle && !picked) mixIn()
    }

    /** A song in a list was tapped: what that does is up to Settings. */
    fun tapped(songs: List<Track>, at: Int) {
        val s = songs.getOrNull(at) ?: return
        if (staysSilent(s)) return
        Yt.knock()
        when (Yield.set.tapSong) { "only" -> list(listOf(s), 0, true); "next" -> queue(listOf(s), true); "queue" -> queue(listOf(s), false); else -> list(songs, at, false) }
    }

    fun all(songs: List<Track>, shuffled: Boolean) {
        if (!shuffled) { if (!smart) shuffle = false } else if (!shuffle) { shuffle = true; shuffleOnce = true }
        list(songs, if (shuffle) null else 0, false)
    }

    private fun arrange(first: Int) {
        order = ArrayList(list.indices.toList())
        cachedOrder = null
        if (!shuffle) { at = first; return }
        order = ArrayList(fresh(order.filter { it != first }))
        order.add(0, first)
        at = 0
    }

    /** Shuffle that remembers: every song gets a random draw plus a head start for how long ago it was last heard, so a big playlist doesn't keep repeating the same ones. */
    private fun fresh(which: List<Int>): List<Int> {
        val seen = HashMap<String, Int>()
        if (Yield.set.taste.freshShuffle) (before.map { it.key } + Yield.heard.filter { it.seconds >= 10 }.map { it.key }).forEachIndexed { n, k -> seen.putIfAbsent(k, n) }
        val span = (seen.values.maxOrNull() ?: 0) + 1.0
        return which.map { i -> (seen[list[i].key]?.let { it / span } ?: 1.0) + Random.nextDouble() * 0.6 to i }.sortedByDescending { it.first }.map { it.second }
    }

    /** The song that starts came on by itself (the next one, or the same once more): nobody tapped on it. */
    private var byItself = false
    private var came = false
    fun start(t: Track, from: Double, paused: Boolean) {
        came = byItself
        byItself = false
        record()
        wake()
        Engine.play(t, from, paused)
        took(t, from)
    }

    /** Another song is the one that plays now. */
    private fun took(t: Track, from: Double) {
        finding?.cancel()
        finding = null
        wanted = false
        looking = false
        current?.takeIf { it !== t }?.let { c -> before.removeAll { it.key == c.key }; before.add(0, c); while (before.size > 50) before.removeAt(before.size - 1); cachedHistory = null; again = false }
        current = t
        heardOne = t
        loaded = true
        resumeAt = from
        length = t.duration
        busy = !Engine.player.isPlaying && Engine.player.playWhenReady
        songSound()
        version++
        if (!Stage.far) LyricsNow.load(t, t.duration)
        saveSoon()
        next()
        if (endsHere()) findMore()
    }

    /** What comes after this one is handed to the player, so it starts without a gap; its download starts a little later. */
    private fun next() {
        if (!Engine.ready || !loaded) return
        val n = peek()
        val c = current
        Yield.scope
        nextJob?.cancel()
        if (n != null) Yt.warm(n)
        nextJob = Yield.later(1200) {
            if (repeat == Repeat.One) Engine.next(c) else Engine.next(peek())
            (coming(4).map { it.song }.asReversed() + listOfNotNull(c)).forEach { Ai.look(it, false) }
            Yield.work({ Yt.nowPlaying(listOfNotNull(c, n).mapNotNull(Yt::known)); c?.let { s -> Yt.known(s)?.takeIf { s.localPath == null }?.let { Cache.remember(it, s) } } }) {}
        }
    }
    private var nextJob: Job? = null

    // ---------------------------------------------------------------- the queue

    private fun changed() { version++; saveSoon(); next(); Sync.shown() }

    class Coming(val song: Track, val queued: Boolean, val at: Int)
    /** What's coming: first what you queued, then the list. */
    fun coming(max: Int = Int.MAX_VALUE): List<Coming> {
        version
        val out = ArrayList<Coming>()
        queued.forEachIndexed { i, s -> out += Coming(s, true, i) }
        for (p in at + 1 until order.size) { if (out.size >= max) break; out += Coming(list[order[p]], false, p) }
        return out.take(max)
    }
    val history: List<Track> get() { version; return before }
    /** Whether what comes next was found for you, rather than in a list you played. */
    fun isFound(c: Coming) = !c.queued && order.getOrElse(c.at) { 0 } >= pickedFrom
    fun isPick(t: Track) = t.key in picks
    private val comingCount get() = queued.size + (order.size - at - 1).coerceAtLeast(0)

    private fun peek(): Track? = queued.firstOrNull() ?: (order.getOrNull(at + 1) ?: if (repeat == Repeat.All) order.firstOrNull() else null)?.let { list[it] }

    fun queue(all: List<Track>, next: Boolean) {
        val songs = withoutAi(all)
        if (songs.isEmpty()) return
        val what = if (songs.size == 1) "“${songs[0].title}”" else tf("{0} songs", songs.size)
        if (next) queued.addAll(0, songs) else queued.addAll(songs)
        cachedUpNext = null
        Yield.done(tf(if (next) "{0} plays next" else "Queued {0}", what))
        if (current == null) skip(true) else changed()
    }

    fun play(c: Coming) {
        if (c.queued) { if (c.at >= queued.size) return; val s = queued.removeAt(c.at); cachedUpNext = null; start(s, 0.0, false) } else { val i = order.getOrNull(c.at) ?: return; at = c.at; start(list[i], 0.0, false) }
    }

    fun takeOut(c: Coming) {
        if (c.queued) {
            if (c.at >= queued.size) return
            val s = queued.removeAt(c.at)
            cachedUpNext = null
            changed()
            Yield.offer(tf("“{0}” is out of the queue. Undo?", s.title)) { queued.add(c.at.coerceAtMost(queued.size), s); cachedUpNext = null; changed() }
        } else {
            if (c.at <= at || c.at >= order.size) return
            val i = order.removeAt(c.at)
            val of = list
            cachedOrder = null
            changed()
            Yield.offer(tf("“{0}” is out of the queue. Undo?", list[i].title)) { if (list === of) { order.add(c.at.coerceIn(at + 1, order.size), i); cachedOrder = null; changed() } }
        }
    }

    /** Moves a row of what's coming. Everything up to the last song you queued becomes your queue; the list's songs after that stay the list's, in their new order. */
    fun move(from: Int, to: Int) {
        val shown = coming().toMutableList()
        if (from !in shown.indices || to !in shown.indices || from == to) return
        shown.add(to, shown.removeAt(from))
        val last = shown.indexOfLast { it.queued } + 1
        val rest = shown.drop(last).map { order[it.at] }
        val mine = shown.take(last).map { it.song }
        while (order.size > at + 1) order.removeAt(order.size - 1)
        order.addAll(rest)
        queued = ArrayList(mine)
        cachedOrder = null
        cachedUpNext = null
        changed()
    }

    /** Songs turned down leave the queue too, if they were picked and not chosen by you. What's made with AI and hidden leaves it in any case: it doesn't play. */
    fun dropTurnedDown(r: Not.Rules) {
        val (now, n) = at to order.size + queued.size
        if (queued.removeAll(Ai::hides)) cachedUpNext = null
        order = ArrayList(order.filterIndexed { p, i ->
            val stays = p == now || !Ai.hides(list[i]) && (p < now || i < pickedFrom && !isPick(list[i]) || !r.song(list[i]) && !(Yield.set.taste.useSkips && com.yesd3v.yieldmusic.data.Habits.now.out(list[i])))
            if (!stays && p < now) at--
            stays
        })
        if (order.size + queued.size != n) { cachedOrder = null; changed() }
    }

    fun clear() {
        val (q, rest, of) = Triple(queued, order.drop(at + 1), list)
        queued = ArrayList()
        order = ArrayList(order.take(at + 1))
        cachedUpNext = null
        cachedOrder = null
        changed()
        Yield.offer(t("The queue is empty. Undo?")) { queued = q; cachedUpNext = null; if (list === of) { order.addAll(rest); cachedOrder = null }; changed() }
    }

    /** Off, shuffle, smart shuffle (songs like the list's mixed in), off again. */
    fun toggleShuffle() {
        shuffleOnce = false
        if (shuffle && !smart && Yield.set.taste.smartShuffle) {
            smart = true
            Yield.done(t("Smart shuffle: songs like these are mixed in"))
            mixIn()
            return shown()
        }
        val now = order.getOrNull(at.coerceAtLeast(0))?.let { list[it] }
        if (smart) {
            smart = false
            if (picks.isNotEmpty()) { val p = picks; picks = HashSet(); list = ArrayList(list.filter { it.key !in p || it.key == now?.key }); cachedContext = null; cachedPicks = null }
        }
        shuffle = !shuffle
        if (list.isNotEmpty()) arrange(list.indexOfFirst { it.key == now?.key }.coerceAtLeast(0))
        changed()
        shown()
    }

    /** One in a few songs to come is one like the list's own. */
    private fun mixIn() {
        val seeds = list.filter { it.localPath == null }.shuffled().take(4)
        val of = list
        val known = list.mapTo(HashSet()) { squash(cleanTitle(it.title)) }
        val rules = Yield.set.taste
        Yield.work({ seeds.flatMap { s -> runCatching { Ytm.radio(Yt.videoId(s), null, 40) }.getOrDefault(emptyList()) }.filter { squash(cleanTitle(it.title)) !in known && rules.allows(it) }.distinctBy { it.key }.shuffled() }) { r ->
            val found = r.getOrDefault(emptyList()).iterator()
            if (!smart || list !== of || !found.hasNext()) return@work
            val ahead = order.drop(at + 1)
            order = ArrayList(order.take(at + 1))
            val every = rules.smartEvery.coerceIn(2, 4)
            ahead.forEachIndexed { n, i ->
                if (n % every == every - 1 && found.hasNext()) { val s = found.next(); picks += s.key; list += s; order += list.size - 1 }
                order += i
            }
            cachedContext = null
            cachedPicks = null
            cachedOrder = null
            changed()
        }
    }

    fun cycleRepeat() {
        repeat = when (repeat) { Repeat.Off -> Repeat.All; Repeat.All -> Repeat.One; Repeat.One -> Repeat.Off }
        changed()
        shown()
    }

    // ---------------------------------------------------------------- on to the next

    /** Whether nothing comes after the playing song, so songs like it are wanted. */
    private fun endsHere() = Yield.set.taste.keepPlaying && !exhausted && repeat == Repeat.Off && comingCount == 0 && !Yield.cutOff

    fun skip(byHand: Boolean) {
        if (sleepAfter && !byHand) { sleepAfter = false; stopHere(); return }
        if (queued.isNotEmpty()) { byItself = true; val s = queued.removeAt(0); cachedUpNext = null; return start(s, 0.0, false) }
        if (order.isEmpty()) return
        if (at + 1 < order.size) at++
        else if (repeat == Repeat.All) at = 0
        else if (Yield.set.taste.keepPlaying && !exhausted && !Yield.cutOff) { wanted = true; busy = true; if (finding == null) findMore(); return }
        else if (byHand) at = 0
        else return stopHere()
        val s = list[order[at]]
        if (staysSilent(s)) return stopHere() // (only the one that just played was left)
        byItself = true
        start(s, 0.0, false)
    }

    private fun stopHere() { resumeAt = 0.0; loaded = false; if (Engine.ready) Engine.stop(); busy = false; playing = false; shown() }

    /** Finds songs like the playing one, for after it. */
    private fun findMore() {
        val s = current ?: return
        looking = true
        val known = (list + before + s).mapTo(HashSet()) { squash(cleanTitle(it.title)) }
        val rules = Yield.set.taste
        finding = Yield.work({ Ytm.radio(Yt.videoId(s), null, 60).drop(1).filter { rules.allows(it) && squash(cleanTitle(it.title)) !in known } }) { r ->
            looking = false
            finding = null
            val found = r.getOrDefault(emptyList())
            exhausted = found.isEmpty()
            pickedFrom = minOf(pickedFrom, list.size)
            for (f in found) { list += f; order += list.size - 1 }
            cachedContext = null
            cachedPicks = null
            cachedOrder = null
            if (wanted) { wanted = false; skip(false) } else changed()
        }
    }

    fun previous() {
        if (position > 3 || order.isEmpty()) return seek(0.0)
        at = if (at > 0) at - 1 else order.size - 1
        start(list[order[at]], 0.0, false)
    }

    fun toggle() {
        val c = current ?: return
        if (!loaded && Ai.hides(c)) return giveWay()
        Yt.knock()
        if (!loaded || !Engine.ready || Engine.player.mediaItemCount == 0 || Engine.player.playerError != null) return start(c, resumeAt, false)
        wake()
        Engine.player.playWhenReady = !Engine.player.playWhenReady
        saveSoon()
    }
    /** Play, and nothing else: pressed while a song still loads it goes on loading. */
    fun on() {
        val p = if (loaded && Engine.ready) Engine.player else return toggle()
        if (p.playWhenReady && p.playerError == null && p.playbackState != androidx.media3.common.Player.STATE_ENDED && p.playbackState != androidx.media3.common.Player.STATE_IDLE) return
        toggle()
    }
    fun pause() { if (Engine.ready) Engine.player.pause() }

    /** Goes up with every jump to another place in the song: what shows the time looks again, also while it's paused. */
    var jumps by mutableIntStateOf(0)
        private set
    fun seek(to: Double) {
        if (!loaded || !Engine.ready) resumeAt = to.coerceAtLeast(0.0) else Engine.player.seekTo((to * 1000).toLong().coerceAtLeast(0))
        jumps++
        saveSoon()
        Sync.shown()
    }

    fun radio(s: Track) {
        val n = Yield.working(tf("Starting a radio from “{0}”", s.title))
        val rules = Yield.set.taste
        Yield.work({ val id = Yt.videoId(s); listOf(s) + Ytm.radio(id, null, 100).filter { it.youtubeId != id && rules.allows(it) } }) { r -> Yield.drop(n); r.onSuccess { Stage.list(it, 0, true) }.onFailure { Yield.fail(t("Couldn't start the radio"), it) } }
    }
    fun artistMix(r: Pair<String?, String?>) = Yield.work({ Ytm.radio(r.first, r.second, 100) }) { g -> g.onSuccess { Stage.list(it, 0, true) }.onFailure { Yield.fail(t("Couldn't start the radio"), it) } }

    // ---------------------------------------------------------------- what the player says

    override fun onState() {
        val p = Engine.player
        playing = p.isPlaying
        busy = p.playWhenReady && !p.isPlaying && loaded && p.playerError == null && p.playbackState != androidx.media3.common.Player.STATE_ENDED
        if (playing) { failures = 0; tries = 0; keepPlace() }
        if (!playing) saveSoon()
        shown()
    }

    override fun onLength(seconds: Double) {
        if (seconds > 1) length = seconds
        if (!Stage.far) current?.let { LyricsNow.load(it, seconds) }
    }

    /** The next song took over by itself. */
    override fun onNext() {
        record(whole = true)
        if (repeat == Repeat.One) { Engine.tidy(); current?.let { took(it, 0.0) }; return }
        val t = Engine.player.currentMediaItem?.let { Engine.songs[it.mediaId] } ?: return
        if (sleepAfter) { sleepAfter = false; pause() }
        if (queued.firstOrNull()?.key == t.key) { queued.removeAt(0); cachedUpNext = null } else if (at + 1 < order.size) at++ else at = 0
        Engine.tidy()
        came = true
        took(t, 0.0)
    }

    override fun onEnded() {
        record(whole = true)
        val c = current
        if (repeat == Repeat.One && c != null) start(c, 0.0, false) else skip(false)
    }

    override fun onTrouble(e: Throwable) {
        val s = current ?: return
        Store.log("play: ${s.title}: ${e.message}")
        val at = position
        // This one is over: it's the next that didn't come. That one gets its own tries, and is the one that's named.
        if (length > 0 && at > length - 1.5 && repeat != Repeat.One && (comingCount > 0 || repeat == Repeat.All)) { record(whole = true); return skip(false) }
        if (e is Trouble.Down || Yield.cutOff) {
            // Every other song from the internet would fail the same way. This one is tried a few times, then it's on to what's on this phone.
            Net.doubt()
            tries++
            if (tries > 3 || Net.offline) { tries = 0; return goOnHere() }
            val n = Yield.working(tf("No internet, trying again ({0} of {1})", tries, 3))
            Yield.later(1200L * tries) { Yield.drop(n); if (current === s) start(s, at, false) }
            return
        }
        if (e is Trouble.Refused) {
            // It's not this song: every other one would be refused just as well. That's usually over in a moment.
            if (tries >= WAITS.size) { tries = 0; busy = false; return Yield.fail(tf("Couldn't fetch “{0}”", s.title), e) }
            val n = Yield.working(tf("YouTube is refusing right now, trying again ({0} of {1})", tries + 1, WAITS.size))
            Yield.later(WAITS[tries++]) { Yield.drop(n); if (current === s && !playing && Engine.player.playWhenReady) start(s, at, false) }
            return
        }
        if (e is Trouble.NoSearch) return noSearch(s)
        // It broke off in the middle: fetched again and continued from there, once.
        if (!again && at > 1) { again = true; return start(s, at, false) }
        failures++
        if (failures >= 5) { failures = 0; busy = false; return Yield.fail(t("5 songs in a row couldn't be fetched, so playback stopped"), e) }
        Yield.fail(tf("Couldn't fetch “{0}”", s.title), e)
        Yield.later(800) { if (current === s) skip(false) }
    }

    /** Only searches are turned away: songs that were looked up before still play. A list goes on with those by itself, and a song that was tapped is tried again later. */
    private fun noSearch(s: Track) {
        if (came) nextKnown()?.let {
            val now = System.nanoTime()
            if (toldKnown == 0L || now - toldKnown > 600_000_000_000) { toldKnown = now; Yield.tell(t("YouTube takes no searches right now, so it goes on with songs Yield knows already")) }
            byItself = true
            return start(it, 0.0, false)
        }
        val rest = Asked.rests
        val minutes = ((rest + 59_999) / 60_000).coerceAtLeast(1).toInt()
        val words = if (minutes == 1) t("YouTube is turning this connection away. Trying again in a minute") else tf("YouTube is turning this connection away. Trying again in {0} minutes", minutes)
        busy = false
        if (queued.any(::stillPlays) || order.any { stillPlays(list[it]) }) Yield.offer(words) { nextKnown()?.let { byItself = true; start(it, 0.0, false) } } else Yield.tell(words)
        Yield.later(rest + 1000) { if (current === s && !playing && Engine.player.playWhenReady) { byItself = true; start(s, 0.0, false) } }
    }
    private var toldKnown = 0L
    private fun stillPlays(t: Track) = Yield.isHere(t) || !Yt.turnedAway && Yt.known(t) != null
    /** The next song that needs no search; the list goes on from there. */
    private fun nextKnown(): Track? {
        val q = queued.indexOfFirst(::stillPlays)
        if (q >= 0) { val s = queued.removeAt(q); cachedUpNext = null; return s }
        val o = ((at + 1 until order.size) + if (repeat == Repeat.All) 0..at.coerceAtMost(order.size - 1) else IntRange.EMPTY).firstOrNull { stillPlays(list[order[it]]) } ?: return null
        at = o
        return list[order[o]]
    }

    private val WAITS = longArrayOf(4000, 9000, 20_000)
    private var stranded = false
    /** Without the internet: on with what's on this phone, and if that's nothing, everything stops. */
    private fun goOnHere() {
        val q = queued.indexOfFirst(Yield::isHere)
        val o = (at + 1 until order.size).firstOrNull { Yield.isHere(list[order[it]]) }
        stranded = true
        if (q >= 0) { Yield.tell(t("No internet, so on to songs that are on this phone")); val s = queued.removeAt(q); cachedUpNext = null; return start(s, 0.0, false) }
        if (o != null) { at = o; Yield.tell(t("No internet, so on to songs that are on this phone")); return start(list[order[o]], 0.0, false) }
        busy = false
        Yield.fail(t("No internet, and nothing else in the queue is on this phone. Paused"))
    }
    fun missed() { if (stranded) { stranded = false; Yield.done(t("Back online")) }; LyricsNow.missed() }

    // ---------------------------------------------------------------- sound

    /** The sound this song has: its own, or the one for every song. */
    val ownSound get() = pref?.sound
    fun sound() {
        if (!Engine.ready) return
        val s = Yield.set
        Engine.setFx((ownSound?.let { s.copy(sound = it) } ?: s).fx)
        Engine.player.setHandleAudioBecomingNoisy(s.pauseOnUnplug)
    }
    private fun songSound() {
        sound()
        val c = current ?: return
        // (A lossless file is left as it is.)
        if (Local.lossless(c) != null) { Engine.effects.lufs = null; return }
        Engine.effects.lufs = Yt.loudnessOf(c)
        if (Engine.effects.lufs == null) Yield.later(1500) { if (current === c) Engine.effects.lufs = Yt.loudnessOf(c) }
    }
    fun change(f: Sound.() -> Sound) {
        val own = ownSound
        if (own != null) { pref { it.copy(sound = own.f()) }; sound() } else Yield.change { copy(sound = sound.f()) }
    }
    val soundNow get() = ownSound ?: Yield.set.sound
    fun ownSound(on: Boolean) { pref { it.copy(sound = if (on) Yield.set.sound else null) }; sound() }

    fun prefOf(t: Track?) = t?.let { prefs[it.key] }
    fun pref(f: (SongPref) -> SongPref) = pref(current, f)
    fun pref(of: Track?, f: (SongPref) -> SongPref) {
        val c = of ?: return
        val new = f(prefs[c.key] ?: SongPref(c.title, c.artist))
        prefs = if (new.empty) prefs - c.key else prefs + (c.key to new)
        Store.save("songs.json") { prefs.mapValues { it.value.json() } }
    }

    fun prefsJson() = prefs.mapValues { it.value.json() }
    /** What was set for single songs on another device. What's set here stays. */
    fun bringPrefs(j: Json) = putPrefs(j.map.mapValues { SongPref.read(Json(it.value)) }.filterValues { !it.empty } + prefs)
    fun putPrefs(all: Map<String, SongPref>) { prefs = all; Store.save("songs.json") { prefsJson() }; sound() }

    // ---------------------------------------------------------------- sleep

    private var sleepJob: Job? = null
    fun sleep(minutes: Int?) {
        sleepJob?.cancel()
        sleepAt = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        if (minutes != null) sleepJob = Yield.later(minutes * 60_000L) { sleepAt = null; pause(); Yield.tell(t("Sleep timer: paused")) }
    }

    // ---------------------------------------------------------------- what was listened to, and where it stood

    private fun record(whole: Boolean = false) {
        val s = heardOne ?: return
        heardOne = null
        val p = if (whole) length else position
        if (p < 1) return
        val part = if (length > 0) (p / length).coerceIn(0.0, 1.0) else 0.0
        Yield.heard = (listOf(Listen(s.key, s.spotifyId, s.title, s.artist, Links.cover(s), Store.now(), part, Math.round(p).toDouble())) + Yield.heard).take(2000)
        Store.save("listening.json") { Yield.heard.map { it.json() } }
        Stats.add(s, p, part)
        Yield.heard.firstOrNull()?.let(Sync::played)
        Yield.learnHabits()
    }

    /** Where the song is, is remembered every few seconds, so it goes on from there whatever happens. */
    private var placing: Job? = null
    private fun keepPlace() { if (placing?.isActive != true) placing = Yield.scope.launch { while (true) { kotlinx.coroutines.delay(12_000); if (!playing) break; save() } } }

    private var saving: Job? = null
    private fun saveSoon() { if (saving?.isActive != true) saving = Yield.later(1500) { save() } }
    fun save() {
        val c = current ?: return
        val l = cachedContext ?: list.map { it.json() }.also { cachedContext = it }
        val o = cachedOrder ?: order.toList().also { cachedOrder = it }
        val a = at
        val q = cachedUpNext ?: queued.map { it.json() }.also { cachedUpNext = it }
        val b = cachedHistory ?: before.map { it.json() }.also { cachedHistory = it }
        val cc = if (cachedCurrentTrack === c) cachedCurrentJson ?: c.json().also { cachedCurrentJson = it } else c.json().also { cachedCurrentTrack = c; cachedCurrentJson = it }
        val once = shuffleOnce
        val (pos, sh, sm, re) = listOf(position, shuffle, smart, repeat.ordinal)
        val pk = cachedPicks ?: list.indices.filter { list[it].key in picks }.also { cachedPicks = it }
        Store.save("session.json") {
            obj("Context" to l, "Order" to o, "OrderPos" to a, "UpNext" to q, "History" to b, "Current" to cc,
                "PositionSeconds" to pos, "Shuffle" to sh, "ShuffleOnce" to once, "SmartShuffle" to sm, "Picks" to pk, "Repeat" to re)
        }
    }

    fun restore(j: Json) {
        prefs = Store.load("songs.json").map.mapValues { SongPref.read(Json(it.value)) }
        val c = j["Current"].takeIf { !it.isNull }?.let(Track::read) ?: return
        list = ArrayList(Track.list(j["Context"]))
        val o = j["Order"].list.mapNotNull { it.int }
        order = ArrayList(if (o.all { it in list.indices }) o else list.indices.toList())
        at = (j["OrderPos"].int ?: 0).coerceIn(-1, order.size - 1)
        queued = ArrayList(Track.list(j["UpNext"]))
        before = ArrayList(Track.list(j["History"]))
        picks = j["Picks"].list.mapNotNullTo(HashSet()) { list.getOrNull(it.int ?: -1)?.key }
        cachedContext = null; cachedOrder = null; cachedUpNext = null; cachedHistory = null; cachedPicks = null; cachedCurrentTrack = null; cachedCurrentJson = null
        shuffle = j["Shuffle"].bool ?: false
        smart = shuffle && j["SmartShuffle"].bool ?: false
        // (Up to 2027.1.1 it wasn't said where it came from, and it stayed on for good.)
        shuffleOnce = shuffle && j["ShuffleOnce"].bool ?: !smart
        repeat = Repeat.entries[(j["Repeat"].int ?: 0).coerceIn(0, 2)]
        resumeAt = j["PositionSeconds"].num ?: 0.0
        length = c.duration
        current = c
        dropTurnedDown(Not.rules)
        version++
        if (!Stage.far) LyricsNow.load(c, c.duration)
        Yt.warm(c, whole = true) // so pressing play starts at once
    }

    /** The lock screen shows what changed. */
    fun shown() { PlaybackService.refresh(); Sync.shown() }
}

/** How much was listened to. */
object Stats {
    var since by mutableStateOf("")
        private set
    var seconds by mutableStateOf(0.0)
        private set
    var plays by mutableStateOf(0L)
        private set
    private val songs = HashSet<String>()
    private var songsList: List<String>? = null
    val songCount get() = songs.size
    private var open = false
    @Synchronized
    private fun open() {
        if (open) return
        open = true
        val j = Store.load("listening-stats.json")
        since = j["Since"].str ?: ""; seconds = j["Seconds"].num ?: 0.0; plays = j["Plays"].long ?: 0
        j["Songs"].list.mapNotNullTo(songs) { it.str }
        songsList = null
    }
    fun look() = open()
    @Synchronized
    fun add(t: Track, at: Double, part: Double) {
        open()
        if (since.isEmpty()) since = Store.now()
        seconds += at
        if (at >= 30 || part >= 0.5) { plays++; if (songs.add(t.key)) songsList = null }
        save()
    }
    private fun save() { val now = json(); Store.save("listening-stats.json") { now } }
    /** Songs that were heard on another device. `count`: their time isn't in here yet. */
    @Synchronized
    fun heard(all: List<Listen>, count: Boolean) {
        open()
        var dirty = false
        for (l in all) {
            val ds = l.seconds.coerceIn(0.0, 86_400.0)
            if (count && ds > 0) { seconds += ds; dirty = true }
            if (l.seconds >= 30 || l.fraction >= 0.5) {
                if (count) { plays++; dirty = true }
                if (songs.add(l.key)) { songsList = null; dirty = true }
            }
        }
        if (dirty) save()
    }
    @Synchronized
    fun atLeast(seconds: Double, plays: Long, since: String) {
        open()
        var dirty = false
        if (seconds > this.seconds) { this.seconds = seconds; dirty = true }
        if (plays > this.plays) { this.plays = plays; dirty = true }
        if (since.length >= 10 && (this.since.isEmpty() || since < this.since)) { this.since = since; dirty = true }
        if (dirty) save()
    }
    @Synchronized
    fun json(): Map<String, Any?> {
        open()
        val list = songsList ?: songs.toList().also { songsList = it }
        return obj("Since" to since, "Seconds" to seconds, "Plays" to plays, "Songs" to list)
    }
    /** What was heard on another device. (The larger of the two: the same can come twice.) */
    @Synchronized
    fun bring(j: Json) {
        open()
        var dirty = false
        val s = j["Seconds"].num ?: 0.0
        val p = j["Plays"].long ?: 0
        if (s > seconds) { seconds = s; dirty = true }
        if (p > plays) { plays = p; dirty = true }
        j["Since"].str?.takeIf { it.isNotEmpty() && (since.isEmpty() || it < since) }?.let { since = it; dirty = true }
        for (e in j["Songs"].list) e.str?.let { if (songs.add(it)) { songsList = null; dirty = true } }
        if (dirty) save()
    }
    @Synchronized
    fun put(j: Json) { open(); since = j["Since"].str ?: ""; seconds = j["Seconds"].num ?: 0.0; plays = j["Plays"].long ?: 0; songs.clear(); j["Songs"].list.mapNotNullTo(songs) { it.str }; songsList = null; save() }
}

/** The lyrics of what's playing. */
@Stable
object LyricsNow {
    var all by mutableStateOf<List<Lyrics>>(emptyList())
        private set
    var pick by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    var translated by mutableStateOf<List<String>>(emptyList())
        private set
    private var of = ""
    private var ofLength = 0.0
    private var down = false
    private var job: Job? = null
    private var translateJob: Job? = null

    val now get() = all.getOrNull(pick)
    val lines get() = now?.lines ?: emptyList()

    fun load(t: Track, length: Double) {
        val mine = t.localPath != null || Offline.has(t.key)
        if (of == t.key && (length < 1 || kotlin.math.abs(ofLength - length) <= 1 || (mine && all.isNotEmpty() && LyricsFinder.isKept(t))) && !down) {
            if (length >= 1) ofLength = length
            return
        }
        val same = of == t.key
        of = t.key
        ofLength = length
        job?.cancel()
        if (!same) { translateJob?.cancel(); translateJob = null; translating = false; all = emptyList(); pick = 0; translated = emptyList() }
        if (length < 1) { busy = true; return } // (how long it is comes with the song)
        busy = all.isEmpty()
        down = false
        job = Yield.work({
            val kept = if (mine) LyricsFinder.kept(t)?.takeIf { it.isNotEmpty() } else null
            if (kept != null) return@work kept
            val video = if (Net.gone) Yt.known(t) else runCatching { Yt.videoId(t) }.getOrNull()
            LyricsFinder.fetch(t, length, video) { first -> Yield.scope.launchIf({ of == t.key && all.isEmpty() }) { all = listOf(first); busy = false } }.also { if (mine && it.isNotEmpty()) LyricsFinder.keep(t, it) }
        }) { r ->
            if (of != t.key) return@work
            busy = false
            r.onSuccess { if (it.isNotEmpty() || all.isEmpty()) { all = it; choose(); translate() } }.onFailure { down = it is Trouble.Down; if (down) Net.doubt() else of = ""; Store.log("lyrics: ${it.message}") }
        }
    }
    private fun kotlinx.coroutines.CoroutineScope.launchIf(still: () -> Boolean, act: () -> Unit) = Engine.post { if (still()) act() }

    fun missed() { if (down) Stage.current?.let { load(it, Stage.length) } }
    /** Nothing is on. */
    fun forget() { job?.cancel(); translateJob?.cancel(); translateJob = null; translating = false; of = ""; all = emptyList(); pick = 0; translated = emptyList(); busy = false; down = false }

    /** Which of the lyrics found show: this song's own choice, else the place Settings says to look first. */
    private fun choose() { val want = Play.prefOf(Stage.current)?.from ?: Yield.set.lyricsFirst; pick = all.indexOfFirst { it.source == want }.coerceAtLeast(0) }
    fun choose(at: Int) { pick = at; Play.pref(Stage.current) { it.copy(from = all.getOrNull(at)?.source) }; translate() }

    val shift get() = (Play.prefOf(Stage.current)?.shift ?: 0) / 1000.0
    fun shift(by: Double) = Play.pref(Stage.current) { it.copy(shift = if (by == 0.0) 0 else it.shift + Math.round(by * 1000).toInt()) }

    var translating by mutableStateOf(false)
        private set
    /** `asked`: somebody just switched it on, so they're told when there's nothing to translate. */
    fun translate(asked: Boolean = false) {
        translateJob?.cancel()
        translateJob = null
        translated = emptyList()
        translating = false
        if (!Yield.set.translateLyrics) return
        val texts = lines.map { it.text }
        if (texts.isEmpty()) return
        val (key, p, to) = Triple(of, pick, Yield.set.translateTo)
        translating = true
        translateJob = Yield.work({ LyricsFinder.translate(texts, to) }) { r ->
            if (of != key || pick != p || Yield.set.translateTo != to || !Yield.set.translateLyrics) return@work
            translating = false
            translated = r.getOrDefault(emptyList()).mapIndexed { i, s -> if (squash(s) == squash(texts.getOrElse(i) { "" })) "" else s }
            if (!asked) return@work
            val language = Lang.all.firstOrNull { it.first == to }?.second ?: to
            if (r.isFailure) Yield.fail(t("Couldn't translate the lyrics"), r.exceptionOrNull()) else if (translated.count { it.isNotEmpty() } < translated.size / 5) Yield.offer("${tf("These lyrics are in {0} already", language)}  ·  ${t("Pick another language")}") { com.yesd3v.yieldmusic.ui.Sheet.words = true }
        }
    }
}
