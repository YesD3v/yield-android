// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.clock
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.lerp
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.LyricsNow
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.Repeat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/** The player, and how far it's up (0..1): it follows the finger. */
@Stable
object Sheet {
    val v = Animatable(0f)
    /** The small one was touched: the big one gets ready, so it's there at once. */
    var near by mutableStateOf(false)
    /** Where the small cover is: the big one grows out of it. */
    var mini by mutableStateOf(Rect.Zero)
    var height = 2000f
    /** 0 the cover, 1 the lyrics, 2 the queue. */
    var mode by mutableIntStateOf(0)
    var sound by mutableStateOf(false)
    var words by mutableStateOf(false)
    /** Where the finger holds the progress bar, in seconds: the lyrics go along. */
    var scrub by mutableStateOf<Double?>(null)

    fun pull(by: Float, scope: CoroutineScope) { val to = (v.value + by / height).coerceIn(0f, 1f); scope.launch { v.snapTo(to) } }
    /** Let go of, with this much speed upwards: it goes where it's nearer to, or where it was thrown. */
    fun settle(speed: Float, scope: CoroutineScope) {
        val up = if (abs(speed) > 700f) speed > 0 else v.value > if (Yield.player) 0.72f else 0.3f
        Yield.player = up
        scope.launch { v.animateTo(if (up) 1f else 0f, springy(300f, 0.92f), speed / height) }
    }
}

/** How loud the phone is. */
@Stable
object Loud {
    var level by mutableFloatStateOf(0.5f)
        private set
    private val m get() = Yield.context.getSystemService(AudioManager::class.java)
    private var most = 15
    private var held = false
    fun look() { if (!held) { most = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC); level = m.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / most } }
    fun set(to: Float, done: Boolean = false) { held = !done; level = to; val n = Math.round(to * most); if (n != m.getStreamVolume(AudioManager.STREAM_MUSIC)) m.setStreamVolume(AudioManager.STREAM_MUSIC, n, 0) }
    @Composable
    fun Watch() = DisposableEffect(Unit) {
        look()
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = look() }
        Yield.context.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, o)
        onDispose { Yield.context.contentResolver.unregisterContentObserver(o) }
    }
}

/** The system's own list of speakers and headphones. */
fun pickOutput(c: Context) {
    if (Build.VERSION.SDK_INT >= 34 && runCatching { MediaRouter2.getInstance(c).showSystemOutputSwitcher() }.getOrDefault(false)) return
    if (Build.VERSION.SDK_INT >= 31 && runCatching { c.sendBroadcast(Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").setPackage("com.android.systemui").putExtra("package_name", c.packageName)) }.isSuccess) return
    runCatching { c.startActivity(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", c.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

@Composable
fun BoxScope.PlayerLayer() {
    val s = Stage.current ?: run { LaunchedEffect(Yield.player) { if (Yield.player) { Yield.player = false; if (Stage.far) openDevices() } }; return }
    LaunchedEffect(Yield.player) { val to = if (Yield.player) 1f else 0f; if (Sheet.v.targetValue != to) Sheet.v.animateTo(to, springy(if (Yield.player) 300f else 340f, 0.9f)) }
    val on by remember { derivedStateOf { Sheet.v.value > 0.0005f } }
    LaunchedEffect(on, Yield.player, Sheet.near) { if (!on && !Yield.player && Sheet.near) { delay(5000); Sheet.near = false } }
    if (!on && !Yield.player && !Sheet.near) return
    CompositionLocalProvider(LocalColors provides Dark) { Player(s) }
    BackHandler(Yield.player && !Yield.full && Yield.menu == null && !Sheet.sound && !Sheet.words) { if (Sheet.mode != 0) Sheet.mode = 0 else Yield.player = false }
}

@Composable
private fun Player(s: Track) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    Loud.Watch()
    val (top, low) = topInset() to bottomInset()
    val m by animateFloatAsState(if (Sheet.mode != 0) 1f else 0f, springy(300f, 0.88f), label = "mode")
    val nested = remember {
        // Lists in it, pulled down past their top, take the whole player along.
        object : NestedScrollConnection {
            private var on = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (!on || available.y >= 0 || Sheet.v.value >= 1f) { if (Sheet.v.value >= 1f) on = false; return Offset.Zero }; Sheet.pull(-available.y, scope); return Offset(0f, available.y) }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero; on = true; Sheet.pull(-available.y, scope); return Offset(0f, available.y) }
            override suspend fun onPreFling(available: Velocity): Velocity { if (!on) return Velocity.Zero; on = false; Sheet.settle(-available.y, scope); return available }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().onSizeChanged { Sheet.height = it.height.toFloat() }) {
        val (w, h) = maxWidth to maxHeight
        // What's under the cover needs this much; the cover gets as much of the rest as it can use.
        val under = 366.dp + low
        val room = h - top - 40.dp - under
        val side = min((w - 52.dp).value, room.value).coerceAtLeast(120f).dp * (Yield.set.coverSize.toFloat() / 100).coerceIn(0.5f, 1f)
        val bigY = top + 40.dp + (room - side) / 2
        val big = with(density) { Rect(Offset(((w - side) / 2).toPx(), bigY.toPx()), Size(side.toPx(), side.toPx())) }
        val head = with(density) { Rect(Offset(22.dp.toPx(), (top + 30.dp).toPx()), Size(56.dp.toPx(), 56.dp.toPx())) }
        val headLow = top + 30.dp + 56.dp + 10.dp
        var chrome by remember { mutableStateOf(true) }
        // (The one on the whole screen lies over it: nothing in here has to move.)
        var covered by remember { mutableStateOf(false) }
        LaunchedEffect(Yield.full) { if (Yield.full) { delay(450); covered = true } else covered = false }
        var touched by remember { mutableIntStateOf(0) }
        val hides = Sheet.mode == 1 && Yield.set.barHides && LyricsNow.lines.isNotEmpty()
        LaunchedEffect(hides, touched, Stage.playing, Sheet.scrub != null) { chrome = true; if (hides && Stage.playing && Sheet.scrub == null) { delay((Yield.set.barSeconds * 1000).toLong()); chrome = false } }
        val bar by animateFloatAsState(if (chrome) 1f else 0f, glide(if (chrome) 260 else 520), label = "chrome")

        Box(Modifier.fillMaxSize().graphicsLayer {
            val v = Sheet.v.value
            translationY = (1 - v) * (size.height + 8.dp.toPx()) // (a little further than the screen's end, so that its edge is gone too)
            if (v < 1f) { clip = true; val r = 34.dp.toPx() * (1 - v).coerceAtMost(0.5f) * 2; shape = RoundedCornerShape(topStart = r, topEnd = r) }
        }.wall().draggable(rememberDraggableState { d -> Sheet.pull(-d, scope) }, Orientation.Vertical, onDragStopped = { Sheet.settle(-it, scope) }).nestedScroll(nested)) {
            if (!covered) Backdrop(player = true)
            // The two that show instead of the cover.
            val part by animateFloatAsState(if (Sheet.mode == 1) 1f else 0f, glide(360), label = "lyrics")
            val part2 by animateFloatAsState(if (Sheet.mode == 2) 1f else 0f, glide(360), label = "queue")
            val tools = 246.dp + low
            if (part > 0.004f && !covered) Box(Modifier.fillMaxSize().padding(top = headLow).graphicsLayer { alpha = part; translationY = (1 - part) * 50.dp.toPx() }) { LyricsView(if (chrome) tools else 30.dp + low, { touched++ }) { chrome = it; if (it) touched++ } }
            if (part2 > 0.004f) Box(Modifier.fillMaxSize().padding(top = headLow).graphicsLayer { alpha = part2; translationY = (1 - part2) * 50.dp.toPx() }) { QueueView(tools) }
            // Their head: the song, small, next to its cover.
            if (m > 0.01f) Row(Modifier.fillMaxWidth().padding(top = top + 30.dp, start = 22.dp + 56.dp + 13.dp, end = 12.dp).height(56.dp).graphicsLayer { alpha = ((m - 0.4f) / 0.6f).coerceIn(0f, 1f); translationY = (1 - m) * 26.dp.toPx() }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Moving(s.title, type(17f, 700), Modifier.weight(1f, false)); Marks(s); LosslessMark(s) }
                    Moving(s.artist, type(14.5f, 500), Modifier.padding(top = 1.dp).tap(0.97f, s.artist) { artistOf(s) }) { it.subtle }
                }
                Box(Modifier.size(44.dp).tap(0.8f, t(if (Stage.isLiked(s)) "Remove from Liked Songs" else "Add to Liked Songs")) { Stage.toggleLike(s) }, Alignment.Center) { Heart(Stage.isLiked(s), 24.dp) { it.text } }
                IconButton(Icons.DOTS_THREE, t("More"), box = 44.dp, icon = 21.dp, ink = { it.text }) { Yield.menu(s) }
            }
            // The handle.
            val colors = LocalColors.current
            Spacer(Modifier.align(Alignment.TopCenter).padding(top = top + 4.dp).size(90.dp, 22.dp).tap(0.9f, t("Close")) { Yield.player = false }.drawBehind { drawRoundRect(colors.p.text.copy(alpha = 0.32f), Offset(center.x - 19.dp.toPx(), center.y - 2.4.dp.toPx()), Size(38.dp.toPx(), 4.8.dp.toPx()), CornerRadius(3.dp.toPx())) })
            Controls(s, Modifier.align(Alignment.BottomCenter).padding(bottom = low + 8.dp), { m }, { bar }, chrome, !covered) { touched++ }
            if (Yield.set.showStats && !Stage.far && !covered) StatsNote(Modifier.align(Alignment.TopStart).padding(top = headLow + 2.dp, start = 16.dp))
        }
        BigCover(s, big, head, { m })
    }
}

private fun artistOf(s: Track) { s.everyone.firstOrNull()?.let(Yield::open) }

/** The cover: out of the small bar to its big place, and from there to the head of the lyrics and the queue. */
@Composable
private fun BigCover(s: Track, big: Rect, head: Rect, mode: () -> Float) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val plays = Stage.playing || Stage.busy
    // Paused, it steps back; when the music goes on it comes forward again.
    val near by animateFloatAsState(if (plays) 1f else 0f, springy(190f, 0.72f), label = "near")
    val aside = remember { Animatable(0f) }
    // A new cover comes in over the old one.
    var old by remember { mutableStateOf<Track?>(null) }
    var now by remember { mutableStateOf(s) }
    val swap = remember { Animatable(1f) }
    LaunchedEffect(s.key) { if (now.key != s.key) { old = now; now = s; swap.snapTo(0f); if (aside.value != 0f) launch { aside.snapTo(0f) }; swap.animateTo(1f, tween(460, easing = Ease)); old = null } }
    val (sw, sh) = with(density) { big.width.toDp() to big.height.toDp() }
    val pr = with(density) { 18.dp.toPx() }
    val (mr, hr) = with(density) { 9.dp.toPx() to 11.dp.toPx() }
    Box(Modifier.size(sw, sh).graphicsLayer {
        val v = Sheet.v.value
        val m = mode()
        val place = Rect(lerp(big.left, head.left, m), lerp(big.top, head.top, m), lerp(big.right, head.right, m), lerp(big.bottom, head.bottom, m))
        val mini = Sheet.mini
        val r = Rect(lerp(mini.left, place.left, v), lerp(mini.top, place.top, v), lerp(mini.right, place.right, v), lerp(mini.bottom, place.bottom, v))
        val step = 1 - 0.16f * (1 - near) * (1 - m) * v
        transformOrigin = TransformOrigin(0f, 0f)
        val k = r.width / size.width
        scaleX = k * step; scaleY = k * step
        translationX = r.left + r.width * (1 - step) / 2 + aside.value * (1 - m)
        translationY = r.top + r.height * (1 - step) / 2
        alpha = if (v <= 0.001f) 0f else 1f
    }.graphicsLayer {
        val m = mode()
        val v = Sheet.v.value
        val k = lerp(Sheet.mini.width, lerp(big.width, head.width, m), v) / size.width
        shape = RoundedCornerShape(lerp(mr, lerp(pr, hr, m), v) / k.coerceAtLeast(0.02f)); clip = true
    }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            if (Sheet.mode != 0) return@awaitEachGesture
            var on = false
            while (true) {
                val e = awaitPointerEvent()
                val c = e.changes.firstOrNull { it.id == d.id } ?: break
                val by = c.position - d.position
                if (!c.pressed) {
                    if (on) {
                        c.consume()
                        val far = size.width * 0.24f
                        val x = aside.value
                        if (abs(x) > far) scope.launch { aside.animateTo(sign(x) * size.width * 1.25f, glide(170)); if (x < 0) Stage.skip() else Stage.previous(); aside.snapTo(-sign(x) * size.width * 0.5f); aside.animateTo(0f, springy(260f, 0.85f)) }
                        else scope.launch { aside.animateTo(0f, springy()) }
                    }
                    break
                }
                if (!on && abs(by.x) > viewConfiguration.touchSlop && abs(by.x) > abs(by.y) * 1.2f && !c.isConsumed) on = true
                if (!on && abs(by.y) > viewConfiguration.touchSlop) break
                if (on) { c.consume(); val x = aside.value + (c.position.x - c.previousPosition.x); scope.launch { aside.snapTo(x) } }
            }
        }
    }.tap(1f, null, held = { Yield.menu(s, at = it) }) { if (Sheet.mode != 0) Sheet.mode = 0 }) {
        // It starts as the small one that's there already, and ends as that again.
        SongCover(now, androidx.compose.ui.graphics.RectangleShape, Modifier.fillMaxSize(), 1080, 160)
        if (!Yield.player) SongCover(now, androidx.compose.ui.graphics.RectangleShape, Modifier.fillMaxSize().graphicsLayer { alpha = (1 - Sheet.v.value * 4).coerceIn(0f, 1f) }, 160)
        old?.let { o -> SongCover(o, androidx.compose.ui.graphics.RectangleShape, Modifier.fillMaxSize().graphicsLayer { alpha = 1 - swap.value }, 1080) }
    }
}

/** Words that don't fit in their place travel to their end, stay there for a moment, and come back. `on`: only while something plays, say. */
@Composable
fun Moving(text: String, style: TextStyle, modifier: Modifier = Modifier, on: Boolean = true, ink: Ink = { it.text }) {
    val colors = LocalColors.current
    /** How much of them doesn't fit. */
    var over by remember(text, style) { mutableFloatStateOf(0f) }
    val x = remember(text, style) { Animatable(0f) }
    val density = LocalDensity.current.density
    LaunchedEffect(text, over, on) {
        if (over < 1.5f || !on) { if (x.value != 0f) x.animateTo(0f, glide(320)); return@LaunchedEffect }
        val way = tween<Float>((over / density * 34).toInt().coerceAtLeast(900), easing = Steady)
        while (true) { delay(1900); x.animateTo(-over, way); delay(1500); x.animateTo(0f, way) }
    }
    Layout({ BasicText(text, Modifier, style, softWrap = false, maxLines = 1, color = ColorProducer { ink(colors.p) }) }, modifier.clipToBounds().then(if (over > 1.5f) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        // Where there's more of them, they fade out.
        val e = 20.dp.toPx().coerceAtMost(size.width / 4)
        val left = (-x.value / e).coerceIn(0f, 1f); val right = ((over + x.value) / e).coerceIn(0f, 1f)
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 1 - left), e / size.width to Color.Black, 1 - e / size.width to Color.Black, 1f to Color.Black.copy(alpha = 1 - right)), blendMode = BlendMode.DstIn)
    } else Modifier)) { m, c ->
        val p = m[0].measure(androidx.compose.ui.unit.Constraints())
        val w = p.width.coerceAtMost(c.maxWidth).coerceAtLeast(c.minWidth)
        val o = (p.width - w).coerceAtLeast(0).toFloat()
        androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { if (o != over) over = o }
        layout(w, p.height) { p.placeWithLayer(0, 0) { translationX = x.value } }
    }
}
/** Sets off and lands gently, and goes evenly in between, so it can be read. */
private val Steady = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.08f, 0.75f, 0.92f)

private val LocalSeekActive = staticCompositionLocalOf { true }

@Composable
private fun Controls(s: Track, modifier: Modifier, mode: () -> Float, bar: () -> Float, there: Boolean, visible: Boolean = true, touch: () -> Unit) {
    val m = mode()
    val colors = LocalColors.current
    val context = LocalContext.current
    val shown by remember { derivedStateOf { Sheet.v.value > 0.001f } }
    Column(modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
        // Its words, under the big cover. With the lyrics up, what can be done with those stands there.
        if (Sheet.mode == 1 && m > 0.6f) Row(Modifier.fillMaxWidth().height(66.dp).graphicsLayer { val b = bar() * ((m - 0.6f) / 0.4f).coerceIn(0f, 1f); alpha = b; translationY = (1 - b) * 24.dp.toPx() }, Arrangement.spacedBy(9.dp, Alignment.End), Alignment.CenterVertically) {
            if (there) {
                GlassButton(Icons.TRANSLATE, t("Translate lyrics"), w = 48.dp, h = 42.dp, on = Yield.set.translateLyrics, busy = LyricsNow.translating) { touch(); Yield.change { copy(translateLyrics = !translateLyrics) }; LyricsNow.translate(true) }
                GlassButton(Icons.TEXT_SIZE, t("Lyrics"), w = 48.dp, h = 42.dp) { touch(); Sheet.words = true }
                GlassButton(Icons.FULL_SCREEN, t("Full screen"), w = 48.dp, h = 42.dp) { Yield.full = true }
            }
        } else Row(Modifier.fillMaxWidth().height(66.dp).graphicsLayer { alpha = (1 - m * 1.8f).coerceIn(0f, 1f); translationY = -m * 40.dp.toPx() }, verticalAlignment = Alignment.CenterVertically) {
            if (m < 0.6f) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Moving(s.title, type(23f, 700, true, 1.08f, 1.22f), Modifier.weight(1f, false)); Marks(s, 8.dp); LosslessMark(s, 8.dp) }
                    Moving(s.artist, type(17f, 500), Modifier.padding(top = 1.dp).tap(0.97f, s.artist) { artistOf(s) }) { it.subtle }
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(46.dp).tap(0.8f, t(if (Stage.isLiked(s)) "Remove from Liked Songs" else "Add to Liked Songs")) { Stage.toggleLike(s) }, Alignment.Center) { Heart(Stage.isLiked(s), 27.dp) { it.text } }
                IconButton(Icons.DOTS_THREE, t("More"), box = 44.dp, icon = 23.dp, ink = { it.text }) { Yield.menu(s) }
            }
        }
        Column(Modifier.then(if (Sheet.mode != 0) Modifier.touching { if (it) touch() } else Modifier).graphicsLayer { val b = bar(); alpha = b; translationY = (1 - b) * 46.dp.toPx() }) {
            Spacer(Modifier.height(10.dp))
            CompositionLocalProvider(LocalSeekActive provides (visible && shown)) { Seek(Modifier.fillMaxWidth()) }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().height(80.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (there || Sheet.mode != 1) {
                    Small(if (Stage.smart) Icons.BOLT else Icons.SHUFFLE, t(if (Stage.smart) "Smart shuffle" else "Shuffle"), Stage.shuffle) { Stage.toggleShuffle() }
                    Box(Modifier.size(64.dp).tap(0.82f, t("Previous")) { Stage.previous() }, Alignment.Center) { Ico(Icons.PREVIOUS, 34.dp) }
                    Box(Modifier.size(74.dp).tap(0.9f, t(if (Stage.playing) "Pause" else "Play")) { Stage.toggle() }.drawBehind { if (!Yield.set.plainPlay) drawCircle(colors.p.play) }, Alignment.Center) { if (Stage.busy) Spinner(32.dp) { if (Yield.set.plainPlay) it.text else it.onAccent } else PlayPause(Stage.playing, if (Yield.set.plainPlay) 46.dp else 36.dp) { if (Yield.set.plainPlay) it.text else it.onAccent } }
                    Box(Modifier.size(64.dp).tap(0.82f, t("Next")) { Stage.skip() }, Alignment.Center) { Ico(Icons.NEXT, 34.dp) }
                    Small(if (Stage.repeat == Repeat.One) Icons.REPEAT_ONE else Icons.REPEAT, t("Repeat"), Stage.repeat != Repeat.Off) { Stage.cycleRepeat() }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Ico(Icons.VOLUME_LOW, 17.dp) { it.subtle }
                Loudness(Modifier.weight(1f).padding(horizontal = 12.dp))
                Ico(Icons.VOLUME, 18.dp) { it.subtle }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (there || Sheet.mode != 1) {
                    val shown = Yield.set.playerButtons.filter { k -> when (k) { "devices" -> Sync.devices.any { it.remote.on }; "sound", "speakers", "sleep" -> !Stage.far; else -> true } }
                    for (k in shown) key(k) { Tool(k, s, shown.size, context) }
                }
            }
        }
    }
}

/** How loud it is: here, or on the device that's controlled. */
@Composable
fun Loudness(modifier: Modifier) {
    val far = Stage.far
    Slide(if (far) Stage.volume else Loud.level, modifier, 34.dp, 5.dp, false, { it.rail.fade(0.7f) }, { it.text.copy(alpha = 0.85f) }, { if (Stage.far) Stage.loud(it, true) else Loud.set(it, true) }) { if (Stage.far) Stage.loud(it, false) else Loud.set(it) }
}

/** One of the buttons that were chosen for the player's bar. What only changes the sound of this phone isn't there while another device is controlled. */
@Composable
private fun RowScope.Tool(k: String, s: Track, many: Int, context: Context) {
    var at by remember { mutableStateOf<Rect?>(null) }
    val wide = Modifier.weight(1f).height(40.dp)
    when (k) {
        "lyrics" -> Small(Icons.LYRICS, t("Lyrics"), Sheet.mode == 1, wide = wide) { Sheet.mode = if (Sheet.mode == 1) 0 else 1 }
        "sound" -> Small(Icons.EQUALIZER, t("Speed and effects"), Sheet.sound, wide = wide) { Sheet.sound = true }
        "speakers" -> Small(Icons.OUTPUT, t("Speakers and headphones"), false, wide = wide) { pickOutput(context) }
        "devices" -> {
            val d = Sync.driven
            if (d == null || many >= 6) Small(iconOfDevice(d), t("Devices"), d != null, { at = it }, wide) { openDevices(at) }
            else {
                // (It says which one it is.)
                val colors = LocalColors.current
                Row(Modifier.weight(2.4f).height(40.dp).whereIs { at = it }.tap(0.94f, t("Devices")) { openDevices(at) }.drawBehind { drawRoundRect(if (colors.p.glass) Color.White.copy(alpha = 0.17f) else colors.p.accent.copy(alpha = 0.16f), cornerRadius = CornerRadius(13.dp.toPx())) }.padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
                    Ico(iconOfDevice(d), 20.dp) { it.accent }
                    Txt(d.name, type(13.5f, 700), Modifier.padding(start = 7.dp)) { it.accent }
                }
            }
        }
        "sleep" -> Small(Icons.MOON, t("Sleep timer"), Play.sleepAt != null || Play.sleepAfter, { at = it }, wide) { sleepMenu(at) }
        "queue" -> Small(Icons.QUEUE, t("Queue"), Sheet.mode == 2, wide = wide) { Sheet.mode = if (Sheet.mode == 2) 0 else 2 }
        "full" -> Small(Icons.FULL_SCREEN, t("Full screen"), false, wide = wide) { Yield.full = true }
        "playlist" -> Small(Icons.NEW_LIST, t("Add to playlist"), false, { at = it }, wide) { Yield.menu = Yield.Menu(Yield.playlistChoices(listOf(s)), at = at) }
        "radio" -> Small(Icons.SPARK, t("Start radio"), false, wide = wide) { Stage.radio(s) }
        "download" -> Small(Icons.DOWNLOAD, t("Download"), com.yesd3v.yieldmusic.data.Offline.has(s.key), { at = it }, wide) { Yield.menu = Yield.Menu(com.yesd3v.yieldmusic.Downloads.items(listOf(s), null), at = at) }
        "share" -> Small(Icons.SHARE, t("Share"), false, wide = wide) { Yield.share(s) }
    }
}

/** One of the player's small buttons: lit, it stands on a plate. */
@Composable
fun Small(i: Icon, label: String, on: Boolean, at: ((Rect) -> Unit)? = null, wide: Modifier = Modifier.size(46.dp, 40.dp), act: () -> Unit) {
    val colors = LocalColors.current
    val v by animateFloatAsState(if (on) 1f else 0f, glide(240), label = "on")
    Box(wide.then(if (at != null) Modifier.whereIs(at) else Modifier).tap(0.84f, label, act = act).drawBehind { if (v > 0) { val w = size.width.coerceAtMost(48.dp.toPx()); drawRoundRect((if (colors.p.glass) Color.White.copy(alpha = 0.17f) else colors.p.accent.copy(alpha = 0.16f)).fade(v), Offset((size.width - w) / 2, 0f), Size(w, size.height), CornerRadius(13.dp.toPx())) } }, Alignment.Center) { Morph(i, 23.dp) { it.text.copy(alpha = 0.78f).mix(it.accent, v) } }
}

fun sleepMenu(at: Rect?) {
    Yield.menu = Yield.Menu(buildList {
        for (n in listOf(5, 15, 30, 45, 60, 90)) add(Item.Do(if (Play.sleepAt?.let { abs((it - System.currentTimeMillis()) / 60_000f - n) < 0.6f } == true) Icons.CHECK else Icons.CLOCK, tf("{0} minutes", n)) { Play.sleepAfter = false; Play.sleep(n); Yield.done(tf("Pauses in {0} minutes", n)) })
        add(Item.Do(if (Play.sleepAfter) Icons.CHECK else Icons.NOTE, t("When this song ends")) { Play.sleep(null); Play.sleepAfter = true; Yield.done(t("Pauses when this song ends")) })
        if (Play.sleepAt != null || Play.sleepAfter) { add(Item.Line); add(Item.Do(Icons.CLOSE, t("Turn it off"), Play.sleepAt?.let { tf("{0} min left", ((it - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)) } ?: "") { Play.sleepAfter = false; Play.sleep(null) }) }
    }, at = at)
}

/** How far along the song is. It gets thicker under the finger, and only goes there when it's let go of. */
@Composable
fun Seek(modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    val at = position(120, LocalSeekActive.current)
    var held by remember { mutableStateOf(false) }
    // Let go of, it stays there until the player has got there too.
    LaunchedEffect(held, Sheet.scrub) { if (!held && Sheet.scrub != null) { delay(450); Sheet.scrub = null } }
    val big by animateFloatAsState(if (held) 1f else 0f, springy(520f, 0.75f), label = "seek")
    val shown by remember { derivedStateOf { Sheet.scrub ?: at.value } }
    Column(modifier) {
        Spacer(Modifier.fillMaxWidth().height(26.dp).pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown()
                d.consume()
                val start = if (Stage.length > 0) (shown / Stage.length).toFloat().coerceIn(0f, 1f) else 0f
                var v = start
                held = true
                var moved = false
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    c.consume()
                    if (!c.pressed) { if (!moved) v = (d.position.x / size.width).coerceIn(0f, 1f); break }
                    if (!moved && abs(c.position.x - d.position.x) > viewConfiguration.touchSlop / 2) moved = true
                    if (moved) { v = (v + (c.position.x - c.previousPosition.x) / size.width).coerceIn(0f, 1f); Sheet.scrub = v * Stage.length }
                }
                val to = v * Stage.length
                Sheet.scrub = to
                held = false
                Stage.seek(to)
            }
        }.drawBehind {
            val p = colors.p
            val th = 6.dp.toPx() * (1 + 0.85f * big)
            val out = 4.dp.toPx() * big
            val y = center.y - th / 2
            val v = if (Stage.length > 0) (shown / Stage.length).toFloat().coerceIn(0f, 1f) else 0f
            val load = if (Stage.length > 0) (Stage.buffered / Stage.length).toFloat().coerceIn(0f, 1f) else 0f
            val full = size.width + 2 * out
            drawRoundRect(p.rail.fade(0.62f), Offset(-out, y), Size(full, th), CornerRadius(th / 2))
            if (load > v) drawRoundRect(p.rail.fade(0.5f), Offset(-out, y), Size(full * load, th), CornerRadius(th / 2))
            drawRoundRect(p.accent.mix(p.text, 0.0f), Offset(-out, y), Size((full * v).coerceAtLeast(th), th), CornerRadius(th / 2))
        })
        Row(Modifier.fillMaxWidth().padding(top = 1.dp).graphicsLayer { translationY = 3.dp.toPx() * big }) {
            val a by remember { derivedStateOf { clock(shown) } }
            val b by remember { derivedStateOf { "-" + clock((Stage.length - shown).coerceAtLeast(0.0)) } }
            Txt(a, type(12.5f, 600)) { it.subtle.mix(it.text, big) }
            Spacer(Modifier.weight(1f))
            Txt(b, type(12.5f, 600)) { it.subtle.mix(it.text, big) }
        }
    }
}

/** What the playing song is made of, for those who like to know. */
@Composable
private fun StatsNote(modifier: Modifier) {
    var words by remember { mutableStateOf("") }
    val seen by remember { derivedStateOf { Sheet.v.value > 0.001f } }
    LaunchedEffect(Stage.current?.key, Stage.playing, seen) {
        if (!seen) return@LaunchedEffect
        words = com.yesd3v.yieldmusic.play.Engine.about()
        while (Stage.playing) { delay(1000); words = com.yesd3v.yieldmusic.play.Engine.about() }
    }
    val colors = LocalColors.current
    Txt(words, type(11f, 500, line = 1.45f), modifier.drawBehind { drawRoundRect(Color.Black.copy(alpha = 0.55f), cornerRadius = CornerRadius(10.dp.toPx())) }.padding(horizontal = 11.dp, vertical = 8.dp), 12) { colors.p.text.copy(alpha = 0.86f) }
}
