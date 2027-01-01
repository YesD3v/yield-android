// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.ColorTheme
import com.yesd3v.yieldmusic.data.EqCurve
import com.yesd3v.yieldmusic.data.Lang
import com.yesd3v.yieldmusic.data.Settings
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.accentFromChoice
import com.yesd3v.yieldmusic.look.accentFromCover
import com.yesd3v.yieldmusic.look.colorOf
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.look.hex
import com.yesd3v.yieldmusic.look.hexOf
import com.yesd3v.yieldmusic.look.hsl
import com.yesd3v.yieldmusic.look.hslOf
import com.yesd3v.yieldmusic.look.hsv
import com.yesd3v.yieldmusic.look.hsvOf
import com.yesd3v.yieldmusic.look.lerp
import com.yesd3v.yieldmusic.look.mix
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.eqResponse
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

val THEMES = listOf(ColorTheme("mint", "Mint", "#DFF5CB", "#0A2410"), ColorTheme("lemon", "Lemon", "#FFDE59", "#2B1C05"), ColorTheme("peach", "Peach", "#FFB27A", "#2B1207"), ColorTheme("coral", "Coral", "#FF7A6B", "#260A12"),
    ColorTheme("rose", "Rose", "#FFA3C4", "#240A1E"), ColorTheme("lavender", "Lavender", "#CDB8FF", "#0E0B22"), ColorTheme("sky", "Sky", "#9CCBFF", "#07142B"), ColorTheme("aqua", "Aqua", "#8FEBDD", "#04201B"), ColorTheme("snow", "Snow", "#F2F2F0", "#141418"))

/** The upper color of Liquid glass's background for a theme. */
private fun glassTop(main: Color): Color { val h = hslOf(main); return hsl(h[0], if (h[1] < 0.2f) h[1] * 0.5f else h[1].coerceIn(0.35f, 0.72f), minOf(h[2], 0.42f)) }

fun Settings.themed(th: ColorTheme?): Settings = if (th == null) copy(themeId = "dynamic", lookColorMode = "cover", backdropMode = "album")
else copy(themeId = th.id, lookColorMode = "theme", lookColor = th.main, backdropMode = "color", backdropColor1 = hexOf(glassTop(colorOf(th.main) ?: Color.White)), backdropColor2 = th.second)

/** A small phone in the colors of a look and a theme. */
@Composable
fun Preview(half: Boolean, light: Boolean, main: Color, second: Color, picked: Boolean, modifier: Modifier) {
    val colors = LocalColors.current
    val v by animateFloatAsState(if (picked) 1f else 0f, glide(240), label = "picked")
    Spacer(modifier.drawBehind { phone(half, light, main, second); val r = 13.dp.toPx(); if (v > 0) drawRoundRect(colors.p.accent.fade(v), Offset(-3.dp.toPx() * v, -3.dp.toPx() * v), Size(size.width + 6.dp.toPx() * v, size.height + 6.dp.toPx() * v), CornerRadius(r + 3.dp.toPx()), style = Stroke(2.2.dp.toPx())) })
}

private fun DrawScope.phone(half: Boolean, light: Boolean, main: Color, second: Color) {
    val r = 13.dp.toPx()
    val path = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
    val (w, h) = size.width to size.height
    val u = w / 100
    clipPath(path) {
        val accent = if (half) accentFromChoice(main, light) else if (light) hex(0xFF17171B) else Color.White
        val ink = if (light) Color.Black else Color.White
        if (half) {
            drawRect(if (light) hex(0xFFFBFBF9) else hex(0xFF0C0D0C))
            drawRect(Brush.verticalGradient(listOf(accent.copy(alpha = if (light) 0.2f else 0.24f), Color.Transparent), 0f, h * 0.7f))
        } else {
            val (a, b) = if (light) glassTop(main).mix(Color.White, 0.58f) to second.mix(Color.White, 0.74f) else glassTop(main) to second
            drawRect(Brush.linearGradient(listOf(a, b), Offset.Zero, Offset(w, h)))
        }
        // "My Mix", and the sound under it.
        drawRoundRect(ink.copy(alpha = 0.92f), Offset(9 * u, 11 * u), Size(19 * u, 6.5f * u), CornerRadius(2 * u))
        drawRoundRect(accent, Offset(31 * u, 11 * u), Size(23 * u, 6.5f * u), CornerRadius(2 * u))
        drawCircle(accent, 7.5f * u, Offset(16.5f * u, 31 * u))
        val wave = Path()
        for (i in 0..40) { val x = 27 + i * 1.65f; val y = 31 + sin(i * 0.62f) * 5.2f * (1 - i / 44f); if (i == 0) wave.moveTo(x * u, y * u) else wave.lineTo(x * u, y * u) }
        drawPath(wave, Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.1f)), 27 * u, 94 * u), style = Stroke(1.7f * u, cap = StrokeCap.Round))
        for (n in 0..2) {
            val at = Offset((9 + n * 33) * u, 47 * u)
            val s = Size(29 * u, 29 * u)
            if (half) { drawRoundRect(accent.copy(alpha = 0.13f), at, s, CornerRadius(4.5f * u)); for (x in 0 until 6) for (y in 0 until 6) { val k = (0.35f + 0.65f * abs(sin((x * 1.7f + y * (1.1f + n)) * 0.8f))) * 1.7f * u; drawCircle(accent.copy(alpha = 0.85f), k, Offset(at.x + (x + 0.5f) * s.width / 6, at.y + (y + 0.5f) * s.height / 6)) } }
            else { drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (light) 0.8f else 0.26f), Color.White.copy(alpha = if (light) 0.45f else 0.1f)), at.y, at.y + s.height), at, s, CornerRadius(4.5f * u)); drawRoundRect(Color.White.copy(alpha = 0.3f), at, s, CornerRadius(4.5f * u), style = Stroke(0.7f * u)) }
        }
        var y = 84f
        while (y * u < h - 24 * u) { drawRoundRect(ink.copy(alpha = 0.16f), Offset(9 * u, y * u), Size(10 * u, 10 * u), CornerRadius(2.5f * u)); drawRoundRect(ink.copy(alpha = 0.62f), Offset(23 * u, (y + 1.6f) * u), Size(38 * u, 2.8f * u), CornerRadius(1.4f * u)); drawRoundRect(ink.copy(alpha = 0.28f), Offset(23 * u, (y + 6) * u), Size(25 * u, 2.4f * u), CornerRadius(1.2f * u)); y += 14 }
        // The bar, cut out of the edge.
        val s = 6 * u; val t = h - 17 * u
        val tab = Path().apply { moveTo(0f, h); quadraticTo(s, h, s, h - 5 * u); lineTo(s, t + 6 * u); quadraticTo(s, t, s + 6 * u, t); lineTo(w - s - 6 * u, t); quadraticTo(w - s, t, w - s, t + 6 * u); lineTo(w - s, h - 5 * u); quadraticTo(w - s, h, w, h); close() }
        drawPath(tab, if (half) if (light) hex(0xFFF1F2EE) else hex(0xFF0B0B0D).mix(accent, 0.05f) else Color.White.copy(alpha = if (light) 0.62f else 0.2f))
        drawPath(tab, ink.copy(alpha = if (half) 0.12f else 0.22f), style = Stroke(0.8f * u))
        for (i in 0..3) drawRoundRect(if (i == 0) accent else ink.copy(alpha = 0.4f), Offset((18 + i * 19.5f) * u, t + 6 * u), Size(5.5f * u, 5.5f * u), CornerRadius(1.6f * u))
    }
    drawRoundRect((if (light) Color.Black else Color.White).copy(alpha = 0.14f), cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
}

/** A theme of your own that's being made. */
class ThemeEdit(val id: String?, name: String, main: Color, second: Color) { var name by mutableStateOf(name); var main by mutableStateOf(hsvOf(main)); var second by mutableStateOf(hsvOf(second)); var at by mutableStateOf(0) }
var themeEdit by mutableStateOf<ThemeEdit?>(null)

@Composable
fun AppearancePage() {
    val s = Yield.set
    val light = isLight()
    val accent = accentFromCover(Yield.mood?.main, false)
    val dynamic = Yield.mood?.let { accent to it.b.copy(alpha = 1f) } ?: (hex(0xFFB9A8FF) to hex(0xFF16122A))
    val all: List<Pair<ColorTheme?, Pair<Color, Color>>> = listOf(null to dynamic) + (THEMES + s.ownThemes).map { it to ((colorOf(it.main) ?: Color.White) to (colorOf(it.second) ?: Color.Black)) }
    val picked = if (s.lookColorMode != "theme" && s.backdropMode != "color") 0 else all.indexOfFirst { it.first?.id == s.themeId && it.first != null }.coerceAtLeast(0)
    val colors = LocalColors.current
    Column {
        // The one big choice.
        Row(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((key, name) in listOf("halftone" to "Halftone", "glass" to "Liquid glass")) Column(Modifier.weight(1f).tap(0.96f, t(name)) { Yield.change { copy(look = key) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                Preview(key == "halftone", light, all[picked].second.first, all[picked].second.second, s.look == key, Modifier.padding(3.dp).fillMaxWidth().height(272.dp))
                Txt(t(name), type(15f, 700), Modifier.padding(top = 10.dp)) { if (s.look == key) it.accent else it.text }
            }
        }
        Group("Color theme") {
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp)) {
                val cells = all.size + 1
                for (r in 0 until (cells + 3) / 4) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (c in 0..3) {
                        val n = r * 4 + c
                        if (n >= cells) { Spacer(Modifier.weight(1f)); continue }
                        if (n == all.size) {
                            // The last one makes a new theme, starting from the one in use.
                            Column(Modifier.weight(1f).tap(0.94f, t("New theme")) { themeEdit = ThemeEdit(null, "", all[picked].second.first, all[picked].second.second) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.padding(3.dp).fillMaxWidth().height(112.dp).drawBehind { val rr = 13.dp.toPx(); val p = colors.p; drawRoundRect(p.text.copy(alpha = 0.05f), cornerRadius = CornerRadius(rr)); drawRoundRect(p.text.copy(alpha = 0.2f), cornerRadius = CornerRadius(rr), style = Stroke(1.2.dp.toPx())); icon(Icons.ADD, center, 26.dp.toPx(), p.text) })
                                Txt(t("New theme"), type(12.5f, 600, align = TextAlign.Center), Modifier.padding(top = 5.dp))
                            }
                            continue
                        }
                        val (theme, two) = all[n]
                        Column(Modifier.weight(1f).tap(0.94f, theme?.name ?: t("Dynamic"), held = if (theme?.isOwn == true) ({ themeEdit = ThemeEdit(theme.id, theme.name, two.first, two.second) }) else null) { if (n == picked && theme?.isOwn == true) themeEdit = ThemeEdit(theme.id, theme.name, two.first, two.second) else Yield.change { themed(theme) } }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Preview(s.halftone, light, two.first, two.second, n == picked, Modifier.padding(3.dp).fillMaxWidth().height(112.dp))
                            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Txt(theme?.name?.let { if (theme.isOwn) it else t(it) } ?: t("Dynamic"), type(12.5f, 600, align = TextAlign.Center), Modifier.weight(1f, false)) { if (n == picked) it.accent else it.text }; if (theme?.isOwn == true && n == picked) Ico(Icons.EDIT, 11.dp, Modifier.padding(start = 4.dp)) { it.accent } }
                        }
                    }
                }
            }
        }
        if (!s.halftone) Group("Background") {
            if (s.backdropMode != "color") SlideRow(Icons.PALETTE, "Tint", "How strongly the cover's own colors tint it", s.backdropTint, 0.0, 100.0, 1.0, { "${it.toInt()}%" }) { v -> Yield.change { copy(backdropTint = v) } }
            SlideRow(Icons.SUN, "Brightness", "Darker is easier to read; brighter shows more of the cover", s.backdropBrightness, 0.0, 100.0, 1.0, { "${it.toInt()}%" }) { v -> Yield.change { copy(backdropBrightness = v) } }
            Only(s.backdropMode != "color") { SwitchRow(Icons.LAYERS, "Motion", "The background drifts slowly, like it's alive", s.backdropMotion) { Yield.change { copy(backdropMotion = it) } } }
            Only(s.backdropTint != 50.0 || s.backdropBrightness != 50.0 || s.backdropMotion) { SetRow(Icons.UNDO, t("Reset to default"), t("Restores the original settings of this section")) { Pill(t("Reset"), h = 36.dp, size = 13.5f) { Yield.change { copy(backdropTint = 50.0, backdropBrightness = 50.0, backdropMotion = false) } } } }
        }
        Group {
            ChoiceRow(Icons.SUN, "Dark or light", "The player stays dark", s.lightMode, listOf("dark" to "Dark", "light" to "Light", "windows" to "Same as the system")) { Yield.change { copy(lightMode = it) } }
            ChoiceRow(Icons.TUNE, "Visualizer on Home", "Moves with what plays, in your color", s.homeVisual, listOf("wave" to "Waves", "bars" to "Bars", "dots" to "Dots")) { Yield.change { copy(homeVisual = it) } }
            ChoiceRow(Icons.PLAY, "Play button", if (s.playLook == "auto") "Automatic has a circle on Halftone, and none on Liquid Glass" else "", s.playLook, listOf("auto" to "Automatic", "circle" to "Circle", "plain" to "No circle")) { Yield.change { copy(playLook = it) } }
            DoRow(Icons.GRID, "Buttons in the player", t("Which ones are in the bar at the bottom, and in which order"), "Edit") { Yield.choosing = true }
            ChoiceRow(Icons.VOLUME, "Playing indicator", "In lists and in the queue", s.playingMark, listOf("wave" to "Waveform", "bars" to "Bars", "speaker" to "Speaker")) { Yield.change { copy(playingMark = it) } }
            SlideRow(Icons.PICTURE, "Cover in the player", "How much of the room it takes", s.coverSize, 50.0, 100.0, 5.0, { "${it.toInt()}%" }) { v -> Yield.change { copy(coverSize = v) } }
        }
        Group {
            PickRow(Icons.GLOBE, "Language", "", if (s.language == "windows") t("Same as the system") else Lang.all.firstOrNull { it.first == s.language }?.second ?: "English") { (listOf("windows" to t("Same as the system")) + Lang.all).map { (c, n) -> Item.Do(if (c == s.language) Icons.CHECK else Icons.BLANK, n) { Yield.change { copy(language = c) } } } }
        }
        Group("Library") {
            ChoiceRow(Icons.SORT, "Order", "", s.libraryOrder, listOf("added" to "Newest first", "az" to "A to Z", "own" to "Your order")) { Yield.change { copy(libraryOrder = it) } }
        }
    }
}

/** The sheet a theme is made in: its name, and two colors. */
@Composable
fun ThemeSheet() = Drawer(themeEdit, { themeEdit = null }) { e ->
    val old = Yield.set.ownThemes.firstOrNull { it.id == e.id }
    fun col(c: FloatArray) = hsv(c[0], c[1], c[2])
    fun save() {
        val th = ColorTheme(e.id ?: "own-${System.currentTimeMillis().toString(16)}", e.name.trim().ifEmpty { t("My theme") }, hexOf(col(e.main)), hexOf(col(e.second)), true)
        Yield.change { copy(ownThemes = if (old != null) ownThemes.map { if (it.id == th.id) th else it } else ownThemes + th).themed(th) }
        themeEdit = null
    }
    DrawerHead(t(if (old != null) "Edit this theme" else "New theme"), { themeEdit = null }, ::save)
    Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { for (h in listOf(true, false)) Preview(h, false, col(e.main), col(e.second), false, Modifier.weight(1f).height(150.dp)) }
    Field(e.name, t("Name"), Modifier.fillMaxWidth().padding(horizontal = 20.dp), 46.dp, null, action = androidx.compose.ui.text.input.ImeAction.Done) { e.name = it.take(24) }
    Segments(listOf(t("Main color"), t("Second color")), e.at, Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) { e.at = it }
    Mixer(if (e.at == 0) e.main else e.second, Modifier.padding(horizontal = 20.dp)) { if (e.at == 0) e.main = it else e.second = it }
    if (old != null) Row(Modifier.padding(start = 20.dp, top = 16.dp)) { SureButton(t("Delete this theme"), t("Delete it?"), Icons.REMOVE) { val used = Yield.set.themeId == old.id; Yield.change { copy(ownThemes = ownThemes - old).let { if (used) it.themed(null) else it } }; themeEdit = null } }
}

/** A color: how strong and how bright on the square, which one on the bar. */
@Composable
private fun Mixer(c: FloatArray, modifier: Modifier, put: (FloatArray) -> Unit) {
    val now by rememberUpdatedState(c)
    val on by rememberUpdatedState(put)
    Column(modifier, Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.fillMaxWidth().height(168.dp).pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                fun go(o: Offset) = on(floatArrayOf(now[0], (o.x / size.width).coerceIn(0f, 1f), 1 - (o.y / size.height).coerceIn(0f, 1f)))
                go(d.position)
                while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; e.consume(); if (!e.pressed) break; go(e.position) }
            }
        }.drawBehind {
            val r = CornerRadius(16.dp.toPx())
            drawRoundRect(Brush.horizontalGradient(listOf(Color.White, hsv(c[0], 1f, 1f))), cornerRadius = r)
            drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = r)
            val at = Offset((c[1] * size.width).coerceIn(12.dp.toPx(), size.width - 12.dp.toPx()), ((1 - c[2]) * size.height).coerceIn(12.dp.toPx(), size.height - 12.dp.toPx()))
            drawCircle(Color.White, 12.dp.toPx(), at); drawCircle(hsv(c[0], c[1], c[2]), 9.dp.toPx(), at)
        })
        Spacer(Modifier.fillMaxWidth().height(30.dp).pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                fun go(o: Offset) = on(floatArrayOf((o.x / size.width).coerceIn(0f, 1f) * 359.9f, now[1], now[2]))
                go(d.position)
                while (true) { val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; e.consume(); if (!e.pressed) break; go(e.position) }
            }
        }.drawBehind {
            drawRoundRect(Brush.horizontalGradient((0..6).map { hsv((it * 60f) % 360, 1f, 1f) }), Offset(0f, size.height * 0.2f), Size(size.width, size.height * 0.6f), CornerRadius(size.height * 0.3f))
            val x = (c[0] / 360 * size.width).coerceIn(13.dp.toPx(), size.width - 13.dp.toPx())
            drawCircle(Color.White, 13.dp.toPx(), Offset(x, center.y)); drawCircle(hsv(c[0], 1f, 1f), 9.5.dp.toPx(), Offset(x, center.y))
        })
    }
}

// ---------------------------------------------------------------- the equalizer

private val CURVES = listOf("Flat" to listOf(0.0, 0.0, 0.0, 0.0, 0.0), "Bass boost" to listOf(6.0, 4.0, 0.0, 0.0, 0.0), "Treble boost" to listOf(0.0, 0.0, 0.0, 3.0, 6.0), "Vocal" to listOf(-2.0, 0.0, 4.0, 3.0, 0.0), "Rock" to listOf(5.0, 2.0, -2.0, 2.0, 5.0),
    "Pop" to listOf(-1.0, 2.0, 4.0, 2.0, -1.0), "Electronic" to listOf(5.0, 3.0, 0.0, 2.0, 4.0), "Acoustic" to listOf(3.0, 1.0, 1.0, 2.0, 3.0), "Late night" to listOf(-3.0, 0.0, 2.0, 1.0, -3.0))

@Composable
fun EqualizerPage(side: androidx.compose.ui.unit.Dp = 16.dp) {
    val s = Play.soundNow
    val gains = s.eqGains
    fun same(c: List<Double>) = gains.zip(c).all { abs(it.first - it.second) < 0.26 }
    val own = Yield.set.eqOwn
    val ready = CURVES.firstOrNull { same(it.second) }?.let { t(it.first) } ?: own.firstOrNull { same(it.gains) }?.name
    Column {
        Group(side = side) {
            SetRow(Icons.EQUALIZER, t("Equalizer"), if (s.eqEnabled) tf("{0}: drag a band up or down, tap it twice to set it back to 0", ready ?: t("Your own")) else t("Off: songs sound as they were made"), Modifier.tap(0.985f, t("Equalizer")) { Play.change { copy(eqEnabled = !eqEnabled) } }) { Toggle(s.eqEnabled) }
            Curve(gains, s.eqEnabled, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).height(236.dp)) { i, db -> Play.change { copy(eqGains = eqGains.mapIndexed { n, g -> if (n == i) db else g }, eqEnabled = true) } }
            Column(Modifier.padding(bottom = 4.dp)) {
                val all = CURVES.map { t(it.first) to it.second } + own.map { it.name to it.gains }
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) { for ((n, g) in all) Chip(n, same(g)) { Play.change { copy(eqGains = g, eqEnabled = true) } } }
            }
            val mine = own.firstOrNull { same(it.gains) }
            if (mine != null) Row(Modifier.padding(14.dp)) { SureButton(t("Delete this curve"), t("Delete it?"), Icons.REMOVE) { Yield.change { copy(eqOwn = eqOwn - mine) } } }
            else if (ready == null) {
                var name by remember { mutableStateOf("") }
                Row(Modifier.padding(14.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    fun save() { if (name.isNotBlank()) { Yield.change { copy(eqOwn = eqOwn + EqCurve(name.trim(), gains)) }; name = "" } }
                    Field(name, t("Name"), Modifier.weight(1f), 42.dp, null, size = 14.5f, action = androidx.compose.ui.text.input.ImeAction.Done, done = ::save) { name = it.take(24) }
                    Only(name.isNotBlank()) { Pill(t("Save this curve"), Icons.ADD, h = 42.dp, size = 14f, act = ::save) }
                }
            }
        }
    }
}

/** The curve, with a handle on every band. */
@Composable
private fun Curve(gains: List<Double>, on: Boolean, modifier: Modifier, put: (Int, Double) -> Unit) {
    val colors = LocalColors.current
    val m = rememberTextMeasurer()
    val set by rememberUpdatedState(put)
    val now by rememberUpdatedState(gains)
    var held by remember { mutableStateOf(-1) }
    val shown = (0..4).map { animateFloatAsState(gains[it].toFloat(), springy(600f, 0.8f), label = "band").value }
    val lit by animateFloatAsState(if (on) 1f else 0f, glide(260), label = "eq")
    Spacer(modifier.pointerInput(Unit) { detectTapGestures(onDoubleTap = { o -> set((o.x / size.width * 5).toInt().coerceIn(0, 4), 0.0) }) }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            val i = (d.position.x / size.width * 5).toInt().coerceIn(0, 4)
            val start = now[i]
            val high = size.height - 74.dp.toPx()
            var moving = false
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) break
                val dy = c.position.y - d.position.y
                if (!moving && abs(c.position.x - d.position.x) > viewConfiguration.touchSlop) break
                if (!moving && abs(dy) > viewConfiguration.touchSlop * 0.6f) { moving = true; held = i }
                if (moving) { c.consume(); set(i, (start - dy / high * 24).coerceIn(-12.0, 12.0).roundToInt().toDouble()) }
            }
            held = -1
        }
    }.drawBehind {
        val p = colors.p
        val (top, high) = 28.dp.toPx() to size.height - 74.dp.toPx()
        fun x(i: Int) = size.width * (i + 0.5f) / 5
        fun y(db: Float) = top + high / 2 - db / 12 * high / 2
        for (v in listOf(12f, 0f, -12f)) drawRect(p.divider, Offset(0f, y(v)), Size(size.width, 1.dp.toPx()))
        for (i in 0..4) drawRect(p.divider, Offset(x(i), top), Size(1.dp.toPx(), high))
        // What it really does to the sound, from the lows to the highs.
        val path = Path()
        val g = shown.map { it.toDouble() }
        val n = 90
        for (k in 0..n) { val u = k / n.toFloat(); val hz = 24.0 * (16000.0 / 24).pow(lerp(-0.03f, 1.06f, u).toDouble()); val db = eqResponse(g, hz).toFloat().coerceIn(-14f, 14f); if (k == 0) path.moveTo(0f, y(db)) else path.lineTo(u * size.width, y(db)) }
        val c = p.faint.mix(p.accent, lit)
        drawPath(Path().apply { addPath(path); lineTo(size.width, y(0f)); lineTo(0f, y(0f)); close() }, c.copy(alpha = 0.16f))
        drawPath(path, c, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (i in 0..4) {
            val at = Offset(x(i), y(shown[i]))
            val big = if (held == i) 1f else 0f
            drawCircle(p.floor, (11 + 2 * big).dp.toPx(), at); drawCircle(c, (8 + 2 * big).dp.toPx(), at)
            val l = m.measure(listOf("60", "230", "910", "3.6k", "14k")[i], type(12f, 600)); drawText(l, p.subtle, Offset(x(i) - l.size.width / 2, size.height - l.size.height - 14.dp.toPx()))
            val db = gains[i].toInt()
            if (db != 0) { val q = m.measure("%+d".format(db), type(12.5f, 700)); drawText(q, p.text, Offset(x(i) - q.size.width / 2, at.y - q.size.height - 13.dp.toPx())) }
        }
    })
}
