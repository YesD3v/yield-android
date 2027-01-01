// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Carry
import com.yesd3v.yieldmusic.Carry.Step
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import kotlinx.coroutines.delay

private fun pictureOf(system: String) = if (system == "android" || system == "ios") Icons.PHONE else Icons.COMPUTER
private fun called(system: String) = when (system) { "windows" -> t("Windows PC"); "linux" -> t("Linux PC"); "android" -> t("Android phone"); "ios" -> t("iPhone"); else -> "" }

/** A line with a wheel that turns, as long as something is waited for. */
@Composable
private fun Waits(title: String, about: String, under: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(38.dp)) { Spinner(20.dp) }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Txt(title, type(15.5f, 600, line = 1.25f), lines = 3)
            if (about.isNotEmpty()) Txt(about, type(12.8f, 500, line = 1.34f), Modifier.padding(top = 2.dp), 10) { it.subtle }
        }
        Pill(t("Stop"), h = 36.dp, size = 13.5f, radius = 12.dp) { Carry.stop() }
    }
    under?.invoke()
}

/** The number both show, large enough to compare it across the table. */
@Composable
private fun TheNumber(number: String) {
    val colors = LocalColors.current
    Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp).height(66.dp).drawBehind { drawRoundRect(colors.p.text.copy(alpha = 0.07f), cornerRadius = CornerRadius(16.dp.toPx())) }, Alignment.Center) { Txt(number, type(36f, 800, true, align = TextAlign.Center)) }
}

/** What's in a package, one below the other, with how much of it. */
@Composable
private fun What(all: List<Pair<String, Int>>) = Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp), Arrangement.spacedBy(7.dp)) {
    for ((name, n) in all) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt(t(name), type(14f, 500), Modifier.weight(1f)) { it.subtle }
        if (name == "Settings and look") Ico(Icons.CHECK, 15.dp) { it.accent } else Txt(thousands(n.toLong()), type(14f, 700))
    }
}

/** Whether the settings and the look are wanted too, and the two answers. */
@Composable
private fun Answers(yes: String, no: String) = Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(10.dp)) {
    Pill(t(no), null, Modifier.weight(1f), false, 46.dp) { Carry.answer(false) }
    Pill(t(yes), null, Modifier.weight(1f), true, 46.dp) { Carry.answer(true) }
}
@Composable
private fun Wanted() = SwitchRow(Icons.PALETTE, "Include settings and look", "Replaces the ones here", Carry.withSettings) { Carry.withSettings = it }

@Composable
private fun Progress(part: Float) {
    val colors = LocalColors.current
    val v by animateFloatAsState(part.coerceIn(0f, 1f), glide(200), label = "part")
    Spacer(Modifier.fillMaxWidth().padding(start = 54.dp, end = 18.dp, bottom = 16.dp).height(6.dp).drawBehind {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(colors.p.text.copy(alpha = 0.14f), cornerRadius = r)
        drawRoundRect(colors.p.accent, size = Size((size.width * v).coerceAtLeast(size.height), size.height), cornerRadius = r)
    })
}

/** Everything taken along to another device, or here. */
@Composable
fun CarryPage() {
    val step = Carry.step
    val view = LocalView.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { if (it != null) Carry.save(it) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) Carry.open(it) }
    val busy = step !is Step.Rest && step !is Step.Here && step !is Step.Failed && step !is Step.Opened && step !is Step.Sent
    // (The Wi-Fi sleeps with the screen.)
    DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }
    DisposableEffect(Unit) { onDispose { Carry.left() } }
    var late by remember { mutableStateOf(false) }
    val alone = step is Step.Looking && step.all.isEmpty()
    LaunchedEffect(alone) { late = false; if (alone) { delay(8000); late = true } }
    Column {
        when (step) {
            is Step.Opened -> Group("In this file") {
                SetRow(pictureOf(step.who.system), step.who.name.ifEmpty { t("Yield's data") }, listOf(called(step.who.system), step.made).filter { it.isNotEmpty() }.joinToString(" · "), under = { What(step.what) })
                Wanted()
                Answers("Add to Yield", "Cancel")
            }
            is Step.Here -> Group("Everything is here") {
                SetRow(Icons.CHECK, t(if (step.new.isEmpty()) "You had all of it already" else "This is new"), if (step.new.isEmpty()) "" else t("What was here before stayed"), under = { What(step.new) })
                Answers("Done", "Undo")
            }
            is Step.Failed -> Group("That didn't work") { SetRow(Icons.ABOUT, step.why, t("Nothing was changed. You can try again")) { Pill("OK", h = 36.dp, size = 13.5f, radius = 12.dp) { Carry.answer(false) } } }
            else -> {}
        }
        Group("Over your Wi-Fi") {
            when (step) {
                is Step.Looking -> {
                    Waits(t("Looking for your other device…"), t("Open Yield there, go to Settings, Your data, and press Receive. Both have to be in the same Wi-Fi"))
                    for (d in step.all) SetRow(pictureOf(d.who.system), d.who.name, called(d.who.system)) { Pill(t("Send"), h = 36.dp, size = 13.5f, radius = 12.dp, strong = true) { Carry.pick(d) } }
                    if (late) Words(t("Nothing yet? Some guest networks keep devices apart, and a firewall may block port 48317: then use a file."))
                }
                is Step.Picked -> Waits(tf("Connecting to {0}…", step.who.name), "")
                is Step.Met -> Waits(tf("Waiting for a yes on {0}", step.who.name), t("It has to show the same number:")) { TheNumber(step.number) }
                is Step.Sending -> { SetRow(pictureOf(step.who.system), tf("Sending everything to {0}", step.who.name), under = { Progress(step.part) }) }
                is Step.Getting -> { SetRow(pictureOf(step.who.system), tf("Getting everything from {0}", step.who.name), under = { Progress(step.part) }) }
                is Step.Sent -> SetRow(Icons.CHECK, tf("Everything is on {0} now", step.who.name), t("What's here stays as it is")) { Pill(t("Done"), h = 36.dp, size = 13.5f, radius = 12.dp) { Carry.answer(true) } }
                is Step.Waiting -> Waits(tf("Waiting as “{0}”", remember { Carry.me().name }), t("Open Yield on the other device, go to Settings, Your data, and press Send. You're asked before anything is taken over"))
                is Step.Asked -> {
                    SetRow(pictureOf(step.who.system), tf("{0} wants to send you everything", step.who.name), t("Only say yes if that's your device, and if it shows the same number:"), under = { TheNumber(step.number); What(step.what) })
                    Wanted()
                    Answers("Allow", "Decline")
                }
                else -> {
                    SetRow(Icons.SEND, t("Send everything"), t("To a PC or phone of yours where Yield waits for it")) { Pill(t("Send"), h = 36.dp, size = 13.5f, radius = 12.dp) { Carry.send() } }
                    SetRow(Icons.DOWNLOAD, t("Receive everything"), t("From a PC or phone of yours. You're asked before anything is taken over")) { Pill(t("Receive"), h = 36.dp, size = 13.5f, radius = 12.dp) { Carry.receive() } }
                }
            }
        }
        if (step !is Step.Asked && step !is Step.Opened) Group("As a file") {
            SetRow(Icons.DOCS, t("Save everything as a file"), t("One JSON file with your library, history and settings. It says what you listen to, so keep it to yourself")) { Pill(t("Save"), h = 36.dp, size = 13.5f, radius = 12.dp) { save.launch("Yield ${Store.now().take(10)}.json") } }
            SetRow(Icons.FOLDER, t("Open a saved file"), t("What's here stays, and what's new is added")) { Pill(t("Open"), h = 36.dp, size = 13.5f, radius = 12.dp) { open.launch(arrayOf("*/*")) } }
        }
        Words(t("The songs themselves aren't sent, only which ones they are. Neither are accounts, folders, speakers and your proxy."))
    }
}
