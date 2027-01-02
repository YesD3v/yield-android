// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Songs downloaded to play without the internet: the Offline folder and its list. */
object Offline {
    /** `also`: a song that's here under another name already, the one a second service has for it. It isn't listed twice, and goes with the first. */
    class Kept(val file: String, val track: Track, val also: Boolean = false)
    private val list = ConcurrentHashMap<String, Kept>()
    private val dir get() = File(Store.data, "Offline")

    fun open() {
        dir.listFiles()?.forEach { if (it.name.endsWith(".part")) it.delete() }
        Cache.sweep()
        Store.load("downloads.json").map.forEach { (k, v) -> Json(v).let { list[k] = Kept(it["file"].str ?: "", Track.read(it["track"]), it["also"].bool ?: false) } }
        // Android's backup brings the list to a new phone, but not the songs: what isn't here isn't downloaded.
        val gone = list.filterValues { it.file.isEmpty() || !File(dir, it.file).isFile }
        if (gone.isEmpty()) return
        lost = gone.values.filter { !it.also }.map { it.track }
        gone.keys.forEach(list::remove)
        Store.log("downloads: ${gone.size} aren't on this phone any more")
        save()
    }

    /** What the list had, but this phone doesn't. */
    var lost: List<Track> = emptyList()

    fun has(key: String) = list.containsKey(key)
    val count get() = list.values.count { !it.also }
    /** The song's file, if it's downloaded. */
    fun find(key: String): String? = list[key]?.let { File(dir, it.file) }?.takeIf { it.exists() }?.path
    /** The newest first. */
    fun songs(): List<Track> = list.values.filter { !it.also }.map { File(dir, it.file).lastModified() to it.track }.sortedWith(compareBy({ -it.first }, { it.second.title })).map { it.second }
    fun size() = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Downloads a song and keeps it (blocks until it's all in, or it's called off). */
    fun download(t: Track, stop: () -> Boolean, part: (Float) -> Unit) {
        if (t.localPath != null || has(t.key)) return
        dir.mkdirs()
        // (Nobody lets go of it before it's copied.)
        Yt.holding(t) { fetch(t, stop, part) }
    }

    private fun fetch(t: Track, stop: () -> Boolean, part: (Float) -> Unit) {
        val name: String
        var partFile: File? = null
        try {
            when (val s = Yt.audio(t)) {
                is Source.Whole -> { name = File(s.path).name; partFile = File(dir, "$name.part"); File(s.path).copyTo(partFile, true) } // it's in the cache already: just a copy
                is Source.Coming -> {
                    val b = s.song
                    while (!b.complete) {
                        if (stop()) throw IOException("called off")
                        b.failed?.let { throw it }
                        part(b.available.toFloat() / b.length)
                        Thread.sleep(100)
                    }
                    name = "${b.id}.${b.extension}"
                    val from = if (b.file.exists()) b.file else Cache.find(b.id)?.let(::File) ?: throw IOException("it was gone before it was kept")
                    partFile = File(dir, "$name.part")
                    from.copyTo(partFile, true)
                }
            }
            if (!partFile.renameTo(File(dir, name))) throw IOException("couldn't save it")
            list[t.key] = Kept(name, t)
            save()
        } finally { partFile?.delete() }
    }

    /** Left free on the phone, whatever comes along. */
    private const val ROOM = 200L shl 20

    /** Keeps a song whose file is somewhere else already: a copy of it. `at` is when it's from, for its place among the others. */
    fun take(t: Track, size: Long, at: Long, open: () -> InputStream) {
        val id = t.youtubeId ?: throw IOException("it has no number")
        dir.mkdirs()
        if (dir.usableSpace in 1 until size + ROOM) throw Trouble.NoRoom()
        val part = File(dir, "$id.part")
        try {
            open().use { i -> part.outputStream().use { i.copyTo(it, 1 shl 16) } }
            if (size > 0 && part.length() != size) throw IOException("only ${part.length()} of $size bytes came")
            val name = "$id.${kind(part) ?: throw IOException("that isn't a song")}"
            part.setLastModified(at)
            if (!part.renameTo(File(dir, name))) throw IOException("couldn't save it")
            list[t.key] = Kept(name, t)
        } finally { part.delete() }
        save()
    }
    /** What kind of file a song is, by how it starts. */
    private fun kind(f: File): String? {
        val b = ByteArray(8)
        if (f.inputStream().use { it.read(b) } < 8) return null
        return if (b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte()) "webm" else if (String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp") "m4a" else null
    }

    /** The same songs under other names: what's downloaded of them goes by the new ones. Where `used` still knows the old one too, it goes by both. */
    fun follow(was: List<Track>, now: List<Track>, used: (String) -> Boolean): Boolean {
        val had = was.filter { has(it.key) }
        if (had.isEmpty()) return false
        fun who(t: Track) = squash(cleanTitle(t.title)) to squash(names(t.artist).firstOrNull() ?: "")
        val by = had.associateBy(::who)
        val gone = HashSet<String>()
        var any = false
        for (t in now) if (!has(t.key)) {
            val old = by[who(t)] ?: continue
            val k = list[old.key] ?: continue
            val stays = old.key in gone || used(old.key)
            list[t.key] = Kept(k.file, t, k.also || stays)
            if (!stays) gone += old.key
            any = true
        }
        gone.forEach { list.remove(it) }
        if (any) save()
        return any
    }

    fun remove(key: String) {
        val k = list.remove(key) ?: return
        if (!k.also) list.entries.removeIf { it.value.also && it.value.file == k.file }
        // Two songs can share one upload.
        if (list.values.none { it.file == k.file }) File(dir, k.file).delete()
        save()
    }

    private fun save() = Store.save("downloads.json") { list.mapValues { obj("file" to it.value.file, "track" to it.value.track.json()) + if (it.value.also) mapOf("also" to true) else emptyMap() } }
}

/** Songs streamed lately, kept on disk up to a size, so they start at once the next time. */
object Cache {
    private val dir get() = File(Store.local, "songs")
    @Volatile var limit = 0L
        set(v) { field = v; trim(null) }
    /** Which song each of them is: the files themselves don't say. */
    @Volatile private var _names: ConcurrentHashMap<String, Track>? = null
    private val names: ConcurrentHashMap<String, Track>
        get() = _names ?: synchronized(this) { _names ?: ConcurrentHashMap<String, Track>().apply { Store.load("cached-songs.json").map.forEach { (k, v) -> put(k, Track.read(Json(v))) } }.also { _names = it } }
    private fun saveNames() = Store.save("cached-songs.json") { names.mapValues { it.value.json() } }

    private fun file(video: String) = File(dir, "$video.webm").takeIf { it.exists() } ?: File(dir, "$video.m4a").takeIf { it.exists() }
    fun has(video: String) = file(video) != null
    fun find(video: String): String? = file(video)?.also { it.setLastModified(System.currentTimeMillis()) }?.path
    fun size() = dir.listFiles()?.filter { !it.name.endsWith(".part") }?.sumOf { it.length() } ?: 0L

    fun sweep() {
        dir.listFiles()?.forEach { if (it.name.endsWith(".part")) it.delete() }
        if (names.keys.removeIf { !has(it) }) saveNames()
    }

    fun remember(video: String, t: Track) {
        if (names[video]?.key == t.key) return
        names[video] = t
        if (names.size > 3000) names.keys.removeIf { it != video && !has(it) }
        saveNames()
    }

    /** Every song that's kept whole, the one heard last first. */
    fun songs(): List<Track> = (dir.listFiles() ?: emptyArray()).filter { it.extension == "webm" || it.extension == "m4a" }.sortedByDescending { it.lastModified() }.mapNotNull { names[it.nameWithoutExtension] }

    fun keep(s: SongFile) {
        if (limit < s.length) return
        dir.mkdirs()
        val to = File(dir, "${s.id}.${s.extension}")
        if (to.exists()) return
        val part = File(to.path + ".part")
        try {
            s.file.copyTo(part, true)
            if (!part.renameTo(to)) { to.delete(); part.renameTo(to) }
        } catch (_: Throwable) {
        } finally { part.delete() }
        trim(s.id)
    }

    private fun trim(not: String?) {
        val raw = dir.listFiles() ?: return
        val now = System.currentTimeMillis()
        val all = raw.filter { if (it.name.endsWith(".part")) { if (now - it.lastModified() > 60_000) it.delete(); false } else true }.sortedBy { it.lastModified() }
        var size = all.sumOf { it.length() }
        var pruned = false
        for (f in all) {
            if (size <= limit) break
            if (f.nameWithoutExtension == not) continue
            size -= f.length()
            if (f.delete()) { _names?.remove(f.nameWithoutExtension); pruned = true }
        }
        val stale = (if (pruned) names else _names)?.keys?.removeIf { it != not && !has(it) } == true
        if (pruned || stale) saveNames()
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
        _names?.clear()
        Store.save("cached-songs.json") { emptyMap<String, Any>() }
    }
}
