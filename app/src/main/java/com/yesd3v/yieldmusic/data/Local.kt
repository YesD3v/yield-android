// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore

/** Music files that are on the phone already. */
object Local {
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed(c: Context) = c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun scan(c: Context): List<Track> {
        if (!allowed(c)) return emptyList()
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<Track>()
        val whole = HashMap<String, String>()
        c.contentResolver.query(m, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.MIME_TYPE),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 20000", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { q ->
            while (q.moveToNext()) {
                fun s(i: Int) = q.getString(i)?.takeIf { it != "<unknown>" } ?: ""
                out += Track(title = s(1), artist = s(2), album = s(3), duration = q.getLong(4) / 1000.0, localPath = ContentUris.withAppendedId(m, q.getLong(0)).toString(),
                    image = ContentUris.withAppendedId(android.net.Uri.parse("content://media/external/audio/albumart"), q.getLong(5)).toString())
                when (q.getString(6)) { "audio/flac", "audio/x-flac" -> "FLAC"; "audio/wav", "audio/x-wav", "audio/vnd.wave", "audio/wave" -> "WAV"; else -> null }?.let { whole[out.last().localPath!!] = it }
            }
        }
        lossless = whole
        byName = out.filter { it.localPath in whole }.groupBy { squash(cleanTitle(it.title)) }
        return out
    }

    // ---------------------------------------------------------------- lossless

    /** Your lossless files are played instead of the stream of the same song. */
    @Volatile var wanted = false
    /** Each lossless file, and what kind it is. */
    @Volatile var lossless: Map<String, String> = emptyMap()
        private set
    @Volatile private var byName: Map<String, List<Track>> = emptyMap()
    fun pretend(all: List<Track>) { lossless = all.associate { it.localPath!! to "FLAC" }; byName = all.groupBy { squash(cleanTitle(it.title)) } }

    /** The lossless file of a song that would be streamed otherwise, if that's wanted and you have one. */
    fun better(t: Track): String? = if (!wanted || t.localPath != null || byName.isEmpty()) null else byName[squash(cleanTitle(t.title))]?.firstOrNull { same(it, t) }?.localPath
    /** What this song really plays from, if that's lossless (and wanted). */
    fun lossless(t: Track): String? = if (wanted) lossless[t.localPath ?: better(t) ?: ""] else null

    private val OTHERS = listOf("live", "remix", "acoustic", "instrumental", "karaoke", "spedup", "slowed", "nightcore", "demo", "cover", "edit", "mix", "version")
    /** The very same recording: by the same artist, as long, and neither of them a live one or a remix when the other isn't. */
    fun same(a: Track, b: Track): Boolean {
        fun by(t: Track) = Not.split(t.artist).map(::squash).filter { it.isNotEmpty() }
        fun kind(t: Track): List<Boolean> { val extra = squash(t.title.drop(cleanTitle(t.title).length)).replace("edition", "").replace("remasteredversion", ""); return OTHERS.map { it in extra } }
        val who = by(b)
        return by(a).any { it in who } && kind(a) == kind(b) && (a.duration < 1 || b.duration < 1 || kotlin.math.abs(a.duration - b.duration) < 3.5)
    }
}
