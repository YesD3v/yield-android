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
        c.contentResolver.query(m, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 20000", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { q ->
            while (q.moveToNext()) {
                fun s(i: Int) = q.getString(i)?.takeIf { it != "<unknown>" } ?: ""
                out += Track(title = s(1), artist = s(2), album = s(3), duration = q.getLong(4) / 1000.0, localPath = ContentUris.withAppendedId(m, q.getLong(0)).toString(),
                    image = ContentUris.withAppendedId(android.net.Uri.parse("content://media/external/audio/albumart"), q.getLong(5)).toString())
            }
        }
        return out
    }
}
