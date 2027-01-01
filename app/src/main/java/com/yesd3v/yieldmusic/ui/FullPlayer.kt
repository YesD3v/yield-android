// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.play.LyricsNow
import com.yesd3v.yieldmusic.play.Repeat
import kotlinx.coroutines.delay

private var window: java.lang.ref.WeakReference<android.app.Activity>? = null
/** Lays the player on the whole screen down, or stands it up, however the phone is held. */
fun turn(wide: Boolean) { window?.get()?.requestedOrientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT }

/**
 * What plays, and nothing else on the whole screen: the cover, the words, and the keys while somebody wants them. It stays until it's closed, the phone stays awake with it, and held sideways it lies down,
 * too. With another device picked it's that one's player.
 */
@Composable
fun FullLayer() {
    val v by animateFloatAsState(if (Yield.full) 1f else 0f, glide(if (Yield.full) 320 else 240), label = "full")
    if (v < 0.002f && !Yield.full) return
    val activity = LocalActivity.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        window = activity?.let { java.lang.ref.WeakReference(it) }
        val w = activity?.window
        val bars = w?.let { WindowCompat.getInsetsController(it, view) }
        w?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        // (Turned only if the phone may turn at all; the button for it does it in any case.)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        onDispose {
            w?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
    BackHandler(Yield.full && Yield.menu == null && !Sheet.words) { Yield.full = false }
    CompositionLocalProvider(LocalColors provides Dark) { Full(Modifier.graphicsLayer { alpha = v; val s = 0.96f + 0.04f * v; scaleX = s; scaleY = s }) }
}

@Composable
private fun Full(modifier: Modifier) {
    var chrome by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    val open = Yield.menu != null || Sheet.words
    LaunchedEffect(touched, Stage.playing, Sheet.scrub != null, open) {
        if (!Stage.playing || Sheet.scrub != null || open) { chrome = true; return@LaunchedEffect }
        delay((Yield.set.barSeconds.coerceAtLeast(2.5) * 1000).toLong())
        chrome = false
    }
    fun touch(show: Boolean) { touched++; chrome = show }
    val shown by rememberUpdatedState(chrome)
    val bar by animateFloatAsState(if (chrome) 1f else 0f, glide(if (chrome) 280 else 520), label = "chrome")
    val s = Stage.current
    BoxWithConstraints(modifier.fillMaxSize().wall().pointerInput(Unit) { detectTapGestures { touch(!shown) } }) {
        Backdrop(player = true)
        val words = LyricsNow.lines.isNotEmpty() || LyricsNow.busy
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
            val (w, h) = maxWidth to maxHeight
            val wide = w > h
            if (s == null) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Ico(iconOfDevice(Sync.driven), 60.dp) { it.faint }
                Txt(t(if (Stage.far) "Nothing is playing there" else "Nothing is playing"), type(16f, 600), Modifier.padding(top = 14.dp)) { it.subtle }
            } else if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 28.dp), if (words) Arrangement.spacedBy(34.dp) else Arrangement.Center, Alignment.CenterVertically) {
                Column(Modifier.fillMaxHeight().width(w * (if (words) 0.4f else 0.56f)), Arrangement.Center, Alignment.CenterHorizontally) {
                    val side by animateFloatAsState(min(h - (if (chrome) 212.dp else 104.dp), w * 0.36f).value.coerceAtLeast(90f), glide(360), label = "side")
                    FullCover(s, side.dp)
                    Title(s, 21f, Modifier.padding(top = 12.dp))
                    if (bar > 0.01f) Keys(Modifier.graphicsLayer { alpha = bar; translationY = (1 - bar) * 26.dp.toPx() }) { touch(true) }
                }
                if (words) Box(Modifier.weight(1f).fillMaxHeight()) { LyricsView(24.dp, { touched++ }) { touch(it) } }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (words) Spacer(Modifier.height(64.dp)) else Spacer(Modifier.weight(1f))
                    FullCover(s, min(w - 56.dp, h * (if (words) 0.38f else 0.5f)))
                    Title(s, 24f, Modifier.padding(horizontal = 28.dp).padding(top = 18.dp))
                    if (words) Box(Modifier.weight(1f).fillMaxWidth()) { LyricsView(if (chrome) 190.dp else 24.dp, { touched++ }) { touch(it) } } else Spacer(Modifier.weight(1.6f))
                }
                if (bar > 0.01f) Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 28.dp).padding(bottom = 22.dp).graphicsLayer { alpha = bar; translationY = (1 - bar) * 50.dp.toPx() }) {
                    Keys(Modifier) { touch(true) }
                    Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) { Ico(Icons.VOLUME_LOW, 17.dp) { it.subtle }; Loudness(Modifier.weight(1f).padding(horizontal = 12.dp)); Ico(Icons.VOLUME, 18.dp) { it.subtle } }
                }
            }
            // What can be done with the screen itself.
            if (bar > 0.01f) Row(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 16.dp).graphicsLayer { alpha = bar; translationY = (bar - 1) * 24.dp.toPx() }, Arrangement.spacedBy(8.dp)) {
                if (Sync.devices.any { it.remote.on }) GlassButton(iconOfDevice(Sync.driven), t("Devices"), on = Stage.far) { touch(true); openDevices() }
                GlassButton(Icons.TRANSLATE, t("Translate lyrics"), on = Yield.set.translateLyrics, busy = LyricsNow.translating) { touch(true); Yield.change { copy(translateLyrics = !translateLyrics) }; LyricsNow.translate(true) }
                GlassButton(Icons.TEXT_SIZE, t("Lyrics")) { touch(true); Sheet.words = true }
                GlassButton(Icons.AGAIN, t("Turn")) { touch(true); turn(!wide) }
                GlassButton(Icons.LEAVE_FULL_SCREEN, t("Close")) { Yield.full = false }
            }
        }
    }
}

@Composable
private fun FullCover(s: Track, side: Dp) {
    val near by animateFloatAsState(if (Stage.playing || Stage.busy) 1f else 0.9f, springy(190f, 0.72f), label = "near")
    Box(Modifier.size(side).graphicsLayer { scaleX = near; scaleY = near }) { SongCover(s, RoundedCornerShape(20.dp), Modifier.fillMaxSize(), 1080, 160) }
}

@Composable
private fun Title(s: Track, size: Float, modifier: Modifier) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Moving(s.title, type(size, 700, true, 1.08f, 1.2f), Modifier.weight(1f, false), Stage.playing); Marks(s) }
        Moving(s.artist, type(size * 0.72f, 500), Modifier.padding(top = 1.dp), Stage.playing) { it.subtle }
    }
    val on = Stage.isLiked(s)
    Box(Modifier.size(44.dp).tap(0.8f, t(if (on) "Remove from Liked Songs" else "Add to Liked Songs")) { Stage.toggleLike(s) }, Alignment.Center) { Heart(on, 24.dp) { it.text } }
}

@Composable
private fun Keys(modifier: Modifier, touch: () -> Unit) = Column(modifier) {
    val colors = LocalColors.current
    Seek(Modifier.fillMaxWidth())
    Row(Modifier.fillMaxWidth().height(66.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Small(if (Stage.smart) Icons.BOLT else Icons.SHUFFLE, t(if (Stage.smart) "Smart shuffle" else "Shuffle"), Stage.shuffle) { touch(); Stage.toggleShuffle() }
        Box(Modifier.size(56.dp).tap(0.82f, t("Previous")) { touch(); Stage.previous() }, Alignment.Center) { Ico(Icons.PREVIOUS, 30.dp) }
        Box(Modifier.size(62.dp).tap(0.9f, t(if (Stage.playing) "Pause" else "Play")) { touch(); Stage.toggle() }.drawBehind { if (!Yield.set.plainPlay) drawCircle(colors.p.play) }, Alignment.Center) {
            if (Stage.busy) Spinner(28.dp) { if (Yield.set.plainPlay) it.text else it.onAccent } else PlayPause(Stage.playing, if (Yield.set.plainPlay) 40.dp else 30.dp) { if (Yield.set.plainPlay) it.text else it.onAccent }
        }
        Box(Modifier.size(56.dp).tap(0.82f, t("Next")) { touch(); Stage.skip() }, Alignment.Center) { Ico(Icons.NEXT, 30.dp) }
        Small(if (Stage.repeat == Repeat.One) Icons.REPEAT_ONE else Icons.REPEAT, t("Repeat"), Stage.repeat != Repeat.Off) { touch(); Stage.cycleRepeat() }
    }
}

// ---------------------------------------------------------------- the player's buttons

/** What each of them looks like, and what it's called. */
private val PLAYER_BUTTONS: Map<String, Pair<Icon, String>> = mapOf(
    "lyrics" to (Icons.LYRICS to "Lyrics"), "sound" to (Icons.EQUALIZER to "Speed and effects"), "speakers" to (Icons.OUTPUT to "Speakers and headphones"), "devices" to (Icons.COMPUTER to "Devices"), "sleep" to (Icons.MOON to "Sleep timer"),
    "queue" to (Icons.QUEUE to "Queue"), "full" to (Icons.FULL_SCREEN to "Full screen"), "playlist" to (Icons.NEW_LIST to "Add to playlist"), "radio" to (Icons.SPARK to "Start radio"), "download" to (Icons.DOWNLOAD to "Download"), "share" to (Icons.SHARE to "Share"),
)

/** Which buttons are in the player's bar: a tap puts one in, or takes it out, and the ones in it are moved by their handle. */
@Composable
fun ButtonsSheet() = Drawer(Unit.takeIf { Yield.choosing }, { Yield.choosing = false }) {
    DrawerHead(t("Buttons in the player"), { Yield.choosing = false })
    val on = Yield.set.playerButtons
    val high = 54.dp
    val step = with(LocalDensity.current) { high.toPx() }
    /** The one under the finger, and how far it's from its place. */
    var held by remember { mutableStateOf<String?>(null) }
    var off by remember { mutableFloatStateOf(0f) }
    @Composable
    fun Head(s: String) = Txt(t(s), type(14f, 700), Modifier.padding(start = 22.dp, top = 14.dp, bottom = 4.dp)) { it.subtle }
    @Composable
    fun Line(k: String, isOn: Boolean) {
        val (icon, name) = PLAYER_BUTTONS[k] ?: return
        Row(Modifier.fillMaxWidth().zIndex(if (held == k) 1f else 0f).graphicsLayer { if (held == k) { translationY = off; scaleX = 1.02f; scaleY = 1.02f } }.height(high).tap(0.985f, t(name)) {
            if (isOn) Yield.change { copy(playerButtons = playerButtons - k) }
            else if (on.size >= Settings.MOST_BUTTONS) Yield.tell(tf("{0} buttons fit at most. Take one out first", Settings.MOST_BUTTONS))
            else Yield.change { copy(playerButtons = playerButtons + k) }
        }.padding(start = 20.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Check(isOn)
            Ico(icon, 22.dp, Modifier.padding(start = 16.dp)) { it.accent }
            Txt(t(name), type(16.5f, 600), Modifier.weight(1f).padding(start = 14.dp))
            if (isOn) Box(Modifier.size(44.dp).pointerInput(k) {
                detectDragGestures({ held = k; off = 0f }, { held = null; off = 0f }, { held = null; off = 0f }) { c, d ->
                    c.consume()
                    off += d.y
                    val all = Yield.set.playerButtons
                    val i = all.indexOf(k)
                    val to = if (off > step / 2) i + 1 else if (off < -step / 2) i - 1 else i
                    if (i >= 0 && to != i && to in all.indices) { off += if (to > i) -step else step; Yield.change { copy(playerButtons = all.toMutableList().apply { add(to, removeAt(i)) }) } }
                }
            }, Alignment.Center) { Ico(Icons.HANDLE, 22.dp) { it.faint } }
        }
    }
    if (on.isNotEmpty()) Head("In the player")
    for (k in on) key(k) { Line(k, true) }
    val rest = Settings.BUTTONS.filter { it !in on }
    if (rest.isNotEmpty()) Head("More buttons")
    for (k in rest) key(k) { Line(k, false) }
    Spacer(Modifier.height(12.dp))
}
