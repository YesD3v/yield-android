// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yesd3v.yieldmusic.data.Habits
import com.yesd3v.yieldmusic.data.*
import com.yesd3v.yieldmusic.data.Collection
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.Mood
import com.yesd3v.yieldmusic.look.mood
import com.yesd3v.yieldmusic.play.Play
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class Tab { Home, Explore, Library, Search }

/** What a page shows. */
sealed class View {
    data object Liked : View()
    data object Downloads : View()
    data object Local : View()
    data object Releases : View()
    data class Mine(val id: String) : View()
    data class Kept(val id: String) : View()
    data class Album(val id: String) : View()
    data class Playlist(val id: String) : View()
    /** All of an artist's songs: the playlist's id, and the artist. */
    data class Songs(val id: String, val artist: String) : View()
    data class Artist(val id: String) : View()
    data class Browse(val id: String, val params: String?, val title: String) : View()
    data class Mix(val title: String) : View()
    data class At(val url: String) : View()
    /** An album known by its name. */
    data class Named(val album: String, val artist: String) : View()
    data class NamedArtist(val name: String) : View()
    /** "playlists", "artists", "albums", "songs" or "downloads"; `here`: only what's downloaded. */
    data class Shelf(val what: String, val here: Boolean = false) : View()
    data class Setting(val page: String) : View()
}

/** A page that's open, and everything it remembers while it is. */
@Stable
class Open(val view: View) {
    var page by mutableStateOf<Page?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var filter by mutableStateOf("")
    /** 0 as it is, 1 title, 2 artist, 3 album, 4 length, 5 newest first; and whether it's turned round. */
    var sort by mutableIntStateOf(0)
    var down by mutableStateOf(false)
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
    /** The picture and the name of what was tapped to get here: they're there before the page is. */
    var image by mutableStateOf<String?>(null)
    var name by mutableStateOf("")
    /** Which cover it came out of and how that looked, so it can fly from there to its place, and back. */
    var from: String? = null
    var look: com.yesd3v.yieldmusic.ui.Flight.Look? = null
    val number = Yield.number()
    val asked = HashSet<String>()

    /** All of the page's songs in the order picked: what plays, and what's queued and downloaded. */
    val songs by derivedStateOf {
        val all = page?.songs ?: emptyList()
        val sorted = when (sort) {
            1 -> all.sortedBy { it.title.lowercase() }
            2 -> all.sortedWith(compareBy({ it.primaryArtist.lowercase() }, { it.album.lowercase() }))
            3 -> all.sortedBy { it.album.lowercase() }
            4 -> all.sortedBy { it.duration }
            5 -> all.asReversed() // songs go in at the end
            else -> all
        }
        if (down) sorted.asReversed() else sorted
    }
    /** What the search field finds, in the order picked. */
    val shown by derivedStateOf { val q = filter.trim(); if (q.isEmpty()) songs else songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) } }
}

/** An entry of a menu. */
sealed class Item {
    class Do(val icon: Icon, val text: String, val about: String = "", val red: Boolean = false, val act: () -> Unit) : Item()
    /** Asks first, in place: what it says then, and what the second tap does. */
    class Sure(val icon: Icon, val text: String, val asks: String, val act: () -> Unit) : Item()
    /** Opens more choices. */
    class More(val icon: Icon, val text: String, val about: String = "", val items: () -> List<Item>) : Item()
    /** Two big buttons next to each other, at the top. */
    class Pair(val a: Do, val b: Do) : Item()
    data object Line : Item()
}

enum class Sign { Info, Busy, Done, Error }
/** What the pill at the top says. */
class Notice(val number: Long, val text: String, val sign: Sign, val part: Float? = null, val until: Long = Long.MAX_VALUE, val click: (() -> Unit)? = null)

/** Something in the library. */
@Stable
class LibItem(val key: String, val title: String, val subtitle: String, val image: String?, val view: View?, /** 0 playlists, 1 albums, 2 on this phone. */ val group: Int, val added: String = "", val from: Service? = null, val song: Track? = null, val icon: Icon? = null, /** Made with AI, says who. */ val ai: Ai.Says? = null)

/** An imported song it isn't sure about. */
class Doubt(val song: Track, val why: String, val choices: List<Candidate>, pick: String?) { var pick by mutableStateOf(pick); var settled by mutableStateOf(false) }

/** Everything Yield knows and does. It lives on the main thread; slow work runs elsewhere and comes back with what it found. */
@Stable
object Yield {
    lateinit var context: Context
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val hands = ThreadPoolExecutor(12, 12, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "work").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()
    private var numbers = 0L
    fun number() = ++numbers
    private val started = SystemClock.elapsedRealtime()
    var inFront = false
        private set
    private var watchJob: Job? = null
    private fun startWatch() { if (watchJob?.isActive != true) watchJob = scope.launch { while (inFront) { delay(60_000); tick() } } }
    private fun tick() { if (!ready || !inFront) return; if (home.day != Store.today && set.taste.newPicks == "daily") buildHome(); Releases.watch(); Updates.watch() }
    fun front(now: Boolean) {
        if (inFront == now) return
        inFront = now
        if (now) { if (ready) { tick(); startWatch() } } else { watchJob?.cancel(); watchJob = null }
    }

    /** Does something slow elsewhere, and goes on here with what came of it. */
    fun <T> work(work: () -> T, then: (Result<T>) -> Unit): Job = scope.launch { then(withContext(hands) { runCatching(work) }) }
    fun later(ms: Long, act: () -> Unit): Job = scope.launch { delay(ms); act() }

    // ---------------------------------------------------------------- what's kept

    var set by mutableStateOf(Settings())
        private set
    var liked by mutableStateOf<List<Track>>(emptyList())
        private set
    private var likedKeys by mutableStateOf<Set<String>>(emptySet())
    var playlists by mutableStateOf<List<UserPlaylist>>(emptyList())
        private set
    /** The songs of kept playlists and albums, by their id. */
    var imported by mutableStateOf<Map<String, List<Track>>>(emptyMap())
        private set
    var heard by mutableStateOf<List<Listen>>(emptyList())
    var home by mutableStateOf(Home())
    var homeBusy by mutableStateOf(false)
        private set
    var locals by mutableStateOf<List<Track>>(emptyList())
    private var faces by mutableStateOf<Map<String, String>>(emptyMap())
    private val facesAsked = LinkedHashSet<String>()
    var ready by mutableStateOf(false)
        private set

    fun change(f: Settings.() -> Settings) {
        val old = set
        val new = old.f()
        if (new == old) return
        set = new
        Store.save("settings.json") { set.json() }
        if (new.language != old.language) Lang.set(new.language)
        if (new.taste.aiHide != old.taste.aiHide || new.taste.aiTag != old.taste.aiTag || new.taste.aiList != old.taste.aiList) aiChanged()
        if (new.fx != old.fx || new.pauseOnUnplug != old.pauseOnUnplug) Play.sound()
        if (new.audioQuality != old.audioQuality) Yt.quality = quality()
        if (new.cacheLimitMb != old.cacheLimitMb) Cache.limit = new.cacheLimitMb * (1L shl 20)
        if (new.proxyMode != old.proxyMode || new.proxy != old.proxy || new.proxyOnlyYoutube != old.proxyOnlyYoutube) Net.use(new.proxyMode, new.proxy, new.proxyOnlyYoutube)
        Local.wanted = new.lossless
    }
    private fun quality() = when (set.audioQuality) { "saver" -> Quality.Saver; "normal" -> Quality.Normal; else -> Quality.High }

    /** Reads what's needed for the first screen; the rest comes right after. */
    fun open(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
        Store.open(java.io.File(c.filesDir, "yield"), c.cacheDir)
        Lang.file = { name -> runCatching { c.assets.open(name).use { it.readBytes() } }.getOrNull() }
        Covers.pictures = { runCatching { android.graphics.Typeface.createFromAsset(c.assets, "pictures.ttf") }.getOrNull() }
        Yt.open(c.cacheDir)
        set = Settings.read(Store.load("settings.json"))
        Lang.set(set.language)
        Net.offline = set.offlineMode
        Net.use(set.proxyMode, set.proxy, set.proxyOnlyYoutube)
        Local.wanted = set.lossless
        Ai.file = { runCatching { c.assets.open("ai-artists.json").use { it.readBytes() } }.getOrNull() }
        Ai.found = { scope.launch { aiFound() } }
        Ai.wants(set.taste)
        Yt.quality = quality()
        Cache.limit = set.cacheLimitMb * (1L shl 20)
        watchNetwork()
        Yt.wake()
        scope.launch {
            withContext(hands) { Offline.open(); Not.open(); Ai.open() }
            val session = withContext(hands) { Store.load("session.json") }
            val l = withContext(hands) { Track.list(Store.load("liked.json")) }
            liked = l
            likedKeys = l.mapTo(HashSet()) { it.key }
            Play.restore(session)
            val (h, p, i) = withContext(hands) { Triple(Home.read(Store.load("home-yield.json")), Store.load("playlists.json").list.map(UserPlaylist::read), Store.load("library-tracks.json").map.mapValues { Track.list(Json(it.value)) }) }
            home = h
            playlists = p
            imported = i
            val (listens, photos) = withContext(hands) { Store.load("listening.json").list.map(Listen::read) to Store.load("artist-photos.json").map.entries.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.takeLast(500).toMap(LinkedHashMap()) }
            heard = listens
            faces = photos
            Releases.open()
            ready = true
            learnHabits()
            Sync.start()
            Downloads.wake()
            Updates.open()
            if (!home.isToday || home.sections.isEmpty()) buildHome()
            if (set.showLocal) findLocals()
            cleanPictures()
            if (inFront) startWatch()
        }
    }

    private fun watchNetwork() {
        val m = context.getSystemService(ConnectivityManager::class.java) ?: return
        // Only what Android reports counts. Asked right when an app opens, it says there's no network: the app isn't let onto it before it's on
        // the screen. So there is one until it's said that there isn't.
        val signal = Signal { SystemClock.elapsedRealtime() }
        fun tell() {
            signal.news()?.let { Store.log("$it ${SystemClock.elapsedRealtime() - started} ms after the start") }
            val on = signal.on
            scope.launch { network(on) }
        }
        val told = runCatching {
            m.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(n: Network) { signal.available(); tell() }
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { signal.can(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET), c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)); tell() }
                override fun onBlockedStatusChanged(n: Network, b: Boolean) { signal.blocked(b); tell() }
                override fun onLost(n: Network) { signal.lost(); tell() }
            })
        }.isSuccess
        // Nothing heard for a while: the phone isn't connected to anything. (Right after an update it can take Android a few seconds.)
        if (told) later(5000) { if (!signal.heard) network(false) }
        // Something didn't answer: a network that Android itself couldn't reach the internet through counts as none, until it can. After a rest it gets
        // another try, since some networks never convince Android and work all the same.
        Net.doubt = {
            val c = m.activeNetwork?.let(m::getNetworkCapabilities)
            if (!told || c == null) scope.launch { network(false) }
            else { val rest = signal.letDown(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)); if (rest > 0) { tell(); scope.launch { later(rest + 100) { tell() } } } }
        }
        Net.fine = { signal.answered(); if (signal.on) tell() else scope.launch { network(true) } }
    }
    var lost by mutableStateOf(false)
        private set
    /** Nothing can be fetched now: there's no internet, or offline mode is on. */
    val cutOff get() = set.offlineMode || lost

    private fun network(on: Boolean) {
        Net.lost = !on
        Sync.lookAgain()
        if (lost == !on) return
        lost = !on
        if (on) { missed(); Yt.wake() }
    }

    /** What couldn't be had without the internet is fetched now. */
    private fun missed() {
        if (cutOff || !ready) return // (what's kept isn't read yet: it's all asked for right after that)
        for (s in stacks.values) s.lastOrNull()?.takeIf { it.error != null }?.let(::load)
        if (tab == Tab.Explore) loadExplore()
        if (searchDown) search(query, true)
        if (home.sections.isEmpty()) buildHome()
        Play.missed()
    }

    fun setOffline(on: Boolean) {
        change { copy(offlineMode = on) }
        Net.offline = on
        if (on) Downloads.pause() else missed()
        tell(t(if (on) "Offline mode: only what's on this phone plays" else "Offline mode is off"))
    }

    // ---------------------------------------------------------------- what the pill at the top says

    var notice by mutableStateOf<Notice?>(null)
        private set
    private var noticeEnds: Job? = null

    /** How long something is said: at least this many seconds, and long enough to read it. */
    private fun say(text: String, sign: Sign, seconds: Float?, click: (() -> Unit)?, part: Float? = null): Long {
        val n = number()
        noticeEnds?.cancel()
        notice = Notice(n, text, sign, part, click = click)
        if (seconds != null) noticeEnds = later((maxOf(seconds, 1.2f + text.length * 0.045f) * 1000).toLong()) { if (notice?.number == n) { notice = null; Downloads.show() } }
        return n
    }
    fun tell(text: String) { say(text, Sign.Info, 2.6f, null) }
    fun working(text: String) = say(text, Sign.Busy, null, null)
    fun done(text: String) { say(text, Sign.Done, 2.4f, null) }
    /** Says something a tap can do something about. */
    fun offer(text: String, click: () -> Unit) { say(text, Sign.Info, 6f, click) }
    fun fail(text: String, e: Throwable? = null) {
        if (e != null) Store.log("$text: ${e.message}")
        val why = (e as? Trouble)?.plain?.let(::t)
        say(if (why != null) "$text: $why" else text, Sign.Error, 5f, null)
    }
    fun progress(number: Long, text: String?, part: Float?) { notice?.takeIf { it.number == number }?.let { notice = Notice(it.number, text ?: it.text, it.sign, part, it.until, it.click) } }
    fun drop(number: Long) { if (notice?.number == number) { notice = null; Downloads.show() } }
    /** The downloads' own notice gives way to anything else that's said. */
    fun standing(number: Long, text: String, part: Float?, click: () -> Unit) { if (notice == null || notice?.number == number) notice = Notice(number, text, Sign.Busy, part, click = click) }

    // ---------------------------------------------------------------- likes, playlists

    fun isLiked(t: Track) = t.key in likedKeys
    fun toggleLike(t: Track) {
        if (t.key in likedKeys) { likedKeys = likedKeys - t.key; liked = liked.filter { it.key != t.key } } else { likedKeys = likedKeys + t.key; liked = listOf(own(t)) + liked }
        Store.save("liked.json") { liked.map { it.json() } }
        refresh(View.Liked)
        Play.shown()
    }

    /** With its cover, if that was looked up. */
    private fun own(t: Track) = if (t.image == null) Links.cover(t)?.let { t.copy(image = it) } ?: t else t

    private fun savePlaylists() = Store.save("playlists.json") { playlists.map { it.json() } }
    private fun saveImported() {
        if (!ready) return Store.log("library: not saved before it was read") // (what's in memory isn't all of it yet)
        Store.save("library-tracks.json") { imported.mapValues { e -> e.value.map { it.json() } } }
    }
    /** Pages that show this are filled again. */
    private fun refresh(v: View) { for (s in stacks.values) s.filter { it.view == v }.forEach(::load) }

    fun addTo(id: String, songs: List<Track>) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        // The same song from another place counts too.
        fun who(t: Track) = squash(cleanTitle(t.title)) to squash(t.primaryArtist)
        val have = p.tracks.mapTo(HashSet(), ::who)
        val new = songs.map(::own).filter { have.add(who(it)) }
        playlists = playlists.map { if (it.id == id) it.copy(tracks = it.tracks + new) else it }
        savePlaylists()
        done(tf(if (new.isEmpty()) "Already in “{0}”" else "Added to “{0}”", p.name))
        refresh(View.Mine(id))
    }

    private fun put(id: String, f: (UserPlaylist) -> UserPlaylist) {
        playlists = playlists.map { if (it.id == id) f(it) else it }
        savePlaylists()
        refresh(View.Mine(id))
    }

    fun removeFrom(id: String, song: Track) {
        val p = playlists.firstOrNull { it.id == id } ?: return
        val at = p.tracks.indexOfFirst { it === song }.takeIf { it >= 0 } ?: p.tracks.indexOfFirst { it.key == song.key }
        if (at < 0) return
        val gone = p.tracks[at]
        put(id) { it.copy(tracks = it.tracks.filterIndexed { i, _ -> i != at }) }
        offer(tf("Removed “{0}”. Undo?", gone.title)) { put(id) { it.copy(tracks = it.tracks.toMutableList().apply { add(at.coerceAtMost(size), gone) }) } }
    }

    fun reorder(id: String, tracks: List<Track>) = put(id) { it.copy(tracks = tracks) }

    private val dropped = HashSet<String>()
    /** Deletes `"list-*"` cover files in `pictures/` no longer kept by any playlist, open editor, or pending undo. */
    private fun cleanPictures() {
        if (!::context.isInitialized) return
        val keep = (playlists.mapNotNull { it.coverPath } + editor?.pictures.orEmpty() + dropped).mapTo(HashSet()) { java.io.File(it).name }
        work({ java.io.File(Store.data, "pictures").listFiles()?.forEach { f -> if (f.name.startsWith("list-") && f.name !in keep) f.delete() } }) {}
    }

    fun deletePlaylist(id: String) {
        val at = playlists.indexOfFirst { it.id == id }
        if (at < 0) return
        val gone = playlists[at]
        playlists = playlists.filter { it.id != id }
        savePlaylists()
        for (s in stacks.values) s.removeAll { it.view == View.Mine(id) }
        val cover = gone.coverPath?.takeIf { java.io.File(it).name.startsWith("list-") }
        if (cover != null) dropped += cover
        offer(tf("Deleted “{0}”. Undo?", gone.name)) {
            if (cover != null) dropped -= cover
            playlists = playlists.toMutableList().apply { add(at.coerceAtMost(size), gone) }
            savePlaylists()
        }
        if (cover != null) later(8000) { if (dropped.remove(cover)) cleanPictures() }
    }

    /** The sheet a playlist is made or changed in. */
    class Editor(val id: String?, name: String, about: String, val songs: List<Track>, cover: String?, song: String?) {
        var name by mutableStateOf(name)
        var about by mutableStateOf(about)
        /** Pictures to pick from: its own, the first song's, and Yield's. */
        val pictures = mutableStateListOf<String>().apply { if (cover != null && !cover.startsWith("wave:")) add(cover); if (song != null && song != cover) add(song) }
        private val first = song
        private val parts = cover?.let(Presets::parts)
        var hue by mutableStateOf(parts?.hue ?: Presets.HUES[Random.nextInt(Presets.HUES.size - 1)])
        var at by mutableIntStateOf(if (parts != null) pictures.size + parts.style else if (id == null) pictures.size + Random.nextInt(Presets.STYLES) else 0)
        val count get() = pictures.size + Presets.STYLES
        fun url(i: Int, name: String) = pictures.getOrNull(i) ?: "wave:${i - pictures.size}:${Presets.num(hue)}|$name"
        /** What to remember: null is the first song's picture, whichever song that is. */
        val chosen: String? get() = if (first != null && pictures.getOrNull(at) == first) null else url(at, "").trimEnd('|')
    }
    private var editorState by mutableStateOf<Editor?>(null)
    var editor: Editor?
        get() = editorState
        set(v) { val was = editorState; editorState = v; if (was != null && v == null) cleanPictures() }

    fun edit(id: String?, songs: List<Track> = emptyList(), name: String? = null) {
        val p = playlists.firstOrNull { it.id == id }
        editor = if (p != null) Editor(p.id, p.name, p.description, songs, p.coverPath ?: p.coverUrl ?: if (p.tracks.none { it.image != null }) p.cover else null, p.tracks.firstNotNullOfOrNull { it.image })
        else Editor(null, name ?: tf("My playlist {0}", playlists.size + 1), "", songs, null, songs.firstNotNullOfOrNull(Links::cover))
    }

    fun keep(e: Editor) {
        val name = e.name.trim().ifEmpty { t("New Playlist") }
        if (e.id != null) { put(e.id) { p -> p.copy(name = name, description = e.about.trim(), coverPath = e.chosen, coverUrl = null) }; editor = null; return }
        val p = UserPlaylist("%016x".format(Random.nextLong()), name, e.about.trim(), coverPath = e.chosen, tracks = e.songs.map(::own), created = Store.now())
        playlists = listOf(p) + playlists
        savePlaylists()
        editor = null
        if (e.songs.isEmpty()) go(View.Mine(p.id), tab = Tab.Library) else done(tf("Added to “{0}”", p.name))
    }

    fun isKept(id: String?) = id != null && set.collections.any { it.id == id }
    fun toggleKept(o: Open) {
        val page = o.page ?: return
        val c = page.collection ?: return
        if (isKept(c.id)) return unkeep(c.id)
        change { copy(collections = listOf(c.copy(added = Store.now())) + collections) }
        imported = imported + (c.id to page.songs)
        saveImported()
        done(tf("Added “{0}” to your library", c.name))
    }
    /**
     * Takes a saved album or playlist out of the Library. If songs of yours are from that album it would still be there because of them, so that one goes, too.
     * (The songs stay liked, and in their playlists.)
     */
    fun unkeep(id: String) {
        val at = set.collections.indexOfFirst { it.id == id }
        val c = set.collections.getOrNull(at) ?: return
        val songs = imported[id]
        imported = imported - id
        change { copy(collections = collections.filter { it.id != id }) }
        val by = (songs.orEmpty().map { it.artist } + c.owner).flatMap { it.split(',', '&') }.map(::albumKey).filterTo(HashSet()) { it.isNotEmpty() }
        val gone = if (!c.kind.isAlbum) emptyList() else FromSongs.of(everySong).filter { a -> a.key == albumKey(c.name) && (by.isEmpty() || a.names.any { it in by }) && !a.isAway(set.hidden) }.map { it.away }
        if (gone.isNotEmpty()) change { copy(hidden = hidden + gone) }
        saveImported()
        offer(tf("Removed “{0}” from your library. Undo?", c.name)) {
            if (isKept(c.id)) return@offer
            if (songs != null) imported = imported + (c.id to songs)
            change { copy(collections = collections.toMutableList().apply { add(at.coerceAtMost(size), c) }, hidden = hidden - gone.toSet()) }
            saveImported()
        }
    }
    /** Takes an album out of the Library that's only there because of songs of yours. It's back when it's added by hand. */
    private fun hideAlbum(key: String) {
        val a = FromSongs.of(everySong).firstOrNull { it.name == key } ?: return
        change { copy(hidden = hidden + a.away) }
        offer(tf("Removed “{0}” from your library. Undo?", a.title)) { change { copy(hidden = hidden - a.away) } }
    }
    fun canLeave(i: LibItem) = i.view is View.Kept || i.key.startsWith("album:")
    fun leaveLibrary(i: LibItem) { (i.view as? View.Kept)?.let { unkeep(it.id) } ?: hideAlbum(i.key) }

    /** An album that's in the Library because songs of yours are from it. `names`: everybody on them, like the key. */
    private class FromSongs(val key: String, val names: MutableSet<String>, val songs: MutableList<Track>) {
        val title get() = songs.map { it.album }.minBy { it.length }
        /** Whoever most of the songs are by. */
        val artist get() = songs.groupingBy { it.primaryArtist }.eachCount().maxBy { it.value }.key
        /** What the Library calls it. */
        val name get() = "album:${albumKey(title)}|${albumKey(artist)}"
        /** What it's called among the ones that were taken out: its name and one of its artists. (More songs of it may come, by others as well.) */
        val away get() = "$key|${albumKey(artist.split(',', '&')[0]).takeIf { it in names } ?: names.minOrNull() ?: ""}"
        fun isAway(hidden: List<String>) = hidden.any { h -> val (k, n) = h.substringBefore('|') to h.substringAfter('|', ""); k == key && (n in names || n.isEmpty() && names.isEmpty()) }

        companion object {
            /** Every album these songs come from: "VULTURES 1" by "¥$, Kanye West" and by "Kanye West" is one album, and two that only share a name stay apart. */
            fun of(songs: List<Track>): List<FromSongs> {
                val byName = LinkedHashMap<String, MutableList<FromSongs>>()
                for (s in songs) {
                    val key = albumKey(s.album)
                    if (key.isEmpty() || s.album == "YouTube" || s.localPath != null) continue
                    val names = s.artist.split(',', '&').map(::albumKey).filterTo(HashSet()) { it.isNotEmpty() }
                    val groups = byName.getOrPut(key) { ArrayList() }
                    val hits = groups.filter { g -> g.names.any { it in names } }
                    groups.removeAll(hits)
                    groups += FromSongs(key, names.apply { hits.forEach { addAll(it.names) } }, ArrayList<Track>().apply { hits.forEach { addAll(it.songs) }; add(s) })
                }
                return byName.values.flatten()
            }
        }
    }

    /** The songs and lists that are somebody's own, and what they heard: all of it at once. */
    data class Library(val liked: List<Track>, val playlists: List<UserPlaylist>, val imported: Map<String, List<Track>>, val heard: List<Listen>)
    var library: Library
        get() = Library(liked, playlists, imported, heard)
        set(l) {
            liked = l.liked; playlists = l.playlists; imported = l.imported; heard = l.heard
            likedKeys = liked.mapTo(HashSet()) { it.key }
            Store.save("liked.json") { liked.map { it.json() } }
            savePlaylists()
            saveImported()
            Store.save("listening.json") { heard.map { it.json() } }
        }
    /** Pages with something from the library are filled again. */
    fun shelves() { for (s in stacks.values) s.filter { it.view == View.Liked || it.view is View.Mine || it.view is View.Kept }.forEach(::load) }
    /** Something was listened to, or allowed again. What's now left out goes from what Yield put in the queue, too. */
    fun learnHabits() {
        val (h, l, r) = Triple(heard, liked, set.taste)
        work({ if (r.useSkips) Habits.learn(h, l, r.again) else Habits() }) { g ->
            val new = g.getOrNull() ?: return@work
            val more = new.more(Habits.now)
            Habits.now = new
            if (more) Play.dropTurnedDown(Not.rules)
        }
    }
    fun anotherChance(key: String) { change { copy(taste = taste.copy(again = taste.again + (key to Store.now()))) }; learnHabits() }
    /** What was worked out from the library is worked out again. */
    fun libraryIsNew() {
        for (s in stacks.values) s.filter { it.view == View.Liked || it.view is View.Mine || it.view is View.Kept }.forEach(::load)
        dropTurnedDown()
        buildHome(Random.nextLong())
    }

    /** What another app handed over goes in beside what's here. */
    fun bring(s: HandOver.Shelf) {
        fun who(t: Track) = squash(cleanTitle(t.title)) to squash(t.primaryArtist)
        val have = liked.mapTo(HashSet(), ::who)
        liked = liked + s.liked.filter { have.add(who(it)) }
        likedKeys = liked.mapTo(HashSet()) { it.key }
        Store.save("liked.json") { liked.map { it.json() } }
        val lists = s.playlists.filter { p -> playlists.none { it.id == p.id } }
        playlists = playlists + lists
        savePlaylists()
        val new = s.kept.filter { k -> !isKept(k.first.id) }
        change { (s.ways?.on(this) ?: this).copy(collections = collections + new.map { it.first }) }
        imported = imported + new.filter { it.second.isNotEmpty() }.associate { it.first.id to it.second }
        saveImported()
        heard = (heard + s.heard).distinctBy { it.key + it.at }.sortedByDescending { it.at }.take(2000)
        Store.save("listening.json") { heard.map { it.json() } }
        Releases.bring(s.artists)
        refresh(View.Liked)
        // The songs of lists that came by name only are fetched one after the other.
        val empty = new.filter { it.second.isEmpty() }.map { it.first }
        work({ empty.mapNotNull { c -> if (Net.gone) null else runCatching { c.id to Links.open(Links.of(c)) { _, _ -> }.songs }.getOrNull()?.takeIf { it.second.isNotEmpty() } } }) { r -> imported = imported + r.getOrDefault(emptyList()).toMap(); saveImported() }
        // So are the ones that are part of a playlist.
        for (p in lists) s.open[p.id]?.let { parts -> work({ parts.map { a -> a to runCatching { a.get() }.getOrDefault(emptyList()) } }) { r -> r.onSuccess { fill(p, it) } } }
        // And what somebody isn't interested in is looked up by its name.
        if (s.not.isNotEmpty()) work({ s.not.mapNotNull { n -> runCatching { HandOver.named(n, s) }.getOrNull() } }) { r -> r.getOrDefault(emptyList()).asReversed().forEach(Not::add); dropTurnedDown() }
        buildHome(Random.nextLong())
    }
    /** The songs of a playlist that was brought along, now that every part of it is here. A list that couldn't be had is kept by itself instead. */
    private fun fill(p: UserPlaylist, parts: List<Pair<HandOver.Part, List<Track>>>) {
        val all = parts.flatMap { it.second }.distinctBy { it.key }
        put(p.id) { it.copy(tracks = if (it.tracks == p.tracks) all else (it.tracks + all).distinctBy { x -> x.key }) }
        val lost = parts.filter { it.second.isEmpty() }.mapNotNull { it.first.list }.filter { !isKept(it.id) }
        if (lost.isNotEmpty()) change { copy(collections = collections + lost) }
    }

    fun isPinned(key: String) = key in set.pinned
    fun togglePin(key: String, song: Track? = null) = change {
        if (key in pinned) copy(pinned = pinned - key, pinnedSongs = pinnedSongs.filter { "song:${it.key}" != key }) else copy(pinned = pinned + key, pinnedSongs = if (song != null) pinnedSongs + own(song) else pinnedSongs)
    }

    /** (Songs of something that isn't saved any more would bring its album back.) */
    val everySong by derivedStateOf { (liked + playlists.flatMap { it.tracks } + set.collections.flatMap { imported[it.id].orEmpty() } + locals).distinctBy { it.key } }

    // ---------------------------------------------------------------- the library's lists

    private fun many(n: Int) = if (n == 1) t("1 song") else tf("{0} songs", n)
    /** An album's name without its editions: "Graduation (Deluxe Edition)" is "graduation". */
    fun albumKey(s: String): String {
        var deep = 0
        return squash(buildString { for (c in s.lowercase().substringBefore(" - ")) when (c) { '(', '[' -> deep++; ')', ']' -> deep = maxOf(deep - 1, 0); else -> if (deep == 0) append(c) } })
    }
    /** Without the internet: only what plays from its first song to its last. */
    private fun whole(s: List<Track>?) = !cutOff || !s.isNullOrEmpty() && s.all { it.localPath != null || Offline.has(it.key) }

    val libraryPlaylists by derivedStateOf {
        Downloads.version
        buildList {
            if (whole(liked)) add(LibItem("liked", t("Liked Songs"), many(liked.size), null, View.Liked, 0, "9", icon = Icons.HEART_FULL))
            for (p in playlists) if (whole(p.tracks)) add(LibItem("user:${p.id}", p.name, "${if (p.author.isEmpty() || p.author == "Me") t("Me") else p.author} · ${many(p.tracks.size)}", p.cover, View.Mine(p.id), 0, p.created ?: ""))
            for (c in set.collections) if (!c.kind.isAlbum && whole(imported[c.id])) add(kept(c))
        }.sorted()
    }
    private fun kept(c: Collection): LibItem {
        val n = imported[c.id]?.size ?: 0
        val sub = when {
            c.kind.isAlbum && c.owner.isNotEmpty() -> "${t("Album")} · ${c.owner}"
            c.kind.isAlbum -> t("Album")
            c.owner.isNotEmpty() && n > 0 -> "${c.owner} · ${many(n)}"
            c.owner.isNotEmpty() -> c.owner
            else -> many(n)
        }
        return LibItem("saved:${c.id}", c.name, sub, c.image ?: Presets.forId(c.id, c.name), View.Kept(c.id), if (c.kind.isAlbum) 1 else 0, c.added ?: "", Service.of(c.kind), ai = if (c.kind.isAlbum) ai(imported[c.id] ?: emptyList(), c.id) else null)
    }

    /** The saved albums, and every album your songs come from. */
    val libraryAlbums by derivedStateOf {
        Downloads.version
        val own = set.collections.filter { it.kind.isAlbum }
        val have = own.mapTo(HashSet()) { albumKey(it.name) }
        (own.filter { whole(imported[it.id]) }.map(::kept) + FromSongs.of(everySong).filter { it.key !in have && !it.isAway(set.hidden) && whole(it.songs) }.map { a ->
            val best = a.songs.firstOrNull { it.albumId != null && it.image != null } ?: a.songs.firstOrNull { it.albumId != null } ?: a.songs[0]
            val (title, artist) = a.title to a.artist
            a.songs.size to LibItem(a.name, title, artist, a.songs.firstNotNullOfOrNull(Links::cover), if (best.albumId != null && !cutOff) View.Album(best.albumId) else View.Named(title, artist), 1, ai = ai(a.songs, best.albumId))
        }.sortedWith(compareBy({ -it.first }, { it.second.title.lowercase() })).map { it.second }).sorted()
    }

    val libraryArtists by derivedStateOf {
        everySong.flatMap { s -> s.everyone.take(1).map { it to s } }.groupBy { squash(it.first.name) }.filterKeys { it.isNotEmpty() }.values.map { all ->
            val c = all.firstNotNullOfOrNull { a -> a.first.takeIf { it.id?.startsWith("UC") == true } } ?: all[0].first
            LibItem("artist:${squash(c.name)}", c.name, many(all.size), null, if (c.id?.startsWith("UC") == true) View.Artist(c.id) else View.NamedArtist(c.name), 3, ai = if (aiRound >= 0) Ai.artist(c.id) else null)
        }.sortedBy { it.title.lowercase() }
    }

    private fun List<LibItem>.sorted(): List<LibItem> = when (set.libraryOrder) {
        "az" -> sortedBy { it.title.lowercase() }
        "added" -> sortedByDescending { it.added }
        else -> this
    }

    /** What went in last: playlists, albums and kept things, the newest first. */
    val libraryRecent by derivedStateOf {
        val later = libraryAlbums.filter { it.added.isEmpty() }
        ((libraryPlaylists + libraryAlbums).filter { it.added.isNotEmpty() && it.key != "liked" }.sortedByDescending { it.added } + later).take(60)
    }

    fun pinnedItems(): List<LibItem> {
        val all = (libraryPlaylists + libraryAlbums + libraryArtists).associateBy { it.key }
        return set.pinned.mapNotNull { k -> if (k.startsWith("song:")) set.pinnedSongs.firstOrNull { "song:${it.key}" == k }?.let { LibItem(k, it.title, it.artist, Links.cover(it), null, 4, song = it) } else all[k] }
    }

    /** The songs of something in the library, if they're here. */
    fun songsOf(v: View?): List<Track>? = when (v) {
        View.Liked -> liked
        View.Local -> locals
        View.Downloads -> offlineSongs()
        is View.Mine -> playlists.firstOrNull { it.id == v.id }?.tracks
        is View.Kept -> imported[v.id]
        is View.Named -> savedFrom(v.album, v.artist)
        is View.Mix -> mix(v.title)?.tracks
        else -> null
    }
    private fun mix(title: String) = home.sections.flatMap { it.items }.firstOrNull { it.kind == TileKind.Mix && it.title == title }

    /** What plays without the internet: the downloads, and after them what's whole in the cache. */
    fun offlineSongs(): List<Track> = Offline.songs().let { d -> d + Cache.songs().filter { !Offline.has(it.key) } }
    /** It plays without the internet. */
    fun isHere(t: Track) = t.localPath != null || Local.better(t) != null || Offline.has(t.key) || Yt.known(t)?.let(Cache::has) == true
    /** A song that can't be had right now. */
    fun isAway(t: Track) = cutOff && !isHere(t)

    /** The songs of an album you saved, when its page can't be had. */
    fun savedFrom(album: String, artist: String): List<Track> {
        val (a, b) = albumKey(album) to albumKey(artist)
        return everySong.filter { s -> albumKey(s.album) == a && (b.isEmpty() || s.artist.split(',', '&').any { albumKey(it) == b }) }
    }

    fun findLocals() = work({ Local.scan(context) }) { r -> locals = r.getOrDefault(emptyList()); refresh(View.Local) }

    // ---------------------------------------------------------------- getting around

    var tab by mutableStateOf(Tab.Home)
        private set
    val stacks = Tab.entries.associateWith { mutableStateListOf<Open>() }
    val top get() = stacks[tab]!!.lastOrNull()
    /** The player is up, over everything. */
    var player by mutableStateOf(false)
    /** The player has the whole screen for itself. */
    var full by mutableStateOf(false)
    /** The player's buttons are being chosen. */
    var choosing by mutableStateOf(false)
    /** Tapped again, a tab goes back to its start, and then to the top. */
    var upAgain by mutableIntStateOf(0)

    fun pick(t: Tab) {
        if (t == tab) { if (stacks[t]!!.isNotEmpty()) stacks[t]!!.clear() else upAgain++ } else tab = t
        if (t == Tab.Explore) loadExplore()
    }

    internal fun trimStack(stack: MutableList<Open>) {
        while (stack.size > 16) stack.removeAt(0)
        for (i in 0 until (stack.size - 4).coerceAtLeast(0)) stack[i].takeIf { !it.loading && it.page != null }?.let { it.page = null; it.asked.clear() }
    }

    fun go(v: View, image: String? = null, name: String = "", from: String? = null, tab: Tab = this.tab) {
        player = false
        menu = null
        this.tab = tab
        val stack = stacks[tab]!!
        if (stack.lastOrNull()?.view == v) return
        val o = Open(v)
        o.image = image; o.name = name; o.from = from
        load(o)
        stack += o
        trimStack(stack)
    }
    fun back(): Boolean {
        val s = stacks[tab]!!
        if (s.isEmpty()) return if (tab != Tab.Home) { tab = Tab.Home; true } else false
        s.removeAt(s.size - 1)
        s.lastOrNull()?.let { if (it.page == null && !it.loading) load(it) }
        return true
    }

    fun load(o: Open) {
        o.error = null
        fun show(title: String, subtitle: String, image: String?, songs: List<Track>, about: String = "", sections: List<Section> = emptyList()) { o.page = Page(title, subtitle, about, image, songs = songs, sections = sections); o.loading = false }
        when (val v = o.view) {
            View.Liked -> show(t("Liked Songs"), many(liked.size), null, liked)
            View.Local -> show(t("Your own music"), many(locals.size), null, locals)
            View.Downloads -> show(t("Offline songs"), t("Play without the internet"), null, offlineSongs())
            View.Releases -> {
                val items = Releases.found.map(Releases::tile)
                show(t("New music"), t("From the artists you follow"), null, emptyList(), if (items.isEmpty()) t("Nothing yet. Follow artists with the bell on their page, and what they release shows up here.") else "", if (items.isEmpty()) emptyList() else listOf(Section(items = items, wrap = true)))
            }
            is View.Mine -> playlists.firstOrNull { it.id == v.id }?.let { p -> show(p.name, if (p.author.isEmpty() || p.author == "Me") t("Playlist") else p.author, p.cover, p.tracks, p.description) }
            is View.Mix -> mix(v.title)?.let { show(it.title, it.subtitle, it.image, it.tracks, it.description) }
            is View.Kept -> {
                val c = set.collections.firstOrNull { it.id == v.id } ?: return
                // What was there last time, at once; and what's there now, when it comes.
                imported[v.id]?.takeIf { it.isNotEmpty() }?.let { o.page = Page(c.name, c.owner, image = c.image, songs = it, collection = c) }
                fetch(o) { Links.open(Links.of(c)) { a, b -> scope.launch { o.progress = a to b } } }
            }
            is View.Album -> fetch(o) { Ytm.album(v.id) }
            is View.Playlist -> fetch(o) { Ytm.playlist(v.id, 1000) { p -> scope.launch { if (o.page == null) { o.page = p } } } }
            is View.Songs -> { val title = tf("{0}: all songs", v.artist); fetch(o) { Ytm.playlist(v.id, 1000).copy(title = title) } }
            is View.Artist -> fetch(o) { Ytm.artist(v.id) }
            is View.Browse -> fetch(o) {
                val p = Ytm.browse(v.id, v.params)
                val (title, sub) = if (p.title.isEmpty()) v.title to "" else p.title to if (v.title != p.title) v.title else "" // "Kanye West", "Albums"
                // A single row on its own page shows every tile.
                p.copy(title = title, subtitle = sub, sections = p.sections.singleOrNull()?.let { listOf(it.copy(wrap = true, title = if (it.title == title || it.title == sub) "" else it.title)) } ?: p.sections)
            }
            is View.At -> Links.parse(v.url)?.let { l -> fetch(o) { Links.open(l) { a, b -> scope.launch { o.progress = a to b } } } }
            is View.Named -> {
                val saved = savedFrom(v.album, v.artist)
                if (cutOff) return show(v.album, v.artist, saved.firstNotNullOfOrNull(Links::cover), saved)
                fetch(o) {
                    Ytm.findAlbum(v.album, v.artist.substringBefore(','))?.id?.let(Ytm::album) ?: Page(v.album, v.artist, image = saved.firstNotNullOfOrNull { it.image }, songs = saved) // not on YouTube Music: the songs you saved from it
                }
            }
            is View.NamedArtist -> fetch(o) { Ytm.theArtist(v.name)?.id?.let(Ytm::artist) ?: other("YouTube Music doesn't have that artist") }
            is View.Shelf, is View.Setting -> {}
        }
        o.page?.songs?.firstOrNull()?.let { Yt.warm(it) }
    }

    private fun fetch(o: Open, get: () -> Page) {
        o.loading = true
        work(get) { r ->
            o.loading = false
            o.progress = null
            r.onSuccess { p ->
                p.collection?.takeIf { isKept(it.id) && p.songs.isNotEmpty() }?.let { c ->
                    val was = imported[c.id]
                    imported = imported + (c.id to p.songs)
                    saveImported()
                    if (was != null) Downloads.follow(was, p.songs)
                }
                p.songs.take(2).forEach { Yt.warm(it) }
                o.page = p
                if (p.isArtist && p.allSongsId != null) moreSongs(o, 100) // (the page itself comes with five)
            }.onFailure { e ->
                Store.log("page: ${e.message}")
                if (o.page?.songs.isNullOrEmpty()) o.error = if (e is Trouble.Down) t("No internet right now. Try again in a moment.") else e.message ?: t("Couldn't be loaded")
            }
        }
    }

    /** More of an artist's songs, added to the ones that are there. */
    private fun moreSongs(o: Open, most: Int) {
        val id = o.page?.allSongsId ?: return
        if (!o.asked.add("songs $most")) return
        work({ Ytm.playlist(id, most).songs }) { r -> r.onSuccess { s -> o.page = o.page?.let { it.copy(songs = (it.songs + s).distinctBy { x -> x.youtubeId ?: x.key }) } } }
    }

    /** The end of a row of tiles is near: the rest of it. */
    fun moreTiles(asked: MutableSet<String>, rows: List<Section>, n: Int, put: (List<Section>) -> Unit) {
        val s = rows.getOrNull(n) ?: return
        val id = s.moreId ?: return
        if (s.wrap || s.items.isEmpty()) return
        val kind = s.items[0].kind
        val list = id.startsWith("VL")
        if (kind != TileKind.Track && (list || id.startsWith("MPREb") || s.moreParams == null && id.startsWith("UC"))) return // (that's a page of its own, not more of these)
        if (!asked.add("$id ${s.moreParams} ${s.title}")) return
        work({ if (list) Ytm.playlist(id, 100).songs to emptyList() else emptyList<Track>() to Ytm.browse(id, s.moreParams).sections.flatMap { it.items } }) { r ->
            val (songs, tiles) = r.getOrNull() ?: return@work
            put(listOf(if (kind == TileKind.Track) {
                val all = (s.items[0].tracks + songs + tiles.mapNotNull { it.song }).distinctBy { it.key }
                s.copy(items = all.mapIndexed { i, t -> Tile.of(t, all, i) })
            } else s.copy(items = (s.items + tiles.filter { it.kind == kind }.map { if (it.by.isEmpty()) it.copy(by = s.items[0].by) else it }).distinctBy { it.id ?: it.title })))
        }
    }

    fun open(tile: Tile, from: String? = null) {
        fun at(v: View) = go(v, tile.image, tile.title, from)
        when (tile.kind) {
            TileKind.Track -> if (tile.song?.let(Stage::staysSilent) != true) Stage.list(tile.tracks, tile.index, true)
            TileKind.Mix -> at(View.Mix(tile.title))
            TileKind.Album -> tile.id?.let { at(View.Album(it)) }
            TileKind.Artist -> tile.id?.let { at(View.Artist(it)) }
            TileKind.Playlist -> tile.id?.let { at(View.Playlist(it)) }
            TileKind.SpotAlbum -> tile.id?.let { at(View.At("spotify:album:$it")) }
            TileKind.SpotArtist -> at(View.NamedArtist(tile.title))
            TileKind.Named -> at(View.Named(tile.title, tile.by))
            TileKind.Category -> tile.id?.let { at(View.Browse(it, tile.params, tile.title)) }
        }
    }
    fun open(c: Credit) { if (c.id?.startsWith("UC") == true) go(View.Artist(c.id), name = c.name) else if (c.name.isNotEmpty()) go(View.NamedArtist(c.name), name = c.name) }
    fun openAlbum(t: Track) {
        if (t.albumId != null) go(View.Album(t.albumId), Links.cover(t), t.album) else if (t.album.isNotEmpty() && t.album != "YouTube") go(View.Named(t.album, t.artist), Links.cover(t), t.album)
    }

    private fun askOnce(set: LinkedHashSet<String>, key: String, max: Int = 500): Boolean {
        if (set.remove(key)) { set.add(key); return false }
        if (set.size >= max) set.iterator().let { it.next(); it.remove() }
        set.add(key)
        return true
    }

    /** The artist's photo, if it's known by now; asked for once. */
    fun face(artist: String): String? {
        val name = artist.trim().lowercase()
        faces[name]?.let { return it }
        // (It takes a search: if there were many lately, it's for another time.)
        if (name.isNotEmpty() && !cutOff && name !in facesAsked && Yt.mayLookAside() && askOnce(facesAsked, name)) work({ Ytm.findArtist(artist)?.takeIf { squash(it.title) == squash(artist) }?.image }) { r -> // only the very artist: somebody else's face would be worse than none
            r.getOrNull()?.let {
                val next = LinkedHashMap(faces)
                next.remove(name); next[name] = it
                while (next.size > 500) next.remove(next.keys.first())
                faces = next
                Store.save("artist-photos.json") { next }
            }
        }
        return null
    }

    /** Covers of songs that came without one. */
    private val coversAsked = LinkedHashSet<String>()
    var coversFound by mutableIntStateOf(0)
        private set
    fun coverOf(t: Track): String? {
        Links.cover(t)?.let { return it }
        coversFound
        val id = t.spotifyId ?: return null
        if (!cutOff && askOnce(coversAsked, id)) work({ Links.findCover(id) }) { r -> if (r.getOrNull() != null) coversFound++ }
        return null
    }

    // ---------------------------------------------------------------- Home and Explore

    fun buildHome(seed: Long = Store.today) {
        // Made from the library, so not before that's there: it would come out empty, and be kept like that.
        if (homeBusy || cutOff || !ready) return
        homeBusy = true
        val (h, l, r) = Triple(heard, liked, set.taste)
        val library = playlists.flatMap { it.tracks } + imported.values.flatten()
        val at = SystemClock.elapsedRealtime()
        // With nothing there yet, what's quick to find shows first, and the rest a little later.
        if (home.sections.isEmpty()) return work({ Home.build(h, l, library, r, seed, true) }) { first ->
            first.onSuccess { if (it.sections.isNotEmpty()) { home = it; arrange() } }
            Store.log("home: the first rows after ${SystemClock.elapsedRealtime() - at} ms")
            finish(h, l, library, r, seed, at)
        }.let {}
        finish(h, l, library, r, seed, at)
    }
    private fun finish(h: List<Listen>, l: List<Track>, library: List<Track>, r: Taste, seed: Long, at: Long) {
        work({ Store.settle(); Home.build(h, l, library, r, seed) }) { got ->
            homeBusy = false
            Store.log("home: built in ${SystemClock.elapsedRealtime() - at} ms")
            got.onSuccess { home = it; Store.save("home-yield.json") { it.json() }; arrange() }.onFailure { if (home.sections.isEmpty()) Store.log("home: ${it.message}") else fail(t("Couldn't refresh Home"), it) }
        }
    }

    private var data: Explore.Data? = null
    var explore by mutableStateOf(Explore.Shown())
        private set
    var exploreBusy by mutableStateOf(false)
        private set
    var exploreFailed by mutableStateOf(false)
        private set
    val exploreAsked = HashSet<String>()
    var hot by mutableStateOf<List<Track>>(emptyList())
        private set
    var hotId by mutableStateOf("")
        private set
    var hotBusy by mutableStateOf(false)
        private set
    private val had = HashMap<String, Pair<Long, List<Track>>>()

    fun loadExplore() {
        if (hot.isEmpty() && !hotBusy) loadHot()
        val country = Explore.country(set.taste.charts)
        if (exploreBusy || data.let { it != null && it.country == country && Store.seconds - it.built < 3 * 3600 }) return
        exploreBusy = true
        val old = data
        scope.launch {
            val was = old ?: withContext(hands) { Explore.Data.read(Store.load("explore-yield.json")) }
            if (old == null && !was.isEmpty) { data = was; arrange() }
            if (was.country == country && Store.seconds - was.built < 3 * 3600) { exploreBusy = false; return@launch }
            val new = withContext(hands) { runCatching { Explore.fetch(country, was) }.getOrNull() }
            exploreBusy = false
            exploreFailed = new == null || new.isEmpty
            if (new != null && !new.isEmpty) { data = new; Store.save("explore-yield.json") { new.json() }; arrange() }
        }
    }
    private fun arrange() {
        val d = data ?: return
        val (h, m) = heard to home
        work({ Explore.arrange(d, h, m) }) { r -> r.onSuccess { explore = it; exploreAsked.clear() } }
        hot = hot.filter { !Not.rules.song(it) && !Ai.hides(it) }
    }
    fun putRow(old: Section, new: Section) { explore = Explore.Shown(explore.spots, explore.rows.map { if (it === old) new.copy(items = new.items.filter { i -> !Not.rules.tile(i) }) else it }, explore.lists) }

    fun loadHot(id: String? = null) {
        if (id != null) change { copy(hotList = id) }
        val list = Explore.LISTS.firstOrNull { it.id == set.hotList } ?: explore.lists[0]
        hotId = list.id
        had[list.id]?.takeIf { SystemClock.elapsedRealtime() - it.first < 2 * 3600_000 }?.let { hot = it.second; hotBusy = false; return }
        hotBusy = true
        hot = emptyList()
        val rules = set.taste
        work({ Links.embedSongs(list.playlist).filter(rules::allows) }) { r ->
            val songs = r.getOrDefault(emptyList())
            if (songs.isNotEmpty()) had[list.id] = SystemClock.elapsedRealtime() to songs // (one that failed is asked for again)
            if (hotId == list.id) { hot = songs; hotBusy = false }
        }
    }
    fun openHot() { Explore.LISTS.firstOrNull { it.id == hotId }?.let { go(View.At("spotify:playlist:${it.playlist}"), name = t(it.name)) } }

    // ---------------------------------------------------------------- not interested

    private var tasteJob: Job? = null
    fun tasteChanged(ms: Long = 1500) { tasteJob?.cancel(); tasteJob = later(ms) { buildHome(Random.nextLong()) } }

    fun notInterested(e: Not.Entry) {
        val before = home
        Not.add(e)
        if (e.kind == Not.What.Style) change { copy(taste = taste.copy(styles = taste.styles - e.key)) }
        dropTurnedDown()
        val said = when (e.kind) {
            Not.What.Song -> tf("“{0}” won't be picked for you again", e.shown)
            Not.What.Album -> tf("Nothing from “{0}” will be picked for you", e.shown)
            Not.What.Artist, Not.What.Style -> tf("No more {0} in your picks", e.shown)
            Not.What.Tile -> tf("“{0}” won't show up again", e.shown)
        }
        // An artist or a whole type of music leaves gaps: the mixes are filled up again.
        if (e.kind == Not.What.Artist || e.kind == Not.What.Style) tasteChanged(7000)
        offer("$said  ·  ${t("Undo")}") { home = before; allowAgain(e) }
    }
    fun allowAgain(e: Not.Entry) {
        Not.remove(e)
        if (e.kind == Not.What.Artist || e.kind == Not.What.Style) tasteChanged(4000) else tasteJob?.cancel()
        arrange()
        done(tf(if (e.kind == Not.What.Artist || e.kind == Not.What.Style) "{0} can be picked again" else "“{0}” can be picked again", e.shown))
    }
    fun setStyle(style: String, state: String) {
        change { copy(taste = taste.copy(styles = if (state == "more" || state == "less") taste.styles + (style to state) else taste.styles - style)) }
        val e = Not.Entry(Not.What.Style, style, style)
        if (state == "never") Not.add(e) else if (Not.rules.style(style)) Not.remove(e)
        tasteChanged()
    }
    private fun dropTurnedDown() {
        val r = Not.rules
        home = home.copy(sections = home.sections.map { s ->
            if (s.title == "Recently played") s else s.copy(items = s.items.filter { !r.tile(it) }.map { i -> if (i.kind == TileKind.Mix) i.copy(tracks = i.tracks.filter { !r.song(it) && !Ai.hides(it) }) else i })
        }.filter { it.items.isNotEmpty() })
        arrange()
        Play.dropTurnedDown(r)
    }
    // ---------------------------------------------------------------- what's made with AI

    /** Another number as soon as something is known about it that wasn't. */
    private var aiRound by mutableIntStateOf(0)
    private var aiJob: Job? = null
    /** YouTube says that something on the screen is made with AI: it's marked, and leaves what's picked for you. (Several at a time: they come one after the other.) */
    private fun aiFound() { if (aiJob?.isActive != true) aiJob = later(300) { aiRound++; if (Ai.hidesAny) { dropTurnedDown(); Play.passOver() } } }
    /** How far the asking is, in words. (Read again as soon as something new is known.) */
    fun aiSoFar(): String { val (asked, made, wait) = Ai.soFar(); return if (aiRound < 0 || asked == 0) "" else tf("{0} songs asked about so far, {1} have the label.", asked, made) + (wait?.let { " " + tf("Yield asks slowly: it goes on in {0} min.", it) } ?: "") }
    private fun aiChanged() { Ai.wants(set.taste); aiRound++; had.clear(); if (hot.isNotEmpty()) loadHot(); dropTurnedDown() }
    /** What's on the screen was searched for or opened, and isn't only there because it's yours: YouTube is asked about that first. */
    val lookedFor get() = when (top?.view) {
        null -> tab == Tab.Explore || tab == Tab.Search && !searchMine
        View.Liked, View.Local, View.Downloads, is View.Mine, is View.Kept, is View.Shelf -> false
        else -> true
    }
    /** Who says that it's made with AI, if that's to be shown. */
    fun ai(s: Track): Ai.Says? = if (aiRound >= 0 && set.taste.aiTag) Ai.says(s) else null
    fun ai(i: Tile): Ai.Says? = if (aiRound >= 0 && set.taste.aiTag) Ai.says(i) else null
    fun ai(i: LibItem): Ai.Says? = if (set.taste.aiTag) i.ai ?: i.song?.let(::ai) else null
    private fun ai(songs: List<Track>, album: String?): Ai.Says? = if (aiRound >= 0) Ai.says(songs, album) else null
    /** It's made with AI, and that's to be hidden: it's gray, and doesn't play. */
    fun silent(s: Track) = aiRound >= 0 && set.taste.aiHide && Ai.says(s) != null
    fun silent(i: Tile) = aiRound >= 0 && set.taste.aiHide && Ai.says(i) != null
    fun silent(i: LibItem) = aiRound >= 0 && set.taste.aiHide && (i.ai != null || i.song != null && Ai.says(i.song) != null)
    private fun notAi(s: Track) { val what = Ai.fine(s); offer("${t("The AI tag is gone")}  ·  ${t("Undo")}") { Ai.fine(what, false) } }

    private fun not(entries: List<Not.Entry>): Item? = if (entries.isEmpty()) null else Item.More(Icons.NOT_INTERESTED, t("Not Interested")) {
        entries.map { e ->
            val icon = when (e.kind) { Not.What.Song -> Icons.NOTE; Not.What.Artist -> Icons.ARTIST; Not.What.Album -> Icons.ALBUM; Not.What.Style -> Icons.GLOBE; Not.What.Tile -> Icons.PLAYLIST }
            Item.Do(icon, e.shown) { notInterested(e) }
        }
    }

    // ---------------------------------------------------------------- search

    var query by mutableStateOf("")
        private set
    /** The search field is being used. */
    var searching by mutableStateOf(false)
    /** In the library instead of YouTube Music. */
    var searchMine by mutableStateOf(false)
    /** 0 all, 1 songs, 2 artists, 3 albums, 4 playlists. */
    var searchKind by mutableIntStateOf(0)
    var foundSongs by mutableStateOf<List<Track>>(emptyList())
        private set
    var foundTiles by mutableStateOf<List<Tile>>(emptyList())
        private set
    /** What's made with AI is shown all the same, for this search. */
    var searchAi by mutableStateOf(false)
    /** What was found, without what's made with AI if that's to stay out. (With the place each had: when one leaves, the others stay who they are.) */
    val shownSongs by derivedStateOf { foundSongs.withIndex().filter { aiRound < 0 || searchAi || !set.taste.aiHide || !Ai.hides(it.value) } }
    val shownTiles by derivedStateOf { foundTiles.withIndex().filter { aiRound < 0 || searchAi || !set.taste.aiHide || !Ai.hides(it.value) } }
    var searchBusy by mutableStateOf(false)
        private set
    /** The search itself failed. */
    var searchDown by mutableStateOf(false)
        private set
    /** Why something is missing: YouTube limits how much is asked (true), or it didn't answer (false). null: nothing is. */
    var searchLimited by mutableStateOf<Boolean?>(null)
        private set
    private fun silent(e: Throwable) { searchLimited = searchLimited == true || (e as? Trouble)?.limited == true }
    private var asked = ""
    /** The words everything was asked for, not just the songs; and the ones whose songs are here. */
    private var whole = ""
    private var answered = ""
    private var searchJob: Job? = null

    fun search(q: String, now: Boolean = false) {
        query = q
        searchJob?.cancel()
        val want = q.trim()
        if (want.isEmpty()) { foundSongs = emptyList(); foundTiles = emptyList(); searchBusy = false; asked = ""; whole = ""; answered = ""; return }
        // A pasted link is opened instead.
        if (Links.parse(want) != null) { searchBusy = false; return }
        // (Back at what's here or on its way. It's asked for again when a part of it wasn't answered.)
        if (want == whole && !(now && searchLimited != null)) { searchBusy = answered != want; return }
        if (now && searchLimited != null) Asked.knock(Searches.AGAIN)
        searchBusy = true
        searchDown = false
        searchLimited = null
        val low = want.lowercase()
        searchJob = scope.launch {
            if (!now) delay(380)
            asked = want
            whole = ""
            searchAi = false
            // (Typing on doesn't stop this: what comes of it is shown until there's something newer.)
            val songs = scope.launch {
                val r = withContext(hands) { runCatching { Ytm.lately("songs $low") { Ytm.searchSongs(want) } } }
                if (asked != want) return@launch
                foundSongs = r.getOrDefault(emptyList())
                // (Nothing answered: that's something else than nothing found, and the same words can be asked for again.)
                searchDown = r.isFailure
                answered = want
                r.exceptionOrNull()?.let { Store.log("search: ${it.message}"); silent(it); asked = ""; whole = "" }
                if (query.trim() == want) searchBusy = false
            }
            // Whoever is still typing doesn't need the rest: artists, albums and playlists, and a closer look at the songs. That's most of the questions of a search.
            if (!now) delay(450)
            // (Also when the songs weren't answered: what was found for other words goes in any case.)
            whole = want
            have.fill(false)
            newTiles = false
            tab(want)
            songs.join()
            if (asked == want) { foundSongs.take(2).forEach { Yt.warm(it) }; foundSongs.take(12).asReversed().forEach { Ai.look(it, true) } }
        }
    }
    /** Which tabs were asked for (All, Songs, Artists, Albums, Playlists), and whether the tiles are this search's already. */
    private val have = BooleanArray(5)
    private var newTiles = false
    fun pickKind(k: Int) { searchKind = k; if (whole.isNotEmpty() && whole == query.trim()) tab(whole) }
    /** Asks for what the open tab shows, if it isn't here yet: a bit of everything for "All", and more of it for a single kind. */
    private fun tab(want: String) {
        val k = searchKind.coerceIn(0, 4)
        if (have[k]) return
        have[k] = true
        // (Songs are here already. What was found for other words isn't shown later.)
        if (k == 1) { if (!newTiles) foundTiles = emptyList(); return }
        val kinds = listOf(TileKind.Artist, TileKind.Album, TileKind.Playlist)
        val (what, low) = listOf("all", "", "artists", "albums", "playlists")[k] to want.lowercase()
        work({ Ytm.lately("$what $low") { if (k == 0) Ytm.searchAll(want) else Ytm.search(want, kinds[k - 2]) } }) { r ->
            if (whole != want && !(searchDown && query.trim() == want)) return@work
            val old = if (newTiles) foundTiles else emptyList()
            newTiles = true
            r.exceptionOrNull()?.let { Store.log("search: no $what: ${it.message}"); silent(it); have[k] = false }
            val found = r.getOrNull()
            // (All there is of a kind doesn't give way to a few of it.)
            foundTiles = kinds.flatMapIndexed { n, kind -> (if (found != null && (k == n + 2 || k == 0 && !have[n + 2])) found else old).filter { it.kind == kind } }
        }
    }
    /** What your library has for it. */
    fun mine(q: String): List<Track> {
        val words = q.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        return if (words.isEmpty()) emptyList() else everySong.filter { s -> val all = "${s.title} ${s.artist} ${s.album}".lowercase(); words.all { it in all } }
    }
    /** Something was picked: remembered under the empty field. */
    fun remember(t: Tile) = change { copy(recentTiles = (listOf(if (t.kind == TileKind.Track) Tile.of(t.song!!, listOf(t.song!!), 0) else t) + recentTiles.filter { it.key != t.key && it.title + it.subtitle != t.title + t.subtitle }).take(25)) }

    // ---------------------------------------------------------------- importing

    fun import(text: String) {
        val link = Links.parse(text) ?: return
        // (A shared link can be what starts Yield. What's saved is read first: the new list goes in beside it, not over it.)
        if (!ready) { later(100) { import(text) }; return }
        val n = working(tf("Importing: {0}", t(link.describe)))
        val o = Open(View.At(text.trim()))
        o.loading = true
        tab = Tab.Library
        player = false
        stacks[Tab.Library]!! += o
        trimStack(stacks[Tab.Library]!!)
        work({ Links.open(link) { a, b -> scope.launch { o.progress = a to b; progress(n, null, a.toFloat() / b.coerceAtLeast(1)) } } }) { r ->
            drop(n)
            o.loading = false
            o.progress = null
            r.onSuccess { p ->
                o.page = p
                val c = p.collection
                if (c != null && !p.isArtist && !isKept(c.id)) {
                    change { copy(collections = listOf(c.copy(added = Store.now())) + collections) }
                    imported = imported + (c.id to p.songs)
                    saveImported()
                    done(tf("Added “{0}” to your library", c.name))
                    if (set.importCheck) check(c.name, p.songs, true)
                } else if (p.songs.size == 1 && c == null) Stage.list(p.songs, 0, false)
            }.onFailure { o.error = it.message; fail(t("Couldn't open that link"), it) }
        }
    }

    var doubts by mutableStateOf<List<Doubt>>(emptyList())
    var doubtNote by mutableStateOf("")
        private set
    var reviewing by mutableStateOf(false)

    /** Looks the songs up on YouTube one after the other. With doubts, a notice offers to go through them. */
    fun check(name: String, songs: List<Track>, quietly: Boolean) {
        val all = songs.filter { it.localPath == null && (it.spotifyId != null || it.youtubeId == null) && it.title.isNotBlank() && !(quietly && Yt.known(it) != null) }.distinctBy { it.key }.take(if (quietly) 400 else 5000)
        if (all.isEmpty()) { if (!quietly) done(t("Nothing to check: these songs come straight from YouTube Music")); return }
        val n = if (quietly) 0 else working(tf(if (all.size > Yt.SEARCHES) "Checking “{0}” slowly, so YouTube keeps answering" else "Checking “{0}”", name))
        var refused = false
        work({
            val pool = Executors.newFixedThreadPool(if (quietly) 1 else 2)
            var failed = 0
            val found = all.mapIndexed { i, s -> pool.submit<Pair<Track, Triple<String?, String?, List<Candidate>>>?> {
                // (Not all at once: whoever searches too much isn't answered any more, and then songs don't play either.)
                if (!refused && !Yt.maySearch()) refused = true
                if (refused || failed > 8) null else try { (s to Yt.review(s)).also { if (quietly) Thread.sleep(150) else scope.launch { progress(n, null, (i + 1f) / all.size) } } } catch (_: IOException) { failed++; null }
            } }.mapNotNull { it.get() }
            pool.shutdown()
            found
        }) { r ->
            if (!quietly) drop(n)
            val found = r.getOrDefault(emptyList())
            val new = found.mapNotNull { (s, a) -> a.second?.let { Doubt(s, it, a.third.take(5), a.first) } }
            if (new.isEmpty()) { if (!quietly) { if (refused) fail(t("Couldn't check all of the songs"), Trouble.Refused()) else done(tf("All {0} songs look right", all.size)) }; return@work }
            doubts = new
            doubtNote = if (new.size == 1) tf("1 of the {0} songs in “{1}” may not be the right one.", all.size, name) else tf("{0} of the {1} songs in “{2}” may not be the right ones.", new.size, all.size, name)
            if (quietly) offer(if (new.size == 1) t("1 imported song may be the wrong one. Check it?") else tf("{0} imported songs may be the wrong ones. Check them?", new.size)) { reviewing = true } else reviewing = true
        }
    }
    fun settle(d: Doubt, video: String?) {
        d.settled = true
        if (video != null) { Yt.choose(d.song.key, video); d.pick = video }
        if (doubts.all { it.settled }) { reviewing = false; done(t("All checked")) }
    }

    /** Other uploads for a song that plays the wrong one. */
    class Wrong(val song: Track) { var choices by mutableStateOf<List<Candidate>>(emptyList()); var busy by mutableStateOf(true); var pick by mutableStateOf(Yt.known(song)) }
    var wrong by mutableStateOf<Wrong?>(null)
    fun findOthers(s: Track) {
        val w = Wrong(s)
        wrong = w
        work({ Yt.choices(s) }) { r -> w.busy = false; w.choices = r.getOrDefault(emptyList()) }
    }
    fun chooseOther(w: Wrong) {
        wrong = null
        val video = w.pick ?: return
        Yt.choose(w.song.key, video)
        done(tf("“{0}” plays that one from now on", w.song.title))
        if (Play.current?.key == w.song.key) Play.start(w.song, 0.0, false)
    }

    // ---------------------------------------------------------------- colors

    private val moods = object : LinkedHashMap<String, Mood?>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Mood?>) = size > 40
    }
    var mood by mutableStateOf<Mood?>(null)
        private set
    /** Which cover the colors are from. */
    var moodOf by mutableStateOf("")
        private set
    private var moodAsked = ""

    /** The picture the background takes its colors from: the page's, else the playing song's. */
    fun backdrop(url: String?) {
        val u = url?.let { if (it.startsWith("dots:")) it.substringAfter('|') else it }?.takeIf { it.isNotEmpty() && !Covers.isDrawn(it) } ?: Stage.current?.let(::coverOf) ?: ""
        if (u == moodAsked) return
        moodAsked = u
        if (u.isEmpty()) { mood = null; moodOf = ""; return }
        // Until its colors are known, the last one's stay.
        moods[u]?.let { mood = it; moodOf = u; return }
        work({ Covers.bytes(u)?.let { Covers.decode(it, 64) }?.let(::mood) }) { r ->
            val m = r.getOrNull() ?: return@work
            moods[u] = m
            if (moodAsked == u) { mood = m; moodOf = u }
        }
    }

    /** A tile's picture, drawn the way Settings, Covers says. */
    fun picture(url: String): String {
        val hue = Presets.num(mood?.hue ?: -1f)
        if (url.startsWith("dots:")) {
            val from = set.mixImage?.takeIf { set.mixOwn } ?: url.substringAfter('|')
            if (!set.mixDots && from.isNotEmpty()) return from
            return "dots:${if (set.mixDynamic) hue else url.substring(5).substringBefore('|')}|$from"
        }
        if (url.startsWith("genre:")) return "genre:${if (set.genreDots) 1 else 0}${if (set.genreIcons) 1 else 0}|${if (set.genreDynamic) hue else ""}|${url.substring(6)}"
        if (url.startsWith("wave:")) return Presets.parts(url)!!.let { "wave:${it.style}:${if (set.listDynamic) hue else Presets.num(it.hue)}:${if (set.listDots) 1 else 0}" }
        return url
    }

    // ---------------------------------------------------------------- menus

    /** A menu that's open: what it's about (drawn above it), and where it came from. */
    class Menu(val items: List<Item>, val title: String = "", val subtitle: String = "", val about: String = "", val image: String? = null, val open: (() -> Unit)? = null, val at: androidx.compose.ui.geometry.Rect? = null, val round: Boolean = false)
    var menu by mutableStateOf<Menu?>(null)

    fun menu(s: Track, inPlaylist: String? = null, at: androidx.compose.ui.geometry.Rect? = null, card: Boolean = true) {
        Styles.of(s.artist) ?: work({ Styles.learn(listOf(s.artist), 1) }) {}
        menu = Menu(songItems(s, inPlaylist), if (card) s.title else "", s.artist, s.album.takeIf { it != "YouTube" } ?: "", coverOf(s), { menu = null; if (s.album.isNotEmpty() && s.album != "YouTube") openAlbum(s) else s.everyone.firstOrNull()?.let(::open) }, at)
    }

    fun songItems(s: Track, inPlaylist: String?): List<Item> = buildList {
        val on = isLiked(s)
        add(Item.Pair(Item.Do(if (on) Icons.HEART_FULL else Icons.HEART, t(if (on) "Remove from Liked Songs" else "Add to Liked Songs")) { toggleLike(s) }, Item.Do(Icons.SHARE, t("Share")) { share(s) }))
        add(Item.Line)
        val pin = "song:${s.key}"
        add(Item.Do(Icons.PIN, t(if (isPinned(pin)) "Unpin" else "Pin")) { togglePin(pin, s) })
        add(Item.More(Icons.ADD, t("Add to playlist")) { playlistChoices(listOf(s)) })
        add(Item.Line)
        add(Item.Do(Icons.PLAY_NEXT, t("Play next")) { Stage.queue(listOf(s), true) })
        add(Sync.queueItems(listOf(s)))
        add(Item.Do(Icons.SPARK, t("Start radio")) { Stage.radio(s) })
        add(Item.Line)
        if (s.album.isNotEmpty() && s.album != "YouTube") add(Item.Do(Icons.ALBUM, t("Go to album"), s.album) { openAlbum(s) })
        val who = s.everyone
        if (who.size > 1) add(Item.More(Icons.ARTIST, t("Go to artist"), who.joinToString(", ") { it.name }) { who.map { a -> Item.Do(Icons.ARTIST, a.name) { open(a) } } })
        else who.firstOrNull()?.let { a -> add(Item.Do(Icons.ARTIST, t("Go to artist"), a.name) { open(a) }) }
        add(Item.Do(Icons.ABOUT, t("View credits")) { credits = s })
        add(Item.Do(Icons.LYRICS, t("Share lyrics")) { shareLyrics(s) })
        add(Item.Line)
        if (s.localPath == null) {
            addAll(Downloads.items(listOf(s), null))
            add(Item.Do(Icons.HELP, t("Wrong song?")) { findOthers(s) })
        }
        Ai.says(s)?.let { by -> add(Item.Do(Icons.REMOVE, t("Remove the AI tag"), t(by.why)) { notAi(s) }) }
        not(Not.about(s))?.let(::add)
        if (inPlaylist != null) { add(Item.Line); add(Item.Do(Icons.MINUS, t("Remove from this playlist"), red = true) { removeFrom(inPlaylist, s) }) }
    }
    var credits by mutableStateOf<Track?>(null)

    fun playlistChoices(songs: List<Track>): List<Item> = buildList {
        add(Item.Do(Icons.ADD, t("New playlist")) { edit(null, songs) })
        if (playlists.isNotEmpty()) add(Item.Line)
        for (p in playlists) add(Item.Do(Icons.PLAYLIST, p.name) { addTo(p.id, songs) })
    }

    /** For a whole list: a playlist, an album, a mix. */
    private fun listItems(songs: List<Track>, name: String?): List<Item> = buildList {
        add(Item.More(Icons.ADD, t("Add to playlist")) { playlistChoices(songs) })
        add(Item.Line)
        add(Item.Do(Icons.PLAY_NEXT, t("Play next")) { Stage.queue(songs, true) })
        add(Sync.queueItems(songs))
        add(Item.Do(Icons.SHUFFLE, t("Add to queue, shuffled")) { Stage.queue(songs.shuffled(), false) })
        add(Item.Line)
        addAll(Downloads.items(songs, name))
    }

    /** The menu of the open page. */
    fun menu(o: Open, at: androidx.compose.ui.geometry.Rect?) {
        val page = o.page ?: return
        val link = page.collection?.let { c -> if (page.isArtist) c.id.takeIf { it.startsWith("UC") }?.let { "https://music.youtube.com/channel/$it" } else Links.address(c) }
        val key = keyOf(o.view, page)
        menu = Menu(buildList {
            val kept = page.collection?.id?.let(::isKept) == true
            val a = if (page.isArtist) Item.Do(if (Releases.follows(page.collection?.id)) Icons.BELL_ON else Icons.BELL, t(if (Releases.follows(page.collection?.id)) "Following" else "Follow")) { Releases.toggle(o) }
            else if (page.collection != null) Item.Do(if (kept) Icons.CHECK else Icons.ADD, t(if (kept) "In your library" else "Add to Library")) { toggleKept(o) } else null
            val b = link?.let { Item.Do(Icons.SHARE, t("Share")) { share(page.title, it) } }
            if (a != null && b != null) { add(Item.Pair(a, b)); add(Item.Line) } else (a ?: b)?.let { add(it); add(Item.Line) }
            if (key != null) add(Item.Do(Icons.PIN, t(if (isPinned(key)) "Unpin" else "Pin")) { togglePin(key) })
            if (o.songs.isNotEmpty()) addAll(listItems(o.songs, page.title))
            if (o.songs.size > 1 && !page.isArtist) add(Item.More(Icons.SORT, t("Sort by"), t(SORTS[o.sort])) { SORTS.mapIndexed { i, n -> Item.Do(if (i == o.sort) if (o.down) Icons.UP else Icons.CHECK else Icons.BLANK, t(n)) { if (o.sort == i) o.down = !o.down else { o.sort = i; o.down = false } } } })
            if (o.songs.isNotEmpty() && !page.isArtist) add(Item.Do(Icons.PLAYLIST, t("Copy to a new playlist")) { edit(null, o.songs, page.title) })
            (o.view as? View.Mine)?.let { v -> add(Item.Line); add(Item.Do(Icons.EDIT, t("Edit")) { edit(v.id) }) }
            if (o.songs.any { it.localPath == null && (it.spotifyId != null || it.youtubeId == null) }) add(Item.Do(Icons.HELP, t("Check for wrong songs")) { check(page.title, o.songs, false) })
            (o.view as? View.Mine)?.let { v -> add(Item.Sure(Icons.REMOVE, t("Delete"), t("Sure? Tap again to delete")) { deletePlaylist(v.id) }) }
            (o.view as? View.Kept)?.let { v -> add(Item.Line); add(Item.Do(Icons.REMOVE, t("Remove from Library"), red = true) { unkeep(v.id); back() }) }
        }, at = at)
    }
    val SORTS = listOf("As it is", "Title", "Artist", "Album", "Length", "Newest first")

    private fun keyOf(v: View, p: Page): String? = when (v) {
        View.Liked -> "liked"
        is View.Mine -> "user:${v.id}"
        is View.Kept -> "saved:${v.id}"
        is View.Album, is View.Playlist, is View.At -> p.collection?.id?.takeIf(::isKept)?.let { "saved:$it" }
        else -> null
    }

    fun menu(i: LibItem, at: androidx.compose.ui.geometry.Rect? = null) {
        if (i.song != null) return menu(i.song, at = at)
        val songs = songsOf(i.view)
        menu = Menu(buildList {
            if (!songs.isNullOrEmpty()) { add(Item.Do(Icons.PLAY, t("Play")) { Stage.all(songs, false) }); add(Item.Do(Icons.SHUFFLE, t("Shuffle play")) { Stage.all(songs, true) }); add(Item.Line) }
            add(Item.Do(Icons.PIN, t(if (isPinned(i.key)) "Unpin" else "Pin")) { togglePin(i.key) })
            if (!songs.isNullOrEmpty()) addAll(listItems(songs, i.title))
            (i.view as? View.Mine)?.let { v -> add(Item.Line); add(Item.Do(Icons.EDIT, t("Edit")) { edit(v.id) }); add(Item.Sure(Icons.REMOVE, t("Delete"), t("Sure? Tap again to delete")) { deletePlaylist(v.id) }) }
            (i.view as? View.Kept)?.let { v ->
                add(Item.Line)
                set.collections.firstOrNull { it.id == v.id }?.let(Links::address)?.let { l -> add(Item.Do(Icons.SHARE, t("Share")) { share(i.title, l) }) }
            }
            if (canLeave(i)) { if (i.view !is View.Kept) add(Item.Line); add(Item.Do(Icons.REMOVE, t("Remove from Library"), red = true) { leaveLibrary(i) }) }
        }, i.title, i.subtitle, image = i.image, open = { i.view?.let { go(it, i.image, i.title) } }, at = at, round = i.group == 3)
    }

    fun menu(tile: Tile, at: androidx.compose.ui.geometry.Rect? = null) {
        tile.song?.takeIf { tile.kind == TileKind.Track }?.let { return menu(it, at = at) }
        val items = buildList {
            if (tile.kind == TileKind.Mix) {
                add(Item.Do(Icons.PLAY, t("Play")) { Stage.list(tile.tracks, 0, false) }); add(Item.Do(Icons.SHUFFLE, t("Shuffle play")) { Stage.all(tile.tracks, true) }); add(Item.Line)
                addAll(listItems(tile.tracks, tile.title)); add(Item.Line)
            } else if (tile.kind != TileKind.Category) {
                fun fetched(icon: Icon, text: String, then: (Page) -> Unit) = Item.Do(icon, t(text)) {
                    val n = working(tf("Loading “{0}”", tile.title))
                    work({ pageOf(tile) }) { r -> drop(n); r.onSuccess(then).onFailure { fail(tf("Couldn't load “{0}”", tile.title), it) } }
                }
                add(fetched(Icons.PLAY, "Play") { Stage.list(it.songs, 0, false) })
                add(fetched(Icons.SHUFFLE, "Shuffle play") { Stage.all(it.songs, true) })
                add(Item.Line)
                add(fetched(Icons.PLAY_NEXT, "Play next") { Stage.queue(it.songs, true) })
                add(fetched(Icons.PLAY_LAST, "Add to queue") { Stage.queue(it.songs, false) })
                add(fetched(Icons.DOWNLOAD, "Download") { Downloads.add(it.songs, it.title) })
                val link = tile.id?.let { id -> when (tile.kind) {
                    TileKind.Album -> "https://music.youtube.com/browse/$id"
                    TileKind.Playlist -> "https://music.youtube.com/playlist?list=${id.removePrefix("VL")}"
                    TileKind.Artist -> if (id.startsWith("UC")) "https://music.youtube.com/channel/$id" else null
                    TileKind.SpotAlbum -> "https://open.spotify.com/album/$id"
                    else -> null
                } }
                if (link != null) add(Item.Do(Icons.SHARE, t("Share")) { share(tile.title, link) })
                add(Item.Line)
            }
            if (Releases.found.any { it.id == tile.id }) add(Item.Do(Icons.REMOVE, t("Ignore")) { Releases.ignore(tile.id!!) })
            not(Not.about(tile))?.let(::add)
        }
        if (items.isNotEmpty()) menu = Menu(items, tile.title, tile.subtitle, image = tile.image, open = { open(tile) }, at = at, round = tile.kind == TileKind.Artist || tile.kind == TileKind.SpotArtist)
    }

    private fun pageOf(tile: Tile): Page {
        val id = tile.id ?: ""
        return when (tile.kind) {
            TileKind.Album -> Ytm.album(id)
            TileKind.SpotAlbum -> Links.open(Link.Spotify("album", id))
            TileKind.Named -> Ytm.album(Ytm.findAlbum(tile.title, tile.by.substringBefore(','))?.id ?: other("YouTube Music doesn't have it"))
            TileKind.SpotArtist -> Ytm.artist(Ytm.theArtist(tile.title)?.id ?: other("YouTube Music doesn't have them"))
            TileKind.Artist -> Ytm.artist(id)
            else -> Ytm.playlist(id, 1000)
        }
    }
    /** Plays a tile's songs without opening it. */
    fun play(tile: Tile) {
        if (tile.tracks.isNotEmpty()) return Stage.list(tile.tracks, 0, false)
        val n = working(tf("Loading “{0}”", tile.title))
        work({ pageOf(tile) }) { r -> drop(n); r.onSuccess { Stage.list(it.songs, 0, false) }.onFailure { fail(tf("Couldn't load “{0}”", tile.title), it) } }
    }

    // ---------------------------------------------------------------- the phone around it

    fun share(title: String, link: String) = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, link), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    fun share(s: Track) = work({ if (s.spotifyId == null && s.localPath == null) Yt.videoId(s); Links.address(s) }) { r -> share(s.title, r.getOrDefault(Links.address(s))) }
    private fun shareLyrics(s: Track) {
        val n = working(t("Looking for lyrics…"))
        work({ LyricsFinder.kept(s) ?: LyricsFinder.fetch(s, s.duration, Yt.known(s)) }) { r ->
            drop(n)
            val lines = r.getOrNull()?.firstOrNull()?.lines?.filter { it.text.isNotBlank() }
            if (lines.isNullOrEmpty()) tell(t("No lyrics")) else share("${s.title} – ${s.artist}", lines.joinToString("\n") { it.text } + "\n\n${s.title} – ${s.artist}")
        }
    }
    fun copy(text: String) { context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", text)); tell(t("Link copied")) }
    fun browse(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.let {}
}
