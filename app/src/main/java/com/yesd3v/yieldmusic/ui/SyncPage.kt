// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Item
import com.yesd3v.yieldmusic.Sync
import com.yesd3v.yieldmusic.Sync.Step
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.clock
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import kotlinx.coroutines.delay

private fun iconOf(system: String) = if (system == "android" || system == "ios") Icons.PHONE else Icons.COMPUTER
private fun kind(system: String) = when (system) { "windows" -> t("Windows PC"); "linux" -> t("Linux PC"); "android" -> t("Android phone"); "ios" -> t("iPhone"); else -> "" }

/** A line with a wheel that turns, as long as something is waited for. */
@Composable
private fun Waiting(title: String, about: String, under: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(38.dp)) { Spinner(20.dp) }
        Column(Modifier.weight(1f)) {
            Txt(title, type(15.5f, 600, line = 1.25f), lines = 3)
            if (about.isNotEmpty()) Txt(about, type(12.8f, 500, line = 1.34f), Modifier.padding(top = 2.dp), 10) { it.subtle }
        }
    }
    under?.invoke()
}

@Composable
private fun Number(number: String) {
    val colors = LocalColors.current
    Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp).height(66.dp).drawBehind { drawRoundRect(colors.p.text.copy(alpha = 0.07f), cornerRadius = CornerRadius(16.dp.toPx())) }, Alignment.Center) { Txt(number, type(34f, 800, true)) }
}

@Composable
private fun Two(yes: String, no: String, answer: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.spacedBy(10.dp)) {
    Pill(t(no), null, Modifier.weight(1f), false, 46.dp) { answer(false) }
    Pill(t(yes), null, Modifier.weight(1f), true, 46.dp) { answer(true) }
}

/** Devices that keep each other alike: attaching them, and what they do for each other. */
@Composable
fun SyncPage() {
    val step = Sync.step
    val view = LocalView.current
    DisposableEffect(Unit) { Sync.look(); view.keepScreenOn = true; onDispose { view.keepScreenOn = false; Sync.rest() } }
    Column {
        Sync.held?.let { (from, all) ->
            Group("Should this go here, too?") {
                SetRow(Icons.REMOVE, tf("{0} removed a lot at once", from), tf("{0} songs and {1} playlists. Nothing was removed here yet", all.count { it.k.startsWith("like/") || it.k.startsWith("in/") }, all.count { it.k.startsWith("list/") }))
                Two("Remove here too", "Keep them") { Sync.settle(it) }
            }
        }
        when (step) {
            is Step.Asked -> Group("A device wants to sync") {
                SetRow(iconOf(step.who.system), tf("{0} wants to sync with this device", step.who.name), t("Only say yes if that's your device, and if it shows the same number. You can always unsync:"), under = { Number(step.number) })
                Two("Sync", "Decline") { Sync.answer(it) }
            }
            is Step.Failed -> Group("That didn't work") { SetRow(Icons.ABOUT, step.why, t("Nothing was changed. You can try again")) { Pill("OK", h = 36.dp, size = 13.5f, radius = 12.dp) { Sync.look() } } }
            else -> {}
        }
        for (d in Sync.devices) key(d.key) {
            Group {
                SetRow(iconOf(d.system), d.name, t(if (d.called in Sync.up) "Connected" else "Not in this network right now. It catches up when it's back")) { SureButton(t("Unsync"), t("Unsync?")) { Sync.letGo(d.called) } }
                SwitchRow(Icons.LIBRARY, "Library Sync", "Liked songs, playlists, saved albums, artists you follow, your history and recommendations", d.library.on) { Sync.switch(d.called, "library", it) }
                SwitchRow(Icons.PLAY, "Remote Control", "See what plays on your other device, control it, and add songs to its queue", d.remote.on) { Sync.switch(d.called, "remote", it) }
                SwitchRow(Icons.PALETTE, "Appearance Sync", "Theme, colors, fonts and everything else you see. If you turn it on here, this device's look goes first", d.look.on) { Sync.switch(d.called, "look", it) }
            }
        }
        Group("Add a device") {
            when (step) {
                is Step.Picked -> Waiting(tf("Asking {0}…", step.who.name), "")
                is Step.Met -> Waiting(tf("Waiting for a yes on {0}", step.who.name), t("It has to show the same number:")) { Number(step.number) }
                else -> {
                    Waiting(t("Looking for your devices…"), t("Open Yield on the other one and go to Settings, Device Sync. Both have to be in the same Wi-Fi"))
                    for (d in Sync.near) if (Sync.devices.none { it.called in Sync.up && it.name == d.who.name && it.system == d.who.system }) SetRow(iconOf(d.who.system), d.who.name, kind(d.who.system)) { Pill(t("Sync"), h = 36.dp, size = 13.5f, radius = 12.dp, strong = true) { Sync.pick(d) } }
                }
            }
        }
        Words(t("You can unsync a device at any time. Everything goes straight from one of your devices to the other, encrypted, and never to a server."))
    }
}

// ---------------------------------------------------------------- the player of another device

/** What the button for other devices does: opens the one that's there, or says how to get one. */
fun openDevices(at: Rect? = null) {
    val all = Sync.players
    when {
        all.isEmpty() -> Yield.offer(t("No device is connected. Sync one in Settings, Device Sync")) { Yield.player = false; Yield.go(View.Setting("sync")) }
        all.size == 1 -> Sync.open = all[0].called
        else -> Yield.menu = Yield.Menu(all.map { d -> Item.Do(iconOf(d.system), d.name, Sync.there[d.called]?.song?.title ?: t("Nothing is playing there")) { Sync.open = d.called } }, at = at)
    }
}

@Composable
fun RemoteSheet() = Drawer(Sync.open?.let { o -> Sync.devices.firstOrNull { it.called == o } }, { Sync.open = null }) { d ->
    val now = Sync.there[d.called]
    val here = d.called in Sync.up
    LaunchedEffect(here) { if (!here) { delay(1500); if (d.called !in Sync.up) Sync.open = null } }
    fun order(what: String, vararg more: Pair<String, Any?>) = Sync.order(d.called, what, *more)
    fun guess(f: (Sync.Now) -> Sync.Now) = Sync.guess(d.called, f)
    DrawerHead(d.name, { Sync.open = null }, about = if (now?.song == null) t("Nothing is playing there") else "")
    val s = now?.song ?: return@Drawer
    val colors = LocalColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(now.cover, RoundedCornerShape(16.dp), Modifier.size(92.dp), 300)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Moving(s.title, type(20f, 700, true, 1.08f))
                Txt(s.artist, type(15f, 500), Modifier.padding(top = 2.dp)) { it.subtle }
            }
            Box(Modifier.size(46.dp).tap(0.8f, t(if (now.liked) "Remove from Liked Songs" else "Add to Liked Songs")) { guess { it.copy(liked = !it.liked) }; order("like", "key" to s.key) }, Alignment.Center) { Heart(now.liked, 25.dp) { it.text } }
            var at by remember { mutableStateOf<Rect?>(null) }
            Box(Modifier.size(42.dp).whereIs { at = it }.tap(0.84f, t("Add to playlist")) {
                // (With the library alike on both, the lists are the same ones. It's still the other one that does it.)
                Yield.menu = Yield.Menu(now.lists.map { (id, name) -> Item.Do(Icons.PLAYLIST, name) { order("keep", "list" to id) } }, at = at)
            }, Alignment.Center) { Ico(Icons.ADD, 22.dp) }
        }
        // Where the song is.
        var time by remember { mutableFloatStateOf(0f) }
        var held by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(now) { while (true) { time = now.position.toFloat(); delay(250) } }
        val long = now.length.toFloat().coerceAtLeast(1f)
        Slide(held ?: (time / long).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 12.dp), 30.dp, 5.dp, done = { v -> held = null; guess { it.copy(at = v * it.length) }; order("seek", "at" to v.toDouble() * now.length) }) { held = it }
        Row(Modifier.fillMaxWidth()) { Txt(clock((held?.times(long) ?: time).toDouble()), type(12.5f, 600), Modifier.weight(1f)) { it.subtle }; Txt(clock(now.length), type(12.5f, 600)) { it.subtle } }
        Row(Modifier.fillMaxWidth().height(76.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton(if (now.shuffle == 2) Icons.BOLT else Icons.SHUFFLE, t("Shuffle"), box = 46.dp, on = now.shuffle > 0, ink = { if (now.shuffle > 0) it.accent else it.subtle }) { guess { it.copy(shuffle = if (it.shuffle == 0) 1 else 0) }; order("shuffle") }
            Box(Modifier.size(58.dp).tap(0.82f, t("Previous")) { order("previous") }, Alignment.Center) { Ico(Icons.PREVIOUS, 31.dp) }
            Box(Modifier.size(68.dp).tap(0.9f, t(if (now.playing) "Pause" else "Play")) { guess { it.copy(playing = !it.playing) }; order("toggle") }.drawBehind { if (!Yield.set.plainPlay) drawCircle(colors.p.play) }, Alignment.Center) { PlayPause(now.playing, if (Yield.set.plainPlay) 42.dp else 33.dp) { if (Yield.set.plainPlay) it.text else it.onAccent } }
            Box(Modifier.size(58.dp).tap(0.82f, t("Next")) { order("next") }, Alignment.Center) { Ico(Icons.NEXT, 31.dp) }
            IconButton(if (now.repeat == 2) Icons.REPEAT_ONE else Icons.REPEAT, t("Repeat"), box = 46.dp, on = now.repeat > 0, ink = { if (now.repeat > 0) it.accent else it.subtle }) { guess { it.copy(repeat = (it.repeat + 1) % 3) }; order("repeat") }
        }
        var loud by remember { mutableStateOf<Float?>(null) }
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Ico(Icons.VOLUME_LOW, 17.dp) { it.subtle }
            Slide(loud ?: now.volume, Modifier.weight(1f).padding(horizontal = 12.dp), 34.dp, 5.dp, false, { it.rail }, { it.text.copy(alpha = 0.85f) }, { v -> loud = null; guess { it.copy(volume = v) }; order("volume", "to" to v.toDouble()) }) { loud = it }
            Ico(Icons.VOLUME, 18.dp) { it.subtle }
        }
        if (now.queue.isNotEmpty()) Txt(t("Queue"), type(18f, 700, true), Modifier.padding(top = 12.dp, bottom = 6.dp))
        for (n in now.queue.take(40)) key(n.queued, n.at, n.song.key) {
            Row(Modifier.fillMaxWidth().height(58.dp).tap(0.98f, n.song.title) { order("go", "queued" to n.queued, "at" to n.at) }, verticalAlignment = Alignment.CenterVertically) {
                Cover(n.song.image, RoundedCornerShape(9.dp), Modifier.size(44.dp), 150)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Txt(n.song.title, type(15f, 600)); Txt(n.song.artist, type(12.8f, 500), Modifier.padding(top = 1.dp)) { it.subtle } }
                IconButton(Icons.CLOSE, t("Take it out of the queue"), box = 40.dp, icon = 15.dp) { order("take", "queued" to n.queued, "at" to n.at) }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}
