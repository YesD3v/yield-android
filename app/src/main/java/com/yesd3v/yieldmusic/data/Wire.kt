// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/**
 * Devices that are attached to each other: they find one another by themselves whenever they're in the same network, and stay connected as long as they are. What they say is up to `Sync`.
 * The desktop's `link.rs` does the same, and says what goes over the line. Whoever else listens hears that there's a Yield somewhere, but not whose, nor the same one twice.
 */
class Wire(private val around: () -> Nearby.Around, peers: List<Peer>, private val port: Int = PORT, private val tell: (Event) -> Unit) {
    /** `at`: where it was the last time. `deaf`: it can't hear calls that are for everybody (an iPhone). */
    class Peer(val pair: ByteArray, val at: InetSocketAddress?, val deaf: Boolean) { val name = nameOf(pair) }
    sealed class Event {
        class Up(val pair: String, val at: InetSocketAddress) : Event()
        class Said(val pair: String, val j: Json) : Event()
        class Down(val pair: String) : Event()
    }
    private class Line(val socket: Socket, val rank: ByteArray, val say: LinkedBlockingQueue<ByteArray> = LinkedBlockingQueue(), val since: Long = System.nanoTime())

    @Volatile private var stopped = false
    @Volatile private var quiet = false
    @Volatile private var peers = peers
    private val lock = ReentrantLock()
    private val bell = lock.newCondition()
    private var rung = 0
    private val lines = HashMap<String, Line>()
    private val dialing = HashSet<String>()
    /** The nonces of the last times it knocked somewhere: who knocks here with one of those is this one itself. */
    private val knocked = ArrayDeque<ByteArray>()
    private val here = around()
    private val door: ServerSocket? = runCatching { at(port) }.recoverCatching { at(0) }.getOrNull()
    private val ears: DatagramSocket? = runCatching { DatagramSocket(null as java.net.SocketAddress?).apply { reuseAddress = true; bind(InetSocketAddress(here.any, this@Wire.port)) } }.getOrNull()
    private fun at(port: Int) = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(here.any, port)) }

    init {
        go("sync door") { while (!stopped) { val s = try { (door ?: return@go).accept() } catch (e: IOException) { if (stopped) return@go; Thread.sleep(200); continue }; go("sync guest") { greet(s) || s.shut() } } }
        go("sync ears") {
            val p = DatagramPacket(ByteArray(1500), 1500)
            while (!stopped) { try { p.length = 1500; (ears ?: return@go).receive(p) } catch (e: IOException) { if (stopped) return@go; Thread.sleep(50); continue }; runCatching { heard(p) } }
        }
        go("sync calls") { call() }
    }

    fun stop() { stopped = true; runCatching { door?.close() }; runCatching { ears?.close() }; lock.withLock { lines.values.toList().also { lines.clear() } }.forEach { it.socket.shut() }; nudge() }
    fun setPeers(all: List<Peer>) { peers = all; lock.withLock { lines.filterKeys { k -> all.none { it.name == k } }.values.toList() }.forEach { it.socket.shut() }; nudge() }
    /** Looks for everybody again at once: the network is another one, or somebody opened the app. */
    fun nudge() = lock.withLock { rung++; bell.signalAll() }
    /** Pauses discovery sweeps when backgrounded and idle, waking immediately when turned off. */
    fun quiet(on: Boolean) = lock.withLock { if (quiet != on) { quiet = on; if (!on) rung++; bell.signalAll() } }
    fun say(to: String, v: Map<String, Any?>): Boolean { val l = lock.withLock { lines[to] } ?: return false; return l.say.offer(Json.write(v).encodeToByteArray()) }

    private fun missing() = lock.withLock { peers.filter { it.name !in lines } }

    /** The call for the ones that are missing. */
    internal fun shout(answer: Boolean): ByteArray? {
        val n = Seal.random(12)
        val p = door?.localPort ?: port
        val tags = missing().take(20).map { Seal.text(Seal.tag(it.pair, "here".encodeToByteArray(), n, byteArrayOf((p shr 8).toByte(), p.toByte())).copyOf(9)) }
        return if (tags.isEmpty()) null else Json.write(obj("yield-sync" to 1, "n" to Seal.text(n), "p" to p, "t" to tags, "answer" to answer)).encodeToByteArray()
    }

    /** Calls out for whoever is missing: often at first, and then once a minute. */
    private fun call() {
        var round = 0
        var seen = lock.withLock { rung }
        while (!stopped) {
            lock.withLock { while (quiet && !stopped) bell.await(); if (rung != seen) { seen = rung; round = 0 } }
            if (stopped) break
            val missing = missing()
            if (missing.isNotEmpty()) {
                val text = shout(false)
                if (text != null) for ((home, to) in around().homes) runCatching {
                    DatagramSocket(InetSocketAddress(home, 0)).use { s ->
                        s.broadcast = true
                        fun send(a: InetSocketAddress) = runCatching { s.send(DatagramPacket(text, text.size, a)) }
                        for (a in to) send(a)
                        // An iPhone only hears what's for itself: then everybody is called, one by one.
                        if (!home.isLoopbackAddress && missing.any { it.deaf } && round % 3 == 0) { val b = home.address; for (n in 1..254) if (n != (b[3].toInt() and 255)) send(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(b[0], b[1], b[2], n.toByte())), port)) }
                        // (Who can't be called back asks to be called, at the place this came from.)
                        s.soTimeout = 400
                        val p = DatagramPacket(ByteArray(1500), 1500)
                        while (true) { p.length = 1500; try { s.receive(p) } catch (e: IOException) { break }; runCatching { heard(p) } }
                    }
                }
                for (p in missing) p.at?.let { dial(p, it) }
            }
            round++
            val wait = listOf(1, 2, 4, 8, 15, 30).getOrElse(round) { 60 }
            lock.withLock { var left = TimeUnit.SECONDS.toNanos(wait.toLong()); while (rung == seen && !stopped && !quiet && left > 0) left = bell.awaitNanos(left); if (rung != seen) { seen = rung; round = 0 } }
        }
    }

    private fun heard(p: DatagramPacket) {
        val from = p.socketAddress as InetSocketAddress
        val j = Json.parse(p.data.copyOf(p.length)).takeIf { it["yield-sync"].int == 1 } ?: return
        val n = j["n"].str?.let(Seal::bytes) ?: return
        val at = j["p"].int?.takeIf { it in 1..65535 } ?: return
        val tags = j["t"].list.take(20).mapNotNull { t -> t.str?.let(Seal::bytes) }
        val peer = missing().firstOrNull { x -> val t = Seal.tag(x.pair, "here".encodeToByteArray(), n, byteArrayOf((at shr 8).toByte(), at.toByte())).copyOf(9); tags.any { MessageDigest.isEqual(it, t) } } ?: return
        // It can be called, or it's asked to call itself (a firewall may let nobody in there).
        go("sync out") { if (!dial(peer, InetSocketAddress(from.address, at)) && j["answer"].bool != true) shout(true)?.let { b -> runCatching { val pkt = DatagramPacket(b, b.size, from); if (ears != null) ears.send(pkt) else DatagramSocket(InetSocketAddress(here.any, 0)).use { it.send(pkt) } } } }
    }

    /** Returns whether they're connected now, or somebody is at it. */
    private fun dial(p: Peer, at: InetSocketAddress): Boolean {
        if (lock.withLock { !dialing.add(p.name) }) return true
        val s = Socket()
        return try { s.connect(at, 2000); begin(s, p, at) } catch (e: Exception) { false }.also { if (!it) s.shut(); lock.withLock { dialing -= p.name } }
    }

    private fun Socket.shut() = runCatching { close() }.let { true }
    private fun Socket.put(b: ByteArray) { getOutputStream().apply { write(ByteBuffer.allocate(4 + b.size).putInt(b.size).put(b).array()); flush() } }
    private fun get(s: DataInputStream, most: Int): ByteArray { val n = s.readInt(); if (n !in 0..most) throw IOException("too long"); return ByteArray(n).also { s.readFully(it) } }
    private fun Json.key(k: String) = this[k].str?.takeIf { it.length < 400 }?.let(Seal::bytes) ?: throw IOException("no $k")

    private fun begin(s: Socket, p: Peer, at: InetSocketAddress): Boolean {
        s.tcpNoDelay = true; s.soTimeout = 6000
        val ins = DataInputStream(s.getInputStream().buffered())
        val key = Seal.Key()
        val (k, n) = key.public to Seal.random(16)
        lock.withLock { knocked += n; if (knocked.size > 40) knocked.removeFirst() }
        s.put(Json.write(obj("yield-sync" to 1, "n" to Seal.text(n), "k" to Seal.text(k), "t" to Seal.text(Seal.tag(p.pair, "hi".encodeToByteArray(), n, k)))).encodeToByteArray())
        val j = Json.parse(get(ins, 4096))
        val (n2, k2) = j.key("n") to j.key("k")
        if (n2.size != 16 || !MessageDigest.isEqual(j.key("t"), Seal.tag(p.pair, "yes".encodeToByteArray(), n, n2, k, k2))) return false
        val (mine, theirs) = Seal.agreeAgain(key, k2, p.pair, k to n, k2 to n2)
        return keep(s, ins, p, mine, theirs, Seal.sha256(n, n2), at)
    }

    /** Somebody connected. */
    private fun greet(s: Socket): Boolean = try {
        s.tcpNoDelay = true; s.soTimeout = 6000
        val ins = DataInputStream(s.getInputStream().buffered())
        val j = Json.parse(get(ins, 4096))
        val (n, k) = j.key("n") to j.key("k")
        val t = j.key("t")
        val p = if (n.size != 16 || lock.withLock { knocked.any { it.contentEquals(n) } }) null else peers.firstOrNull { MessageDigest.isEqual(t, Seal.tag(it.pair, "hi".encodeToByteArray(), n, k)) }
        if (p == null) false else {
            val key = Seal.Key()
            val (k2, n2) = key.public to Seal.random(16)
            s.put(Json.write(obj("n" to Seal.text(n2), "k" to Seal.text(k2), "t" to Seal.text(Seal.tag(p.pair, "yes".encodeToByteArray(), n, n2, k, k2)))).encodeToByteArray())
            val (theirs, mine) = Seal.agreeAgain(key, k, p.pair, k to n, k2 to n2)
            keep(s, ins, p, mine, theirs, Seal.sha256(n, n2), InetSocketAddress(s.inetAddress, port))
        }
    } catch (e: Exception) { false }

    /** They know each other: from now on one thread says what there is to say, and another one listens. */
    private fun keep(s: Socket, ins: DataInputStream, p: Peer, mine: Seal, theirs: Seal, rank: ByteArray, at: InetSocketAddress): Boolean {
        s.soTimeout = 50_000
        val line = Line(s, rank)
        val old = lock.withLock {
            // It may have been let go of while they shook hands.
            if (peers.none { it.name == p.name }) return false
            // Both may have called at once. Each of them keeps the same one of the two.
            val l = lines[p.name]
            if (l != null && System.nanoTime() - l.since < 4_000_000_000 && l.rank > rank || stopped) return false
            lines.put(p.name, line)
        }
        old?.socket?.shut()
        tell(Event.Up(p.name, at))
        go("sync says") { try { while (!s.isClosed) s.put(mine.close(line.say.poll(20, TimeUnit.SECONDS) ?: PING)) } catch (e: Exception) { s.shut() } }
        go("sync hears") {
            try { while (!stopped) { val j = Json.parse(theirs.open(get(ins, MOST))); if (j["ping"].isNull) tell(Event.Said(p.name, j)) } } catch (e: Exception) {}
            s.shut()
            if (lock.withLock { lines.remove(p.name, line) } && !stopped) { tell(Event.Down(p.name)); nudge() }
        }
        return true
    }

    companion object {
        const val PORT = 48318
        private const val MOST = 16 shl 20
        private val PING = "{\"ping\":1}".encodeToByteArray()
        fun nameOf(pair: ByteArray) = Seal.text(Seal.sha256("yield pair".encodeToByteArray(), pair).copyOf(12))
        private fun go(name: String, act: () -> Unit) = thread(name = name, isDaemon = true) { runCatching(act) }.let {}
        private operator fun ByteArray.compareTo(o: ByteArray): Int { for (i in indices) { val d = (this[i].toInt() and 255) - (o[i].toInt() and 255); if (d != 0) return d }; return 0 }
    }
}
