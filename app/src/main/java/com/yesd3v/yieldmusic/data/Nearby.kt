// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Another device of yours in the same Wi-Fi: finding it, and handing everything over to it. The desktop's `nearby.rs` does the same, and says what the two tell each other.
 * Nothing listens unless somebody has that page open.
 */
object Nearby {
    const val PORT = 48317
    /** The largest package that's taken, and the largest piece of one. What's said before anything is agreed on is short. */
    const val MOST = 64 shl 20
    private const val PIECE = 64 shl 10
    private const val SHORT = 4 shl 10
    /** How long an answer may take that a program gives, and one that a person gives, in milliseconds. */
    private const val SOON = 12_000L
    private const val PATIENT = 300_000L

    /** `system`: "windows", "linux", "android" or "ios". */
    data class Who(val name: String = "", val system: String = "")
    /** `from`: whose it is, when it's about attaching devices. Two phones can have the same name. */
    data class Device(val who: Who, val id: String, val at: InetSocketAddress, val from: String = "")

    sealed class Event {
        /** These wait for it. */
        data class Found(val all: List<Device>) : Event()
        /** Somebody is there, and this is the number both show. For the one that receives: what the other one has. */
        data class Met(val who: Who, val number: String, val about: Json) : Event()
        /** The other one said yes. */
        data object Allowed : Event()
        data class Part(val of: Float) : Event()
        class Got(val package_: ByteArray) : Event()
        data object Sent : Event()
        data class Failed(val why: Why) : Event()
    }
    /** The other one said no; it can't be reached or went away; it speaks another language (one of the two is older); nothing can be opened here. */
    enum class Why { No, Gone, Other, Network }
    class Broke(val why: Why, said: String = why.name) : IOException(said)

    /** How somebody who began it can have a say in it. */
    class Talk {
        @Volatile internal var stopped = false
        internal val picks = LinkedBlockingQueue<Device>()
        internal val answers = LinkedBlockingQueue<Boolean>()
        fun stop() { stopped = true }
        fun pick(d: Device) { picks.offer(d) }
        fun answer(yes: Boolean) { answers.offer(yes) }
    }

    /** Where it calls and listens: this device's own addresses, each with where a call to everybody there goes. `any`: nobody else can get in, for tests on one PC. */
    class Around(val homes: List<Pair<InetAddress, List<InetSocketAddress>>>, val port: Int = PORT, val any: InetAddress = InetAddress.getByAddress(ByteArray(4)),
        /** What it's about: "yield-data" hands something over, "yield-attach" makes two devices know each other. And who calls, so nobody finds themself when they look and wait at once. */ val word: String = "yield-data", val from: String = "") {
        companion object {
            /** For devices that are attached, and for the page where they're added. (Two ports, so a third one can be added while two are connected.) */
            fun attached(me: String, port: Int = Wire.PORT) = real(port).let { Around(it.homes, port, it.any, "yield-attach", me) }
            fun attaching(me: String) = attached(me, Wire.PORT + 1)
            fun real(port: Int = PORT) = Around(runCatching {
                NetworkInterface.getNetworkInterfaces().toList().filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }.flatMap { it.interfaceAddresses }
                    // (Mobile networks have nobody to call to.)
                    .filter { it.address is Inet4Address && it.broadcast != null }.map { it.address to listOf(InetSocketAddress("255.255.255.255", port), InetSocketAddress(it.broadcast, port)) }
            }.getOrDefault(emptyList()), port)
            fun here(port: Int, other: Int) = InetAddress.getByName("127.0.0.1").let { Around(listOf(it to listOf(InetSocketAddress(it, other))), port, it) }
        }
    }

    // ---------------------------------------------------------------- finding each other

    /** Somebody's name, without what could play tricks on the screen. */
    fun plain(name: String) = name.filter { !it.isISOControl() && it !in '\u200B'..'\u200F' && it !in '\u202A'..'\u202E' && it !in '\u2060'..'\u2069' }.take(40).trim().ifEmpty { "?" }
    private fun who(j: Json) = Who(plain(j["name"].str ?: ""), (j["system"].str ?: "").filter { it in 'a'..'z' || it in '0'..'9' }.take(12))

    private class Finder(val around: Around, val me: Who, val sends: Boolean, val port: Int) {
        val id = Seal.text(Seal.random(9))
        /** Everybody's calls come in at the door. The answers to a call come back to where it was called from. */
        // (When this device looks and waits at once, the one that waits needs the door. For the other one the answers are enough.)
        private val guarded = !(sends && around.from.isNotEmpty())
        private var door = if (guarded) open(around.any, around.port) else null
        private val calls = around.homes.mapNotNull { (home, to) -> open(home, 0)?.let { it to to } }
        private val seen = LinkedHashMap<String, Pair<Device, Long>>()
        private var last = 0L
        private val room = ByteBuffer.allocate(1500)

        private fun open(at: InetAddress, port: Int): DatagramChannel? = try {
            DatagramChannel.open().apply { configureBlocking(false); socket().broadcast = true; socket().bind(InetSocketAddress(at, port)) }
        } catch (e: IOException) { null }
        fun close() { door?.close(); calls.forEach { it.first.close() } }

        /** `answer`: to somebody who called; that isn't answered again. `call`: that one should connect here itself. */
        private fun text(answer: Boolean, call: String?): ByteBuffer {
            val o = linkedMapOf<String, Any?>(around.word to 1, "from" to around.from, "id" to id, "name" to me.name, "system" to me.system, "role" to if (sends) "send" else "receive", "port" to port)
            if (answer) o["answer"] = true
            if (call != null) o["call"] = call
            return ByteBuffer.wrap(Json.write(o).encodeToByteArray())
        }

        /** Calls out if it's time to, and looks who else does. Returns whether there's a change, and who asks to be called. */
        fun look(wanted: String?): Pair<Boolean, InetSocketAddress?> {
            val now = System.nanoTime() / 1_000_000
            if (last == 0L || now - last >= 1000) {
                last = now
                // (Whoever looked here a moment ago may still have had it. Without it nobody finds this phone.)
                if (guarded && door == null) door = open(around.any, around.port)
                for ((s, to) in calls) for (t in to) runCatching { s.send(text(false, wanted), t) }
            }
            var news = false
            var call: InetSocketAddress? = null
            for (s in listOfNotNull(door) + calls.map { it.first }) for (n in 0 until 64) {
                room.clear()
                val from = runCatching { s.receive(room) }.getOrNull() as? InetSocketAddress ?: break
                val j = runCatching { Json.parse(room.array().copyOf(room.position())) }.getOrNull()?.takeIf { it[around.word].num != null } ?: continue
                val other = j["id"].str?.takeIf { it.isNotEmpty() && it.length <= 32 && it != id } ?: continue
                val at = InetSocketAddress(from.address, j["port"].int?.takeIf { it in 1..65535 } ?: continue)
                if ((j["role"].str ?: continue) == "send" == sends) continue // somebody who wants the same
                if (around.from.isNotEmpty() && j["from"].str == around.from) continue
                if (j["answer"].bool != true) runCatching { s.send(text(true, wanted), from) }
                if (!sends && j["call"].str == id) call = at
                val d = Device(who(j), other, at, j["from"].str ?: "")
                if (other in seen || seen.size < 20) { news = news || seen[other]?.first != d; seen[other] = d to now }
            }
            if (seen.values.removeAll { now - it.second > 5000 }) news = true
            return news to call
        }
        val found get() = seen.values.map { it.first }
    }

    /** Opens the door for the other one to connect. (If the usual port is taken, any will do: it's said where.) */
    private fun listen(a: Around): ServerSocket = try {
        fun at(port: Int) = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(a.any, port)); soTimeout = 40 }
        try { at(a.port) } catch (e: IOException) { at(0) }
    } catch (e: IOException) { throw Broke(Why.Network, e.message ?: "no port") }
    /** Waits a moment for somebody to come in. */
    private fun ServerSocket.next(): Socket? = try { accept() } catch (e: SocketTimeoutException) { null } catch (e: IOException) { Thread.sleep(40); null }

    // ---------------------------------------------------------------- pieces

    /** Each piece has its length in front: four bytes, the largest first. */
    private class Line(val socket: Socket, val talk: Talk) {
        init { socket.tcpNoDelay = true; socket.soTimeout = 250 }
        private val ins = socket.getInputStream()
        private val out = socket.getOutputStream()

        fun put(b: ByteArray) = try { out.write(ByteBuffer.allocate(4 + b.size).putInt(b.size).put(b).array()); out.flush() } catch (e: IOException) { throw Broke(Why.Gone) }
        private fun fill(to: ByteArray, within: Long) {
            val until = System.nanoTime() + within * 1_000_000
            var at = 0
            while (at < to.size) {
                if (talk.stopped || System.nanoTime() > until) throw Broke(Why.Gone)
                val n = try { ins.read(to, at, to.size - at) } catch (e: SocketTimeoutException) { 0 } catch (e: IOException) { -1 }
                if (n < 0) throw Broke(Why.Gone)
                at += n
            }
        }
        fun get(most: Int, within: Long): ByteArray {
            val n = ByteArray(4).also { fill(it, within) }.let { ByteBuffer.wrap(it).int }
            if (n < 0 || n > most) throw Broke(Why.Other)
            return ByteArray(n).also { fill(it, SOON) }
        }
        fun say(vararg o: Pair<String, Any?>) = put(Json.write(obj(*o)).encodeToByteArray())
        fun hear() = json(get(SHORT, SOON))
        fun say(s: Seal, vararg o: Pair<String, Any?>) = put(s.close(Json.write(obj(*o)).encodeToByteArray()))
        fun hear(s: Seal, within: Long) = json(open(s, get(SHORT * 4, within)))
        fun open(s: Seal, b: ByteArray) = try { s.open(b) } catch (e: java.security.GeneralSecurityException) { throw Broke(Why.Other) }
        private fun json(b: ByteArray) = try { Json.parse(b) } catch (e: IllegalArgumentException) { throw Broke(Why.Other) }

        /** Whether the other one is still there, while somebody here thinks about it. (It has nothing to say then.) */
        fun there() = try { socket.soTimeout = 1; ins.read(); false } catch (e: SocketTimeoutException) { true } catch (e: IOException) { false } finally { runCatching { socket.soTimeout = 250 } }
    }
    private fun Json.key(k: String) = this[k].str?.takeIf { it.length < 400 }?.let(Seal::bytes) ?: throw Broke(Why.Other)

    private fun run(talk: Talk, tell: (Event) -> Unit, work: () -> Event?) {
        thread(name = "nearby", isDaemon = true) {
            val e = try { work() } catch (e: Broke) { Event.Failed(e.why) } catch (e: Exception) { Event.Failed(Why.Other) }
            if (e != null && (!talk.stopped || e !is Event.Failed)) tell(e)
        }
    }

    // ---------------------------------------------------------------- the one that sends

    /** Looks for devices that wait, and sends the package to the one that's picked. `about` is what's in it. */
    fun send(around: Around, me: Who, about: Map<String, Any?>, pack: ByteArray, tell: (Event) -> Unit) = Talk().also { t ->
        run(t, tell) { val (s, to) = reach(around, me, t, tell); s.use { handOver(Line(s, t), around.word, t, me, to, about, pack, tell) }; Event.Sent }
    }

    /** Finds them, waits for one to be picked, and gets to it: by connecting there, or by having it connect here. */
    private fun reach(around: Around, me: Who, talk: Talk, tell: (Event) -> Unit): Pair<Socket, Who> = listen(around).use { door ->
        val finder = Finder(around, me, true, door.localPort)
        try {
            val came = LinkedBlockingQueue<Socket>()
            var picked: Device? = null
            var since = 0L
            while (true) {
                if (talk.stopped) throw Broke(Why.Gone)
                val (news, _) = finder.look(picked?.id)
                val d = picked
                if (d == null) {
                    if (news) tell(Event.Found(finder.found))
                    talk.picks.poll()?.let { to ->
                        picked = to; since = System.nanoTime()
                        thread(name = "nearby out", isDaemon = true) { val s = Socket(); try { s.connect(to.at, 6000); came.offer(s) } catch (e: IOException) { s.close() } }
                    }
                } else if (System.nanoTime() - since > 9_000_000_000) throw Broke(Why.Gone)
                came.poll()?.let { return it to d!!.who }
                // (Only the one that was picked.)
                door.next()?.let { if (d != null && it.inetAddress == d.at.address) return it to d.who else it.close() }
            }
        } finally { finder.close() }
        @Suppress("UNREACHABLE_CODE") throw Broke(Why.Gone)
    }

    private fun handOver(line: Line, word: String, talk: Talk, me: Who, to: Who, about: Map<String, Any?>, pack: ByteArray, tell: (Event) -> Unit) {
        val key = Seal.Key()
        val (public, nonce) = key.public to Seal.random(16)
        line.say(word to 1, "name" to me.name, "system" to me.system, "promise" to Seal.text(Seal.promise(public, nonce)))
        val j = line.hear()
        if (j[word].int != 1) throw Broke(Why.Other)
        val (theirs, their) = j.key("key") to j.key("nonce")
        line.say("key" to Seal.text(public), "nonce" to Seal.text(nonce))
        val a = try { Seal.agree(key, theirs, public to nonce, theirs to their) } catch (e: Exception) { throw Broke(Why.Other) }
        line.say(a.first, "about" to about, "size" to pack.size)
        tell(Event.Met(to.copy(name = who(j).name), a.number, Json(null)))
        if (line.hear(a.second, PATIENT)["yes"].bool != true) throw Broke(Why.No)
        tell(Event.Allowed)
        var said = System.nanoTime()
        for (at in pack.indices step PIECE) {
            if (talk.stopped) throw Broke(Why.Gone)
            val end = minOf(at + PIECE, pack.size)
            line.put(a.first.close(pack.copyOfRange(at, end)))
            if (System.nanoTime() - said > 60_000_000) { said = System.nanoTime(); tell(Event.Part(end.toFloat() / pack.size)) }
        }
        if (line.hear(a.second, 60_000)["got"].int != pack.size) throw Broke(Why.Other)
    }

    // ---------------------------------------------------------------- the one that receives

    /** Waits for somebody who has something to send, asks ([Event.Met]), and takes it if the answer is yes. */
    fun receive(around: Around, me: Who, tell: (Event) -> Unit) = Talk().also { t ->
        run(t, tell) {
            listen(around).use { door ->
                val finder = Finder(around, me, false, door.localPort)
                try {
                    // (Whoever connects and then says nothing sensible doesn't end the waiting; nor does somebody who's told no.)
                    var called: Pair<InetSocketAddress, Long>? = null
                    while (!t.stopped) {
                        val call = finder.look(null).second
                        var s = door.next()
                        val now = System.nanoTime()
                        if (s == null && call != null && called.let { it == null || it.first != call || now - it.second > 10_000_000_000 }) {
                            called = call to now
                            s = Socket().let { x -> try { x.connect(call, 3000); x } catch (e: IOException) { x.close(); null } }
                        }
                        if (s != null) { val got = s.use { take(Line(s, t), around.word, t, me, tell) }; if (got != null) return@run Event.Got(got) }
                    }
                    null
                } finally { finder.close() }
            }
        }
    }

    /** null: it came to nothing before anybody was asked, or the answer was no. */
    private fun take(line: Line, word: String, talk: Talk, me: Who, tell: (Event) -> Unit): ByteArray? {
        val from: Who
        val a: Seal.Agreed
        val size: Int
        val about: Json
        try {
            val j = line.hear()
            val promise = j.key("promise")
            from = who(j)
            val key = Seal.Key()
            val (public, nonce) = key.public to Seal.random(16)
            line.say(word to 1, "name" to me.name, "system" to me.system, "key" to Seal.text(public), "nonce" to Seal.text(nonce))
            if (j[word].int != 1) return null // (a newer one: it's been told which one this is)
            val k = line.hear()
            val (theirs, their) = k.key("key") to k.key("nonce")
            if (!java.security.MessageDigest.isEqual(Seal.promise(theirs, their), promise)) return null // that's not the key it said it would be
            a = Seal.agree(key, theirs, theirs to their, public to nonce)
            val what = line.hear(a.first, SOON)
            size = what["size"].int?.takeIf { it in 0..MOST } ?: return null
            about = what["about"]
        } catch (e: Exception) { return null }
        talk.answers.clear()
        tell(Event.Met(from, a.number, about))
        // Somebody has to say yes.
        val until = System.nanoTime() + PATIENT * 1_000_000
        var yes: Boolean? = null
        while (yes == null) {
            yes = talk.answers.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (yes == null && (talk.stopped || System.nanoTime() > until || !line.there())) throw Broke(Why.Gone)
        }
        line.say(a.second, "yes" to yes)
        if (!yes) return null
        // (Only as much room as really comes: a size is quickly said.)
        val out = java.io.ByteArrayOutputStream(minOf(size, 4 shl 20))
        var said = System.nanoTime()
        while (out.size() < size) {
            val piece = line.open(a.first, line.get(PIECE + 64, SOON))
            if (piece.isEmpty() || out.size() + piece.size > size) throw Broke(Why.Other)
            out.write(piece)
            if (System.nanoTime() - said > 60_000_000) { said = System.nanoTime(); tell(Event.Part(out.size().toFloat() / size)) }
        }
        line.say(a.second, "got" to out.size())
        return out.toByteArray()
    }
}
