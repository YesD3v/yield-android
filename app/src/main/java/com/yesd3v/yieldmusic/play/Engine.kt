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
import com.yesd3v.yieldmusic.data.Links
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
        else for (i in 0 until frames) { val (l, r) = downmix(c) { one(i * c + it) }; d[o++] = l; d[o++] = r }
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
private class TapGate(@Volatile var active: Boolean = true)

@UnstableApi
private class Tap(sink: AudioSink, private val gate: TapGate) : ForwardingAudioSink(sink) {
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var rate = 48000
    private var last = Long.MIN_VALUE

    override fun configure(c: AudioSink.AudioSinkConfig) {
        channels = max(c.format.channelCount, 1); encoding = c.format.pcmEncoding; rate = max(c.format.sampleRate, 8000)
        super.configure(c)
    }
    override fun handleBuffer(b: ByteBuffer, us: Long, n: Int): Boolean {
        if (gate.active && us != last) { last = us; Heard.write(b, us, channels, encoding, rate) } // (one that wasn't taken whole comes again)
        return super.handleBuffer(b, us, n)
    }
    override fun getCurrentPositionUs(ended: Boolean) = super.getCurrentPositionUs(ended).also { if (gate.active && it != AudioSink.CURRENT_POSITION_NOT_SET) Heard.clock(it) }
    override fun flush() { last = Long.MIN_VALUE; if (gate.active) Heard.reset(); super.flush() }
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

    override fun open(spec: DataSpec): Long {
        uri = spec.uri
        closed = false
        val song = Engine.songs[spec.uri.lastPathSegment] ?: throw IOException("that song isn't in the queue any more")
        transferInitializing(spec)
        when (val s = Yt.audio(song)) {
            is Source.Whole -> if (s.path.startsWith("content:")) {
                val d = DefaultDataSource(context, false)
                other = d
                return d.open(spec.buildUpon().setUri(Uri.parse(s.path)).build())
            } else {
                file = RandomAccessFile(s.path, "r")
                left = file!!.length() - spec.position
            }
            is Source.Coming -> {
                val since = SystemClock.elapsedRealtime()
                // On a slow connection a lead is built up first, so it doesn't stop again right away.
                if (spec.position == 0L) while (!s.song.canStart(SystemClock.elapsedRealtime() - since)) {
                    s.song.failed?.let { throw it }
                    if (Thread.interrupted()) throw IOException("closed")
                    Thread.sleep(4)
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
        coming?.let { c -> want = min(want, c.waitFor(at) { closed || Thread.currentThread().isInterrupted }.also { if (it < 0) return C.RESULT_END_OF_INPUT }) }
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
    private val numbers = AtomicLong()
    private val main = Handler(Looper.getMainLooper())
    private val ATTRS = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
    private var appContext: Context? = null
    private var handleNoisy = true
    lateinit var player: ExoPlayer
        private set
    var effects = Effects()
        private set
    private var tap: TapGate? = null
    private var standby: ExoPlayer? = null
    private var standbyEffects: Effects? = null
    private var standbyTap: TapGate? = null
    private var standbyTrack: Track? = null
    private var fadeSeconds = 0.0
    private var fadeDurationMs = 0L
    private var fadeElapsedMs = 0L
    private var fadeLastNs = 0L
    private var fading = false
    private var fadeTick: Runnable? = null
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

    private fun buildPlayer(context: Context, fx: Effects, gate: TapGate, focus: Boolean): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(c: Context, float: Boolean, params: Boolean): AudioSink = Tap(DefaultAudioSink.Builder(c).setAudioProcessorChain(fx).setEnableFloatOutput(false).build(), gate)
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
        return ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory({ SongSource(context) }, factory).setLoadErrorHandlingPolicy(object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                // Fetching a song tries again by itself where that makes sense. What comes out of it is final: waiting here would only hold up the queue.
                override fun getRetryDelayMsFor(i: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo) = if (generateSequence<Throwable>(i.exception) { it.cause }.any { it is Trouble && it !is Trouble.Down }) C.TIME_UNSET else super.getRetryDelayMsFor(i)
                override fun getMinimumLoadableRetryCount(type: Int) = 1
            }))
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 40_000, 120, 900).setPrioritizeTimeOverSizeThresholds(true).build())
            .setAudioAttributes(ATTRS, focus)
            .setHandleAudioBecomingNoisy(focus && handleNoisy)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekParameters(SeekParameters.EXACT)
            .build()
    }

    private fun attach(p: ExoPlayer) {
        p.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (p === player && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) listener.onNext()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (p !== player) return
                if (state == Player.STATE_ENDED) {
                    // The fade timer can trail the last tick; let the incoming song take over instead of replaying it from the start.
                    if (fading && standby != null) { finishFade(); return }
                    listener.onEnded()
                }
                if (state == Player.STATE_READY && player.duration != C.TIME_UNSET) {
                    listener.onLength(player.duration / 1000.0)
                    wakeFade()
                }
                listener.onState()
            }
            override fun onIsPlayingChanged(on: Boolean) {
                if (p !== player) return
                Heard.on = on
                if (on && asked > 0) {
                    startedIn = SystemClock.elapsedRealtime() - asked
                    asked = 0
                    Store.log("play: started in $startedIn ms")
                }
                if (on) wakeFade() else if (fading && player.playbackState == Player.STATE_ENDED && standby != null) finishFade() else stopTick()
                listener.onState()
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (p === player) wakeFade()
            }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (p === player) listener.onState() }
            override fun onPlayerError(e: PlaybackException) {
                if (p === player) listener.onTrouble(generateSequence<Throwable>(e) { it.cause }.last())
                else if (p === standby) cancelFade(keepGapless = true)
            }
        })
    }

    fun open(context: Context) {
        if (ready) return
        appContext = context.applicationContext
        val gate = TapGate(active = true)
        tap = gate
        player = buildPlayer(context, effects, gate, focus = true)
        attach(player)
    }

    private fun item(t: Track): MediaItem {
        val id = numbers.incrementAndGet().toString()
        songs[id] = t
        return MediaItem.Builder().setMediaId(id).setUri("yield://song/$id").setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album.takeIf { it.isNotEmpty() && it != "YouTube" })
            .setArtworkUri(Links.cover(t)?.let { if (it.startsWith("/")) Uri.fromFile(File(it)) else Uri.parse(it) }).setDurationMs((t.duration * 1000).toLong().takeIf { it > 0 }).setIsPlayable(true).setIsBrowsable(false).build()).build()
    }

    private fun forget() {
        val here = HashSet<String>()
        for (i in 0 until player.mediaItemCount) here += player.getMediaItemAt(i).mediaId
        standby?.let { s -> for (i in 0 until s.mediaItemCount) here += s.getMediaItemAt(i).mediaId }
        songs.keys.retainAll(here)
    }

    /** Plays this song now. If it's the one that's ready to come next, it starts at once. */
    fun play(t: Track, from: Double, paused: Boolean) {
        cancelFade()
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
    }

    /** What comes after this song. */
    fun next(t: Track?) {
        val at = player.currentMediaItemIndex + 1
        if (player.mediaItemCount == 0) return
        if (at < player.mediaItemCount && t != null && songs[player.getMediaItemAt(at).mediaId]?.key == t.key) return
        if (at < player.mediaItemCount) player.removeMediaItems(at, player.mediaItemCount)
        if (t != null) player.addMediaItem(item(t))
        forget()
    }

    /** Prepares the next song on a standby player to blend in over [seconds]. */
    fun prepareFade(t: Track?, seconds: Double, fx: Fx, lufs: Double?) {
        if (!ready || t == null || seconds <= 0.0) { cancelFade(); return }
        val existing = standby
        if (existing != null && standbyTrack?.key == t.key && existing.playerError == null) {
            fadeSeconds = seconds
            standbyEffects?.fx = fx
            standbyEffects?.lufs = lufs
            val p = PlaybackParameters(fx.speed.toFloat(), fx.pitch.toFloat())
            if (existing.playbackParameters != p) existing.playbackParameters = p
            scheduleTick()
            return
        }
        cancelFade()
        // Clear any gapless item on the active player so it doesn't auto-advance before the crossfade swap.
        val at = player.currentMediaItemIndex + 1
        if (at < player.mediaItemCount) player.removeMediaItems(at, player.mediaItemCount)
        val ctx = appContext ?: return
        val sfx = standbyEffects ?: Effects().also { standbyEffects = it }
        val stap = standbyTap ?: TapGate(active = false).also { standbyTap = it }
        val s = standby ?: buildPlayer(ctx, sfx, stap, focus = false).also { standby = it; attach(it) }
        sfx.fx = fx
        sfx.lufs = lufs
        s.playbackParameters = PlaybackParameters(fx.speed.toFloat(), fx.pitch.toFloat())
        s.volume = 0f
        s.setMediaItem(item(t), 0L)
        s.prepare()
        s.playWhenReady = false
        standbyTrack = t
        fadeSeconds = seconds
        forget()
        scheduleTick()
    }

    private fun stopTick() {
        fadeTick?.let(main::removeCallbacks)
        fadeTick = null
    }

    private fun wakeFade() {
        if (standby != null && fadeSeconds > 0.0 && ready) scheduleTick(0L)
    }

    private fun scheduleTick(delayMs: Long = 50L) {
        stopTick()
        val r = object : Runnable {
            override fun run() {
                if (fadeTick !== this) return
                val nextDelay = tickFade()
                if (fadeTick !== this) return
                if (nextDelay >= 0L) main.postDelayed(this, nextDelay) else fadeTick = null
            }
        }
        fadeTick = r
        main.postDelayed(r, delayMs)
    }

    private fun tickFade(): Long {
        val s = standby ?: run { cancelFade(); return -1L }
        if (fadeSeconds <= 0.0 || !ready) { cancelFade(); return -1L }
        if (!player.isPlaying) { fadeLastNs = 0L; return -1L }
        if (!fading) {
            val dur = player.duration
            val pos = player.currentPosition
            if (dur == C.TIME_UNSET || dur <= 0L) return -1L
            val fadeMs = (fadeSeconds * 1000.0).toLong()
            if (dur < fadeMs * 2L) { cancelFade(keepGapless = true); return -1L }
            val speed = player.playbackParameters.speed.coerceAtLeast(0.5f)
            val realLeftMs = ((dur - pos) / speed).toLong()
            if (realLeftMs > fadeMs + 300L) return (realLeftMs - fadeMs - 250L).coerceAtLeast(50L)
            if (realLeftMs > fadeMs) return 50L
            if (s.playerError != null) { cancelFade(keepGapless = true); return -1L }
            if (s.playbackState != Player.STATE_READY) {
                if (realLeftMs <= 1000L) { cancelFade(keepGapless = true); return -1L }
                return 50L
            }
            if (realLeftMs <= 1000L) { cancelFade(keepGapless = true); return -1L }
            fading = true
            fadeDurationMs = realLeftMs
            fadeElapsedMs = 0L
            fadeLastNs = SystemClock.elapsedRealtimeNanos()
            s.volume = 0f
            s.playWhenReady = true
            return 50L
        }
        val nowNs = SystemClock.elapsedRealtimeNanos()
        if (fadeLastNs != 0L) fadeElapsedMs += ((nowNs - fadeLastNs) / 1_000_000L).coerceAtLeast(0L)
        fadeLastNs = nowNs
        val p = (fadeElapsedMs.toDouble() / fadeDurationMs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
        val theta = p * (Math.PI / 2.0)
        player.volume = kotlin.math.cos(theta).toFloat()
        s.volume = kotlin.math.sin(theta).toFloat()
        if (p >= 1.0) { finishFade(); return -1L }
        return 50L
    }

    private fun finishFade() {
        stopTick()
        val old = player
        val oldFx = effects
        val oldTap = tap
        val nextP = standby ?: return
        val nextFx = standbyEffects ?: return
        val nextTap = standbyTap
        fading = false
        fadeElapsedMs = 0L
        fadeLastNs = 0L
        fadeSeconds = 0.0
        standbyTrack = null
        // Swap active and standby players so the incoming stream becomes primary.
        player = nextP
        effects = nextFx
        tap = nextTap
        standby = old
        standbyEffects = oldFx
        standbyTap = oldTap
        oldTap?.active = false
        nextTap?.active = true
        old.setHandleAudioBecomingNoisy(false)
        old.setAudioAttributes(ATTRS, false)
        nextP.setAudioAttributes(ATTRS, true)
        nextP.setHandleAudioBecomingNoisy(handleNoisy)
        nextP.volume = 1f
        old.volume = 1f
        old.pause()
        old.stop()
        old.clearMediaItems()
        said = -1L
        shown = nextP.currentPosition / 1000.0
        shownAt = SystemClock.elapsedRealtimeNanos()
        forget()
        PlaybackService.swap()
        listener.onNext()
    }

    fun cancelFade(keepGapless: Boolean = false) {
        stopTick()
        val saved = standbyTrack
        fading = false
        fadeElapsedMs = 0L
        fadeLastNs = 0L
        fadeSeconds = 0.0
        standbyTrack = null
        if (ready) player.volume = 1f
        standby?.let { s -> s.pause(); s.stop(); s.clearMediaItems(); s.volume = 1f }
        if (keepGapless && saved != null && ready && player.mediaItemCount > 0) next(saved)
        if (ready) forget()
    }

    fun releaseStandby() {
        cancelFade()
        standby?.release()
        standby = null
        standbyEffects = null
        standbyTap = null
    }

    fun pauseFade(paused: Boolean) {
        if (!fading) return
        if (paused) { fadeLastNs = 0L; stopTick() } else wakeFade()
        standby?.playWhenReady = !paused
    }

    fun setHandleNoisy(on: Boolean) {
        handleNoisy = on
        if (ready) player.setHandleAudioBecomingNoisy(on)
    }

    /** What played before this song is let go of (after the next one took over by itself). */
    fun tidy() { if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex); forget() }

    fun stop() { releaseStandby(); player.stop(); player.clearMediaItems(); songs.clear() }

    fun setFx(fx: Fx) {
        effects.fx = fx
        val p = PlaybackParameters(fx.speed.toFloat(), fx.pitch.toFloat())
        Heard.speed = p.speed
        if (player.playbackParameters != p) {
            player.playbackParameters = p
            wakeFade()
        }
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
