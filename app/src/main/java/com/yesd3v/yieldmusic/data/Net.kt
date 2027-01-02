// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Why something couldn't be fetched. */
sealed class Trouble(said: String) : IOException(said) {
    /** Nothing answered: no internet, or the server is gone. */
    class Down(why: String) : Trouble("no connection ($why)")
    class Status(val code: Int) : Trouble("HTTP $code")
    /** YouTube turned every visitor away: it's refusing us for now, not this one song. */
    class Refused : Trouble("YouTube refused every visitor")
    /** Only searches are turned away: this song would have to be looked up first. Others still play. */
    class NoSearch : Trouble("YouTube refused the search for it")
    class NoRoom : Trouble("the phone is full")
    class Other(val why: String) : Trouble(why)

    /** YouTube has had enough of this connection for now. (Otherwise: nobody answered.) */
    val limited get() = this is Refused || this is NoSearch || this is Status && (code == 403 || code == 429)

    /** The reason in a few plain words, when there's one worth saying. */
    val plain: String? get() = when (this) {
        is Refused, is NoSearch -> "YouTube is refusing right now, try again in a minute"
        is Status -> when (code) {
            429 -> "too many requests, try again in a minute"
            404, 410 -> "it isn't there any more"
            else -> "the server didn't answer"
        }
        is Down -> if (Net.proxied) "nothing came back through the proxy" else "the server didn't answer"
        is NoRoom -> "there's no room left on this phone"
        is Other -> if ("isn't there any more" in why) "the file is gone" else null
    }
}

fun other(why: String): Nothing = throw Trouble.Other(why)

/** Web requests. Everything here blocks: it runs on worker threads. */
object Net {
    const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
    private val JSON = "application/json".toMediaType()

    /** No cookies: YouTube hands the same visitor back to whoever returns its cookie. */
    private val first: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(10, 4, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply { maxRequests = 48; maxRequestsPerHost = 12 })
        .build()
    @Volatile var client: OkHttpClient = first
        private set
    /** Somebody's own proxy is on: when nothing answers, it may be that. */
    @Volatile var proxied = false
        private set

    private fun by(w: Ways) = first.newBuilder().proxySelector(w).proxyAuthenticator(w.login).connectionPool(ConnectionPool(10, 4, TimeUnit.MINUTES))

    /** Which way everything goes from now on (see Way.kt). What's under way finishes on the old one. */
    fun use(mode: String, address: String, onlyYoutube: Boolean) {
        val own = Way.parse(address)
        val w = Ways(mode, own, onlyYoutube)
        w.introduce()
        proxied = mode == "own" && own != null
        client = by(w).build()
    }

    /** Asks YouTube for a sign of life, the way everything goes now. Returns how many milliseconds it took. */
    fun alive(): Long {
        allowed()
        val since = System.nanoTime()
        try {
            client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build().newCall(request("https://www.youtube.com/generate_204", emptyArray()).build()).execute().use { if (!it.isSuccessful) throw Trouble.Status(it.code) }
        } catch (e: IOException) { throw Trouble.Down(e.message ?: e.javaClass.simpleName) }
        return (System.nanoTime() - since) / 1_000_000
    }

    /** Offline mode: nothing is asked of the internet. */
    @Volatile var offline = false
    /** There's no internet, as far as the phone knows. */
    @Volatile var lost = false
    /** Nothing can be fetched. */
    val gone get() = offline || lost
    /** Told when nothing answered: whether there's internet is looked at again. */
    @Volatile var doubt: () -> Unit = {}
    /** Told when something answered although there was no internet. */
    @Volatile var fine: () -> Unit = {}

    /** The largest answer that's read. */
    private const val MOST = 32L shl 20

    fun allowed() { if (offline) throw Trouble.Down("offline mode is on") }

    fun request(url: String, headers: Array<out Pair<String, String>>) = Request.Builder().url(url).apply {
        if (headers.none { it.first.equals("User-Agent", true) }) header("User-Agent", BROWSER)
        headers.forEach { header(it.first, it.second) }
    }

    fun send(r: Request): ByteArray {
        allowed()
        try {
            client.newCall(r).execute().use {
                if (lost) fine()
                if (!it.isSuccessful) throw Trouble.Status(it.code)
                // (No page or list is anywhere near this large. Whoever sends more would fill the memory.)
                val from = it.body.source()
                if (from.request(MOST + 1)) throw Trouble.Other("the answer is too large")
                return from.readByteArray()
            }
        } catch (e: Trouble) {
            throw e
        } catch (e: IOException) {
            doubt()
            throw Trouble.Down(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Where a link ends up after all it was sent on to, what the server said there, and that page. */
    fun follow(url: String): Triple<String, Int, String> {
        allowed()
        try {
            client.newCall(request(url, emptyArray()).build()).execute().use {
                val from = it.body.source()
                from.request(MOST / 2)
                return Triple(it.request.url.toString(), it.code, from.buffer.readUtf8())
            }
        } catch (e: IOException) {
            doubt()
            throw Trouble.Down(e.message ?: e.javaClass.simpleName)
        }
    }

    fun bytes(url: String, vararg headers: Pair<String, String>) = send(request(url, headers).build())
    fun text(url: String, vararg headers: Pair<String, String>) = bytes(url, *headers).decodeToString()
    fun json(url: String, vararg headers: Pair<String, String>) = read(bytes(url, *headers))
    fun post(url: String, body: Any?, vararg headers: Pair<String, String>): Json {
        allowed()
        val kind = url.substringAfter("/youtubei/v1/", "").substringBefore('?')
        if (kind == "search" && !Asked.maySearch()) throw Trouble.Status(403)
        if (kind.isNotEmpty()) Asked.add(kind)
        try {
            return read(send(request(url, headers).post(Json.write(body).encodeToByteArray().toRequestBody(JSON)).build())).also { if (kind == "search") Asked.searched(false) }
        } catch (e: Trouble.Status) {
            val no = e.code == 403 || e.code == 429
            if (kind.isNotEmpty() && no) Asked.refused(kind, e.code)
            if (kind == "search") Asked.searched(no)
            throw e
        }
    }
    fun form(url: String, form: List<Pair<String, String>>, vararg headers: Pair<String, String>) =
        read(send(request(url, headers).post(FormBody.Builder().apply { form.forEach { add(it.first, it.second) } }.build()).build()))

    private fun read(b: ByteArray) = try { Json.parse(b) } catch (e: IllegalArgumentException) { other(e.message ?: "not JSON") }

    /** Opens a connection ahead of time, so the first real request doesn't wait for one. */
    fun greet(url: String) {
        if (gone) return
        client.newCall(Request.Builder().url(url).head().header("User-Agent", BROWSER).build()).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {}
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) = response.close()
        })
    }

    fun escape(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    /** What can't be read (a lone "%", from a link somebody cut off) stays as it is. */
    fun unescape(s: String): String = if ('%' !in s) s else try { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: IllegalArgumentException) { s }
}
