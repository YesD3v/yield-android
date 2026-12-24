// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

/** Any JSON value, read without checking first: whatever isn't there is null, all the way down. */
@JvmInline
value class Json(val v: Any?) {
    operator fun get(key: String) = Json((v as? Map<*, *>)?.get(key))
    operator fun get(at: Int) = Json((v as? List<*>)?.getOrNull(at))
    val str get() = v as? String
    val num get() = (v as? Number)?.toDouble()
    val int get() = (v as? Number)?.toInt()
    val long get() = (v as? Number)?.toLong()
    val bool get() = v as? Boolean
    val isNull get() = v == null
    val isObject get() = v is Map<*, *>
    val size get() = (v as? List<*>)?.size ?: (v as? Map<*, *>)?.size ?: 0
    val list: List<Json> get() = (v as? List<*>)?.map { Json(it) } ?: emptyList()
    @Suppress("UNCHECKED_CAST")
    val map: Map<String, Any?> get() = v as? Map<String, Any?> ?: emptyMap()

    /** "/a/0/b" */
    fun at(path: String): Json {
        var here = v
        for (p in path.split('/')) {
            if (p.isEmpty()) continue
            here = when (here) {
                is Map<*, *> -> here[p]
                is List<*> -> p.toIntOrNull()?.let { (here as List<*>).getOrNull(it) }
                else -> return Json(null)
            }
        }
        return Json(here)
    }

    /** The first value with this name, wherever it is (depth first, in order). */
    fun find(key: String): Json? {
        when (v) {
            is Map<*, *> -> {
                if (v.containsKey(key)) return Json(v[key])
                for (x in v.values) if (x is Map<*, *> || x is List<*>) Json(x).find(key)?.let { return it }
            }
            is List<*> -> for (x in v) if (x is Map<*, *> || x is List<*>) Json(x).find(key)?.let { return it }
        }
        return null
    }

    /** Every value with this name. */
    fun findAll(key: String, out: MutableList<Json> = ArrayList()): List<Json> {
        when (v) {
            is Map<*, *> -> for ((k, x) in v) if (k == key) out += Json(x) else if (x is Map<*, *> || x is List<*>) Json(x).findAll(key, out)
            is List<*> -> for (x in v) if (x is Map<*, *> || x is List<*>) Json(x).findAll(key, out)
        }
        return out
    }

    override fun toString() = write(v)

    companion object {
        fun parse(text: String) = parse(text.encodeToByteArray())
        fun parse(bytes: ByteArray): Json = Json(Reader(bytes).whole())

        fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

        private fun put(o: StringBuilder, v: Any?) {
            when (v) {
                null -> o.append("null")
                is Json -> put(o, v.v)
                is String -> quote(o, v)
                is Double -> if (v.isFinite()) { if (v == Math.rint(v) && Math.abs(v) < 1e15) o.append(v.toLong()).append(".0") else o.append(v) } else o.append("null")
                is Float -> put(o, v.toString().toDouble())
                is Number, is Boolean -> o.append(v)
                is Map<*, *> -> {
                    o.append('{')
                    var first = true
                    for ((k, x) in v) {
                        if (first) first = false else o.append(',')
                        quote(o, k.toString()); o.append(':'); put(o, x)
                    }
                    o.append('}')
                }
                is Iterable<*> -> {
                    o.append('[')
                    var first = true
                    for (x in v) {
                        if (first) first = false else o.append(',')
                        put(o, x)
                    }
                    o.append(']')
                }
                else -> quote(o, v.toString())
            }
        }

        private fun quote(o: StringBuilder, s: String) {
            o.append('"')
            for (c in s) when (c) {
                '"' -> o.append("\\\"")
                '\\' -> o.append("\\\\")
                '\n' -> o.append("\\n")
                '\r' -> o.append("\\r")
                '\t' -> o.append("\\t")
                else -> if (c < ' ') o.append("\\u").append(c.code.toString(16).padStart(4, '0')) else o.append(c)
            }
            o.append('"')
        }
    }

    /** Reads UTF-8 as it comes from the network, without turning it into a String first. */
    private class Reader(private val b: ByteArray) {
        private var i = if (b.size > 2 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte()) 3 else 0

        fun whole(): Any? {
            val v = value()
            space()
            if (i < b.size) bad()
            return v
        }

        private fun bad(): Nothing = throw IllegalArgumentException("not JSON at $i")
        private fun space() { while (i < b.size && b[i] <= 32) i++ }
        private fun word(w: String, v: Any?): Any? {
            if (i + w.length > b.size) bad()
            for (k in w.indices) if (b[i + k] != w[k].code.toByte()) bad()
            i += w.length
            return v
        }

        private fun value(): Any? {
            space()
            if (i >= b.size) bad()
            return when (b[i].toInt().toChar()) {
                '{' -> {
                    i++
                    val m = LinkedHashMap<String, Any?>()
                    space()
                    if (i < b.size && b[i] == '}'.code.toByte()) { i++; return m }
                    while (true) {
                        space()
                        val k = string()
                        space()
                        if (i >= b.size || b[i++] != ':'.code.toByte()) bad()
                        m[k] = value()
                        space()
                        if (i >= b.size) bad()
                        when (b[i++].toInt().toChar()) { ',' -> continue; '}' -> return m; else -> bad() }
                    }
                    @Suppress("UNREACHABLE_CODE") null
                }
                '[' -> {
                    i++
                    val l = ArrayList<Any?>()
                    space()
                    if (i < b.size && b[i] == ']'.code.toByte()) { i++; return l }
                    while (true) {
                        l += value()
                        space()
                        if (i >= b.size) bad()
                        when (b[i++].toInt().toChar()) { ',' -> continue; ']' -> return l; else -> bad() }
                    }
                    @Suppress("UNREACHABLE_CODE") null
                }
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun number(): Number {
            val from = i
            var whole = true
            while (i < b.size) {
                val c = b[i].toInt().toChar()
                if (c in '0'..'9' || c == '-' || c == '+') i++ else if (c == '.' || c == 'e' || c == 'E') { whole = false; i++ } else break
            }
            if (from == i) bad()
            val s = String(b, from, i - from, Charsets.ISO_8859_1)
            return if (whole) s.toLongOrNull() ?: s.toDouble() else s.toDouble()
        }

        private fun string(): String {
            if (i >= b.size || b[i] != '"'.code.toByte()) bad()
            i++
            val from = i
            while (i < b.size && b[i] != '"'.code.toByte() && b[i] != '\\'.code.toByte()) i++
            if (i >= b.size) bad()
            if (b[i] == '"'.code.toByte()) return String(b, from, i++ - from, Charsets.UTF_8)
            val o = StringBuilder(String(b, from, i - from, Charsets.UTF_8))
            while (true) {
                if (i >= b.size) bad()
                when (b[i].toInt().toChar()) {
                    '"' -> { i++; return o.toString() }
                    '\\' -> {
                        if (i + 1 >= b.size) bad()
                        val c = b[i + 1].toInt().toChar()
                        i += 2
                        when (c) {
                            'n' -> o.append('\n'); 't' -> o.append('\t'); 'r' -> o.append('\r'); 'b' -> o.append('\b'); 'f' -> o.append('\u000C')
                            'u' -> {
                                if (i + 4 > b.size) bad()
                                o.append(String(b, i, 4, Charsets.ISO_8859_1).toInt(16).toChar())
                                i += 4
                            }
                            else -> o.append(c)
                        }
                    }
                    else -> {
                        val a = i
                        while (i < b.size && b[i] != '"'.code.toByte() && b[i] != '\\'.code.toByte()) i++
                        o.append(String(b, a, i - a, Charsets.UTF_8))
                    }
                }
            }
        }
    }
}

fun obj(vararg of: Pair<String, Any?>): Map<String, Any?> = linkedMapOf(*of)
