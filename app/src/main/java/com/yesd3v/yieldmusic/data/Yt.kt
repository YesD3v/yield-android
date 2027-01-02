// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One answer per key: asked for twice, it's worked out once. Failures aren't remembered. */
class Once<K : Any, V>(private val life: Long) {
    private class Slot<V>(val answer: CompletableFuture<V>, val at: Long)
    private val slots = ConcurrentHashMap<K, Slot<V>>()
    @Volatile private var swept = 0L

    private fun sweep(now: Long) {
        swept = now
        for ((k, s) in slots) if (s.answer.isDone && now - s.at >= life) slots.remove(k, s)
    }

    fun get(key: K, work: () -> V): V {
        val now = System.currentTimeMillis()
        if (slots.size > 32 || now - swept >= life) sweep(now)
        val mine = Slot(CompletableFuture<V>(), now)
        val there = slots.compute(key) { _, old -> if (old != null && mine.at - old.at < life) old else mine }!!
        if (there === mine) {
            try { mine.answer.complete(work()) } catch (e: Throwable) { slots.remove(key, mine); mine.answer.completeExceptionally(e) }
        }
        try { return there.answer.get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }
    /** What's worked out already. */
    fun ready(key: K): V? {
        val s = slots[key] ?: return null
        if (System.currentTimeMillis() - s.at >= life) { if (s.answer.isDone) slots.remove(key, s); return null }
        return s.answer.takeIf { it.isDone && !it.isCompletedExceptionally }?.get()
    }
    fun forget(key: K) { slots.remove(key) }
    fun clear() = slots.clear()
    fun keep(which: (K, V?) -> Boolean) { for ((k, s) in slots) if (!which(k, s.answer.takeIf { it.isDone && !it.isCompletedExceptionally }?.get())) slots.remove(k, s) }
}

/** Thread-safe bounded LRU map. */
internal class Lru<K : Any, V : Any>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
    }
    @Synchronized operator fun get(k: K): V? = map[k]
    @Synchronized fun put(k: K, v: V): V? = map.put(k, v)
    @Synchronized operator fun set(k: K, v: V) { map[k] = v }
    @Synchronized fun putIfAbsent(k: K, v: V): V? = map.putIfAbsent(k, v)
    @Synchronized fun snapshot(): Map<K, V> = LinkedHashMap(map)
}

enum class Quality { High, Normal, Saver }

/** A song's file, filling as it downloads. A reader that gets ahead of the download waits for it. */
class SongFile(val id: String, val length: Long, val extension: String, seconds: Double) {
    val seconds = if (seconds > 1) seconds else length / 16000.0
    val file = File(Yt.incoming, "$id-${System.nanoTime()}.$extension")
    private val disk = RandomAccessFile(file, "rw")
    private val lock = ReentrantLock()
    private val more = lock.newCondition()
    @Volatile var available = 0L
        private set
    @Volatile var failed: IOException? = null
        private set
    @Volatile var speed = 0.0
    private var closed = false
    /** When it was asked for. */
    val since = System.nanoTime()

    val complete get() = available >= length
    private val perSecond get() = length / seconds

    fun append(b: ByteArray, n: Int) = lock.withLock {
        val k = min(n.toLong(), length - available).toInt()
        if (k <= 0 || closed) return@withLock
        disk.seek(available)
        disk.write(b, 0, k)
        available += k
        more.signalAll()
    }
    fun fail(e: IOException) = lock.withLock { if (failed == null) failed = e; more.signalAll() }

    /** Waits until there's something at `at`; how much, or -1 at the end. */
    fun waitFor(at: Long, stop: () -> Boolean): Long {
        if (at >= length) return -1
        val since = System.nanoTime()
        lock.withLock {
            while (available <= at) {
                failed?.let { throw it }
                if (stop() || closed) throw IOException("closed")
                if (System.nanoTime() - since > 300_000_000_000) throw Trouble.Down("nothing came for five minutes")
                more.awaitNanos(50_000_000)
            }
            return available - at
        }
    }

    /** Enough is in to start, and at this speed the rest arrives before the music needs it. A slow connection builds up a lead first. */
    fun canStart(waited: Long): Boolean {
        val have = available.toDouble()
        if (have >= length) return true
        if (have < max(32.0 * 1024, perSecond * 1.0)) return false
        return speed > 0 && (length - have) / (speed * 0.8) <= seconds || waited > 6000 && have >= perSecond * 5
    }

    /** It's all in and somewhere else: the file it came in with goes once nobody reads it any more. */
    fun drop() = lock.withLock { if (!closed) { closed = true; runCatching { disk.close() } } ; file.delete(); more.signalAll() }
}

/** What a song plays from. */
sealed class Source {
    class Whole(val path: String) : Source()
    class Coming(val song: SongFile) : Source()
}

/** An upload that may be a song. */
data class Candidate(val id: String, val title: String, val artists: String, val duration: Double, val explicit: Boolean?, val music: Boolean, val image: String?) {
    fun titleFits(title: String): Boolean {
        val want = squash(title)
        if (want.isEmpty()) return this.title.contains(title, true)
        return if (music) squash(cleanTitle(this.title)) == want else want in squash(this.title)
    }
    private fun artistFits(t: Track): Boolean {
        fun plain(s: String) = s.lowercase().filter { !it.isWhitespace() }
        val hay = plain("$artists $title")
        return t.artist.split(',').map(::plain).any { it.isNotEmpty() && it in hay }
    }
    fun isSong(t: Track, title: String) = titleFits(title) && artistFits(t)

    fun score(rank: Int, t: Track, title: String): Double {
        val (said, who, original) = Triple(this.title.lowercase(), artists.lowercase(), t.title.lowercase())
        var s = rank * -2.0
        if (titleFits(title)) s += 30
        s += if (artistFits(t)) 20 else -60
        if (who.endsWith("- topic")) s += 25
        if ("official audio" in said) s += 5
        s -= 25 * UNWANTED.count { it in said && it !in original }
        // Clean versions mute the swearing: only when Spotify's version is clean too.
        if (explicit != null) s += when (t.explicit) { true -> if (explicit) 40 else -40; false -> if (explicit) -10 else 0; null -> if (explicit) 10 else 0 }
        if (duration > 0 && t.duration > 0) {
            val apart = abs(duration - t.duration)
            s -= min(apart, 180.0) * 0.5
            if (apart <= 3) s += 15
        }
        return s
    }

    /** What's doubtful about it, for this song. */
    fun doubt(t: Track): String? {
        val (said, original) = title.lowercase() to t.title.lowercase()
        UNWANTED.firstOrNull { w -> w !in original && Regex("(?<![\\p{L}\\p{N}])${Regex.escape(w)}(?![\\p{L}\\p{N}])").containsMatchIn(said) }?.let { return tf("It says “{0}”", it) }
        val apart = duration - t.duration
        if (duration > 0 && t.duration > 0 && abs(apart) > 6) return tf(if (apart > 0) "{0} seconds longer than it should be" else "{0} seconds shorter than it should be", Math.round(abs(apart)))
        if (t.explicit == true && music && explicit == false) return t("It's the clean version")
        return if (music) null else t("Only a video was found, not the song itself")
    }

    companion object {
        val UNWANTED = listOf("live", "cover", "karaoke", "remix", "sped up", "slowed", "nightcore", "8d", "instrumental", "reaction", "acoustic", "1 hour", "loop", "clean", "radio edit", "censored", "edited version")
        fun of(t: Track) = Candidate(t.youtubeId ?: "", t.title, t.artist, t.duration, t.explicit, true, t.image)
    }
}

/**
 * How much is asked of YouTube when nobody waits for it: whoever asks for a lot at once is turned away, and then songs don't play either. So many an hour go out at once, and
 * from then on one every so often. Like the desktop's `manners.rs`.
 */
class Pace(private val many: Int, private val apart: Long) {
    private val asked = ArrayDeque<Long>()
    private var refused: Long? = null
    @Synchronized
    fun asked(refused: Boolean, now: Long) { asked += now; if (refused) this.refused = now }
    /** How long the next one waits, in milliseconds. Null: it was refused a while ago, so it's for another time. */
    @Synchronized
    fun wait(now: Long): Long? {
        if (refused?.let { now - it < 30 * 60_000L } == true) return null
        while (asked.firstOrNull()?.let { now - it > 3600_000L } == true) asked.removeFirst()
        if (asked.size < many) return 0
        val left = (apart - (now - asked.last())).coerceAtLeast(0)
        if (left == 0L) asked += now // (somebody else who waited as long doesn't go at the same moment)
        return left
    }
}

/** What was asked of YouTube in the last hour, by kind. */
class Count {
    private val all = ArrayDeque<Pair<Long, String>>()
    // (More than this nobody asks in an hour, and if somebody did, it's enough to see that.)
    @Synchronized fun add(kind: String, now: Long) { all += now to (if (kind in KINDS) kind else "other"); if (all.size > 2000) all.removeFirst() }
    @Synchronized fun many(now: Long): Int { while (all.firstOrNull()?.let { now - it.first > 3600_000L } == true) all.removeFirst(); return all.size }
    /** How many of one kind. */
    @Synchronized fun of(kind: String, now: Long): Int { many(now); return all.count { it.second == kind } }
    /** "64: 30 search, 20 next, 14 player" */
    @Synchronized fun say(now: Long) = "${many(now)}: " + all.groupingBy { it.second }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).joinToString { "${it.value} ${it.key}" }
    private companion object { val KINDS = setOf("search", "browse", "next", "player") }
}

/**
 * Whether searches are answered: they're what YouTube refuses first, for the whole connection, while everything else still works. Once one is refused none goes out for a while,
 * longer every time: each of them would only make it last. Somebody who taps gets one all the same, now and then. (Times are in milliseconds.)
 */
class Searches {
    private var until = 0L
    private var times = 0
    private var last: Long? = null
    @Synchronized fun isOpen(now: Long) = now >= until
    /** Whether a search may go out now, which counts as one. */
    @Synchronized fun may(now: Long): Boolean = isOpen(now).also { if (it) last = now }
    @Synchronized fun said(refused: Boolean, now: Long) {
        if (!refused) { until = 0; times = 0 }
        // (Several that were on their way together are one answer.)
        else if (isOpen(now)) until = now + RESTS[times++.coerceAtMost(RESTS.size - 1)] * 1000L
    }
    /** Somebody wants one now: it may go out if the last one is `apart` ago. */
    @Synchronized fun knock(apart: Long, now: Long) { if (last?.let { now - it >= apart } != false) until = 0 }
    /** How long none goes out yet, in milliseconds. */
    @Synchronized fun rests(now: Long) = (until - now).coerceAtLeast(0)
    companion object {
        private val RESTS = intArrayOf(60, 180, 600, 1200, 1800)
        /** Searches are blocked for the whole connection, and asking again can make that last longer. So a tap on a song lets one through only after this long, and "Try again" after a minute. */
        const val TAP = 300_000L
        const val AGAIN = 60_000L
    }
}

/** Only for this phone, and its log: when YouTube refuses, that says what it was too much of. */
object Asked {
    private val count = Count()
    private val searches = Searches()
    fun maySearch() = searches.may(now())
    fun searched(refused: Boolean) = searches.said(refused, now())
    /** Somebody wants it now: one search may go out again, if the last one is long enough ago. */
    fun knock(apart: Long) = searches.knock(apart, now())
    /** How long no search goes out, because YouTube refused one. */
    val rests get() = searches.rests(now())
    /** Whether there's room for a search nobody waits for. */
    val room get() = searches.isOpen(now()) && count.of("search", now()) < 40
    private var said = 0L
    private fun now() = System.nanoTime() / 1_000_000
    fun add(kind: String) = count.add(kind, now())
    /** A lot was asked already: what nobody waits for is left for later. (YouTube takes about a thousand questions an hour from somebody without an account.) */
    val crowded get() = count.many(now()) >= 400
    val words get() = count.say(now())
    @Synchronized
    fun refused(kind: String, code: Int) {
        if (said != 0L && now() - said < 600_000) return
        said = now()
        Store.log("youtube: $kind says $code; asked in the last hour: $words")
    }
}

/**
 * Finds a song on YouTube and streams its audio.
 *
 * YouTube gives everyone who asks a "visitor" id, and refuses the audio of about half of them: the addresses look normal, but answer 403. So
 * a visitor is tried on the end of the one file that's needed, swapped when it's refused, and kept while it works. YouTube's iPhone app gets
 * the same file's address much quicker, but that one only serves the first minute: both are asked at once, the song starts on the quick one,
 * and the rest comes from the other.
 */
object Yt {
    private const val PLAYER = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val VISITOR_AGENT = "com.google.android.youtube/20.10.38 (Linux; U; ANDROID 11) gzip"
    private const val LOOKUP_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    private const val QUICK_AGENT = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
    private const val MAX_VISITORS = 5
    /**
     * This many songs of a list are checked right away. It's the searches YouTube counts: about 130 in 40 minutes were too many (measured on 1 January 2027), and then there are none for
     * anybody in that network, while pages and songs still come.
     */
    const val SEARCHES = 30
    /** How long YouTube isn't asked after it refused, in seconds: longer every time. */
    private val RESTS = longArrayOf(30, 90, 240, 600, 1200)

    private class Stream(val url: String, val itag: Int, val mp4: Boolean, val bitrate: Long, val length: Long, val seconds: Double) {
        val extension get() = if (mp4) "m4a" else "webm"
    }

    lateinit var incoming: File
    private val hands = Executors.newCachedThreadPool { Thread(it, "yt").apply { isDaemon = true } }
    private val streams = Once<String, List<Stream>>(4 * 3600_000L)
    private val quick = Once<String, List<Stream>>(3600_000L)
    private val songs = Once<String, SongFile>(24 * 3600_000L)
    private val matching = Once<String, String>(1000)
    private val matches by lazy { Lru<String, String>(5000).apply { Store.load("matches-v4.json").map.forEach { (k, v) -> if (v is String) put(k, v) } } }
    /** Uploads picked by hand, by song key. */
    val picked by lazy { words("picked.json") }
    private val loudness by lazy { Lru<String, Double>(5000).apply { Store.load("loudness.json").map.forEach { (k, v) -> (v as? Number)?.let { put(k, it.toDouble()) } } } }
    @Volatile private var visitor: String? = null
    @Volatile private var speed = 0.0
    @Volatile private var keep = emptySet<String>()
    private val warming = AtomicInteger()
    /** Songs of a list that's checked are searched for, and songs that are downloaded are looked up: not all at once. */
    private val searches = Pace(SEARCHES, 90_000)
    private val lookups = Pace(200, 15_000)
    private fun clock() = System.nanoTime() / 1_000_000
    /** Waits until the next song of a list may be searched for. False: YouTube refuses, so it's for another time. */
    fun maySearch(): Boolean { while (true) { val w = if (Asked.crowded || !Asked.room) 60_000L else searches.wait(clock()) ?: return false; if (w == 0L) return true; Thread.sleep(w) } }
    /** Whether a search nobody waits for (a photo, say) may go out now, which counts as one. If not, it's for another time. */
    fun mayLookAside(): Boolean {
        val ok = Asked.room && searches.wait(clock()) == 0L
        if (ok) searches.asked(false, clock())
        return ok
    }
    /** How long a download waits before it asks for its song, in milliseconds. */
    fun pace(t: Track): Long = if (known(t)?.let { Cache.has(it) || songs.ready(it) != null } == true) 0 else lookups.wait(clock()) ?: 0

    @Volatile var quality = Quality.High
        set(q) { if (field != q) { field = q; songs.keep { id, s -> if (id !in keep && !held.containsKey(id) && s != null && s.complete) s.drop(); false } } }

    private fun words(name: String) = ConcurrentHashMap<String, String>().apply { Store.load(name).map.forEach { (k, v) -> if (v is String) put(k, v) } }

    fun open(cache: File) {
        incoming = File(cache, "incoming").apply { deleteRecursively(); mkdirs() }
    }

    /** Has a visitor and open lines ready before the first song is asked for: that's most of what a cold start waits for. */
    fun wake() {
        if (Net.gone) return
        hands.execute { runCatching { visitor() } }
        Net.greet("https://www.youtube.com/generate_204")
        Net.greet("https://music.youtube.com/generate_204")
        Net.greet("https://redirector.googlevideo.com/generate_204")
    }

    fun loudnessOf(t: Track): Double? = known(t)?.let { loudness[it] }

    /** YouTube measures every song: kept, for playing them all at the same loudness. */
    private fun learnLoudness(id: String, v: Json) {
        val c = v.at("/playerConfig/audioConfig")
        val l = c["trackAbsoluteLoudnessLkfs"].num ?: c["loudnessDb"].num?.minus(14) ?: return
        if (loudness.put(id, l) == null) Store.save("loudness.json") { loudness.snapshot() }
    }

    @Synchronized
    private fun visitor(): String {
        visitor?.let { return it } // songs looked up together share one
        val text = Net.text("https://www.youtube.com/sw.js_data", "User-Agent" to VISITOR_AGENT, "Accept" to "application/json")
        val id = runCatching { Json.parse(text.removePrefix(")]}'")).at("/0/2/0/0/13").str }.getOrNull()
        if (id.isNullOrEmpty()) other("YouTube's visitor data looks different")
        visitor = id
        return id
    }
    private fun dropVisitor(refused: String) { if (visitor == refused) visitor = null }

    private fun read(v: Json) = v.at("/streamingData/adaptiveFormats").list.mapNotNull { f ->
        val mime = f["mimeType"].str ?: return@mapNotNull null
        // Not the loudness-normalized twins, nor dubbed versions.
        if (!mime.startsWith("audio/") || f["isDrc"].bool == true || f.at("/audioTrack/audioIsDefault").bool == false) return@mapNotNull null
        Stream(f["url"].str ?: return@mapNotNull null, f["itag"].int ?: return@mapNotNull null, mime.startsWith("audio/mp4"), f["bitrate"].long ?: 0,
            f["contentLength"].str?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null, (f["approxDurationMs"].str?.toDoubleOrNull() ?: 0.0) / 1000)
    }

    /** The file for the chosen quality. */
    private fun pick(all: List<Stream>): Stream? {
        val opus = all.filter { !it.mp4 && it.itag in 249..251 }
        val wanted = when (quality) { Quality.High -> opus.maxByOrNull { it.bitrate }; Quality.Saver -> opus.minByOrNull { it.bitrate }; else -> null }
        return wanted ?: all.firstOrNull { it.itag == 140 } ?: all.filter { it.mp4 }.maxByOrNull { it.bitrate }
    }

    /** A video's audio files, at addresses that were just tried. */
    /** Everyone was turned away a moment ago: for a few seconds YouTube isn't asked again, that would only make it worse. */
    @Volatile private var rest = 0L
    @Volatile private var rests = 0
    private val resting get() = rest != 0L && System.nanoTime() < rest
    /** Whether songs are turned away too, not only searches. */
    val turnedAway get() = resting
    private fun refused(): Nothing {
        if (!resting) {
            val s = RESTS[rests.coerceAtMost(RESTS.size - 1)]
            rests++
            rest = System.nanoTime() + s * 1_000_000_000
            Store.log("youtube: not asked for songs for $s s")
        }
        throw Trouble.Refused()
    }
    /** Somebody tapped a song: that's worth a question, though not with every tap. */
    @Volatile private var asked = 0L
    fun knock() { Asked.knock(Searches.TAP); if (resting && System.nanoTime() - asked > 12_000_000_000) rest = 0L }

    private fun lookUp(id: String): List<Stream> {
        if (resting) throw Trouble.Refused()
        asked = System.nanoTime()
        lookups.asked(false, clock())
        var odd: String? = null
        var signs = 0
        val why = ArrayList<String>()
        for (n in 1..MAX_VISITORS) {
            val visitor = visitor()
            val answer = try {
                Net.post(PLAYER, obj("videoId" to id, "contentCheckOk" to true, "racyCheckOk" to true, "context" to obj("client" to obj(
                    "clientName" to "VISIONOS", "clientVersion" to "1.02", "deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1", "osName" to "visionOS", "osVersion" to "26.5.23O471",
                    "visitorData" to visitor, "hl" to "en", "gl" to "US", "utcOffsetMinutes" to 0))), "User-Agent" to LOOKUP_AGENT)
            } catch (e: Trouble.Status) {
                if (e.code != 403 && e.code != 429) throw e
                why += "asked: ${e.code}"
                dropVisitor(visitor)
                continue
            }
            val status = answer.at("/playabilityStatus/status").str ?: "EMPTY"
            val reason = answer.at("/playabilityStatus/reason").str ?: ""
            if (status == "OK") {
                learnLoudness(id, answer)
                val audio = read(answer)
                val wanted = pick(audio) ?: other("no audio for this video")
                val no = refusal(wanted)
                if (no == null) {
                    if (n > 1) Store.log("youtube: $id: visitor $n was accepted ($why)")
                    rests = 0
                    return audio
                }
                why += no
            } else if (status == "LOGIN_REQUIRED" && "age" in reason.lowercase()) {
                other("YouTube only plays this for people who are signed in")
            } else if (status == "LOGIN_REQUIRED") {
                // It's about this connection, not about who asks: another visitor or two won't change it, and eight of them only make it last.
                if (++signs >= 2) { Store.log("youtube: $id: wants a sign-in from this connection"); refused() }
            } else {
                // The same from a second visitor: it's the video.
                if (odd == status) other(reason.ifEmpty { status })
                odd = status
            }
            if (status != "OK") why += "$status ${reason.take(40)}"
            dropVisitor(visitor)
        }
        Store.log("youtube: $id: $MAX_VISITORS visitors in a row were refused (${why.distinct()})")
        refused()
    }

    /** Whether an address really serves its file: null, or why it doesn't. Its end is asked for: refused ones do give the start. */
    private fun refusal(s: Stream): String? = try {
        Net.allowed()
        Net.client.newCall(Net.request(s.url, arrayOf("User-Agent" to LOOKUP_AGENT, "Range" to "bytes=${s.length - 2}-${s.length - 1}")).build()).execute().use { if (it.code == 206) null else "${it.code}" }
    } catch (e: IOException) { "${e.javaClass.simpleName} ${e.message?.take(60)}" }

    /** Asked as a visitor too: without one, YouTube wants a sign-in from addresses it has seen a lot of. A visitor it still doesn't like is swapped, once or twice. */
    private fun quickAnswer(id: String): Json {
        var answer = Json(null)
        if (!resting) for (n in 1..2) {
            val visitor = visitor()
            answer = Net.post(PLAYER, obj("videoId" to id, "contentCheckOk" to true, "racyCheckOk" to true, "context" to obj("client" to obj(
                "clientName" to "IOS", "clientVersion" to "20.10.4", "deviceMake" to "Apple", "deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "18.3.2.22D82", "visitorData" to visitor, "hl" to "en", "gl" to "US"))), "User-Agent" to QUICK_AGENT)
            val status = answer.at("/playabilityStatus/status").str
            if (status != "LOGIN_REQUIRED" || "age" in (answer.at("/playabilityStatus/reason").str ?: "").lowercase()) break
            Store.log("youtube: $id: the quick way: visitor $n: $status")
            dropVisitor(visitor)
        }
        return answer
    }

    private fun quick(id: String): List<Stream> = quick.get(id) {
        val v = quickAnswer(id)
        if (v.at("/playabilityStatus/status").str != "OK") emptyList() else { learnLoudness(id, v); read(v) }
    }

    private fun streams(id: String): List<Stream> = streams.get(id) {
        try { lookUp(id) } catch (e: Trouble.Down) { Thread.sleep(700); lookUp(id) }
    }

    private class Skipped : IOException("skipped")

    /** Downloads into the song, from where it stands up to `end`, a few MB at a time (YouTube slows down single requests for whole files). */
    private fun fetch(url: String, song: SongFile, end: Long, agent: String) {
        val chunk = ByteArray(16 * 1024)
        while (song.available < end) {
            val from = song.available
            val to = min(end, from + (4 shl 20)) - 1
            val since = System.nanoTime()
            Net.allowed()
            try {
                Net.client.newCall(Net.request(url, arrayOf("User-Agent" to agent, "Range" to "bytes=$from-$to")).build()).execute().use { r ->
                    if (r.code != 206 && !(from == 0L && r.code == 200)) throw Trouble.Status(r.code)
                    val body = r.body.byteStream()
                    while (song.available <= to) {
                        val n = body.read(chunk)
                        if (n < 0) break
                        try { song.append(chunk, n) } catch (e: IOException) {
                            // (That's this phone, not the internet.)
                            throw if (incoming.usableSpace < 4L shl 20) Trouble.NoRoom() else Trouble.Other("couldn't write it: ${e.message}")
                        }
                        // Skipped: the rest would only use up data.
                        if (unwanted(song.id, song.since)) throw Skipped()
                        song.speed = (song.available - from) / max((System.nanoTime() - since) / 1e9, 0.02)
                        speed = song.speed
                    }
                }
            } catch (e: Trouble) { throw e } catch (e: Skipped) { throw e } catch (e: IOException) { throw Trouble.Down(e.message ?: "") }
            if (song.available == from) throw Trouble.Down("no data")
        }
    }

    /** Starts a song's download; returns as soon as its file is known, before anything of it is in. */
    private fun start(id: String): SongFile {
        hands.execute { runCatching { streams(id) } }
        val q = runCatching { quick(id) }.getOrNull()?.let(::pick)
        val s = q ?: pick(streams(id)) ?: other("no audio for this video")
        val song = SongFile(id, s.length, s.extension, s.seconds)
        song.speed = speed
        hands.execute {
            if (q != null) {
                // The quick address refuses anything past the song's first minute.
                val serves = if (q.seconds > 0) (q.length * 45.0 / q.seconds).toLong() else 256 * 1024L
                try { fetch(q.url, song, min(min(serves, 1L shl 20), q.length), QUICK_AGENT) } catch (e: IOException) {
                    Store.log("songs: $id: the quick part stopped: ${e.message}")
                    quick.forget(id)
                }
            }
            finish(song)
        }
        return song
    }

    private fun finish(song: SongFile) {
        val since = System.currentTimeMillis()
        var tries = 0
        var ok = false
        try {
            while (!song.complete) {
                val e = try {
                    // The very same file at the usual address has the same size.
                    val same = streams(song.id).firstOrNull { it.length == song.length && it.extension == song.extension } ?: other("YouTube doesn't offer the rest of this file")
                    fetch(same.url, song, song.length, LOOKUP_AGENT)
                    break
                } catch (e: IOException) { e }
                if (e is Skipped) {
                    songs.forget(song.id)
                    song.fail(e)
                    return
                }
                Store.log("songs: ${song.id}: stopped at ${song.available / 1024} of ${song.length / 1024} KB: ${e.message}")
                streams.forget(song.id)
                val waits = e is Trouble.Down && System.currentTimeMillis() - since < if (Net.gone) 10_000 else 300_000
                if (!waits) tries++
                if (tries >= 3 || e is Trouble.Refused || e is Trouble.NoRoom) {
                    songs.forget(song.id)
                    song.fail(e)
                    return
                }
                Thread.sleep(if (waits) 2000 else 700)
            }
            ok = true
        } finally {
            if (!ok) {
                songs.forget(song.id)
                if (song.failed == null) song.fail(IOException("stopped"))
                song.drop()
            }
        }
        Cache.keep(song)
        if (song.id !in keep && !held.containsKey(song.id)) song.drop()
        release()
    }

    /** Being copied somewhere, by so many. */
    private val held = ConcurrentHashMap<String, Int>()
    fun holding(t: Track, work: () -> Unit) {
        val id = videoId(t)
        held.merge(id, 1, Int::plus)
        try { work() } finally { held.computeIfPresent(id) { _, n -> if (n > 1) n - 1 else null }; release() }
    }
    /** Neither playing nor next, and nobody downloads it. (`since`: when it was asked for. It may only be told about in a moment.) */
    private fun unwanted(id: String, since: Long) = id !in keep && !held.containsKey(id) && told > since
    @Volatile private var told = 0L

    /** Lets go of finished songs that are neither playing nor next. */
    private fun release() = songs.keep { id, s -> (id in keep || held.containsKey(id) || s == null || !s.complete).also { if (!it) s!!.drop() } }

    /** The playing song and the next one: what isn't let go of. */
    fun nowPlaying(ids: List<String>) {
        keep = ids.toSet()
        told = System.nanoTime()
        release()
    }

    fun videoId(t: Track): String {
        known(t)?.let { return it }
        return matching.get(t.key) {
            findVideo(t).also { matches[t.key] = it; Store.save("matches-v4.json") { matches.snapshot() } }
        }
    }

    /** The video a song plays, if that's known already. */
    fun matched(): Map<String, String> = matches.snapshot()
    fun loud(): Map<String, Double> = loudness.snapshot()
    /** What another device of the same person knows already: which video a song is, which one was picked by hand, and how loud they are. What's known here stays. */
    fun learn(m: Json, p: Json, l: Json) {
        fun videos(j: Json) = j.map.filterValues { v -> v is String && v.length in 1..20 && v.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' } }
        videos(m).forEach { (k, v) -> matches.putIfAbsent(k, v as String) }
        videos(p).forEach { (k, v) -> picked.putIfAbsent(k, v as String) }
        l.map.forEach { (k, v) -> (v as? Number)?.toDouble()?.takeIf { it.isFinite() }?.let { loudness.putIfAbsent(k, it) } }
        Store.save("matches-v4.json") { matches.snapshot() }
        Store.save("picked.json") { picked.toMap() }
        Store.save("loudness.json") { loudness.snapshot() }
    }

    fun known(t: Track): String? = picked[t.key] ?: t.youtubeId?.takeIf { t.spotifyId == null } ?: matches[t.key]

    /** Another upload for a song, picked by hand. */
    /** One that was picked on another device, or isn't any more. */
    fun takePick(key: String, video: String?) {
        if (video != null && video.matches(Regex("[A-Za-z0-9_-]{1,20}"))) picked[key] = video else picked.remove(key)
        Store.save("picked.json") { picked.toMap() }
    }

    fun choose(key: String, video: String) {
        picked[key] = video
        Store.save("picked.json") { picked.toMap() }
    }

    /** What to play for a song: its own file, or the song on its way in. */
    fun audio(t: Track): Source {
        t.localPath?.let { return if (it.startsWith("content:") || File(it).exists()) Source.Whole(it) else other("The file isn't there any more") }
        if (t.title.isBlank()) other("this song isn't available on Spotify any more")
        // Your own lossless file of it goes before everything else.
        Local.better(t)?.let { return Source.Whole(it) }
        Offline.find(t.key)?.let { return Source.Whole(it) }
        val id = videoId(t)
        Cache.find(id)?.let { return Source.Whole(it) }
        val song = songs.get(id) { start(id) }
        if (song.failed != null) { songs.forget(id); return Source.Coming(songs.get(id) { start(id) }) }
        return Source.Coming(song)
    }

    /** Gets a song ready to start fast. `whole`: its download starts too (the next one in the queue, one that's being touched). */
    fun warm(t: Track, whole: Boolean = false) {
        if (t.localPath != null || t.title.isEmpty() || Net.gone || !whole && (warming.get() >= 3 || Asked.crowded) || Offline.has(t.key) || Local.better(t) != null) return
        warming.incrementAndGet()
        hands.execute {
            try {
                val id = videoId(t)
                if (Cache.has(id)) return@execute
                if (whole) audio(t) else { quick(id); streams(id) }
            } catch (_: Exception) {} finally { warming.decrementAndGet() }
        }
    }

    // ---------------------------------------------------------------- which upload is the song

    private fun findVideo(t: Track): String {
        val title = cleanTitle(t.title)
        // A result without the song's title is another song, and one by none of its artists is a different song with the same name: playing
        // nothing beats playing those.
        val all = try { candidates(t, title) } catch (e: Trouble.Status) { if (e.limited) throw Trouble.NoSearch(); throw e }
        return all.filter { it.first.isSong(t, title) }.maxByOrNull { it.second }?.first?.id ?: other("couldn't find \"${t.artist} - $title\" on YouTube")
    }

    /** Everything a search finds for a song, the likeliest first. */
    fun choices(t: Track): List<Candidate> = candidates(t, cleanTitle(t.title)).sortedByDescending { it.second }.map { it.first }

    /** Looks a song up and says what's doubtful about what was found: (the one that plays, why, what else there is). */
    fun review(t: Track): Triple<String?, String?, List<Candidate>> {
        if (picked.containsKey(t.key)) return Triple(null, null, emptyList()) // settled already
        val title = cleanTitle(t.title)
        val all = candidates(t, title).sortedByDescending { it.second }.map { it.first }
        val known = matches[t.key]
        val best = known ?: all.firstOrNull { it.isSong(t, title) }?.id
        if (best != null && known == null) { matches[t.key] = best; Store.save("matches-v4.json") { matches.snapshot() } }
        val doubt = if (best == null) t("Not found. These come closest") else all.firstOrNull { it.id == best }?.doubt(t)
        return Triple(best, doubt, all.sortedWith(compareBy({ it.id != best }, { !it.titleFits(title) })))
    }

    private fun candidates(t: Track, title: String): List<Pair<Candidate, Double>> {
        // With each credited artist, then all together: the first can be something a search can't use ("¥$").
        val artists = t.artist.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val queries = artists.map { "$it $title" }.toMutableList()
        if (artists.size > 1) queries += "${artists.joinToString(" ")} $title"
        if (queries.isEmpty()) queries += title
        val out = ArrayList<Pair<Candidate, Double>>()
        var trouble: IOException? = null
        fun add(found: List<Candidate>) = found.forEachIndexed { i, c -> if (out.none { it.first.id == c.id }) out += c to c.score(i, t, title) }
        for (q in queries) {
            var no = false
            try { add(Ytm.searchSongs(q).take(10).map { Candidate.of(it) }) } catch (e: IOException) { trouble = e; no = e is Trouble.Status && (e.code == 403 || e.code == 429) }
            searches.asked(no, clock())
            if (no) break // (the same in other words would be refused just as well)
            if (out.any { it.first.isSong(t, title) }) return out
        }
        // Unreleased songs often aren't on YouTube Music; YouTube itself may have an upload.
        try { add(searchVideos("${t.primaryArtist} - $title")) } catch (e: IOException) { trouble = e }
        if (out.isEmpty() && trouble != null) throw trouble
        return out
    }

    /** YouTube's own search (not YouTube Music's). */
    fun searchVideos(query: String): List<Candidate> {
        val v = Ytm.web("www.youtube.com", "search", "WEB", obj("query" to query, "params" to "EgIQAQ=="))
        return v.findAll("videoRenderer").mapNotNull { r ->
            val id = r["videoId"].str ?: return@mapNotNull null
            Candidate(id, Ytm.text(r["title"]), Ytm.text(r["ownerText"]), Ytm.duration(Ytm.text(r["lengthText"])) ?: 0.0, null, false, "https://i.ytimg.com/vi/$id/mqdefault.jpg")
        }.take(10)
    }

    /** One video, as a song. */
    fun video(id: String): Track {
        val d = quickAnswer(id)["videoDetails"]
        val title = d["title"].str ?: other("YouTube doesn't have that video")
        val artist = (d["author"].str ?: "").removeSuffix(" - Topic")
        return Track(title = title.removePrefix("$artist - "), artist = artist, album = "YouTube", duration = d["lengthSeconds"].str?.toDoubleOrNull() ?: 0.0, image = "https://i.ytimg.com/vi/$id/hqdefault.jpg", youtubeId = id)
    }
}
