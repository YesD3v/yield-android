// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.play

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What's done to the sound: speed and pitch, the same loudness for every song, the equalizer, a room, 8D and the limiter. */
data class Fx(
    val speed: Double = 1.0, val semitones: Double = 0.0, /** The pitch goes along with the speed, like a record. */ val pitchFollows: Boolean = false, val reverb: Double = 0.0,
    /** 0 a room, 1 a hall, 2 space. */ val room: Int = 1, val orbit: Boolean = false, val orbitSeconds: Double = 10.0, val eqOn: Boolean = false, val eq: List<Double> = List(5) { 0.0 },
    val level: Boolean = false, val levelTarget: Double = -14.0,
) {
    val pitch get() = 2.0.pow(semitones / 12) * if (pitchFollows) speed else 1.0
    val eqWorks get() = eqOn && eq.any { abs(it) > 0.01 }
    fun mayPeak(leveled: Boolean) = level && leveled || reverb > 0 || orbit || eqWorks
}

val BANDS = doubleArrayOf(60.0, 230.0, 910.0, 3600.0, 14000.0)

/** Stereo frames waiting in line. */
class Line(room: Int = 1 shl 15) {
    var data = FloatArray(room)
    private var start = 0
    private var end = 0
    val frames get() = (end - start) / 2
    fun at(i: Int, c: Int) = data[start + i * 2 + c]
    /** Room for this many more samples; where they go. */
    fun grow(n: Int): Int {
        if (end + n > data.size) {
            val have = end - start
            if (have + n > data.size) data = data.copyInto(FloatArray(max(data.size * 2, have + n)), 0, start, end) else data.copyInto(data, 0, start, end)
            start = 0; end = have
        }
        return end
    }
    fun grown(n: Int) { end += n }
    fun push(l: Float, r: Float) { val i = grow(2); data[i] = l; data[i + 1] = r; end += 2 }
    fun take(out: FloatArray, at: Int, samples: Int): Int { val n = min(samples, end - start); data.copyInto(out, at, start, start + n); start += n; return n }
    fun drop(n: Int) { start = min(start + n * 2, end) }
    fun clear() { start = 0; end = 0 }
}

/**
 * The sound is cut into short overlapping pieces, laid out closer together or further apart (each one taken from where it best continues the
 * last, so there are no clicks), then resampled for the pitch.
 */
class Stretch(rate: Int) {
    private val overlap = rate / 100
    private val seek = rate * 16 / 1000
    private val sequence = rate * 60 / 1000
    private val input = Line()
    private val mid = Line()
    private val tail = FloatArray(overlap * 2)
    private var hasTail = false
    private var active = false
    private var skip = 0.0
    private var readAt = 0.0

    fun reset() { input.clear(); mid.clear(); hasTail = false; active = false; skip = 0.0; readAt = 0.0 }

    /** Frames of the song that were read but not handed on yet, so positions stay exact. */
    fun held(speed: Double, pitch: Double) = if (active) input.frames + mid.frames * speed / pitch else 0.0

    /** Fills `out` from `from`; how many samples there were. */
    /** `over`: nothing comes after what's in `from`, so what's too short for another piece goes out as it is. */
    fun read(out: FloatArray, want: Int, speed: Double, pitch: Double, from: Line, over: Boolean = false): Int {
        val wanted = abs(speed - 1) > 0.001 || abs(pitch - 1) > 0.001
        if (wanted) active = true else if (!active || input.frames == 0 && mid.frames <= 1) { reset(); return from.take(out, 0, want) }
        var done = 0
        while (done < want) {
            done += resample(out, done, want, pitch)
            if (done >= want) break
            if (!wanted) {
                if (input.frames > 0) { drain(); continue }
                reset()
                done += from.take(out, done, want - done)
                break
            }
            if (!piece(speed / pitch, from)) {
                if (!over || input.frames == 0 && from.frames == 0) break
                if (from.frames > 0) { val n = from.frames * 2; val i = input.grow(n); from.take(input.data, i, n); input.grown(n) }
                drain()
            }
        }
        return done
    }

    private fun piece(tempo: Double, from: Line): Boolean {
        val hop = sequence - overlap
        val need = seek + sequence + overlap
        val aim = max(need, (hop * tempo).toInt() + 1)
        if (input.frames < aim) { val n = min(aim - input.frames, from.frames) * 2; val i = input.grow(n); from.take(input.data, i, n); input.grown(n) }
        if (input.frames < need || input.frames < aim && from.frames == 0 && input.frames < (hop * tempo).toInt()) return false // the rest isn't here yet
        val at = if (hasTail) bestStart() else 0
        for (i in 0 until hop) {
            val (l, r) = input.at(at + i, 0) to input.at(at + i, 1)
            if (hasTail && i < overlap) { val m = (i + 0.5f) / overlap; mid.push(tail[i * 2] * (1 - m) + l * m, tail[i * 2 + 1] * (1 - m) + r * m) } else mid.push(l, r)
        }
        for (i in 0 until overlap) { tail[i * 2] = input.at(at + hop + i, 0); tail[i * 2 + 1] = input.at(at + hop + i, 1) }
        hasTail = true
        skip += hop * tempo
        val whole = skip.toInt()
        skip -= whole
        input.drop(whole)
        return true
    }

    /** What's left goes out as it is. */
    private fun drain() {
        for (i in 0 until input.frames) {
            val (l, r) = input.at(i, 0) to input.at(i, 1)
            if (hasTail && i < overlap) { val m = (i + 0.5f) / overlap; mid.push(tail[i * 2] * (1 - m) + l * m, tail[i * 2 + 1] * (1 - m) + r * m) } else mid.push(l, r)
        }
        input.clear()
        hasTail = false
    }

    private fun search(from: Int, to: Int, step: Int, every: Int): Int {
        var best = from
        var top = Double.NEGATIVE_INFINITY
        var s = from
        while (s <= to) {
            var dot = 0.0
            var power = 1e-6
            var i = 0
            while (i < overlap) {
                val a = tail[i * 2] + tail[i * 2 + 1]
                val b = input.at(s + i, 0) + input.at(s + i, 1)
                dot += a * b; power += b * b
                i += every
            }
            val score = dot / sqrt(power)
            if (score > top) { best = s; top = score }
            s += step
        }
        return best
    }
    private fun bestStart(): Int { val near = search(0, seek, 8, 4); return search(max(near - 8, 0), min(near + 8, seek), 1, 2) }

    private fun resample(out: FloatArray, at: Int, end: Int, step: Double): Int {
        val have = mid.frames
        if (abs(step - 1) < 0.0001 && readAt == 0.0) return mid.take(out, at, end - at)
        var o = at
        while (o < end) {
            val i = readAt.toInt()
            if (i + 2 >= have) break
            val t = (readAt - i).toFloat()
            for (c in 0..1) {
                val a = mid.at(max(i - 1, 0), c); val b = mid.at(i, c); val d = mid.at(i + 1, c); val e = mid.at(i + 2, c)
                out[o + c] = b + 0.5f * t * (d - a + t * (2 * a - 5 * b + 4 * d - e + t * (3 * (b - d) + e - a)))
            }
            o += 2
            readAt += step
        }
        // All but the sample before the next one: the curve needs it.
        val used = min(max(readAt.toInt() - 1, 0), have)
        mid.drop(used)
        readAt -= used
        return o - at
    }
}

private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
    companion object {
        fun of(band: Int, rate: Double, db: Double): Biquad {
            val w = 2 * PI * min(BANDS[band], rate * 0.45) / rate
            val (sn, cs) = sin(w) to cos(w)
            val g = 10.0.pow(db / 40)
            if (band == 0 || band == 4) {
                val alpha = sn / 2 * sqrt((g + 1 / g) * (1 / 0.8 - 1) + 2)
                val root = 2 * sqrt(g) * alpha
                val s = if (band == 0) 1.0 else -1.0
                val a0 = (g + 1) + s * (g - 1) * cs + root
                return Biquad(g * ((g + 1) - s * (g - 1) * cs + root) / a0, s * 2 * g * ((g - 1) - s * (g + 1) * cs) / a0, g * ((g + 1) - s * (g - 1) * cs - root) / a0,
                    s * -2 * ((g - 1) + s * (g + 1) * cs) / a0, ((g + 1) + s * (g - 1) * cs - root) / a0)
            }
            val alpha = sn / 2
            val a0 = 1 + alpha / g
            return Biquad((1 + alpha * g) / a0, -2 * cs / a0, (1 - alpha * g) / a0, -2 * cs / a0, (1 - alpha / g) / a0)
        }
    }
}

/** How loud the equalizer makes a pitch, in dB (for drawing its curve). */
fun eqResponse(gains: List<Double>, hz: Double): Double {
    val rate = 48000.0
    val w = 2 * PI * hz / rate
    fun part(c0: Double, c1: Double, c2: Double): Double { val re = c0 + c1 * cos(w) + c2 * cos(2 * w); val im = c1 * sin(w) + c2 * sin(2 * w); return re * re + im * im }
    return (0 until 5).sumOf { i -> Biquad.of(i, rate, gains[i]).let { 10 * log10(part(it.b0, it.b1, it.b2) / part(1.0, it.a1, it.a2)) } }
}

private class Room(val kind: Int, rate: Double, var wet: Float) {
    private val loopMs = doubleArrayOf(37.3, 41.9, 46.7, 53.1, 59.9, 67.3, 74.1, 82.7)
    private val smearMs = doubleArrayOf(4.7, 7.9, 5.3, 8.9)
    // size, seconds until the echoes are gone, how dull the walls are, and until the first echo
    private val shape = when (kind) { 0 -> doubleArrayOf(0.55, 0.9, 0.42, 0.006); 2 -> doubleArrayOf(1.6, 6.0, 0.62, 0.032); else -> doubleArrayOf(1.0, 2.6, 0.52, 0.018) }
    private fun line(n: Double) = FloatArray(Integer.highestOneBit(max(n.toInt() - 1, 1)) shl 1)
    private val length = IntArray(8) { (loopMs[it] * shape[0] * rate / 1000).toInt() or 1 }
    private val loops = Array(8) { line(loopMs[it] * shape[0] * rate / 1000 + 64) }
    private val smears = Array(4) { line(smearMs[it] * rate / 1000 + 8) }
    private val smear = IntArray(4) { (smearMs[it] * rate / 1000).toInt() or 1 }
    private val wait = Array(2) { line(rate / 20) }
    private val first = (shape[3] * rate).toInt()
    private val decay = FloatArray(8) { 10.0.pow(-3.0 * length[it] / rate / shape[1]).toFloat() }
    private val soft = (1 - shape[2]).toFloat()
    private val dull = FloatArray(8)
    private val low = FloatArray(2)
    private val o = FloatArray(8)
    private var at = 1 shl 20
    private var sway = 0.0
    private val ease = 1 - exp(-1.0 / (rate * 0.12)).toFloat()
    private val cut = 1 - exp(-2 * PI * 130 / rate).toFloat() // the bass stays out of it, or it turns to mud
    private val step = 2 * PI * 0.7 / rate

    private fun spread(k: Int, x: Float): Float {
        val l = smears[k]
        val m = l.size - 1
        val y = l[(at - smear[k]) and m] - 0.62f * x
        l[at and m] = x + 0.62f * y
        return y
    }

    fun run(f: FloatArray, n: Int, to: Float) {
        val mask = wait[0].size - 1
        var i = 0
        while (i < n) {
            wet += (to - wet) * ease
            for (c in 0..1) { low[c] += (f[i + c] - low[c]) * cut; wait[c][at and mask] = f[i + c] - low[c] }
            val back = (at - first) and mask
            val a = spread(1, spread(0, wait[0][back]))
            val b = spread(3, spread(2, wait[1][back]))
            // Two of the loops sway by a hair, so the echoes never ring at one note.
            sway += step
            val sw = (sin(sway) * 6 + 7).toFloat()
            var sum = 0f
            for (k in 0 until 8) {
                val l = loops[k]
                val m = l.size - 1
                val heard = if (k == 2 || k == 5) {
                    val far = length[k] + if (k == 2) sw else 14 - sw
                    val whole = far.toInt(); val t = far - whole
                    l[(at - whole) and m] * (1 - t) + l[(at - whole - 1) and m] * t
                } else l[(at - length[k]) and m]
                dull[k] += (heard - dull[k]) * soft
                o[k] = dull[k] * decay[k]
                sum += o[k]
            }
            sum *= 0.25f
            for (k in 0 until 8) loops[k].let { it[at and (it.size - 1)] = (if (k % 2 == 0) a else b) * 0.5f + o[k] - sum }
            val dry = 1 - wet * 0.35f
            f[i] = f[i] * dry + ((o[0] - o[2] + o[4] - o[6]) * 0.9f + o[1] * 0.25f) * wet * 1.5f
            f[i + 1] = f[i + 1] * dry + ((o[1] - o[3] + o[5] - o[7]) * 0.9f + o[0] * 0.25f) * wet * 1.5f
            at++
            i += 2
        }
        sway %= 2 * PI
    }
}

/** The music circles the listener's head. The bass stays in the middle, where it's felt rather than placed. */
private class Orbit(private val rate: Double) {
    private val delay = FloatArray(256)
    private var at = 0
    private var angle = 0.0
    var amount = 0f
    private var low = 0f
    private val dull = FloatArray(2)
    private val glide = 1f / (rate.toFloat() * 0.6f)
    private val bass = 1 - exp(-2 * PI * 140 / rate).toFloat()

    fun run(f: FloatArray, n: Int, on: Boolean, seconds: Double) {
        val step = 2 * PI / (max(seconds, 1.0) * rate)
        var i = 0
        while (i < n) {
            amount = (amount + if (on) glide else -glide).coerceIn(0f, 1f)
            val mid = (f[i] + f[i + 1]) * 0.5f; val side = (f[i] - f[i + 1]) * 0.5f
            low += (mid - low) * bass
            val moving = mid - low
            delay[at] = moving
            val pan = sin(angle).toFloat(); val front = cos(angle).toFloat()
            angle = (angle + step) % (2 * PI)
            val late = 0.00062f * rate.toFloat() * abs(pan)
            val w = late.toInt(); val t = late - w
            val a = delay[(at + 256 - w) and 255]; val b = delay[(at + 255 - w) and 255]
            val far = a + (b - a) * t
            val place = (pan * 0.86 + 1) * PI / 4
            val shade = 0.55f + 0.45f * (front + 0.6f).coerceIn(0f, 1f) // behind the head, highs are shaded
            for (c in 0..1) {
                val ear = if ((pan < 0) == (c == 0)) moving else far
                dull[c] += (ear - dull[c]) * shade
                val out = low + dull[c] * (if (c == 0) cos(place) else sin(place)).toFloat() * 1.36f + (if (c == 0) side else -side) * 0.35f
                f[i + c] += (out * 0.92f - f[i + c]) * amount
            }
            at = (at + 1) and 255
            i += 2
        }
    }
}

/** Keeps the loudest moments under full scale without being heard: it looks 3 ms ahead and lets go slowly. */
private class Limiter(rate: Double) {
    private val ahead = (rate * 0.003).toInt()
    private val line = FloatArray(ahead * 2)
    private val steps = FloatArray(ahead) { 1f }
    // What's coming, lowest first, in a ring.
    private val whenAt = LongArray(ahead + 2)
    private val want = FloatArray(ahead + 2)
    private var head = 0
    private var size = 0
    private var at = 0
    private var now = 0L
    private var held = 1f
    private var sum = ahead.toDouble()
    private val release = 1 - exp(-1.0 / (rate * 0.12)).toFloat()

    fun run(f: FloatArray, n: Int, on: Boolean) {
        val m = want.size
        var i = 0
        while (i < n) {
            val peak = max(abs(f[i]), abs(f[i + 1]))
            val w = if (on && peak > 0.985f) 0.985f / peak else 1f
            while (size > 0 && want[(head + size - 1) % m] >= w) size--
            ((head + size) % m).let { whenAt[it] = now; want[it] = w }
            size++
            if (whenAt[head] + ahead <= now) { head = (head + 1) % m; size-- }
            val low = if (size > 0) want[head] else 1f
            held = if (low < held) low else min(held + (low - held) * release + 1e-7f, 1f)
            sum += held - steps[at]
            steps[at] = held
            var gain = (sum / ahead).toFloat()
            if (gain > 0.99999f) gain = 1f
            val next = if (at + 1 == ahead) 0 else at + 1
            line[at * 2] = f[i]; line[at * 2 + 1] = f[i + 1]
            f[i] = line[next * 2] * gain; f[i + 1] = line[next * 2 + 1] * gain
            at = next
            now++
            i += 2
        }
    }
}

/** Everything after speed and pitch, in order. */
class Chain(private val rate: Double) {
    private var gain = Float.NaN
    private var eq: List<Double>? = null
    private var sides = emptyArray<Array<Biquad>>()
    private var headroom = 1f
    private var room: Room? = null
    private val orbit = Orbit(rate)
    private val limiter = Limiter(rate)
    private val ease = 1 - exp(-1.0 / (rate * 0.5)).toFloat()

    fun run(f: FloatArray, n: Int, fx: Fx, lufs: Double?) {
        // The same loudness: a song that isn't known yet starts as it is and glides to its place.
        val to = 10.0.pow((if (lufs != null && fx.level) (fx.levelTarget - lufs).coerceIn(-24.0, 9.0) else 0.0) / 20).toFloat()
        if (gain.isNaN()) gain = to
        if (gain != to || to != 1f) {
            var i = 0
            while (i < n) { gain += (to - gain) * ease; f[i] *= gain; f[i + 1] *= gain; i += 2 }
            if (abs(gain - to) < 0.0005f) gain = to
        }
        if (fx.eqWorks) {
            if (eq != fx.eq) {
                sides = Array(2) { Array(5) { Biquad.of(it, rate, fx.eq[it]) } }
                headroom = 10.0.pow(-max(fx.eq.max(), 0.0) * 0.5 / 20).toFloat()
                eq = fx.eq
            }
            for (i in 0 until n) { var s = f[i].toDouble(); for (q in sides[i and 1]) s = q.run(s); f[i] = s.toFloat() * headroom }
        } else eq = null
        if (fx.reverb > 0 || room != null) {
            val r = room?.takeIf { it.kind == fx.room } ?: Room(fx.room, rate, room?.wet ?: 0f).also { room = it }
            r.run(f, n, fx.reverb.toFloat())
            if (fx.reverb <= 0 && r.wet < 0.0005f) room = null
        }
        if (fx.orbit || orbit.amount > 0) orbit.run(f, n, fx.orbit, fx.orbitSeconds)
        limiter.run(f, n, fx.mayPeak(lufs != null))
    }
}

/** The levels of what's heard right now, low to high (0..1), from the last 2048 samples. */
class Spectrum(private val bands: Int = 32) {
    private val size = 2048
    private val re = FloatArray(size)
    private val im = FloatArray(size)
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / (size - 1))).toFloat() }
    private val turn = IntArray(size) { Integer.reverse(it) ushr (32 - 11) }
    private val cs = FloatArray(size / 2) { cos(-2 * PI * it / size).toFloat() }
    private val sn = FloatArray(size / 2) { sin(-2 * PI * it / size).toFloat() }
    val out = FloatArray(bands)

    fun of(samples: FloatArray, rate: Double): FloatArray {
        for (i in 0 until size) re[turn[i]] = samples[i] * window[i]
        im.fill(0f)
        var span = 2
        while (span <= size) {
            val half = span / 2
            val jump = size / span
            for (k in 0 until half) {
                val c = cs[k * jump]; val s = sn[k * jump]
                var i = k
                while (i < size) {
                    val j = i + half
                    val r = re[j] * c - im[j] * s; val m = re[j] * s + im[j] * c
                    re[j] = re[i] - r; im[j] = im[i] - m
                    re[i] += r; im[i] += m
                    i += span
                }
            }
            span *= 2
        }
        val lo = 40.0
        val hi = min(16000.0, rate / 2)
        for (b in 0 until bands) {
            val from = max((lo * (hi / lo).pow(b.toDouble() / bands) * size / rate).toInt(), 1)
            val to = min(max((lo * (hi / lo).pow((b + 1.0) / bands) * size / rate).toInt(), from + 1), size / 2)
            var peak = 0f
            for (i in from until to) peak = max(peak, re[i] * re[i] + im[i] * im[i])
            // Highs carry less energy: tilted, so it isn't all bass.
            val db = 20 * log10(sqrt(peak) / size * 4.0 + 1e-9) + 12.0 * b / bands
            out[b] = ((db + 62) / 54).coerceIn(0.0, 1.0).toFloat()
        }
        return out
    }
}
