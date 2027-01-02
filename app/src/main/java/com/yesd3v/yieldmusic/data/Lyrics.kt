// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.Immutable
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** `row`: it begins a row of its own, the next parenthesis of a second voice. */
@Immutable
data class Word(val text: String, val start: Double = 0.0, val end: Double = 0.0, val row: Boolean = false) {
    /** Some sources stretch a line's last word over the music that follows. */
    val length get() = min(end - start, 2.5)
}

@Immutable
data class Line(
    /** null when the lyrics aren't timed. */
    val time: Double?, val end: Double = 0.0, val text: String = "", val words: List<Word> = emptyList(),
    /** A second voice, sung in parentheses: smaller, above or under the line. */
    val back: List<Word> = emptyList(), val backFirst: Boolean = false,
    /** An instrumental break: three dots that fill up. */
    val isBreak: Boolean = false,
    /** The source timed every word (not worked out from the line). */
    val wordTimed: Boolean = false,
) {
    /** When it lights up: a word-timed line at its first word (its own start can sit in the silence before it). */
    val starts: Double? by lazy(LazyThreadSafetyMode.PUBLICATION) { if (time == null || !wordTimed || words.isEmpty()) time else max(time, (words + back).minOf { it.start } - 0.25) }
    /** When it's done being sung. */
    val ends: Double? by lazy(LazyThreadSafetyMode.PUBLICATION) { if (isBreak) null else if (wordTimed && words.isNotEmpty()) (words + back).maxOf { it.start + it.length } else end }

    fun json() = obj("time" to time, "end" to end, "text" to text, "words" to words.map(::json), "back" to back.map(::json), "back_first" to backFirst, "is_break" to isBreak, "word_timed" to wordTimed)
    private fun json(w: Word) = obj("text" to w.text, "start" to w.start, "end" to w.end).let { if (w.row) it + ("row" to true) else it }

    companion object {
        fun pause(time: Double, end: Double) = Line(time, end, isBreak = true)
        private fun words(j: Json) = j.list.map { Word(it["text"].str ?: "", it["start"].num ?: 0.0, it["end"].num ?: 0.0, it["row"].bool ?: false) }
        fun read(j: Json) = Line(j["time"].num, j["end"].num ?: 0.0, j["text"].str ?: "", words(j["words"]), words(j["back"]), j["back_first"].bool ?: false, j["is_break"].bool ?: false, j["word_timed"].bool ?: false)
    }
}

/** `kind`: 0 every word timed, 1 every line, 2 not timed. */
@Immutable
data class Lyrics(val from: String, val kind: Int, val lines: List<Line>) {
    /** "NetEase" and "NetEase (lines)" are both "netease" in what's saved. */
    val source get() = if (from.startsWith("NetEase")) "netease" else if (from.startsWith("LRCLIB")) "lrclib" else "youtube"
}

/**
 * Synced lyrics, matched to the exact length of the audio playing: NetEase times every word, LRCLIB and YouTube Music every line. The best
 * come first; all that was found is kept, so switching is instant.
 */
object LyricsFinder {
    // ---------------------------------------------------------------- timing

    private val LRC = Regex("^\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)$")
    private val STAMP = Regex("<(\\d+):(\\d+(?:\\.\\d+)?)>")
    private val YRC = Regex("^\\[(\\d+),(\\d+)\\](.*)$")
    private val YRC_WORD = Regex("\\((\\d+),(\\d+),-?\\d+\\)")
    private val CREDIT = Regex("(?i)^\\s*(作词|作曲|编曲|制作人|制作|混音|母带|和声|吉他|贝斯|鼓|弦乐|录音|监制|出品|Lyricist|Composer|Producer|Arranger|Written by|Lyrics by|Music by)\\s*[:：]")

    private fun stamp(min: String, sec: String) = (min.toDoubleOrNull() ?: 0.0) * 60 + (sec.toDoubleOrNull() ?: 0.0)
    private fun isMusic(s: String) = s.codePoints().allMatch { Character.isWhitespace(it) || "♪♫♬♩🎵🎶".codePoints().anyMatch { m -> m == it } }

    /** Without a time for each word: a line is sung over roughly its length, each word by its share. */
    private fun spread(text: String, start: Double, next: Double): List<Word> {
        val parts = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val chars = parts.sumOf { it.length + 1.0 }
        val sung = min((next - start) * 0.95, max(chars * 0.075 + 0.4, 1.2))
        var t = start
        return parts.map { p -> val d = sung * (p.length + 1) / chars; t += d; Word("$p ", t - d, t) }
    }

    private fun plain(text: String) = text.lines().map { l -> Line(null, text = l.trimEnd(), words = l.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { Word("$it ") }) }

    fun parseLrc(lrc: String): List<Line> {
        class Raw(val time: Double, val text: String, val words: List<Pair<Double, String>>)
        val raw = lrc.lines().flatMap { l ->
            // A line that's sung more than once can have all of its times in front: "[00:12.00][01:30.00]Hum it back to me".
            val times = ArrayList<Double>()
            var body = l.trim()
            while (true) { val m = LRC.find(body) ?: break; times += stamp(m.groupValues[1], m.groupValues[2]); body = m.groupValues[3].trimStart() }
            val marks = STAMP.findAll(body).toList()
            val words = marks.mapIndexed { i, s -> stamp(s.groupValues[1], s.groupValues[2]) to body.substring(s.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: body.length) }.filter { it.second.isNotBlank() }
            // (Times of single words are only those of the first one.)
            times.mapIndexed { n, at -> Raw(at, STAMP.replace(body, "").trim(), if (n == 0) words else emptyList()) }
        }.sortedBy { it.time }
        val out = ArrayList<Line>()
        if (raw.isNotEmpty() && raw[0].time > 4) out += Line.pause(0.0, raw[0].time)
        raw.forEachIndexed { i, r ->
            val next = raw.getOrNull(i + 1)?.time ?: (r.time + 6)
            out += if (isMusic(r.text)) Line.pause(r.time, next) else Line(r.time, next, r.text,
                if (r.words.isEmpty()) spread(r.text, r.time, next) else r.words.mapIndexed { k, (at, w) -> Word("${w.trim()} ", at, r.words.getOrNull(k + 1)?.first ?: next) }, wordTimed = r.words.isNotEmpty())
        }
        return out
    }

    /** The word data sometimes glues words together ("howto"): its spacing is taken from the line's own text. */
    private fun restoreSpaces(words: List<Word>, text: String): List<Word> {
        var p = 0
        return words.map { w ->
            val core = w.text.trim()
            while (p < text.length && text[p].isWhitespace()) p++
            if (!text.startsWith(core, p, true)) return words
            p += core.length
            w.copy(text = if (text.getOrNull(p)?.isWhitespace() == true) "$core " else core)
        }
    }

    fun parseYrc(yrc: String, lrc: String): List<Line> {
        val reference = parseLrc(lrc)
        val timed = yrc.lines().mapNotNull { raw ->
            val m = YRC.find(raw.trim()) ?: return@mapNotNull null
            fun ms(s: String) = (s.toDoubleOrNull() ?: 0.0) / 1000
            val (start, body) = ms(m.groupValues[1]) to m.groupValues[3]
            val marks = YRC_WORD.findAll(body).toList()
            var words = marks.mapIndexed { i, s ->
                val at = ms(s.groupValues[1])
                Word(body.substring(s.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: body.length), at, at + ms(s.groupValues[2]))
            }.filter { it.text.isNotEmpty() }
            reference.firstOrNull { !it.isBreak && it.time != null && abs(it.time - start) < 1.5 }?.let { words = restoreSpaces(words, it.text) }
            // A comma can be held for seconds, which pushes the rest of the line late: it gets no time.
            var shift = 0.0
            words = words.map { w ->
                val (a, b) = w.start - shift to w.end - shift
                if (w.text.none { it.isLetterOrDigit() } && b - a > 0.3) { shift += b - a; w.copy(start = a, end = a) } else w.copy(start = a, end = b)
            }
            val text = words.joinToString("") { it.text }.trim()
            if (text.isEmpty() || CREDIT.containsMatchIn(text)) null else Line(start, start + ms(m.groupValues[2]), text, words, wordTimed = true)
        }
        return withBreaks(timed.sortedBy { it.time })
    }

    private fun withBreaks(timed: List<Line>): List<Line> {
        val out = ArrayList<Line>()
        var before = 0.0
        for (l in timed) {
            val t = l.time ?: 0.0
            if (out.isEmpty() && t > 4) out += Line.pause(0.0, t) else if (out.isNotEmpty() && t - before > 5) out += Line.pause(before + 0.5, t)
            before = l.end
            out += l
        }
        return out
    }

    // ---------------------------------------------------------------- tidying up: lyric sites leave notes in the text

    private const val PARTS = "intro|outro|verse|chorus|pre-?chorus|post-?chorus|hook|bridge|refrain|interlude"
    private val NOTES = listOf(
        Regex("^\\s*[\\[<{\\u3010].*[\\]>}\\u3011]\\s*$"), // "[Verse 1: Common]"
        Regex("(?i)^\\s*\\(?\\s*($PARTS|skit|break|instrumental|samples?|interpolations?|spoken|producers?|writers?|composers?|lyricists?|arrangers?|engineers?|vocals?|produced by|written by|composed by|arranged by|mixed by|mastered by|recorded by|lyrics by|music by|published by)\\b[^:\\uFF1A]{0,40}[:\\uFF1A].*$"),
        Regex("(?i)^\\s*([(\\uFF08].*[)\\uFF09]\\s*)?($PARTS)\\s*\\d*\\s*(repeats?\\s*\\d*\\s*x?\\d*)?\\s*([(\\uFF08].*[)\\uFF09])?\\s*$"),
        Regex("^.{1,80}[(（]\\d{4}[)）]\\s*[—–-]\\s*.{1,60}$"), // a sampled song, credited on its own line
        Regex("^\\s*\\(.*[:\\uFF1A]\\s*\\)\\s*$"), // "(Kanye West (John Legend):)"
    )
    private val NOTE = Regex("(?i)\\b(samples?|adlibs?|ad-libs?|repeats?|\\d+x|x\\d+|instrumental|interpolations?|skit|spoken|$PARTS)\\b")
    private val WHOLE = Regex("^\\s*[(\\uFF08][^)\\uFF09]*[)\\uFF09]\\s*$")
    private val SPEAKER = Regex("^\\s*[A-Z]{1,2}(/[A-Z]{1,2})*[:\\uFF1A]\\s*")
    private val INLINE = Regex("\\s*[\\[\\u3010][^\\]\\u3011]*[\\]\\u3011]")

    private fun unescape(s: String) = if ('&' in s) s.replace("&#39;", "'").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&") else s
    /** Letters that lines are broken between, without spaces: Chinese, Japanese, and the like. */
    private fun standsAlone(c: Char) = c in '\u2E80'..'\u9FFF' || c in '\uF900'..'\uFAFF' || c in '\uFF00'..'\uFFEF'

    /**
     * Every source has its own idea of a word: spaces in front of it, spaces that don't look like one, a whole line as one, or no spaces at
     * all. Afterwards a space is always a plain one at the end of a word, so a line can be broken there.
     */
    fun even(words: List<Word>): List<Word> {
        val out = ArrayList<Word>(words.size)
        for (w in words) {
            // What belongs together, each with the space after it.
            val parts = ArrayList<StringBuilder>()
            var fresh = true
            for (c in w.text) {
                if (c.isWhitespace() || c == '\u00a0') {
                    if (parts.isNotEmpty()) { if (!parts.last().endsWith(" ")) parts.last().append(' ') } else if (out.isNotEmpty() && !out.last().text.endsWith(" ")) out[out.size - 1] = out.last().copy(text = out.last().text + " ")
                    fresh = true
                    continue
                }
                // (A word nobody can fit in a line comes apart too.)
                val long = parts.isNotEmpty() && parts.last().length >= 14 && w.text.length > 24
                if (fresh || standsAlone(c) || parts.isNotEmpty() && standsAlone(parts.last().last()) && c.isLetterOrDigit() || long) parts += StringBuilder()
                fresh = false
                parts.last().append(c)
            }
            fun letters(p: CharSequence) = max(p.trimEnd().length, 1).toDouble()
            val all = parts.sumOf(::letters)
            var at = w.start
            parts.forEachIndexed { i, p ->
                val long = (w.end - w.start) * letters(p) / all
                out += Word(p.toString(), at, at + long, w.row && i == 0)
                at += long
            }
        }
        return out
    }

    private fun isNote(text: String) = NOTES.any { it.containsMatchIn(text) } || WHOLE.containsMatchIn(text) && NOTE.containsMatchIn(text)

    /** Lines as they're shown, from lines as they came. */
    fun clean(lines: List<Line>): List<Line> {
        val out = ArrayList<Line>(lines.size)
        for (line in lines) {
            if (line.isBreak) { out += line; continue }
            val text = unescape(line.text)
            if (text.isNotEmpty() && isNote(text)) continue
            val tidy = INLINE.replace(SPEAKER.replace(text, ""), "").replace("()", "").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            if (tidy.isEmpty() && line.text.isNotBlank()) continue
            var l = line
            if (tidy != l.text) {
                var depth = 0
                var first = true
                val words = l.words.mapNotNull { w ->
                    var kept = buildString { for (c in unescape(w.text)) when (c) { '[', '【' -> depth++; ']', '】' -> depth = max(depth - 1, 0); else -> if (depth == 0) append(c) } }
                    if (first) kept = SPEAKER.replace(kept, "")
                    if (kept.isBlank() || kept.trim() == "()") null else { first = false; w.copy(text = kept) }
                }
                l = l.copy(words = words, text = tidy)
            }
            out += splitVoices(l.copy(words = even(l.words)))
        }
        attachVoices(out)
        // Verses are kept apart by one blank line, not two, and none at the ends.
        fun blank(l: Line) = !l.isBreak && l.time == null && l.text.isEmpty()
        return out.filterIndexed { i, l -> !(blank(l) && i > 0 && blank(out[i - 1])) }.dropWhile(::blank).dropLastWhile(::blank)
    }

    /** "(oh)(yeah)" without a space is one word for some sources: it comes apart between the two, and its time is shared out. */
    private fun apart(words: List<Word>) = words.flatMap { w ->
        val parts = arrayListOf(StringBuilder())
        for (c in w.text) {
            if ((c == '(' || c == '（') && parts.last().let { it.endsWith(")") || it.endsWith("）") }) parts += StringBuilder()
            parts.last().append(c)
        }
        val (n, long) = max(w.text.length, 1).toDouble() to w.end - w.start
        var done = 0
        parts.map { p -> val from = done; done += p.length; Word(p.toString(), w.start + long * from / n, w.start + long * done / n, w.row && from == 0) }
    }

    /** Words in parentheses are a second voice: they move to a smaller line of their own, keeping their times. Each parenthesis gets a row. */
    private fun splitVoices(l: Line): Line {
        if (l.words.none { '(' in it.text || '（' in it.text }) return l
        val (main, back) = ArrayList<Word>() to ArrayList<Word>()
        var depth = 0
        var startsInside: Boolean? = null
        var fresh = false
        for (w in apart(l.words)) {
            val opens = w.text.count { it == '(' || it == '（' }
            val inside = depth > 0 || opens > 0
            fresh = fresh || depth == 0 && opens > 0
            depth = max(depth + opens - w.text.count { it == ')' || it == '）' }, 0)
            val text = w.text.filter { it !in "(（)）" }
            if (text.isBlank()) continue
            if (startsInside == null) startsInside = inside
            if (inside) { back += w.copy(text = text, row = fresh && back.isNotEmpty()); fresh = false } else main += w.copy(text = text)
        }
        return l.copy(words = main, back = back, backFirst = main.isNotEmpty() && startsInside == true)
    }

    /** A line that's all second voice goes with the line before it; at the start of a verse, with the one after. */
    private fun attachVoices(lines: MutableList<Line>) {
        fun takes(l: Line?) = l != null && !l.isBreak && l.words.isNotEmpty() && l.back.isEmpty()
        var i = 0
        while (i < lines.size) {
            val l = lines[i]
            if (l.isBreak || l.words.isNotEmpty() || l.back.isEmpty()) { i++; continue }
            if (i > 0 && takes(lines[i - 1])) {
                lines.removeAt(i)
                lines[i - 1] = lines[i - 1].let { it.copy(back = l.back, backFirst = false, end = max(it.end, l.end)) }
            } else if (takes(lines.getOrNull(i + 1))) {
                lines.removeAt(i)
                lines[i] = lines[i].copy(back = l.back, backFirst = true, time = l.time)
            } else {
                lines[i] = l.copy(words = l.back, back = emptyList())
                i++
            }
        }
    }

    // ---------------------------------------------------------------- where they come from

    private val AGENT = "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Yield/0.1"

    private fun lrclib(t: Track, length: Double): List<Line> {
        var url = "https://lrclib.net/api/get?track_name=${Net.escape(t.title)}&artist_name=${Net.escape(t.primaryArtist)}"
        if (t.album.isNotEmpty() && t.album != "YouTube") url += "&album_name=${Net.escape(t.album)}"
        if (length > 0) url += "&duration=${Math.round(length)}"
        val hit = try { Net.json(url, AGENT) } catch (e: Trouble.Status) { if (e.code == 404) Json(null) else throw e }
        fun read(v: Json, sure: Boolean) = v["syncedLyrics"].str?.takeIf { sure && it.isNotEmpty() }?.let(::parseLrc) ?: v["plainLyrics"].str?.takeIf { it.isNotEmpty() }?.let(::plain)
        read(hit, true)?.let { return it }
        // Only versions as long as the audio: others would drift.
        val all = Net.json("https://lrclib.net/api/search?q=${Net.escape("${t.primaryArtist} ${cleanTitle(t.title)}")}", AGENT).list
        fun fits(v: Json) = length <= 0 || v["duration"].num?.let { abs(it - length) <= 3 } == true
        val best = all.firstOrNull { it["syncedLyrics"].str != null && fits(it) } ?: all.firstOrNull { it["plainLyrics"].str != null }
        return best?.let { read(it, fits(it)) } ?: emptyList()
    }

    /** Every word timed, and every line; and how far its length is from the audio's. */
    private fun netease(t: Track, length: Double): Triple<List<Line>, List<Line>, Double> {
        val from = "Referer" to "https://music.163.com"
        val title = cleanTitle(t.title)
        val found = Net.form("https://music.163.com/api/cloudsearch/pc", listOf("s" to "${t.primaryArtist} $title", "type" to "1", "limit" to "10", "offset" to "0"), from)
        val artists = t.artist.split(',').map(::squash).filter { it.isNotEmpty() }
        fun by(s: Json) = s["ar"].list.mapNotNull { it["name"].str }.map(::squash).any { a -> a.isNotEmpty() && artists.any { it in a || a in it } }
        fun off(s: Json) = if (length > 0) abs((s["dt"].num ?: 0.0) / 1000 - length) else 0.0
        val song = found.at("/result/songs").list.filter { squash(cleanTitle(it["name"].str ?: "")) == squash(title) && by(it) && off(it) <= 3 }.minByOrNull(::off) ?: return Triple(emptyList(), emptyList(), Double.MAX_VALUE)
        val v = Net.json("https://music.163.com/api/song/lyric/v1?id=${song["id"].long}&cp=false&tv=0&lv=0&rv=0&kv=0&yv=0&ytv=0&yrv=0", from)
        val lrc = v.at("/lrc/lyric").str ?: ""
        return Triple(v.at("/yrc/lyric").str?.let { parseYrc(it, lrc) } ?: emptyList(), parseLrc(lrc.lines().filter { l -> LRC.find(l.trim())?.let { CREDIT.containsMatchIn(it.groupValues[3]) } != true }.joinToString("\n")), off(song))
    }

    private fun youtube(video: String): Lyrics? {
        val page = Ytm.post("next", obj("videoId" to video, "isAudioOnly" to true))
        val id = page.findAll("browseId").mapNotNull { it.str }.firstOrNull { it.startsWith("MPLY") } ?: return null
        val v = Net.post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false", obj("browseId" to id, "context" to obj("client" to obj("clientName" to "ANDROID_MUSIC", "clientVersion" to "7.21.50",
            "androidSdkVersion" to 34, "osName" to "Android", "osVersion" to "14", "hl" to "en", "gl" to "US"))), "User-Agent" to "com.google.android.apps.youtube.music/7.21.50 (Linux; U; Android 14) gzip")
        val timed = v.find("timedLyricsData")?.list.orEmpty()
        if (timed.isNotEmpty()) return Lyrics("YouTube Music", 1, withBreaks(timed.map { l ->
            fun at(k: String) = (l["cueRange"][k].str?.toDoubleOrNull() ?: 0.0) / 1000
            val (start, end, text) = Triple(at("startTimeMilliseconds"), at("endTimeMilliseconds"), (l["lyricLine"].str ?: "").trim())
            if (isMusic(text)) Line.pause(start, end) else Line(start, end, text, spread(text, start, end))
        }))
        val text = v.find("musicDescriptionShelfRenderer")?.let { Ytm.text(it["description"]) } ?: ""
        return if (text.isBlank()) null else Lyrics("YouTube Music", 2, plain(text))
    }

    private const val MAX_KEPT_FILES = 2000
    private const val MAX_KEPT_BYTES = 32L shl 20
    private val pool = ThreadPoolExecutor(4, 4, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "lyrics").apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
    private val active = AtomicReference<CompletableFuture<*>?>(null)

    /** Where a downloaded song's lyrics are kept, to have them without the internet. */
    private fun keptFile(t: Track) = File(File(Store.data, "lyrics"), MessageDigest.getInstance("SHA-1").digest(t.key.encodeToByteArray()).take(8).joinToString("") { "%02x".format(it) } + ".json")

    fun kept(t: Track): List<Lyrics>? = keptFile(t).takeIf { it.exists() }?.let { f ->
        runCatching { Json.parse(f.readBytes()).list.map { l -> Lyrics(l["from"].str ?: "", l["kind"].int ?: 2, l["lines"].list.map(Line::read)) }.also { f.setLastModified(System.currentTimeMillis()) } }.getOrNull()
    }
    fun keep(t: Track, all: List<Lyrics>) {
        if (all.isEmpty()) return
        runCatching {
            val f = keptFile(t)
            val dir = f.parentFile!!.apply { mkdirs() }
            val tmp = File(dir, "${f.name}.tmp")
            try {
                tmp.writeText(Json.write(all.map { l -> obj("from" to l.from, "kind" to l.kind, "lines" to l.lines.map { it.json() }) }))
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            } finally { tmp.delete() }
            trimKept(dir, f.name)
        }
    }
    internal fun trimKept(dir: File, keepName: String) {
        val all = dir.listFiles() ?: return
        val now = System.currentTimeMillis()
        var bytes = 0L
        val files = ArrayList<File>(all.size)
        for (f in all) {
            if (f.name.endsWith(".tmp")) { if (now - f.lastModified() > 60_000) f.delete() }
            else { bytes += f.length(); files += f }
        }
        if (files.size <= MAX_KEPT_FILES && bytes <= MAX_KEPT_BYTES) return
        var count = files.size
        for (f in files.sortedBy { it.lastModified() }) {
            if (count <= MAX_KEPT_FILES && bytes <= MAX_KEPT_BYTES) break
            if (f.name == keepName) continue
            bytes -= f.length()
            if (f.delete()) count--
        }
    }
    /** Gets a song's lyrics and keeps them, if they aren't yet. Whether there are any now. */
    fun fetchToKeep(t: Track): Boolean {
        if (!keptFile(t).exists() && t.duration > 1) runCatching { keep(t, fetch(t, t.duration, Yt.known(t))) }
        return keptFile(t).exists()
    }
    fun dropKept(t: Track) { keptFile(t).delete() }
    fun isKept(t: Track) = keptFile(t).exists()

    /** Everything there is for a song of this length, the best first. `first` hears the first timed ones as soon as they're in. */
    fun fetch(t: Track, length: Double, video: String?, first: ((Lyrics) -> Unit)? = null): List<Lyrics> {
        val n = CompletableFuture.supplyAsync({ runCatching { netease(t, length) } }, pool)
        if (first != null) active.getAndSet(n)?.cancel(true)
        try {
            val b = runCatching { lrclib(t, length) }
            val out = ArrayList<Lyrics>()
            fun add(from: String, kind: Int, lines: List<Line>) { clean(lines).let { if (it.isNotEmpty()) out += Lyrics(from, kind, it) } }
            val found = b.getOrDefault(emptyList())
            val timed = found.any { it.time != null }
            if (first != null && timed && !n.isDone) clean(found).let { if (it.isNotEmpty()) first(Lyrics("LRCLIB", 1, it)) }
            val a = n.get()
            val (words, lines, off) = a.getOrDefault(Triple(emptyList(), emptyList(), Double.MAX_VALUE))
            if (off <= 1) add("NetEase", 0, words) // unforgiving: only when the length is the same
            add("LRCLIB", if (timed) 1 else 2, found)
            // Nothing that's sure to fit: YouTube Music's are for the very recording that plays.
            if (out.isEmpty() || out[0].kind == 2) video?.let { v -> runCatching { youtube(v) }.getOrNull() }?.let { out += it.copy(lines = clean(it.lines)) }
            add("NetEase (lines)", 1, lines)
            if (out.isEmpty()) (a.exceptionOrNull() ?: b.exceptionOrNull())?.let { throw it }
            return out.sortedBy { it.kind }
        } finally {
            n.cancel(true)
            if (first != null) active.compareAndSet(n, null)
        }
    }

    /** Lines in another language, through Google Translate. Only when that's switched on. */
    fun translate(lines: List<String>, to: String) = inPlace(lines) { text ->
        Net.form("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&dt=t", listOf("q" to text))[0].list.joinToString("") { it[0].str ?: "" }
    }

    /**
     * Asks for these lines, many at a time, and puts each answer where its line is. Empty ones aren't sent: at the start of a text they get lost, and
     * every line after them had the next one's words. If as many lines don't come back, it's asked in halves.
     */
    fun inPlace(lines: List<String>, ask: (String) -> String): List<String> {
        val out = Array(lines.size) { "" }
        fun some(which: List<Int>) {
            val got = ask(which.joinToString("\n") { lines[it].trim() }).trim('\n').split('\n').map { it.trim() }
            if (got.size == which.size || which.size == 1) which.forEachIndexed { n, i -> out[i] = if (which.size == 1) got.joinToString(" ") else got[n] }
            else { some(which.take(which.size / 2)); some(which.drop(which.size / 2)) }
        }
        lines.indices.filter { lines[it].isNotBlank() }.chunked(40).forEach(::some)
        return out.toList()
    }
}
