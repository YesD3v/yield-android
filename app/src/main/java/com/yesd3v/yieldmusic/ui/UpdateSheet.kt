// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.BuildConfig
import com.yesd3v.yieldmusic.Updates
import com.yesd3v.yieldmusic.Updates.Step
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The download mark: an arrow over a line. While something is on its way the line draws in, the arrow shrinks into a turning circle of dots
 * that light up as it comes, and at the end the circle closes and a check is written into it.
 */
@Composable
fun DownloadMark(side: Dp, going: Boolean, paused: Boolean, part: Float?, done: Boolean, modifier: Modifier = Modifier, dots: Int = 24) {
    val colors = LocalColors.current
    val ring by animateFloatAsState(if (done || going || paused) 1f else 0f, glide(320), label = "ring")
    val glow by animateFloatAsState(if (paused) 0.55f else 1f, glide(320), label = "glow")
    val check by animateFloatAsState(if (done) 1f else 0f, glide(if (done) 700 else 200), label = "check")
    val lit by animateFloatAsState((part ?: 1f).coerceIn(0f, 1f), glide(300), label = "lit")
    val speed = remember { Animatable(0f) }
    LaunchedEffect(going && !done) { if (going && !done) speed.snapTo(1f) else speed.animateTo(0f, glide(640)) }
    var turn by remember { mutableFloatStateOf(0f) }
    val active by rememberUpdatedState(going && !done)
    LaunchedEffect(Unit) {
        snapshotFlow { active || speed.value > 0.001f }.collectLatest { on ->
            if (!on) return@collectLatest
            var last = 0L
            while (active || speed.value > 0.001f) withFrameNanos { n ->
                if (last > 0 && speed.value > 0.001f) turn = (turn + (n - last) / 1e9f / 3.2f * speed.value) % 1f
                last = n
            }
        }
    }
    val arrow = remember { Path() }
    val whole = remember { Path() }
    val out = remember { Path() }
    val measure = remember { PathMeasure() }
    Spacer(modifier.size(side).drawBehind {
        val c = colors.p.accent
        val s = size.width / 26
        val slim = if (s > density) (s / density).pow(-0.3f) else 1f
        val k = 20f / 24 * s
        val z = k * (1 - 0.2f * ring)
        val (x, y) = center.x to center.y
        if (check < 0.45f) {
            val ink = c.fade(1 - check / 0.45f)
            fun at(ax: Float, ay: Float) = Offset(x + (ax - 12) * z, y + (ay - (12 - 2.5f * ring)) * z)
            val w = 2.1f / (1 - 0.1f * ring) * slim * z
            arrow.rewind()
            arrow.moveTo(at(12f, 3.5f).x, at(12f, 3.5f).y); arrow.lineTo(at(12f, 15.5f).x, at(12f, 15.5f).y)
            arrow.moveTo(at(7f, 10.5f).x, at(7f, 10.5f).y); arrow.lineTo(at(12f, 15.5f).x, at(12f, 15.5f).y); arrow.lineTo(at(17f, 10.5f).x, at(17f, 10.5f).y)
            drawPath(arrow, ink, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (check > 0.3f) {
            whole.rewind()
            whole.moveTo(x + (7.2f - 12) * z, y + 0.4f * z); whole.lineTo(x - 1.5f * z, y + 3.7f * z); whole.lineTo(x + 4.8f * z, y - 3.1f * z)
            measure.setPath(whole, false)
            out.rewind()
            measure.getSegment(0f, measure.length * (check - 0.3f) / 0.7f, out, true)
            drawPath(out, c, style = Stroke(2.4f * z * slim, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (ring < 0.999f) { val half = 7.5f * k * (1 - ring); drawLine(c.fade(1 - ring), Offset(x - half, y + 8 * k), Offset(x + half, y + 8 * k), 2.1f * k * slim, StrokeCap.Round) }
        if (ring <= 0.001f) return@drawBehind
        val radius = (size.width / 2 - 1.3f * s) * (0.7f + 0.3f * ring)
        val shown = ring * glow * (1 - check)
        val n = dots.toFloat()
        val dot = 1.15f * s * sqrt(12 / n)
        if (shown > 0.01f) for (d in 0 until dots) {
            val at = (turn + d / n) % 1f
            // The circle turns, but what's lit of it stays put: each dot lights up past the top, and fades where it ends.
            val on = if (part == null) 1f else minOf((lit * (n + 1) - at * n).coerceIn(0f, 1f), maxOf(at * n, (lit - 1) * n + 1).coerceIn(0f, 1f))
            val a = at * 2 * PI.toFloat()
            drawCircle(c.fade(shown * (0.26f + 0.74f * on)), dot * (0.7f + 0.3f * on), Offset(x + radius * sin(a), y - radius * cos(a)))
        }
        if (check > 0.01f) drawCircle(c.fade(check * ring), radius, style = Stroke(1.9f * k * slim))
    })
}

/** A release's news. They're Markdown: headings, bullets and **bold** are drawn; the rest is plain text. */
@Composable
private fun Notes(text: String) {
    val colors = LocalColors.current
    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
        var first = true
        for (raw in text.ifBlank { t("Fixes and improvements.") }.lines()) {
            val l = raw.trim().replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1").replace("`", "")
            if (l.isEmpty()) continue
            val heading = l.startsWith("#")
            val point = l.startsWith("- ") || l.startsWith("* ")
            val words = l.trimStart('#', ' ').let { if (point) it.drop(2) else it }
            val said = buildAnnotatedString { words.split("**").forEachIndexed { i, s -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight(700))) { append(s) } else append(s) } }
            Row(Modifier.padding(top = if (first) 0.dp else if (heading) 15.dp else if (point) 5.dp else 8.dp)) {
                if (point) Spacer(Modifier.padding(top = 8.dp, end = 10.dp, start = 2.dp).size(5.dp).drawBehind { drawCircle(colors.p.accent) })
                androidx.compose.foundation.text.BasicText(said, style = if (heading) type(if (l.startsWith("## ")) 16.5f else 15f, 700, true) else type(14f, 500, line = 1.42f), color = androidx.compose.ui.graphics.ColorProducer { if (heading) colors.p.text else colors.p.subtle })
            }
            first = false
        }
    }
}

/** The update's sheet: what it is, what's new in it, and what can be done with it. */
@Composable
fun UpdateSheet() = Drawer(Updates.info.takeIf { Updates.shown }, { Updates.shown = false }, false) { i ->
    val s = Updates.step
    val colors = LocalColors.current
    val main = when (s) {
        Step.Found -> if (Updates.error != null) "Try again" else "Download"
        Step.Getting, Step.Waiting -> "Pause"
        Step.Paused -> "Carry on"
        Step.Ready -> "Install now"
        Step.Allow -> "Allow"
        Step.Installed -> "Close"
        else -> ""
    }
    fun go() = when (s) { Step.Found, Step.Paused -> Updates.get(); Step.Getting, Step.Waiting -> Updates.pause(); Step.Ready -> Updates.install(); Step.Allow -> Updates.allow(); else -> Updates.shown = false }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        DownloadMark(84.dp, s == Step.Getting || s == Step.Checking || s == Step.Installing, s == Step.Paused || s == Step.Waiting, Updates.part.takeIf { s == Step.Getting || s == Step.Paused || s == Step.Waiting }, s == Step.Ready || s == Step.Allow || s == Step.Installed, Modifier.padding(top = 12.dp).tap(0.94f, t(main.ifEmpty { "Update" })) { go() })
        Txt(i.title, type(26f, 700, true, 1.1f, align = TextAlign.Center), Modifier.padding(top = 14.dp, start = 16.dp, end = 16.dp))
        if (i.tagline.isNotEmpty()) Txt(i.tagline, type(15f, 500, align = TextAlign.Center), Modifier.padding(horizontal = 20.dp), 2)
        Txt(Updates.line, type(13.5f, 500, align = TextAlign.Center), Modifier.padding(top = 5.dp, start = 16.dp, end = 16.dp)) { it.subtle }
        Updates.error?.let { Txt(it, type(13.5f, 600, line = 1.35f, align = TextAlign.Center), Modifier.padding(top = 8.dp, start = 24.dp, end = 24.dp), 5) { p -> p.warn } }
    }
    // What's new, or what Android wants to know first.
    val scroll = rememberScrollState()
    Column(Modifier.padding(horizontal = 14.dp, vertical = 14.dp).fillMaxWidth().weight(1f, false).heightIn(min = 90.dp).drawBehind { val r = 18.dp.toPx(); drawRoundRect(colors.p.card, cornerRadius = CornerRadius(r)); edge(colors.p.edge, r) }.slimBar(scroll, colors).clipToBounds().verticalScroll(scroll, overscrollEffect = rememberRubber())) {
        if (s == Step.Allow) Words(t("Android wants to know first whether Yield may install its own updates. Tap Allow, turn on “Allow from this source” and come back: it goes on by itself."))
        else Notes(i.notes)
    }
    val hint = when (s) {
        Step.Found -> "Your library, playlists and settings stay as they are."
        Step.Getting, Step.Paused, Step.Waiting, Step.Checking -> "Hide this and keep listening. If it's cut off, it picks up where it was."
        Step.Ready, Step.Allow -> "Yield closes for a moment and opens again, and your song carries on."
        Step.Installing -> "If Google Play Protect asks about Yield, let it check the app. Yield opens again by itself."
        else -> ""
    }
    if (hint.isNotEmpty()) Txt(t(hint), type(12.8f, 500, line = 1.35f, align = TextAlign.Center), Modifier.fillMaxWidth().padding(horizontal = 26.dp), 3) { it.subtle }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 13.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val other = when (s) { Step.Found, Step.Allow -> "Not now"; Step.Ready -> "Later"; Step.None, Step.Installed -> ""; else -> "Hide" }
        if (other.isNotEmpty()) Pill(t(other), null, Modifier.weight(1f), false, 48.dp) { Updates.shown = false }
        if (main.isNotEmpty()) Pill(t(main), null, Modifier.weight(1f), true, 48.dp) { go() }
    }
    val link = when (s) { Step.Found -> "Skip this version"; Step.Getting, Step.Paused, Step.Waiting -> "Cancel"; else -> "" }
    if (link.isNotEmpty()) Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp).tap(0.95f, t(link)) { if (s == Step.Found) Updates.skip() else Updates.drop() }.padding(horizontal = 18.dp, vertical = 9.dp)) { Txt(t(link), type(14f, 600)) { it.subtle } }
}

/** Settings, About: which version this is, whether there's a newer one, and whether it may be fetched by itself. */
@Composable
fun UpdateRows() = Group {
    SetRow(Icons.AGAIN, "Yield ${BuildConfig.VERSION_NAME}", Updates.status) { if (Updates.looking) Spinner(20.dp) else Pill(t(if (Updates.some) "Open" else "Check now"), h = 36.dp, size = 13.5f, radius = 12.dp) { if (Updates.some) Updates.shown = true else Updates.look(true) } }
    SwitchRow(Icons.DOWNLOAD, "Download updates automatically", "On Wi-Fi only. They never go in on their own: you say when", Yield.set.updatesAuto) { Yield.change { copy(updatesAuto = it) }; if (it && Updates.step == Step.Found) Updates.get(true) }
}
