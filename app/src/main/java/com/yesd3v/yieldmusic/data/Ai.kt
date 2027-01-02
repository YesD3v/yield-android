// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.thread
import kotlin.concurrent.write

/**
 * Which songs are made with AI. Yield doesn't guess: a song is when YouTube labels it so ("Made with AI", since October 2026). YouTube is
 * asked song by song, for nothing but the label, slowly and once: every answer is kept. Until it's this song's turn, it counts as one if
 * three others of the artist have the label (or two on the same album) and not a single one is known without it. YouTube only says it for
 * one song at a time, so what's asked is chosen well: first what was searched for or opened, and one song of every artist before a second
 * one. A list people keep by hand (ai-artists.json) counts only when that's wanted: it can be wrong. The same rules, and the same file, as
 * on the desktop.
 */
object Ai {
    private const val FILE = "ai-songs.json"
    /** The list as it's now, for the ones that don't update Yield. */
    private const val LIST = "https://raw.githubusercontent.com/YesD3v/Yield/main/assets/ai-artists.json"
    /** YouTube Music's phone app is the one that gets the label. */
    private const val CLIENT = "9.50.51"
    private const val AGENT = "com.google.android.apps.youtube.music/9.50.51 (Linux; U; Android 16) gzip"
    private const val ONLY = "currentVideoEndpoint.watchEndpoint.videoId,playerOverlays.playerOverlayRenderer.subtitleBadges.musicInlineBadgeRenderer(label,onTap.elementsCommand.showActionSheetCommand.sheetId)"
    /** This many questions in this time at most: whoever asks YouTube too much is turned away, and then songs don't play. */
    const val MOST = 90
    /** Of those, for songs that are only in sight because they're yours: the rest is for what's looked for. */
    const val OWN = 30
    private const val IN = 30 * 60_000L
    /** Looked at again after so many days: YouTube still puts its labels on older songs. */
    const val AGAIN = 30
    /** Songs without a label that are remembered. */
    private const val KEPT = 6000
    private const val NONE_KEPT = 8000
    private const val SEEN_KEPT = 2000

    /** Who says that a song is made with AI. */
    enum class Says(val why: String) {
        YouTube("Made with AI, says YouTube"),
        /** It says so about the artist's other songs. */
        Others("YouTube labels this artist's other songs as AI"),
        List("On a list of artists who use AI"),
    }

    /** A song YouTube has labeled, and whose it is. */
    class Made(val artist: String?, val name: String, val album: String?) {
        fun json() = obj("artist" to artist, "name" to name, "album" to album)
    }

    /** (The same in every version of Yield: these are kept.) */
    fun hash(s: String): Long = s.encodeToByteArray().fold(-0x340d631b7bdddcdbL) { h, b -> (h xor (b.toLong() and 0xff)) * 0x100000001b3L }

    /** Whoever made a song, by their name. */
    private fun byName(t: Track) = hash("by ${t.primaryArtist.lowercase()}")

    /** What's known. It isn't safe to share: whoever has it sees to that. */
    class Known(j: Json = Json(null), private val own: () -> List<String> = { emptyList() }) {
        val made = HashMap<String, Made>()
        /** The ones without a label, and the day they were asked for. (As numbers: there are many.) */
        val not = HashMap<Long, Int>()
        /** How many of those each artist and each album has. (Artists by their name as well: not every song knows their channel.) */
        val none: HashMap<Long, Int> = LinkedHashMap()
        /** What somebody said isn't: songs, and channels of artists. */
        val fine = HashSet<String>()
        var artists: List<String> = emptyList()
        /** The day the list was last fetched. */
        var listed = 0
        /** Whether the list counts. */
        var wanted = false
        /** How many labeled songs each artist and each album has, and artists by their name. */
        private val all = HashMap<Long, Int>()
        private val names = HashMap<String, Int>()
        /** The list, read once it's wanted. */
        private var list: Set<Long>? = null

        init {
            for ((k, v) in j["made"].map) Json(v).let { made[k] = Made(it["artist"].str, it["name"].str ?: "", it["album"].str) }
            fun numbers(name: String, to: HashMap<Long, Int>) { for ((k, v) in j[name].map) { to[k.toULongOrNull()?.toLong() ?: continue] = (v as? Number)?.toInt() ?: continue } }
            numbers("not", not)
            numbers("none", none)
            trimNone()
            j["fine"].list.mapNotNullTo(fine) { it.str }
            artists = j["artists"].list.mapNotNull { it.str }
            listed = j["listed"].int ?: 0
            made.values.forEach(::count)
        }

        fun json(): Map<String, Any?> {
            fun numbers(m: Map<Long, Int>) = m.entries.associate { it.key.toULong().toString() to it.value }
            return obj("made" to made.mapValues { it.value.json() }, "not" to numbers(not), "none" to numbers(none), "fine" to fine.toList(), "artists" to artists, "listed" to listed)
        }

        fun count(m: Made) {
            for (a in listOfNotNull(m.artist, m.album)) all.merge(hash(a), 1, Int::plus)
            names.merge(m.name.lowercase(), 1, Int::plus)
        }
        fun relist(new: List<String>) { artists = new; list = null }

        /** Labeled songs of an artist or an album, and the ones without a label. */
        fun songs(id: String): Pair<Int, Int> { val k = hash(id); return (all[k] ?: 0) to (none[k] ?: 0) }

        /** The same for whoever made a song. */
        fun who(t: Track): Pair<Int, Int> = t.artistId?.let(::songs)?.takeIf { it != 0 to 0 } ?: ((names[t.primaryArtist.lowercase()] ?: 0) to (none[byName(t)] ?: 0))

        /** An album is, when all that's known of it is. (Of a single there's only one song.) */
        fun album(id: String, single: Boolean): Boolean { val (yes, no) = songs(id); return id !in fine && yes >= (if (single) 1 else 2) && no == 0 }

        fun artist(id: String?): Says? {
            if (id == null || id in fine) return null
            // (One song without the label is enough, and the others only count for themselves.)
            val (yes, no) = songs(id)
            return if (yes >= 3 && no == 0) Says.Others else listed(id)
        }
        fun named(name: String) = (names[name.lowercase()] ?: 0) >= 3

        private fun listed(id: String): Says? {
            if (!wanted) return null
            val l = list ?: artists.ifEmpty(own).mapTo(HashSet(), ::hash).also { list = it }
            return if (hash(id) in l) Says.List else null
        }

        fun song(t: Track, video: String?): Says? {
            if (t.key in fine || video != null && video in fine || t.artistId != null && t.artistId in fine) return null
            if ((video ?: t.key) in made) return Says.YouTube
            // YouTube was asked, and has no label for it: then nothing is concluded from others.
            if (video != null && hash(video) in not) return t.artistId?.let(::listed)
            // Two on one album are enough, if they're by the same artist: others may be on it too.
            if (listOf(t.artistId, t.albumId).all { id -> id != null && songs(id).let { it.first >= 2 && it.second == 0 } }) return Says.Others
            return artist(t.artistId)
        }

        /** Whether YouTube has to be asked about this one: not when it's known, nor when the artist's other songs say enough. */
        fun asks(video: String, t: Track, today: Int): Boolean {
            val (yes, no) = who(t)
            if (yes == 0 && no >= 3 || yes >= 5 && no == 0) return false
            return video !in made && not[hash(video)].let { it == null || today - it >= AGAIN }
        }

        private fun trimNone() {
            if (none.size <= NONE_KEPT) return
            val iter = none.entries.iterator()
            var drop = none.size - NONE_KEPT
            while (drop-- > 0 && iter.hasNext()) { iter.next(); iter.remove() }
        }

        /** Remembers an answer. True if there's something to hide or to mark now. */
        fun learn(t: Track, video: String, ai: Boolean, today: Int): Boolean {
            if (ai) {
                val m = Made(t.artistId, t.primaryArtist, t.albumId)
                not.remove(hash(video))
                if (made.put(video, m) == null) count(m)
                return true
            }
            if (not.size >= KEPT) not.entries.sortedBy { it.value }.take(KEPT / 4).forEach { not.remove(it.key) }
            // (Asked for again after a month, it isn't counted twice.)
            if (not.put(hash(video), today) == null) {
                for (a in listOfNotNull(t.artistId, t.albumId).map(::hash) + byName(t)) {
                    val n = (none.remove(a) ?: 0) + 1
                    none[a] = n
                }
                trimNone()
            }
            return false
        }
    }

    // ---------------------------------------------------------------- what the rest of Yield asks

    private val lock = ReentrantReadWriteLock()
    private var known = Known()
    /** Reads the list that came with the app. */
    var file: () -> ByteArray? = { null }
    /** Told when something turned out to be made with AI. */
    var found: () -> Unit = {}
    @Volatile var hidesAny = false
        private set
    @Volatile var tags = false
        private set
    private val on get() = hidesAny || tags
    private val today get() = Store.today.toInt()

    fun open() {
        val k = Known(Store.load(FILE)) { file()?.let { runCatching { names(Json.parse(it)) }.getOrNull() } ?: emptyList() }
        lock.write { k.wanted = known.wanted; known = k }
    }
    private fun names(j: Json) = j["artists"].list.mapNotNull { it.str }

    /** What's wanted, from the settings. */
    fun wants(s: Taste) { hidesAny = s.aiHide; tags = s.aiTag; lock.write { known.wanted = s.aiList } }

    /** The video that plays for a song, if that's known. */
    private fun video(t: Track) = Yt.known(t) ?: t.youtubeId

    /** Who says that this song is made with AI, if anybody does. */
    fun says(t: Track): Says? = if (t.localPath != null) null else video(t).let { v -> lock.read { known.song(t, v) } }
    /** Whether it stays out of Search, Explore, Home, mixes and radio; where it's shown all the same it's gray, and it doesn't play. */
    fun hides(t: Track) = hidesAny && says(t) != null

    /** Nearly all of these songs are, or all that's known of the album is. */
    fun says(songs: List<Track>, album: String?): Says? {
        val made = songs.mapNotNull { says(it) }
        return made.firstOrNull()?.takeIf { made.size * 4 >= songs.size * 3 } ?: album?.takeIf { lock.read { known.album(it, false) } }?.let { Says.YouTube }
    }

    /** Whether an artist is: YouTube labels all it knows of theirs, or they're on the list. */
    fun artist(id: String?): Says? = lock.read { known.artist(id) }

    /** The same for an artist, an album or a song on a tile. */
    fun says(i: Tile): Says? = when (i.kind) {
        TileKind.Track -> i.song?.let(::says)
        TileKind.Artist, TileKind.SpotArtist -> artist(i.id)
        TileKind.Album, TileKind.SpotAlbum, TileKind.Named -> {
            val by = i.by.ifEmpty { i.subtitle }.removePrefix("Album · ").removePrefix("Single · ").removePrefix("EP · ").substringBefore(" · ")
            if (lock.read { i.id != null && known.album(i.id, "Single" in i.subtitle) || known.named(by) }) Says.YouTube else null
        }
        else -> null
    }
    fun hides(i: Tile) = hidesAny && says(i) != null

    /** Somebody knows better: this one isn't made with AI. Gives what was meant: the artist, if it's about all of theirs; else only the song. */
    fun fine(t: Track): String {
        val v = video(t)
        val what = if (v != null && lock.read { v in known.made }) v else t.artistId ?: t.key
        fine(what, true)
        return what
    }
    fun fine(what: String, isnt: Boolean) { lock.write { if (isnt) known.fine += what else known.fine -= what }; save(); found() }
    private val dirty = AtomicBoolean(false)
    @Volatile private var lastSaved = 0L
    private fun save() { dirty.set(false); lastSaved = System.currentTimeMillis(); Store.save(FILE) { lock.read { known.json() } } }

    /** (For pictures: these are made with AI, whatever anybody says. It isn't kept.) */
    fun pretend(t: Track) {
        val v = video(t) ?: t.key
        synchronized(line) { line.see(v) }
        lock.write { val m = Made(null, "", t.albumId); known.count(m); known.made[v] = m }
    }

    // ---------------------------------------------------------------- asking YouTube

    class Wait(val video: String, val song: Track, val lookedFor: Boolean)

    /** The songs that are still to be asked about. Whoever uses it holds on to it. */
    class Line {
        /** The newest first. */
        val waiting = ArrayList<Wait>()
        /** Asked for, or on the way, since Yield was started. */
        val seen: HashSet<String> = LinkedHashSet()
        fun see(v: String) {
            seen += v
            if (seen.size > SEEN_KEPT) {
                val active = waiting.mapTo(HashSet()) { it.video }
                val it = seen.iterator()
                while (seen.size > SEEN_KEPT && it.hasNext()) if (it.next() !in active) it.remove()
            }
        }
        /** When the last questions were, and whether they were for something that was looked for. */
        val asked = ArrayDeque<Pair<Long, Boolean>>()
        /** Whose songs are being asked about right now: what comes of it may save the next question. */
        val flying = HashSet<Long>()
        var atIt = 0
        /** YouTube said no: not before then. */
        var notBefore = 0L

        /** Whether anything may be asked now. */
        fun open(lookedFor: Boolean, now: Long): Boolean {
            while (asked.isNotEmpty() && now - asked.first().first > IN) asked.removeFirst()
            return asked.size < MOST && !Asked.crowded && (lookedFor || asked.count { !it.second } < OWN) && (notBefore == 0L || now >= notBefore) && !Net.gone
        }

        /** The song that's asked about next: what was looked for before the rest, and somebody new before somebody's second one. */
        fun next(k: Known, now: Long, today: Int): Wait? {
            val (all, own) = open(true, now) to open(false, now)
            // What there's no room for is let go of, for another time.
            waiting.removeAll { w -> val room = if (w.lookedFor) all else own; if (!room) seen -= w.video; !room || !k.asks(w.video, w.song, today) }
            val best = waiting.filter { byName(it.song) !in flying }.minByOrNull { (if (it.lookedFor) 0 else 2) + if (k.who(it.song) == 0 to 0) 0 else 1 } ?: return null
            waiting -= best
            asked += now to best.lookedFor
            flying += byName(best.song)
            return best
        }
        fun landed(w: Wait) { flying -= byName(w.song) }
        /** Lets go of what's still waiting, for another time. */
        fun giveUp() { waiting.forEach { seen -= it.video }; waiting.clear() }
        /** How many minutes until it goes on, if that was enough for now. */
        fun wait(now: Long): Int? = if (open(true, now) || Net.gone) null else ((if (now < notBefore) notBefore - now else IN - (now - asked.first().first)) / 60_000 + 1).toInt()
    }
    private val line = Line()
    private val clock get() = System.nanoTime() / 1_000_000

    /** This song is on screen, plays or is about to: its label is asked for, if it isn't known. `lookedFor`: it was searched for or opened, and isn't only yours. */
    fun look(t: Track, lookedFor: Boolean) {
        if (!on || t.localPath != null) return
        val v = video(t) ?: return // (from another service: known once it was matched)
        synchronized(line) {
            // (What the artist's other songs answer isn't asked for, but it may be later: it isn't "seen".)
            if (v in line.seen || !line.open(lookedFor, clock) || !lock.read { known.asks(v, t, today) }) return
            line.see(v)
            line.waiting.add(0, Wait(v, t, lookedFor))
            if (line.waiting.size > 120) line.seen -= line.waiting.removeAt(line.waiting.size - 1).video
            if (line.atIt < 3) { line.atIt++; thread(isDaemon = true, name = "ai", priority = Thread.MIN_PRIORITY) { work() } }
        }
    }

    /** How many songs YouTube was asked about, how many of them have its label, and in how many minutes it goes on. */
    fun soFar(): Triple<Int, Int, Int?> { val wait = synchronized(line) { line.wait(clock) }; return lock.read { Triple(known.made.size + known.not.size, known.made.size, wait) } }

    private fun work() {
        freshList()
        while (true) {
            var last = false
            val w = synchronized(line) { lock.read { line.next(known, clock, today) }.also { if (it == null) { line.atIt--; last = line.atIt == 0 } } }
            if (w == null) {
                if (last && dirty.compareAndSet(true, false)) save()
                break
            }
            var trouble: Trouble? = null
            val ai = try { ask(w.video) } catch (e: Trouble) { trouble = e; null }
            val new = if (ai != null) lock.write { known.learn(w.song, w.video, ai, today).also { dirty.set(true) } } else false
            synchronized(line) {
                line.landed(w)
                val no = (trouble as? Trouble.Status)?.code
                if (no == 403 || no == 429) { line.notBefore = clock + 3_600_000; Store.log("ai: YouTube won't say more for now: HTTP $no") }
                // Without the internet, or turned away: for another time.
                if (no == 403 || no == 429 || trouble is Trouble.Down) { line.seen -= w.video; line.giveUp() }
            }
            if (new) found()
            if (dirty.get() && System.currentTimeMillis() - lastSaved > 30_000L && dirty.compareAndSet(true, false)) save()
            Thread.sleep(150)
        }
    }

    /** Whether YouTube labels a video as made with AI. */
    private fun ask(video: String): Boolean {
        val body = obj("videoId" to video, "isAudioOnly" to true, "context" to obj("client" to obj("clientName" to "ANDROID_MUSIC", "clientVersion" to CLIENT, "androidSdkVersion" to 36, "osName" to "Android", "osVersion" to "16", "hl" to "en", "gl" to "US")))
        return read(Net.post("https://music.youtube.com/youtubei/v1/next?prettyPrint=false", body, "User-Agent" to AGENT, "X-Goog-FieldMask" to ONLY), video) ?: other("no word about this song")
    }

    /** What the answer says, if it's one about this video. */
    fun read(v: Json, video: String): Boolean? {
        if (v.at("/currentVideoEndpoint/watchEndpoint/videoId").str != video) return null
        return v.at("/playerOverlays/playerOverlayRenderer/subtitleBadges").list.any {
            val b = it["musicInlineBadgeRenderer"]
            b.at("/onTap/elementsCommand/showActionSheetCommand/sheetId").str == "ai_label" || b.at("/label/runs/0/text").str == "AI"
        }
    }

    /** Once a week the list is fetched again, if it's wanted. */
    private fun freshList() {
        if (!lock.read { known.wanted && today - known.listed >= 7 }) return
        val new = runCatching { names(Net.json(LIST)) }.getOrNull() ?: return
        lock.write {
            known.listed = today
            if (new.isNotEmpty() && new.size < 100_000 && new.all { it.length == 24 && it.startsWith("UC") }) known.relist(new)
            dirty.set(true)
        }
        found()
    }
}
