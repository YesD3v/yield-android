// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import okhttp3.Authenticator
import okhttp3.Credentials
import java.io.IOException
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * A proxy: what it speaks, where it is, and who may use it. Names are looked up at the other end: whoever needs a proxy often can't trust the ones
 * they're told here.
 */
data class Way(val socks: Boolean, val host: String, val port: Int, val user: String = "", val pass: String = "") {
    /** Where it is, without who may use it: that's nobody else's business, and not the log's either. */
    val place get() = "$host:$port"
    override fun toString() = place

    fun proxy() = Proxy(if (socks) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port))

    companion object {
        /** Reads "socks5://127.0.0.1:1080", "http://me:secret@example.com:8080", "127.0.0.1:8080", or "host:port:me:secret", as lists of proxies have it. */
        fun parse(text: String): Way? {
            val s = text.trim().trimEnd('/')
            val socks = when (s.substringBefore("://", "http").lowercase()) { "http" -> false; "socks", "socks4", "socks4a", "socks5", "socks5h" -> true; else -> return null }
            val rest = s.substringAfter("://")
            val who = if ('@' in rest) rest.substringBeforeLast('@') else null
            val place = rest.substringAfterLast('@')
            val parts = place.split(':', limit = 4)
            val host = parts[0]
            val port = parts.getOrNull(1)?.takeIf { p -> p.isNotEmpty() && p.all { it in '0'..'9' } }?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (host.isEmpty() || host.length > 253 || !host.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in ".-_" }) return null
            return when {
                parts.size == 2 && who == null -> Way(socks, host, port)
                parts.size == 2 -> Way(socks, host, port, Net.unescape(who!!.substringBefore(':')), Net.unescape(who.substringAfter(':', "")))
                parts.size == 4 && who == null -> Way(socks, host, port, parts[2], parts[3])
                else -> null
            }
        }

        private val YOUTUBE = listOf("youtube.com", "youtu.be", "googlevideo.com", "ytimg.com", "youtubei.googleapis.com", "ggpht.com", "googleusercontent.com")
        fun isYoutube(host: String) = YOUTUBE.any { host == it || host.endsWith(".$it") }
    }
}

/** Which way a request goes: the way the phone's network says, straight, or through somebody's own proxy (all of it, or only what goes to YouTube). */
class Ways(private val mode: String, private val own: Way?, private val onlyYoutube: Boolean) : ProxySelector() {
    override fun select(uri: URI?): List<Proxy> {
        val host = uri?.host?.lowercase() ?: ""
        if (mode == "own") return if (own != null && (!onlyYoutube || Way.isYoutube(host))) listOf(own.proxy()) else STRAIGHT
        if (mode == "none") return STRAIGHT
        return runCatching { getDefault()?.select(uri) }.getOrNull()?.ifEmpty { null } ?: STRAIGHT
    }
    override fun connectFailed(uri: URI?, at: SocketAddress?, e: IOException?) {}

    /** The name and password, for a proxy that wants them: once, so a wrong one isn't sent again and again. */
    val login = Authenticator { _, r ->
        if (own == null || own.user.isEmpty() || r.request.header("Proxy-Authorization") != null) null
        else r.request.newBuilder().header("Proxy-Authorization", Credentials.basic(own.user, own.pass)).build()
    }

    /** The same for socks, which Java asks one place for. (It's told to nobody but that proxy.) */
    fun introduce() {
        val w = own?.takeIf { mode == "own" && it.socks && it.user.isNotEmpty() }
        java.net.Authenticator.setDefault(if (w == null) null else object : java.net.Authenticator() {
            override fun getPasswordAuthentication() = if (requestingPort == w.port && (requestingHost ?: requestingSite?.hostName) == w.host) PasswordAuthentication(w.user, w.pass.toCharArray()) else null
        })
    }

    private companion object { val STRAIGHT: List<Proxy> = listOf(Proxy.NO_PROXY) }
}
