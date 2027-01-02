// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.Change
import com.yesd3v.yieldmusic.data.Collection
import com.yesd3v.yieldmusic.data.Covers
import com.yesd3v.yieldmusic.data.Habits
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Ledger
import com.yesd3v.yieldmusic.data.Wire
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Nearby
import com.yesd3v.yieldmusic.data.Not
import com.yesd3v.yieldmusic.data.Seal
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.UserPlaylist
import com.yesd3v.yieldmusic.data.Yt
import com.yesd3v.yieldmusic.data.obj
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.SongPref
import com.yesd3v.yieldmusic.play.Stats
import com.yesd3v.yieldmusic.ui.Loud
import kotlinx.coroutines.Job
import java.io.File
import java.net.InetSocketAddress

/**
 * Device Sync: devices of the same person that are attached to each other keep their library and their look alike, and can control what the other one plays. All of it goes from one to the other in their own
 * network ([Wire]); there's no server. Whoever is away gets what changed when they meet again ([Ledger]). The desktop's `sync.rs` does the same, and says what they tell each other.
 */
@Stable
object Sync {
    /** A switch that's the same on both: on or off, and since when. */
    data class Switch(val on: Boolean = false, val since: Long = 0) {
        fun json() = listOf(on, since)
        companion object { fun read(j: Json) = Switch(j[0].bool ?: false, j[1].long ?: 0) }
    }
    /** `got`: up to where this one has the other one's ledger (its library, its look), and `epoch`: which ledger that was. */
    @Immutable
    data class Device(val key: String, val id: String = "", val name: String = "", val system: String = "", val library: Switch = Switch(), val remote: Switch = Switch(), val look: Switch = Switch(),
        val got: List<Long> = listOf(0, 0), val epoch: String = "", val at: String = "") {
        val pair: ByteArray? by lazy { Seal.bytes(key)?.takeIf { it.size == 32 } }
        val called: String by lazy { pair?.let(Wire::nameOf) ?: "" }
        fun on(g: Int) = if (g == 1) look.on else library.on
        val switches get() = obj("library" to library.json(), "remote" to remote.json(), "look" to look.json())
        fun json() = switches + obj("key" to key, "id" to id, "name" to name, "system" to system, "got" to got, "epoch" to epoch, "at" to at)
        fun switched(j: Json): Device {
            fun newer(a: Switch, b: Json) = Switch.read(b).let { if (it.since > a.since) it else a }
            return copy(library = newer(library, j["library"]), remote = newer(remote, j["remote"]), look = newer(look, j["look"]))
        }
        companion object {
            fun read(j: Json) = Device(j["key"].str ?: "", j["id"].str ?: "", j["name"].str ?: "", j["system"].str ?: "", Switch.read(j["library"]), Switch.read(j["remote"]), Switch.read(j["look"]), listOf(j["got"][0].long ?: 0, j["got"][1].long ?: 0), j["epoch"].str ?: "", j["at"].str ?: "")
        }
    }
    /** What's on somewhere else. `at`: where the song was when that was said (`since`). */
    @Immutable
    data class Now(val song: Track? = null, val cover: String? = null, val liked: Boolean = false, val playing: Boolean = false, val length: Double = 0.0, val volume: Float = 0f, val shuffle: Int = 0, val repeat: Int = 0, val queue: List<Next> = emptyList(),
        val lists: List<Pair<String, String>> = emptyList(), val at: Double = 0.0, val speed: Double = 1.0, val since: Long = 0) {
        val position get() = (at + if (playing) (SystemClock.elapsedRealtime() - since) / 1000.0 * speed else 0.0).let { if (length > 0) it.coerceIn(0.0, length) else it }
    }
    @Immutable data class Next(val song: Track, val queued: Boolean, val at: Int)

    sealed class Step {
        data object Rest : Step()
        data class Picked(val who: Nearby.Who) : Step()
        data class Met(val who: Nearby.Who, val number: String) : Step()
        data class Asked(val who: Nearby.Who, val number: String) : Step()
        data class Failed(val why: String) : Step()
    }

    var devices by mutableStateOf<List<Device>>(emptyList())
        private set
    /** Who's there right now. */
    var up by mutableStateOf<Set<String>>(emptySet())
        private set
    /** What's on there. */
    var there by mutableStateOf<Map<String, Now>>(emptyMap())
        private set
    var step by mutableStateOf<Step>(Step.Rest)
    var near by mutableStateOf<List<Nearby.Device>>(emptyList())
        private set
    /** Somebody removed very much at once: that's asked about first. (By whom, and what.) */
    var held by mutableStateOf<Pair<String, List<Change>>?>(null)
        private set
    /** The device that's controlled from here: the whole app shows what's on there, and what's tapped happens there ([Stage]). */
    var driving by mutableStateOf<String?>(null)
        private set
    /** Goes up whenever that one is somewhere else in its song. */
    var jumps by mutableStateOf(0)
        private set

    private class Up { var greeted = false; val sent = longArrayOf(0, 0); var new = false; val theirs = HashSet<Pair<String, Long>>(); var said = 0; var at: Triple<Double, Long, Boolean>? = null }
    private val ups = HashMap<String, Up>()
    private var id = ""
    private var left = emptyList<Device>()
    private var cleared = ""
    private var ledger = Ledger()
    private var link: Wire? = null
    private var talks = emptyList<Nearby.Talk>()
    private var key: ByteArray? = null
    private var number = 0
    private var lock: android.net.wifi.WifiManager.MulticastLock? = null
    private val on get() = devices.isNotEmpty()
    /** The ones that can be controlled, and are there. */
    val players get() = devices.filter { it.remote.on && it.called in up }

    // ---------------------------------------------------------------- the whole app as a remote

    val driven get() = devices.firstOrNull { it.called == driving }
    /** Whether what's tapped gets there right now. */
    val reaches get() = driving?.let { it in up } ?: false

    /** From now on that device is controlled, or this phone plays for itself again. */
    fun drive(d: String?) {
        if (d == driving) return
        if (d != null) Play.pause()
        driving = d
        driven?.let { Yield.done(tf("You're controlling {0}", it.name)) } ?: Yield.tell(t("Back on this phone"))
        Stage.turned()
    }
    /** It may only be gone for a moment: until then the app stays with it. */
    private fun waitFor(name: String) { Yield.later(8000) {
        if (driving != name || name in up || behind) return@later
        val n = driven?.name ?: ""
        stopDriving(name)
        Yield.tell(tf("{0} can't be reached", n))
    } }
    /** Nobody may control it any more, or it isn't attached. */
    private fun stopDriving(name: String) { there = there - name; if (driving == name) { driving = null; Stage.turned() } }
    private var behind = false

    /** A song the way another device can use it: without the file that's only here, and with its cover. */
    fun taken(s: Track) = s.copy(image = Links.cover(s)?.takeIf { it.startsWith("http") }, localPath = null).json()
    fun add(songs: List<Track>, to: String, next: Boolean) {
        if (songs.isEmpty()) return
        guess(to) { n -> val new = songs.take(60).mapIndexed { i, s -> Next(s, true, i) }; n.copy(queue = (if (next) new + n.queue else n.queue.filter { it.queued } + new + n.queue.filterNot { it.queued }).take(60)) }
        order(to, "add", "songs" to songs.take(3000).map(::taken), "next" to next)
        Yield.done(tf("Added to the queue on {0}", devices.firstOrNull { it.called == to }?.name ?: ""))
    }

    // ---------------------------------------------------------------- everything by its name

    private val VISUAL = setOf("Look", "LookColorMode", "LookColor", "LightMode", "BackdropTint", "BackdropBrightness", "BackdropMode", "BackdropColor1", "BackdropColor2", "BackdropMotion", "HomeVisual", "PlayingMark", "ThemeId", "OwnThemes", "PhoneCover", "PlayLook",
        "MixDots", "MixDynamic", "MixNames", "ListDots", "ListDynamic", "ListNames", "GenreDots", "GenreIcons", "GenreNames", "GenreDynamic", "ServiceCorner", "PhoneButtons")
    private fun mark(v: Any?) = (if (v is String) v else Json.write(v)).fold(7L) { h, c -> h * 31 + c.code } or 1
    private fun look(s: Settings): Map<String, Any> {
        val all = s.json()
        val out = LinkedHashMap<String, Any>()
        for (k in VISUAL) all[k]?.let { out["look/$k"] = it }
        (all["CinemaLyrics"] as? Map<*, *>)?.forEach { (k, v) -> if (v != null) out["look/CinemaLyrics/$k"] = v }
        return out
    }
    private fun cover(p: UserPlaylist) = obj("Id" to p.id, "Name" to p.name, "Description" to p.description, "Author" to p.author, "CoverPath" to p.coverPath?.takeIf(Covers::isDrawn), "CoverUrl" to p.coverUrl, "Created" to p.created)
    private fun shared(all: List<Track>) = all.filter { it.localPath == null }

    /** All there is, and what each thing looks like. What's only a file on this phone isn't in it. */
    private fun all(): List<Pair<String, Long>> {
        val s = Yield.set
        val out = LinkedHashMap<String, Long>()
        for (t in shared(Yield.liked)) out["like/${t.key}"] = 1
        for (p in Yield.playlists) {
            out["list/${p.id}"] = mark(cover(p))
            val keys = shared(p.tracks).map { it.key }
            out["order/${p.id}"] = mark(keys)
            for (k in keys) out["in/${p.id}/$k"] = 1
        }
        out["lists"] = mark(Yield.playlists.map { it.id })
        for (c in s.collections) out["saved/${c.id}"] = 1
        for ((k, l) in Yield.imported) if (l.isNotEmpty()) out["tracks/$k"] = 1L + l.size
        for (a in s.hidden) out["away/$a"] = 1
        out["pinned"] = mark(s.pinned)
        for (a in Releases.artists) if (a.chosen) out["follow/${a.id}"] = 1
        for (e in Not.entries) out["not/${e.called}"] = 1
        for ((k, p) in Play.prefs) if (!k.startsWith("file:")) out["song/$k"] = mark(p.json())
        for ((k, v) in Yt.picked) out["pick/$k"] = mark(v)
        if (cleared.isNotEmpty()) out["cleared"] = mark(cleared)
        for ((k, v) in s.taste.json()) if (v != null) out["taste/$k"] = mark(v)
        for ((k, v) in look(s)) out[k] = mark(v)
        return out.toList()
    }

    /** What these look like in full, to send them. */
    private fun values(keys: Set<String>): Map<String, Any?> {
        val out = HashMap<String, Any?>()
        fun put(k: String, v: () -> Any?) { if (k in keys) out[k] = v() }
        val s = Yield.set
        for (t in Yield.liked) put("like/${t.key}") { t.json() }
        for (p in Yield.playlists) {
            put("list/${p.id}") { cover(p) + (p.coverPath?.takeIf { !Covers.isDrawn(it) }?.let { f -> runCatching { File(f).takeIf { it.length() < 3 shl 20 }?.readBytes() }.getOrNull() }?.let { mapOf("Picture" to Seal.text(it)) } ?: emptyMap()) }
            put("order/${p.id}") { shared(p.tracks).map { it.key } }
            for (t in p.tracks) put("in/${p.id}/${t.key}") { t.json() }
        }
        put("lists") { Yield.playlists.map { it.id } }
        for (c in s.collections) put("saved/${c.id}") { c.json() }
        for ((k, l) in Yield.imported) put("tracks/$k") { l.map { it.json() } }
        for (a in s.hidden) put("away/$a") { true }
        put("pinned") { s.pinned }
        for (a in Releases.artists) put("follow/${a.id}") { a.json() }
        for (e in Not.entries) put("not/${e.called}") { e.json() }
        for ((k, p) in Play.prefs) put("song/$k") { p.json() }
        for ((k, v) in Yt.picked) put("pick/$k") { v }
        put("cleared") { cleared }
        for ((k, v) in s.taste.json()) put("taste/$k") { v }
        for ((k, v) in look(s)) put(k) { v }
        return out
    }

    // ---------------------------------------------------------------- changes here

    private val FILES = setOf("liked.json", "playlists.json", "library-tracks.json", "settings.json", "releases.json", "not-interested.json", "songs.json", "picked.json")
    private var stirring: Job? = null
    private fun stirred(file: String) { if (on && file in FILES) Yield.later(0) { if (stirring?.isActive != true) stirring = Yield.later(700) { notice(); push() } } }

    private fun notice() { if (Yield.ready && ledger.epoch.isNotEmpty() && ledger.notice(all(), System.currentTimeMillis())) save() }

    private fun push() { for ((name, u) in ups.toMap()) if (u.greeted) push(name, u) }
    private fun push(name: String, u: Up) {
        val d = devices.firstOrNull { it.called == name } ?: return
        for (g in 0..1) if (d.on(g)) {
            val news = ledger.since(u.sent[g], g == 1)
            val upto = news.lastOrNull()?.s ?: continue
            val rest = news.filter { (it.c.k to it.c.t) !in u.theirs }
            val parts = rest.chunked(300).ifEmpty { listOf(emptyList()) }
            parts.forEachIndexed { n, part ->
                val v = values(part.filter { !it.gone && it.c.v == null }.mapTo(HashSet()) { it.c.k })
                val list = part.mapNotNull { x -> if (x.gone) Change(x.c.k, x.c.t, x.c.d, null).json() else (x.c.v ?: v[x.c.k])?.let { Change(x.c.k, x.c.t, x.c.d, it).json() } }
                say(name, "changes" to obj("group" to if (g == 1) "look" else "library", "list" to list, "upto" to if (n == parts.lastIndex) upto else part.last().s))
            }
            u.sent[g] = upto
        }
    }
    private fun say(to: String, vararg v: Pair<String, Any?>) = link?.say(to, obj(*v)) ?: false

    // ---------------------------------------------------------------- changes from elsewhere

    private fun apply(list: List<Change>, from: String, sure: Boolean) {
        // (What was done here a moment ago has its time first.)
        notice()
        var news = list.filter(ledger::isNews)
        if (news.isEmpty()) return
        val here = all().mapTo(HashSet()) { it.first }
        if (!sure) {
            fun gone(k: String) = news.filter { it.v == null && it.k.startsWith(k) && it.k in here }
            val lists = gone("list/").map { it.k.drop(5) }.filter { l -> Yield.playlists.any { it.id == l && it.tracks.size >= 10 } }
            val songs = gone("in/").count { c -> lists.none { c.k.startsWith("in/$it/") } }
            if (gone("like/").size + songs + gone("saved/").size + lists.size * 25 >= 50) {
                val (hold, rest) = news.partition { it.v == null }
                news = rest
                held = from to (held?.second ?: emptyList()) + hold
                save()
                Yield.offer(tf("{0} removed a lot at once. Click to look at it", from)) { Yield.player = false; Yield.go(View.Setting("sync")) }
            }
        }
        // A playlist comes before its songs, and those before their order.
        news = news.sortedBy { when (it.k.substringBefore('/')) { "list" -> 0; "in" -> 1; "order" -> 2; "lists" -> 3; else -> 4 } }
        var liked = Yield.liked
        val lists = LinkedHashMap<String, UserPlaylist>().apply { Yield.playlists.forEach { put(it.id, it) } }
        val tracks = HashMap(Yield.imported)
        var heard = Yield.heard
        var set = Yield.set
        val taste = LinkedHashMap(set.taste.json())
        val looks = LinkedHashMap<String, Any?>()
        val touched = HashSet<String>()
        val gone = news.filterTo(HashSet()) { it.v == null }.mapTo(HashSet()) { it.k }
        val added = ArrayList<Track>()
        for (c in news) {
            val kind = c.k.substringBefore('/')
            val rest = c.k.substringAfter('/', "")
            val j = Json(c.v)
            touched += when (kind) { "list", "in", "order", "lists" -> "list"; else -> kind }
            when (kind) {
                "like" -> song(j)?.takeIf { it.key == rest }?.let { added += it }
                "list" -> if (c.v == null) lists -= rest else {
                    val p = UserPlaylist.read(j)
                    if (p.id == rest) lists[rest] = p.copy(tracks = lists[rest]?.tracks ?: emptyList(), coverUrl = Carry.picture(p.coverUrl), coverPath = Carry.keepPicture(j["Picture"].str) ?: p.coverPath?.takeIf(Covers::isDrawn))
                }
                "in" -> {
                    val (l, k) = rest.substringBefore('/') to rest.substringAfter('/')
                    val p = lists[l] ?: continue
                    if (c.v == null) lists[l] = p.copy(tracks = p.tracks.filter { it.key != k }) else if (p.tracks.none { it.key == k }) song(j)?.takeIf { it.key == k }?.let { lists[l] = p.copy(tracks = p.tracks + it) }
                }
                "order" -> if (c.v != null) lists[rest]?.let { p -> val place = j.list.mapIndexedNotNull { n, k -> k.str?.to(n) }.toMap(); lists[rest] = p.copy(tracks = p.tracks.sortedBy { place[it.key] ?: Int.MAX_VALUE }) }
                "lists" -> if (c.v != null) { val place = j.list.mapIndexedNotNull { n, k -> k.str?.to(n) }.toMap(); val all = lists.values.sortedBy { place[it.id] ?: Int.MAX_VALUE }; lists.clear(); all.forEach { lists[it.id] = it } }
                "saved" -> set = set.copy(collections = set.collections.filter { it.id != rest } + listOfNotNull(c.v?.let { Collection.read(j) }?.takeIf { it.id == rest }?.let { it.copy(image = Carry.picture(it.image)) }))
                "tracks" -> if (c.v == null) tracks -= rest else tracks[rest] = Carry.songs(j)
                "away" -> set = set.copy(hidden = set.hidden - rest + listOfNotNull(c.v?.let { rest }))
                "pinned" -> if (c.v != null) set = set.copy(pinned = j.list.mapNotNull { it.str })
                "follow" -> Releases.put(Releases.artists.filter { it.id != rest } + listOfNotNull(c.v?.let { Releases.read(j) }?.takeIf { it.id == rest }?.let { it.copy(image = Carry.picture(it.image)) }))
                "not" -> Not.one(rest, j)
                "song" -> Play.putPrefs(if (c.v == null) Play.prefs - rest else Play.prefs + (rest to SongPref.read(j)))
                "pick" -> Yt.takePick(rest, j.str)
                "cleared" -> j.str?.let { at -> cleared = at; heard = heard.filter { it.at > at } }
                "taste" -> if (c.v != null) taste[rest] = c.v
                "look" -> if (c.v != null) { val (a, b) = rest.substringBefore('/') to rest.substringAfter('/', ""); if (b.isEmpty()) looks[a] = c.v else @Suppress("UNCHECKED_CAST") (looks.getOrPut(a) { LinkedHashMap<String, Any?>() } as? MutableMap<String, Any?>)?.put(b, c.v) }
            }
        }
        if ("taste" in touched) set = set.copy(taste = com.yesd3v.yieldmusic.data.Taste.read(Json(taste)))
        if (looks.isNotEmpty()) set = Carry.taken(set, Json(looks))
        Yield.change { set }
        // (The order both have: the one that was liked last is first.)
        if ("like" in touched) {
            val times = news.associate { it.k to it.t }
            val new = added.mapTo(HashSet()) { it.key }
            liked = (added + liked.filter { it.key !in new && "like/${it.key}" !in gone }).sortedByDescending { s -> if (s.localPath != null) Ledger.LONG_AGO else times["like/${s.key}"] ?: ledger.time("like/${s.key}") }
        }
        if (listOf("like", "list", "tracks", "cleared").any { it in touched }) Yield.library = Yield.Library(liked, lists.values.toList(), tracks, heard)
        // What it looks like here now, so nobody takes it for something that was done here.
        val now = all().toMap()
        for (c in news) ledger.take(c, when { c.v == null -> 0L; c.k == "look/OwnThemes" -> mark(c.v); else -> now[c.k] })
        notice()
        save()
        if (listOf("like", "list", "tracks", "saved").any { it in touched }) Yield.shelves()
        if (listOf("like", "not", "taste", "cleared").any { it in touched }) Yield.learnHabits()
    }
    private fun song(j: Json) = Carry.songs(Json(listOf(j.v))).firstOrNull()

    /** The songs that were removed elsewhere, very many at once: gone here as well, or kept on both. */
    fun settle(remove: Boolean) {
        val (from, all) = held ?: return
        held = null
        if (remove) { Store.save("before-sync.json") { Carry.pack() }; apply(all, from, true) } else { val keys = all.mapTo(HashSet()) { it.k }; ledger.touch(System.currentTimeMillis()) { it in keys } }
        save(); push()
    }

    // ---------------------------------------------------------------- what was listened to

    /** A play has no name; this is how two devices find out which ones the other one has. */
    private fun print(l: Listen): Long = "${l.at}|${l.key}".encodeToByteArray().fold(0x811C9DC5L) { h, b -> ((h xor (b.toLong() and 255)) * 0x01000193L) and 0xFFFFFFFFL }
    fun played(l: Listen) { if (on) tellPlays(listOf(l), null) }
    private fun tellPlays(all: List<Listen>, not: String?) {
        for ((name, u) in ups) if (u.greeted && name != not && devices.any { it.library.on && it.called == name }) for (part in all.chunked(200)) say(name, "plays" to part.map { it.json() })
    }
    private fun plays(j: Json, from: String) {
        val have = Yield.heard.mapTo(HashSet(), ::print)
        val new = j.list.map(Listen::read).filter { it.at.length >= 19 && it.at > cleared && print(it) !in have }.map { it.copy(image = Carry.picture(it.image)) }
        if (new.isEmpty()) return
        // (When they only just got to know each other, their totals have these in them.)
        Stats.heard(new, ups[from]?.new != true)
        Yield.heard = (Yield.heard + new).sortedByDescending { it.at }.take(2000)
        Store.save("listening.json") { Yield.heard.map { it.json() } }
        Yield.learnHabits()
        tellPlays(new, from)
    }
    /** It was cleared here, so it's cleared everywhere. (Or not, if that wasn't meant.) */
    fun clear(at: String): String { val was = cleared; cleared = at; if (on) { notice(); save(); push() }; return was }

    // ---------------------------------------------------------------- beginning and ending

    fun start() {
        val j = Store.load("devices.json")
        id = j["id"].str ?: ""
        devices = j["devices"].list.map(Device::read).filter { it.pair != null }
        left = j["left"].list.map(Device::read).filter { it.pair != null }
        cleared = j["cleared"].str ?: ""
        held = j["held"]["list"].list.map(Change::read).takeIf { it.isNotEmpty() }?.let { (j["held"]["from"].str ?: "") to it }
        Store.stirred = ::stirred
        if (devices.isNotEmpty() || left.isNotEmpty()) { 
            ledger = Ledger.read(Store.load("ledger.json"), System.currentTimeMillis())
            val away = ledger.unused("away/").filter { it !in Yield.set.hidden }
            if (away.isNotEmpty()) Yield.change { copy(hidden = hidden + away) }
            notice(); connect()
        }
    }
    private fun save() {
        val known = obj("id" to id, "devices" to devices.map { it.json() }, "left" to left.map { it.json() }, "cleared" to cleared, "held" to held?.let { (f, l) -> obj("from" to f, "list" to l.map { it.json() }) })
        val all = ledger.json()
        // (The ledger first: if it all ends in between, something comes once more. The other way round it would be missing.)
        Store.save("ledger.json") { all }
        Store.save("devices.json") { known }
    }
    private fun connect() {
        val peers = (devices + left).mapNotNull { d -> d.pair?.let { Wire.Peer(it, d.at.substringBeforeLast(':', "").ifEmpty { null }?.let { h -> runCatching { InetSocketAddress(java.net.InetAddress.getByName(h), d.at.substringAfterLast(':').toInt()) }.getOrNull() }, d.system == "ios") } }
        val l = link
        if (peers.isEmpty()) { l?.stop(); link = null; runCatching { lock?.release() }; lock = null }
        else if (l != null) l.setPeers(peers)
        else if (behind && !Play.playing) { link = Wire({ Nearby.Around.attached(id) }, peers) { e -> Yield.later(0) { event(e) } }.apply { quiet(true) } }
        else { listen(); link = Wire({ Nearby.Around.attached(id) }, peers) { e -> Yield.later(0) { event(e) } } }
    }
    /** (Without it some phones don't pass on calls that go to everybody.) */
    private fun listen() { if (lock == null) lock = runCatching { Yield.context.getSystemService(android.net.wifi.WifiManager::class.java)?.createMulticastLock("yield sync")?.apply { setReferenceCounted(false); acquire() } }.getOrNull() }
    /** The app is in front, or the network is another one. */
    fun lookAgain() { if (!behind || Play.playing) link?.nudge() }
    fun front(now: Boolean) { behind = !now; if (now) driving?.takeIf { it !in up }?.let(::waitFor); if (link == null) return; if (now) { listen(); link?.quiet(false); lookAgain() } else if (!Play.playing) { runCatching { lock?.release() }; lock = null; link?.quiet(true) } }

    /** The page is closed: nobody is looked for any more. */
    fun rest() { talks.forEach { it.stop() }; talks = emptyList(); number++; near = emptyList(); step = Step.Rest }

    /** The page is open: looks for others that have it open, and can be found by them. */
    fun look() {
        rest(); listen()
        if (id.isEmpty()) { id = Seal.text(Seal.random(12)); save() }
        val k = Seal.random(32)
        key = k
        val n = number
        val me = Carry.me()
        val pack = Json.write(obj("attach" to 1, "id" to id, "name" to me.name, "system" to me.system, "key" to Seal.text(k))).encodeToByteArray()
        talks = listOf(Nearby.send(Nearby.Around.attaching(id), me, obj("attach" to 1), pack) { e -> Yield.later(0) { said(n, true, e) } }, Nearby.receive(Nearby.Around.attaching(id), me) { e -> Yield.later(0) { said(n, false, e) } })
    }
    fun pick(d: Nearby.Device) { talks.getOrNull(0)?.pick(d); step = Step.Picked(d.who) }
    fun answer(yes: Boolean) { talks.getOrNull(1)?.answer(yes); if (!yes) step = Step.Rest }

    private fun said(n: Int, looks: Boolean, e: Nearby.Event) {
        if (n != number) return
        val who = when (val s = step) { is Step.Picked -> s.who; is Step.Met -> s.who; is Step.Asked -> s.who; else -> Nearby.Who() }
        when (e) {
            is Nearby.Event.Found -> near = e.all
            is Nearby.Event.Met -> step = if (looks) Step.Met(e.who, e.number) else Step.Asked(e.who, e.number)
            Nearby.Event.Sent -> key?.let { k -> key = null; attach(Device(Seal.text(k), name = who.name, system = who.system), true) }
            is Nearby.Event.Got -> runCatching { Json.parse(e.package_) }.getOrNull()?.takeIf { it["attach"].int == 1 }?.let { j -> Device(j["key"].str ?: "", j["id"].str ?: "", who.name, who.system) }?.takeIf { it.pair != null }?.let { attach(it, false) }
            is Nearby.Event.Failed -> if (looks || step is Step.Asked) {
                rest()
                step = Step.Failed(when (e.why) { Nearby.Why.No -> tf("{0} said no", who.name); Nearby.Why.Gone -> if (who.name.isEmpty()) t("The other device went away") else tf("{0} can't be reached", who.name); Nearby.Why.Other -> t("One of the two needs an update of Yield"); Nearby.Why.Network -> t("Yield can't open a connection in this network") })
            }
            else -> {}
        }
    }

    private fun attach(d: Device, asked: Boolean) {
        rest()
        // (As it was before, on the disk: whatever goes wrong, nothing is lost. It can be opened in Your data.)
        Store.save("before-sync.json") { Carry.pack() }
        left = left.filter { d.id.isEmpty() || it.id != d.id }
        devices = devices.filter { it.key != d.key && (d.id.isEmpty() || it.id != d.id) } + d.copy(library = Switch(true, 1), remote = Switch(true, 1), look = Switch(false, 1))
        if (ledger.epoch.isEmpty()) { ledger = Ledger(id, Seal.text(Seal.random(9))); ledger.notice(all(), System.currentTimeMillis(), if (asked) 2 else 1) }
        save(); connect()
        Yield.done(tf("Synced with {0}", d.name))
    }

    /** Not attached any more. What's in the library stays on both. */
    fun letGo(called: String, tell: Boolean = true) {
        val d = devices.firstOrNull { it.called == called } ?: return
        devices = devices - d
        stopDriving(called)
        val told = tell && say(called, "bye" to true)
        if (tell && !told) left = (left + d).takeLast(8)
        if (!tell) Yield.tell(tf("{0} doesn't sync any more", d.name))
        if (devices.isEmpty()) { ledger = Ledger(); held = null }
        save()
        Yield.later(if (told) 400 else 0) { connect() }
    }

    fun switch(called: String, what: String, on: Boolean) {
        val s = Switch(on, System.currentTimeMillis())
        devices = devices.map { if (it.called != called) it else when (what) { "library" -> it.copy(library = s); "remote" -> it.copy(remote = s); else -> it.copy(look = s) } }
        if (what == "remote" && !on) stopDriving(called)
        // (Whoever turns it on shows the others how it's done, as long as nothing was changed since they know each other.)
        if (what == "look" && on) ledger.weigh(3) { it.startsWith("look/") }
        save()
        devices.firstOrNull { it.called == called }?.let { say(called, "switch" to it.switches) }
        hello(called)
    }

    private fun hello(called: String) {
        val d = devices.firstOrNull { it.called == called } ?: return
        val me = Carry.me()
        say(called, "hello" to obj("v" to 1, "id" to id, "name" to me.name, "system" to me.system, "epoch" to ledger.epoch, "have" to obj("epoch" to d.epoch, "library" to d.got[0], "look" to d.got[1]), "switch" to d.switches, "now" to System.currentTimeMillis(),
            "heard" to if (d.library.on) Yield.heard.map(::print) else null, "stats" to if (d.library.on) obj("seconds" to Stats.seconds, "plays" to Stats.plays, "since" to Stats.since) else null))
    }

    private fun event(e: Wire.Event) {
        when (e) {
            is Wire.Event.Up -> {
                if (left.any { it.called == e.pair }) { say(e.pair, "bye" to true); left = left.filter { it.called != e.pair }; return save() }
                devices = devices.map { if (it.called == e.pair) it.copy(at = "${e.at.address.hostAddress}:${e.at.port}") else it }
                ups[e.pair] = Up()
                notice(); hello(e.pair)
            }
            is Wire.Event.Down -> { ups -= e.pair; up = up - e.pair; if (e.pair == driving) waitFor(e.pair) else there = there - e.pair; save() }
            is Wire.Event.Said -> heard(e.pair, e.j)
        }
    }

    private fun heard(name: String, j: Json) {
        val d = devices.firstOrNull { it.called == name } ?: return
        fun put(n: Device) { devices = devices.map { if (it.called == name) n else it } }
        if (j["bye"].bool == true) return letGo(name, false)
        val h = j["hello"]
        when {
            !h.isNull -> {
                fun text(k: String) = (h[k].str ?: "").take(60)
                var n = d.switched(h["switch"]).copy(id = text("id"), name = Nearby.plain(text("name")), system = text("system"))
                val new = n.epoch.isEmpty()
                if (n.epoch != text("epoch")) n = n.copy(epoch = text("epoch"), got = listOf(0, 0))
                put(n)
                // (It was attached before, and then again.)
                devices = devices.filter { it.id != n.id || it.key == n.key }
                val u = ups.getOrPut(name) { Up() }
                val same = h["have"]["epoch"].str == ledger.epoch
                u.sent[0] = if (same) h["have"]["library"].long ?: 0 else 0; u.sent[1] = if (same) h["have"]["look"].long ?: 0 else 0
                u.greeted = true; u.said = 0; u.at = null; u.new = u.new || new
                up = up + name
                if (new && n.library.on) Stats.atLeast(h["stats"]["seconds"].num ?: 0.0, h["stats"]["plays"].long ?: 0, h["stats"]["since"].str ?: "")
                save(); push(name, u)
                if (n.library.on && !h["heard"].isNull) { val have = h["heard"].list.mapNotNullTo(HashSet()) { it.long }; for (part in Yield.heard.filter { print(it) !in have }.chunked(200)) say(name, "plays" to part.map { it.json() }) }
                tellNow(true)
            }
            !j["switch"].isNull -> { val n = d.switched(j["switch"]); if (n.library.on != d.library.on || n.remote.on != d.remote.on || n.look.on != d.look.on) { put(n); save(); if (!n.remote.on) stopDriving(name); hello(name) } }
            !j["changes"].isNull -> {
                val c = j["changes"]
                val g = if (c["group"].str == "look") 1 else 0
                if (!d.on(g)) return
                val list = c["list"].list.map(Change::read).filter { it.k.startsWith("look/") == (g == 1) && it.k.isNotEmpty() && it.k.length < 2000 }
                ups[name]?.theirs?.addAll(list.map { it.k to it.t })
                apply(list, d.name, false)
                devices.firstOrNull { it.called == name }?.let { x -> put(x.copy(got = x.got.mapIndexed { i, v -> if (i == g) c["upto"].long ?: v else v })) }
                save(); push()
            }
            !j["plays"].isNull -> if (d.library.on) plays(j["plays"], name)
            // (Before the place in the song: orders can have one in them, too.)
            !j["do"].isNull -> if (d.remote.on) { obey(j); tellNow(false) }
            !j["now"].isNull -> if (d.remote.on) { there = there + (name to read(j["now"])); if (name == driving) { jumps++; Stage.turned() } }
            !j["at"].isNull -> there[name]?.let { there = there + (name to it.copy(at = j["at"].num ?: 0.0, playing = j["playing"].bool ?: it.playing, since = SystemClock.elapsedRealtime())); if (name == driving) jumps++ }
        }
    }

    // ---------------------------------------------------------------- controlling others

    private fun read(j: Json): Now {
        fun song(s: Json) = Track.read(s).copy(localPath = null)
        return Now(j["song"].takeIf { !it.isNull }?.let(::song), Carry.picture(j["song"]["ImageUrl"].str), j["liked"].bool ?: false, j["playing"].bool ?: false, j["length"].num ?: 0.0, (j["volume"].num ?: 0.0).toFloat(), j["shuffle"].int ?: 0, j["repeat"].int ?: 0,
            j["queue"].list.map { Next(song(it["song"]), it["queued"].bool ?: false, it["at"].int ?: 0) }, j["lists"].list.map { (it["id"].str ?: "") to (it["name"].str ?: "") }, j["at"].num ?: 0.0, j["speed"].num ?: 1.0, SystemClock.elapsedRealtime())
    }
    fun order(to: String, what: String, vararg more: Pair<String, Any?>) { if (!say(to, "do" to what, *more)) Yield.tell(tf("{0} can't be reached", devices.firstOrNull { it.called == to }?.name ?: "")) }
    /** Shows at once what was just asked for, until the other one says how it is. */
    fun guess(of: String, f: (Now) -> Now) { there[of]?.let { there = there + (of to f(it.copy(at = it.position, since = SystemClock.elapsedRealtime()))) } }

    private fun iconOf(d: Device) = if (d.system == "android" || d.system == "ios") com.yesd3v.yieldmusic.look.Icons.PHONE else com.yesd3v.yieldmusic.look.Icons.COMPUTER
    /** "Add to queue" for these songs: where the app is, or on a device that's there. */
    fun queueItems(songs: List<Track>): Item {
        val all = players
        if (all.isEmpty() || driving != null) return Item.Do(com.yesd3v.yieldmusic.look.Icons.PLAY_LAST, t("Add to queue")) { Stage.queue(songs, false) }
        return Item.More(com.yesd3v.yieldmusic.look.Icons.PLAY_LAST, t("Add to queue")) {
            listOf(Item.Do(com.yesd3v.yieldmusic.look.Icons.PHONE, t("This phone")) { Play.queue(songs, false) }) + all.map { d -> Item.Do(iconOf(d), d.name, there[d.called]?.song?.title ?: "") { add(songs, d.called, false) } }
        }
    }

    // ---------------------------------------------------------------- being controlled

    private fun now(): Map<String, Any?> {
        return obj("song" to Play.current?.let(::taken), "liked" to (Play.current?.let(Yield::isLiked) ?: false), "playing" to (Play.playing || Play.busy), "length" to Play.length, "volume" to Loud.level.toDouble(), "shuffle" to if (!Play.shuffle) 0 else if (Play.smart) 2 else 1,
            "repeat" to Play.repeat.ordinal, "queue" to Play.coming(60).map { obj("song" to taken(it.song), "queued" to it.queued, "at" to it.at) }, "lists" to Yield.playlists.map { obj("id" to it.id, "name" to it.name) })
    }
    private var telling: Job? = null
    /** Something about what's on here is different. */
    fun shown() {
        if (behind && link != null) { if (Play.playing) { listen(); link?.quiet(false) } else { runCatching { lock?.release() }; lock = null; link?.quiet(true) } }
        if (on && telling?.isActive != true && ups.isNotEmpty()) telling = Yield.later(120) { tellNow(false) }
    }
    private fun tellNow(again: Boolean) {
        val who = devices.filter { it.remote.on && ups[it.called]?.greeted == true }
        if (who.isEmpty()) return
        val (v, at, plays) = Triple(now(), Play.position, Play.playing)
        val (h, t) = Json.write(v).hashCode() to SystemClock.elapsedRealtime()
        for (d in who) {
            val u = ups[d.called]!!
            val moved = u.at?.let { (a, since, on) -> on != plays || kotlin.math.abs(a + (if (on) (t - since) / 1000.0 * Yield.set.sound.speed else 0.0) - at) > 1.2 } ?: true
            if (u.said != h || again) { u.said = h; u.at = Triple(at, t, plays); say(d.called, "now" to v + obj("at" to at, "speed" to Yield.set.sound.speed)) }
            else if (moved) { u.at = Triple(at, t, plays); say(d.called, "at" to at, "playing" to plays) }
        }
    }
    private fun obey(j: Json) {
        fun n(k: String) = j[k].int ?: 0
        fun coming() = Play.coming().firstOrNull { it.queued == (j["queued"].bool ?: false) && it.at == n("at") }
        when (j["do"].str) {
            "toggle" -> Play.toggle(); "play" -> if (!Play.playing) Play.toggle(); "pause" -> if (Play.playing) Play.toggle()
            "next" -> Play.skip(true); "previous" -> Play.previous(); "seek" -> Play.seek(j["at"].num ?: 0.0)
            "volume" -> Loud.set((j["to"].num ?: 0.5).toFloat().coerceIn(0f, 1f), true)
            "shuffle" -> Play.toggleShuffle(); "repeat" -> Play.cycleRepeat()
            "like" -> Play.current?.takeIf { s -> j["key"].str?.let { it == s.key || it == s.copy(localPath = null).key } ?: true }?.let(Yield::toggleLike)
            "keep" -> Play.current?.let { s -> j["list"].str?.let { Yield.addTo(it, listOf(s)) } }
            "go" -> coming()?.let(Play::play); "take" -> coming()?.let(Play::takeOut); "move" -> Play.move(n("from"), n("to"))
            "add" -> Play.queue(Carry.songs(j["songs"]), j["next"].bool ?: false)
            "clear" -> Play.clear()
            "start" -> Carry.songs(j["songs"]).takeIf { it.isNotEmpty() }?.let { all -> j["shuffled"].bool?.let { Play.all(all, it) } ?: Play.list(all, j["at"].int?.coerceIn(all.indices), j["picked"].bool ?: false) }
        }
    }

    /** For pictures: a PC that plays something, and one that's near. */
    fun pretend(what: String) {
        fun d(n: Int, name: String, system: String) = Device(Seal.text(ByteArray(32) { n.toByte() }), name, name, system, Switch(true, 1), Switch(true, 1), Switch(n == 1, 1))
        devices = listOf(d(1, "Gaming PC", "windows"), d(2, "iPad", "ios"))
        val pc = devices[0].called
        up = setOf(pc)
        near = listOf(Nearby.Device(Nearby.Who("Living room PC", "linux"), "x", InetSocketAddress("127.0.0.1", 9)))
        val l = Yield.liked
        there = mapOf(pc to Now(l.getOrNull(2), l.getOrNull(2)?.image, true, true, 200.0, 0.6f, 1, 0, l.drop(3).take(12).mapIndexed { n, s -> Next(s, n < 2, n) }, emptyList(), 84.0, 1.0, SystemClock.elapsedRealtime()))
        driving = if (what == "drive") pc else null
        Stage.turned()
        if (what == "asked") { devices = emptyList(); step = Step.Asked(Nearby.Who("Gaming PC", "windows"), "482 913") }
    }
}
