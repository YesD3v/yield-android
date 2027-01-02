// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.play

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import com.yesd3v.yieldmusic.data.Cache
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.Local
import com.yesd3v.yieldmusic.data.Offline
import com.yesd3v.yieldmusic.data.SongFile
import com.yesd3v.yieldmusic.data.Source
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.Trouble
import com.yesd3v.yieldmusic.data.Yt
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

/** Yield's own effects, as a part of the player: 16-bit or float in, float out. It never has to be switched on or off, so nothing clicks when an effect is. */
/** Surround in stereo: the middle, where the voices are, and what's behind go to both sides. (Left, right, middle, bass, and then pairs.) */
internal inline fun downmix(channels: Int, at: (Int) -> Float): Pair<Float, Float> {
    var l = at(0)
    var r = at(1)
    val mid = if (channels == 4) 0f else at(2) * 0.707f // (four are two pairs)
    l += mid; r += mid
    var i = when { channels == 4 -> 2; channels == 5 -> 3; else -> 4 }
    while (i + 1 < channels) { l += at(i) * 0.707f; r += at(i + 1) * 0.707f; i += 2 }
    if (i < channels) { val b = at(i) * 0.5f; l += b; r += b }
    // (All of them at once are louder than two can be.)
    return l * 0.6f to r * 0.6f
}

@UnstableApi
class Effects : BaseAudioProcessor(), AudioProcessorChain {
    @Volatile var fx = Fx()
    @Volatile var lufs: Double? = null
    private var speed = 1.0
    private var pitch = 1.0
    private var stretch: Stretch? = null
    private var chain: Chain? = null
    private var rate = 0
    private val pending = Line()
    private val block = FloatArray(4096)
    private var into = 0L
    private var outOf = 0L

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT && f.encoding != C.ENCODING_PCM_FLOAT || f.channelCount !in 1..8) throw AudioProcessor.UnhandledAudioFormatException(f)
        return AudioProcessor.AudioFormat(f.sampleRate, 2, C.ENCODING_PCM_FLOAT)
    }
    override fun isActive() = true

    override fun onFlush(m: AudioProcessor.StreamMetadata) {
        if (rate != inputAudioFormat.sampleRate && inputAudioFormat.sampleRate > 0) {
            rate = inputAudioFormat.sampleRate
            stretch = Stretch(rate)
            chain = Chain(rate.toDouble())
        }
        stretch?.reset()
        pending.clear()
        into = 0
        outOf = 0
    }

    override fun queueInput(b: ByteBuffer) {
        val c = inputAudioFormat.channelCount
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val frames = b.remaining() / inputAudioFormat.bytesPerFrame
        if (frames == 0) return
        b.order(ByteOrder.nativeOrder())
        var o = pending.grow(frames * 2)
        val d = pending.data
        val at = b.position()
        val f = if (float) b.asFloatBuffer() else null
        val s = if (float) null else b.asShortBuffer()
        fun one(i: Int) = f?.get(i) ?: (s!!.get(i) / 32768f)
        if (c < 3) for (i in 0 until frames) { d[o++] = one(i * c); d[o++] = one(i * c + c - 1) }
        else for (i in 0 until frames) {
            val base = i * c
            var l = one(base)
            var r = one(base + 1)
            if (c != 4) { val mid = one(base + 2) * 0.707f; l += mid; r += mid }
            var k = when { c == 4 -> 2; c == 5 -> 3; else -> 4 }
            while (k + 1 < c) { l += one(base + k) * 0.707f; r += one(base + k + 1) * 0.707f; k += 2 }
            if (k < c) { val b = one(base + k) * 0.5f; l += b; r += b }
            d[o++] = l * 0.6f
            d[o++] = r * 0.6f
        }
        pending.grown(frames * 2)
        b.position(at + frames * inputAudioFormat.bytesPerFrame)
        into += frames
        work()
    }

    /** The song is over: what the speed changer still held comes out, too. */
    override fun onQueueEndOfStream() { over = true; work(); over = false }
    private var over = false

    private fun work() {
        val s = stretch ?: return
        val all = ((pending.frames + s.held(speed, pitch)) / speed).toInt() + 4096
        val out = replaceOutputBuffer(all * 8)
        val floats = out.asFloatBuffer()
        while (floats.remaining() >= block.size) {
            val n = s.read(block, block.size, speed, pitch, pending, over)
            if (n == 0) break
            chain!!.run(block, n, fx, lufs)
            floats.put(block, 0, n)
            outOf += n / 2
            if (n < block.size) break
        }
        out.position(floats.position() * 4)
        out.flip()
    }

    override fun onReset() { pending.clear(); stretch = null; chain = null; rate = 0 }

    // As the player's processors: it asks for the speed here, and how much of the song a stretch of sound was.
    override fun getAudioProcessors(): Array<AudioProcessor> = arrayOf(this)
    override fun applyPlaybackParameters(p: PlaybackParameters): PlaybackParameters { speed = p.speed.toDouble(); pitch = p.pitch.toDouble(); return p }
    override fun applySkipSilenceEnabled(on: Boolean) = false
    override fun getMediaDuration(played: Long): Long {
        val used = into - (stretch?.held(speed, pitch) ?: 0.0) - pending.frames
        return if (outOf > 4096 && speed != 1.0) (played * (used / outOf)).toLong() else (played * speed).toLong()
    }
    override fun getSkippedOutputFrameCount() = 0L
}

/** What's really heard right now, for everything that moves with the music. It listens to the song on its way to the speakers. */
object Heard {
    private const val SIZE = 1 shl 18 // five seconds
    private val ring = ShortArray(SIZE)
    @Volatile private var rate = 48000
    /** The song's time of the ring's newest sample, and how many there are. */
    @Volatile private var endUs = 0L
    @Volatile private var count = 0L
    @Volatile private var nowUs = 0L
    @Volatile private var nowAt = 0L
    @Volatile var speed = 1f
    @Volatile var on = false
    @Volatile var autoDemand: Boolean = true
    private val watchers = AtomicInteger(0)

    fun demand(delta: Int) {
        if (delta == 0) return
        while (true) {
            val prev = watchers.get()
            val next = (prev + delta).coerceAtLeast(0)
            if (watchers.compareAndSet(prev, next)) {
                if (prev == 0 && next > 0) reset()
                return
            }
        }
    }
    internal val want: Boolean get() = on && (autoDemand || watchers.get() > 0)

    internal fun reset() { count = 0 }
    internal fun write(b: ByteBuffer, us: Long, channels: Int, encoding: Int, rate: Int) {
        this.rate = rate
        val d = b.duplicate().order(ByteOrder.nativeOrder())
        var n = count
        if (encoding == C.ENCODING_PCM_16BIT) {
            val s = d.asShortBuffer()
            val frames = s.remaining() / channels
            for (i in 0 until frames) ring[(n++ and (SIZE - 1L)).toInt()] = if (channels > 1) ((s.get(i * channels) + s.get(i * channels + 1)) / 2).toShort() else s.get(i)
            endUs = us + frames * 1_000_000L / rate
        } else if (encoding == C.ENCODING_PCM_FLOAT) {
            val s = d.asFloatBuffer()
            val frames = s.remaining() / channels
            for (i in 0 until frames) ring[(n++ and (SIZE - 1L)).toInt()] = (s.get(i * channels).coerceIn(-1f, 1f) * 32767).toInt().toShort()
            endUs = us + frames * 1_000_000L / rate
        }
        count = n
    }
    internal fun clock(us: Long) { nowUs = us; nowAt = SystemClock.elapsedRealtimeNanos() }

    val sampleRate get() = rate
    /** How it stands, for the log. */
    fun state() = "on $on, samples $count, ahead ${(endUs - nowUs) / 1000} ms, said ${(SystemClock.elapsedRealtimeNanos() - nowAt) / 1_000_000} ms ago"

    /** The samples up to the one that's heard now, oldest first. False when nothing is. */
    fun read(out: FloatArray): Boolean {
        val n = count
        if (!on || n < out.size) return false
        val ran = ((SystemClock.elapsedRealtimeNanos() - nowAt) / 1000).coerceIn(0, 4_000_000)
        val behind = ((endUs - nowUs - (ran * speed).toLong()) * rate / 1_000_000).coerceIn(0, SIZE - out.size - 8192L)
        val end = n - behind
        if (end < out.size) return false
        for (i in out.indices) out[i] = ring[((end - out.size + i) and (SIZE - 1L)).toInt()] / 32768f
        return true
    }
}

@UnstableApi
private class Tap(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var rate = 48000
    private var last = Long.MIN_VALUE

    override fun configure(c: AudioSink.AudioSinkConfig) {
        channels = max(c.format.channelCount, 1); encoding = c.format.pcmEncoding; rate = max(c.format.sampleRate, 8000)
        super.configure(c)
    }
    override fun handleBuffer(b: ByteBuffer, us: Long, n: Int): Boolean {
        if (Heard.want && us != last) { last = us; Heard.write(b, us, channels, encoding, rate) } // (one that wasn't taken whole comes again)
        return super.handleBuffer(b, us, n)
    }
    override fun getCurrentPositionUs(ended: Boolean) = super.getCurrentPositionUs(ended).also { if (Heard.want && it != AudioSink.CURRENT_POSITION_NOT_SET) Heard.clock(it) }
    override fun flush() { last = Long.MIN_VALUE; Heard.reset(); super.flush() }
}

/** A song's bytes: from its file, or from the one that's still filling. */
@UnstableApi
private class SongSource(private val context: Context) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var file: RandomAccessFile? = null
    private var coming: SongFile? = null
    private var other: DataSource? = null
    private var at = 0L
    private var left = 0L
    @Volatile private var closed = false
    private var streamCompleted = false

    override fun open(spec: DataSpec): Long {
        uri = spec.uri
        closed = false
        streamCompleted = false
        val song = Engine.songs[spec.uri.lastPathSegment] ?: throw IOException("that song isn't in the queue any more")
        transferInitializing(spec)
        when (val s = Yt.audio(song)) {
            is Source.Whole -> {
                Engine.untrackStream(song.key)
                if (Engine.isNetworkWake) Engine.post { Engine.updateWakeMode() }
                if (s.path.startsWith("content:")) {
                    val d = DefaultDataSource(context, false)
                    other = d
                    return d.open(spec.buildUpon().setUri(Uri.parse(s.path)).build())
                } else {
                    file = RandomAccessFile(s.path, "r")
                    left = file!!.length() - spec.position
                }
            }
            is Source.Coming -> {
                Engine.trackStream(song.key, s.song)
                val since = SystemClock.elapsedRealtime()
                // On a slow connection a lead is built up first, so it doesn't stop again right away.
                if (spec.position == 0L) while (!s.song.canStart(SystemClock.elapsedRealtime() - since)) {
                    s.song.failed?.let { throw it }
                    if (closed || Thread.interrupted()) throw IOException("closed")
                    try { s.song.waitFor(s.song.available) { closed || Thread.currentThread().isInterrupted } } catch (_: InterruptedException) { throw IOException("closed") }
                }
                if (s.song.complete) {
                    streamCompleted = true
                    if (Engine.isNetworkWake) Engine.post { Engine.updateWakeMode() }
                }
                coming = s.song
                file = RandomAccessFile(s.song.file, "r")
                left = s.song.length - spec.position
            }
        }
        at = spec.position
        file!!.seek(at)
        if (spec.length != C.LENGTH_UNSET.toLong()) left = min(left, spec.length)
        transferStarted(spec)
        return left
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        other?.let { return it.read(b, off, len) }
        if (len == 0) return 0
        if (left <= 0) return C.RESULT_END_OF_INPUT
        var want = min(len.toLong(), left)
        coming?.let { c ->
            want = min(want, c.waitFor(at) { closed || Thread.currentThread().isInterrupted }.also {
                if (c.complete && !streamCompleted) { streamCompleted = true; Engine.post { Engine.updateWakeMode() } }
                if (it < 0) return C.RESULT_END_OF_INPUT
            })
        }
        val n = file!!.read(b, off, want.toInt())
        if (n < 0) return C.RESULT_END_OF_INPUT
        at += n
        left -= n
        bytesTransferred(n)
        return n
    }
    override fun getUri() = uri
    override fun close() {
        closed = true
        if (!streamCompleted && coming?.complete == true) { streamCompleted = true; Engine.post { Engine.updateWakeMode() } }
        other?.close(); other = null
        file?.close()
        if (file != null) { file = null; transferEnded() }
        coming = null
    }
}

/** The player itself. What plays next is decided by the queue; it only ever knows this song and the one after it, so that one starts without a gap. */
@UnstableApi
object Engine {
    val songs = ConcurrentHashMap<String, Track>()
    private val activeStreams = ConcurrentHashMap<String, SongFile>()
    private val numbers = AtomicLong()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var wakeMode = C.WAKE_MODE_LOCAL
    lateinit var player: ExoPlayer
        private set
    val effects = Effects()
    /** When the song that's starting was asked for: how quick it was is in the log. */
    private var asked = 0L
    @Volatile var startedIn = 0L
        private set

    interface Listener {
        /** The next song took over by itself. */
        fun onNext() {}
        fun onEnded() {}
        fun onTrouble(e: Throwable) {}
        fun onState() {}
        fun onLength(seconds: Double) {}
    }
    var listener: Listener = object : Listener {}

    val ready get() = ::player.isInitialized

    fun open(context: Context) {
        if (ready) return
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(c: Context, float: Boolean, params: Boolean): AudioSink = Tap(DefaultAudioSink.Builder(c).setAudioProcessorChain(effects).setEnableFloatOutput(false).build())
            // It's music: nothing else is ever drawn or shown.
            override fun buildVideoRenderers(c: Context, m: Int, s: androidx.media3.exoplayer.mediacodec.MediaCodecSelector, f: Boolean, h: Handler, l: androidx.media3.exoplayer.video.VideoRendererEventListener, t: Long, out: ArrayList<Renderer>) {}
            override fun buildTextRenderers(c: Context, o: androidx.media3.exoplayer.text.TextOutput, l: Looper, m: Int, out: ArrayList<Renderer>) {}
            override fun buildCameraMotionRenderers(c: Context, m: Int, out: ArrayList<Renderer>) {}
            override fun buildImageRenderers(c: Context, out: ArrayList<Renderer>) {}
        }
        // The kind of file is known by its name, so nobody has to guess it from its first bytes.
        val own = ExtractorsFactory { arrayOf<Extractor>(MatroskaExtractor(SubtitleParser.Factory.UNSUPPORTED), FragmentedMp4Extractor(SubtitleParser.Factory.UNSUPPORTED), Mp4Extractor(SubtitleParser.Factory.UNSUPPORTED)) }
        val any = DefaultExtractorsFactory()
        val factory = ExtractorsFactory { own.createExtractors() + any.createExtractors() }
        player = ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory({ SongSource(context) }, factory).setLoadErrorHandlingPolicy(object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                // Fetching a song tries again by itself where that makes sense. What comes out of it is final: waiting here would only hold up the queue.
                override fun getRetryDelayMsFor(i: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo) = if (generateSequence<Throwable>(i.exception) { it.cause }.any { it is Trouble && it !is Trouble.Down }) C.TIME_UNSET else super.getRetryDelayMsFor(i)
                override fun getMinimumLoadableRetryCount(type: Int) = 1
            }))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 40_000, 120, 900).setPrioritizeTimeOverSizeThresholds(true).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekParameters(SeekParameters.EXACT)
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) { listener.onNext(); updateWakeMode() }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) listener.onEnded()
                if (state == Player.STATE_READY && player.duration != C.TIME_UNSET) listener.onLength(player.duration / 1000.0)
                listener.onState()
            }
            override fun onIsPlayingChanged(on: Boolean) {
                Heard.on = on
                if (on && asked > 0) {
                    startedIn = SystemClock.elapsedRealtime() - asked
                    asked = 0
                    Store.log("play: started in $startedIn ms")
                }
                listener.onState()
            }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) = listener.onState()
            override fun onPlayerError(e: PlaybackException) = listener.onTrouble(generateSequence<Throwable>(e) { it.cause }.last())
        })
    }

    private fun item(t: Track): MediaItem {
        val id = numbers.incrementAndGet().toString()
        songs[id] = t
        return MediaItem.Builder().setMediaId(id).setUri("yield://song/$id").setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album.takeIf { it.isNotEmpty() && it != "YouTube" })
            .setArtworkUri(Links.cover(t)?.let { if (it.startsWith("/")) Uri.fromFile(File(it)) else Uri.parse(it) }).setDurationMs((t.duration * 1000).toLong().takeIf { it > 0 }).setIsPlayable(true).setIsBrowsable(false).build()).build()
    }

    internal val isNetworkWake get() = wakeMode == C.WAKE_MODE_NETWORK
    internal fun trackStream(key: String, song: SongFile) { activeStreams[key] = song }
    internal fun untrackStream(key: String) { activeStreams.remove(key) }

    internal fun needsNetwork(t: Track): Boolean {
        if (t.localPath != null || t.title.isBlank()) return false
        if (Local.better(t) != null || Offline.has(t.key)) return false
        if (Yt.known(t)?.let(Cache::has) == true) return false
        if (activeStreams[t.key]?.let { it.complete && it.failed == null } == true) return false
        return true
    }

    internal fun updateWakeMode() {
        if (!ready) return
        var net = false
        val from = player.currentMediaItemIndex.coerceAtLeast(0)
        for (i in from until player.mediaItemCount) {
            val t = songs[player.getMediaItemAt(i).mediaId]
            if (t != null && needsNetwork(t)) { net = true; break }
        }
        val mode = if (net) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL
        if (wakeMode != mode) { wakeMode = mode; player.setWakeMode(mode) }
    }

    private fun forget() {
        val here = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
        songs.keys.retainAll(here)
        activeStreams.keys.retainAll(songs.values.mapTo(HashSet()) { it.key })
    }

    /** Plays this song now. If it's the one that's ready to come next, it starts at once. */
    fun play(t: Track, from: Double, paused: Boolean) {
        asked = if (paused) 0 else SystemClock.elapsedRealtime()
        val next = player.currentMediaItemIndex + 1
        if (from == 0.0 && next < player.mediaItemCount && songs[player.getMediaItemAt(next).mediaId]?.key == t.key && player.playerError == null) {
            player.seekTo(next, 0)
            player.removeMediaItems(0, next)
        } else {
            player.setMediaItem(item(t), (from * 1000).toLong())
            player.prepare()
        }
        player.playWhenReady = !paused
        forget()
        updateWakeMode()
    }

    /** What comes after this song. */
    fun next(t: Track?) {
        val at = player.currentMediaItemIndex + 1
        if (player.mediaItemCount == 0) return
        if (at < player.mediaItemCount && t != null && songs[player.getMediaItemAt(at).mediaId]?.key == t.key) { updateWakeMode(); return }
        if (at < player.mediaItemCount) player.removeMediaItems(at, player.mediaItemCount)
        if (t != null) player.addMediaItem(item(t))
        forget()
        updateWakeMode()
    }

    /** What played before this song is let go of (after the next one took over by itself). */
    fun tidy() { if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex); forget(); updateWakeMode() }

    fun stop() { player.stop(); player.clearMediaItems(); songs.clear(); activeStreams.clear(); updateWakeMode() }

    fun setFx(fx: Fx) {
        effects.fx = fx
        val p = PlaybackParameters(fx.speed.toFloat(), fx.pitch.toFloat())
        Heard.speed = p.speed
        if (player.playbackParameters != p) player.playbackParameters = p
    }

    private var said = -1L
    private var saidAt = 0L
    private var shown = 0.0
    private var shownAt = 0L
    /**
     * Where the song is, in seconds, for things that move with it. The player itself only looks now and then, sometimes no more than a few times
     * a second; in between it goes on by the clock, and small differences are made up for bit by bit instead of in jumps.
     */
    val position: Double get() {
        val now = SystemClock.elapsedRealtimeNanos()
        val raw = player.currentPosition
        if (raw != said) { said = raw; saidAt = now }
        val speed = player.playbackParameters.speed
        val on = player.isPlaying
        val real = raw / 1000.0 + if (on) ((now - saidAt) / 1e9).coerceAtMost(4.0) * speed else 0.0
        val dt = (now - shownAt) / 1e9
        val next = shown + dt * speed
        shown = if (!on || dt > 0.5 || kotlin.math.abs(real - next) > 0.12) real else next + (real - next) * (dt * 3).coerceAtMost(1.0)
        shownAt = now
        return shown
    }

    fun post(work: () -> Unit) { main.post(work) }

    /** What the playing song is made of, and what's done to it. */
    fun about(): String {
        if (!ready) return "–"
        val f = player.audioFormat
        val fx = effects.fx
        return listOfNotNull(
            f?.let { "${it.sampleMimeType?.substringAfter('/')?.uppercase()?.replace("MP4A-LATM", "AAC") ?: "?"} · ${it.sampleRate / 1000.0} kHz · ${it.channelCount} ch" + if (it.averageBitrate > 0) " · ${it.averageBitrate / 1000} kbps" else "" },
            "started in $startedIn ms",
            "buffered ${((player.bufferedPosition - player.currentPosition) / 1000).coerceAtLeast(0)} s",
            effects.lufs?.let { "%.1f LUFS".format(java.util.Locale.ROOT, it) },
            if (fx.speed != 1.0 || fx.pitch != 1.0) "×%.2f, pitch ×%.2f".format(java.util.Locale.ROOT, fx.speed, fx.pitch) else null,
        ).joinToString("\n")
    }
}
