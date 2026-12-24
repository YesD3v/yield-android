// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.app.Application
import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import coil3.size.pxOrElse
import com.yesd3v.yieldmusic.data.Covers
import com.yesd3v.yieldmusic.data.Net
import okio.Path.Companion.toOkioPath
import java.io.File

class App : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        // A version for trying things out says in the phone's log what it does.
        if (BuildConfig.BUILD_TYPE != "release") com.yesd3v.yieldmusic.data.Store.speak = { android.util.Log.i("Yield", it) }
        Yield.open(this)
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { Net.client }))
            add(Own.Factory())
            add(Keyer<Drawn> { d, o -> "${d.url}@${size(o)}" })
        }
        .memoryCache { MemoryCache.Builder().maxSizeBytes(48L shl 20).build() }
        .diskCache { DiskCache.Builder().directory(File(cacheDir, "images").toOkioPath()).maxSizeBytes(160L shl 20).build() }
        .build()

    /** A cover Yield draws itself. */
    data class Drawn(val url: String)

    private class Own(private val d: Drawn, private val o: Options) : Fetcher {
        override suspend fun fetch(): FetchResult? {
            val p = Covers.make(d.url, size(o)) ?: return null
            val m = Bitmap.createBitmap(p.data, p.w, p.h, Bitmap.Config.ARGB_8888)
            val h = m.copy(Bitmap.Config.HARDWARE, false) ?: m
            if (h !== m) m.recycle()
            return ImageFetchResult(h.asImage(), true, DataSource.MEMORY)
        }
        class Factory : Fetcher.Factory<Drawn> { override fun create(data: Drawn, options: Options, imageLoader: ImageLoader) = Own(data, options) }
    }

    companion object {
        /** A few sizes only, so one picture isn't made five times. */
        private fun size(o: Options): Int { val w = o.size.width.pxOrElse { 600 }; return intArrayOf(112, 224, 360, 540, 800, 1080).firstOrNull { it >= w * 9 / 10 } ?: 1080 }
    }
}
