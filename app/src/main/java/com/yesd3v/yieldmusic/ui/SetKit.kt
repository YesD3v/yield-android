// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.look.Icon
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.mix
import kotlinx.coroutines.delay

/** Settings that belong together, on one plate, with a line between each and the next. */
@Composable
fun Group(title: String = "", modifier: Modifier = Modifier, side: Dp = 16.dp, content: @Composable () -> Unit) {
    val colors = LocalColors.current
    Column(modifier.fillMaxWidth().padding(horizontal = side).padding(top = if (title.isEmpty()) 12.dp else 24.dp)) {
        if (title.isNotEmpty()) Txt(t(title), type(17f, 700, true, 1.08f), Modifier.padding(start = 6.dp, bottom = 10.dp), 2)
        val cuts = remember { mutableStateOf(IntArray(0)) }
        Layout(content, Modifier.fillMaxWidth().drawBehind {
            val r = 20.dp.toPx()
            val p = colors.p
            drawRoundRect(p.card, cornerRadius = CornerRadius(r))
            edge(p.edge, r)
            for (y in cuts.value) drawRect(p.divider, Offset(54.dp.toPx(), y.toFloat()), Size(size.width - 54.dp.toPx() - 16.dp.toPx(), 1f.coerceAtLeast(0.8.dp.toPx())))
        }) { ms, c ->
            val all = ms.map { it.measure(c.copy(minHeight = 0)) }
            val at = ArrayList<Int>()
            all.fold(0) { y, p -> if (y > 0 && p.height > 2) at += y; y + p.height }
            androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { if (!at.toIntArray().contentEquals(cuts.value)) cuts.value = at.toIntArray() }
            layout(c.maxWidth, all.sumOf { it.height }) { var y = 0; for (p in all) { p.place(0, y); y += p.height } }
        }
    }
}

/** A line of settings: a sign, its name, what it does, and at the right what's set. */
@Composable
fun SetRow(i: Icon, title: String, about: String = "", modifier: Modifier = Modifier, under: (@Composable () -> Unit)? = null, tail: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 11.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(start = 16.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(38.dp)) { Ico(i, 21.dp) { it.accent } }
            Column(Modifier.weight(1f).padding(end = if (tail != null) 12.dp else 0.dp)) {
                Txt(title, type(15.5f, 600, line = 1.25f), lines = 3)
                if (about.isNotEmpty()) Txt(about, type(12.8f, 500, line = 1.34f), Modifier.padding(top = 2.dp), 10) { it.subtle }
            }
            tail?.invoke()
        }
        under?.invoke()
    }
}

@Composable
fun SwitchRow(i: Icon, title: String, about: String, on: Boolean, set: (Boolean) -> Unit) = SetRow(i, t(title), t(about), Modifier.tap(0.985f, t(title)) { set(!on) }) { Toggle(on) }

@Composable
fun SlideRow(i: Icon, title: String, about: String, v: Double, from: Double, to: Double, step: Double, said: (Double) -> String, done: ((Double) -> Unit)? = null, set: (Double) -> Unit) {
    fun of(x: Float) = (Math.round((from + x * (to - from)) / step) * step).coerceIn(from, to).let { Math.round(it * 1000) / 1000.0 }
    SetRow(i, t(title), t(about), under = { Slide(((v - from) / (to - from)).toFloat(), Modifier.fillMaxWidth().padding(start = 54.dp, end = 20.dp, top = 3.dp), 34.dp, done = done?.let { d -> { x -> d(of(x)) } }) { val n = of(it); if (n != v) set(n) } }) { Txt(said(v), type(14f, 700)) { it.accent } }
}

@Composable
fun ChoiceRow(i: Icon, title: String, about: String, at: String, all: List<Pair<String, String>>, set: (String) -> Unit) =
    SetRow(i, t(title), t(about), under = { Segments(all.map { t(it.second) }, all.indexOfFirst { it.first == at }.coerceAtLeast(0), Modifier.padding(start = 14.dp, end = 14.dp, top = 9.dp), 38.dp, if (all.size > 3 || all.any { t(it.second).length > 14 }) 12.5f else 13.5f) { n -> set(all[n].first) } })

/** One of many: a tap shows them all. */
@Composable
fun PickRow(i: Icon, title: String, about: String, now: String, items: () -> List<Item>) {
    var at by remember { mutableStateOf<Rect?>(null) }
    SetRow(i, t(title), t(about), Modifier.whereIs { at = it }.tap(0.985f, t(title)) { Yield.menu = Yield.Menu(items(), at = at) }) {
        Row(verticalAlignment = Alignment.CenterVertically) { Txt(now, type(14f, 600)) { it.subtle }; Ico(Icons.DOWN, 13.dp, Modifier.padding(start = 6.dp)) { it.faint } }
    }
}

/** Does something. */
@Composable
fun DoRow(i: Icon, title: String, about: String, button: String = "", act: () -> Unit) = SetRow(i, t(title), about, if (button.isEmpty()) Modifier.tap(0.985f, t(title), act = act) else Modifier) { if (button.isEmpty()) Ico(Icons.RIGHT, 16.dp) { it.faint } else Pill(t(button), h = 36.dp, size = 13.5f, radius = 12.dp, act = act) }

/** Does something that can't be undone: the first tap asks. */
@Composable
fun SureRow(i: Icon, title: String, about: String, button: String, asks: String, act: () -> Unit) = SetRow(i, t(title), t(about)) { SureButton(t(button), t(asks), act = act) }

@Composable
fun SureButton(text: String, asks: String, i: Icon? = null, modifier: Modifier = Modifier, act: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(3500); sure = false } }
    val v by animateFloatAsState(if (sure) 1f else 0f, glide(220), label = "sure")
    val colors = LocalColors.current
    Row(modifier.height(36.dp).tap(0.94f, text) { if (sure) { sure = false; act() } else sure = true }.drawBehind { val r = 12.dp.toPx(); quiet(colors.p, r, 1 - v); if (v > 0) drawRoundRect(colors.p.error.copy(alpha = v), cornerRadius = CornerRadius(r)) }.padding(horizontal = 14.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        if (i != null) Ico(i, 15.dp) { it.quietInk.mix(it.window, v) }
        Txt(if (sure) asks else text, type(13.5f, 600)) { it.quietInk.mix(it.window, v) }
    }
}

/** Something that only counts while something else is on: it's pale, and can't be touched, otherwise. */
@Composable
fun Only(on: Boolean, content: @Composable () -> Unit) {
    val v by animateFloatAsState(if (on) 1f else 0.4f, glide(220), label = "only")
    Box { Box(Modifier.graphicsLayer { alpha = v }) { content() }; if (!on) Spacer(Modifier.matchParentSize().wall()) }
}

/** A line of words among the settings. */
@Composable
fun Words(text: String) = Txt(text, type(13.2f, 500, line = 1.42f), Modifier.padding(horizontal = 17.dp, vertical = 13.dp), 14) { it.subtle }

/** Small plates in rows, to tap. `off`: crossed out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(all: List<Triple<String, String, Boolean>>, close: Boolean, modifier: Modifier = Modifier, on: (Int) -> Unit) {
    val colors = LocalColors.current
    FlowRow(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) {
        all.forEachIndexed { n, (name, detail, off) ->
            val v by animateFloatAsState(if (off) 1f else 0f, glide(220), label = "off")
            Row(Modifier.height(33.dp).tap(0.93f, name) { on(n) }.drawBehind { val r = 11.dp.toPx(); drawRoundRect(colors.p.chip, cornerRadius = CornerRadius(r)); edge(colors.p.edge, r) }.graphicsLayer { alpha = 1 - 0.5f * v }.padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Box(Modifier.drawBehind {}, Alignment.Center) { Txt(name, type(13f, 600)); if (v > 0) Spacer(Modifier.matchParentSize().drawBehind { drawRect(colors.p.text.copy(alpha = 0.7f), Offset(0f, center.y), Size(size.width * v, 1.4.dp.toPx())) }) }
                if (detail.isNotEmpty()) Txt(detail, type(13f, 500)) { it.subtle }
                if (close) Ico(Icons.CLOSE, 11.dp) { it.subtle }
            }
        }
    }
}
