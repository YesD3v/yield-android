// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Small JSON files, written to a temporary file and swapped in, so a crash can't break them. Same names and shapes as on the desktop. */
object Store {
    lateinit var data: File
    /** What can always be downloaded again. */
    lateinit var local: File

    private val writer = Executors.newSingleThreadExecutor { Thread(it, "store").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val waiting = ConcurrentHashMap<String, () -> Any?>()

    fun open(data: File, local: File) {
        this.data = data.apply { mkdirs() }
        this.local = local.apply { mkdirs() }
    }

    fun load(name: String): Json {
        val f = File(data, name)
        if (!f.exists()) return Json(null)
        return try {
            Json.parse(f.readBytes())
        } catch (e: Exception) {
            log("$name couldn't be read (${e.message}); kept as $name.broken")
            runCatching { f.copyTo(File(data, "$name.broken"), true) }
            Json(null)
        }
    }

    /** Hears of everything that's saved (see Sync). */
    var stirred: ((String) -> Unit)? = null

    /** Written soon, off the caller's thread; asked for again before that, it's written once. `value` has to be safe to read from there. */
    fun save(name: String, value: () -> Any?) {
        stirred?.invoke(name)
        if (waiting.put(name, value) == null) writer.execute { waiting.remove(name)?.let { write(name, it()) } }
    }

    private fun write(name: String, value: Any?) {
        val tmp = File(data, "$name.tmp")
        try {
            FileOutputStream(tmp).use { it.write(Json.write(value).encodeToByteArray()); it.fd.sync() }
            if (!tmp.renameTo(File(data, name))) { File(data, name).delete(); tmp.renameTo(File(data, name)) }
        } catch (e: Exception) {
            log("$name couldn't be saved: ${e.message}")
        }
    }

    /** Waits until everything that's still to be written is. */
    fun settle() { runCatching { writer.submit {}.get() } }

    @Synchronized
    fun log(line: String) {
        runCatching {
            val dir = File(local, "logs").apply { mkdirs() }
            val f = File(dir, "yield.log")
            if (f.length() > 1 shl 19) f.renameTo(File(dir, "yield.old.log"))
            f.appendText("${now()} $line\n")
        }
        speak?.invoke(line)
    }
    var speak: ((String) -> Unit)? = null

    fun now(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
    val seconds get() = System.currentTimeMillis() / 1000
    val today get() = seconds / 86_400
}
