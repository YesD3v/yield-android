// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Songs downloaded to play without the internet: the Offline folder and its list. */
object Offline {
    class Kept(val file: String, val track: Track)
    private val list = ConcurrentHashMap<String, Kept>()
    private val dir get() = File(Store.data, "Offline")

    fun open() {
        Store.load("downloads.json").map.forEach { (k, v) -> Json(v).let { list[k] = Kept(it["file"].str ?: "", Track.read(it["track"])) } }
    }

    fun has(key: String) = list.containsKey(key)
    val count get() = list.size
    /** The song's file, if it's downloaded. */
    fun find(key: String): String? = list[key]?.let { File(dir, it.file) }?.takeIf { it.exists() }?.path
    /** The newest first. */
    fun songs(): List<Track> = list.values.map { File(dir, it.file).lastModified() to it.track }.sortedWith(compareBy({ -it.first }, { it.second.title })).map { it.second }
    fun size() = dir.listFiles()?.sumOf { it.length() } ?: 0L

    /** Downloads a song and keeps it (blocks until it's all in, or it's called off). */
    fun download(t: Track, stop: () -> Boolean, part: (Float) -> Unit) {
        if (t.localPath != null || has(t.key)) return
        dir.mkdirs()
        val name: String
        when (val s = Yt.audio(t)) {
            is Source.Whole -> { name = File(s.path).name; File(s.path).copyTo(File(dir, "$name.part"), true) } // it's in the cache already: just a copy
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
                from.copyTo(File(dir, "$name.part"), true)
            }
        }
        if (!File(dir, "$name.part").renameTo(File(dir, name))) throw IOException("couldn't save it")
        list[t.key] = Kept(name, t)
        save()
    }

    fun remove(key: String) {
        val k = list.remove(key) ?: return
        // Two songs can share one upload.
        if (list.values.none { it.file == k.file }) File(dir, k.file).delete()
        save()
    }

    private fun save() = Store.save("downloads.json") { list.mapValues { obj("file" to it.value.file, "track" to it.value.track.json()) } }
}

/** Songs streamed lately, kept on disk up to a size, so they start at once the next time. */
object Cache {
    private val dir get() = File(Store.local, "songs")
    @Volatile var limit = 0L
        set(v) { field = v; trim(null) }
    /** Which song each of them is: the files themselves don't say. */
    private val names by lazy { ConcurrentHashMap<String, Track>().apply { Store.load("cached-songs.json").map.forEach { (k, v) -> put(k, Track.read(Json(v))) } } }

    private fun file(video: String) = File(dir, "$video.webm").takeIf { it.exists() } ?: File(dir, "$video.m4a").takeIf { it.exists() }
    fun has(video: String) = file(video) != null
    fun find(video: String): String? = file(video)?.also { it.setLastModified(System.currentTimeMillis()) }?.path
    fun size() = dir.listFiles()?.sumOf { it.length() } ?: 0L

    fun remember(video: String, t: Track) {
        if (names[video]?.key == t.key) return
        names[video] = t
        if (names.size > 3000) names.keys.filter { !has(it) }.forEach { names.remove(it) }
        Store.save("cached-songs.json") { names.mapValues { it.value.json() } }
    }

    /** Every song that's kept whole, the one heard last first. */
    fun songs(): List<Track> = (dir.listFiles() ?: emptyArray()).filter { it.extension == "webm" || it.extension == "m4a" }.sortedByDescending { it.lastModified() }.mapNotNull { names[it.nameWithoutExtension] }

    fun keep(s: SongFile) {
        if (limit < s.length) return
        dir.mkdirs()
        val to = File(dir, "${s.id}.${s.extension}")
        if (to.exists()) return
        runCatching { s.file.copyTo(File(to.path + ".part"), true).renameTo(to) }
        trim(s.id)
    }

    private fun trim(not: String?) {
        val all = (dir.listFiles() ?: return).sortedBy { it.lastModified() }
        var size = all.sumOf { it.length() }
        for (f in all) {
            if (size <= limit) break
            if (f.nameWithoutExtension == not) continue
            size -= f.length()
            f.delete()
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }
}
