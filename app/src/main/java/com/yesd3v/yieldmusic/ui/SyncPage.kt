// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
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
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.play.Play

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
                    for (d in Sync.near) if (Sync.devices.none { it.called in Sync.up && it.id == d.from }) SetRow(iconOf(d.who.system), d.who.name, kind(d.who.system)) { Pill(t("Sync"), h = 36.dp, size = 13.5f, radius = 12.dp, strong = true) { Sync.pick(d) } }
                }
            }
        }
        Words(t("You can unsync a device at any time. Everything goes straight from one of your devices to the other, encrypted, and never to a server."))
    }
}

// ---------------------------------------------------------------- who is controlled

/** What the button for other devices does: a list of who can be controlled, this phone first. Without any device it says how to get one. */
fun openDevices(at: Rect? = null) {
    val all = Sync.devices.filter { it.remote.on }
    if (all.isEmpty()) return Yield.offer(t("No device is connected. Sync one in Settings, Device Sync")) { Yield.player = false; Yield.go(View.Setting("sync")) }
    Yield.menu = Yield.Menu(listOf(Item.Do(if (Sync.driving == null) Icons.CHECK else Icons.PHONE, t("This phone"), Play.current?.title ?: t("Nothing is playing")) { Sync.drive(null) }) + all.map { d ->
        val up = d.called in Sync.up
        Item.Do(if (Sync.driving == d.called) Icons.CHECK else iconOf(d.system), d.name, if (up) Sync.there[d.called]?.song?.title ?: t("Nothing is playing there") else t("Not in this network right now")) { if (up) Sync.drive(d.called) else Yield.tell(tf("{0} can't be reached", d.name)) }
    }, at = at)
}
fun iconOfDevice(d: Sync.Device?) = if (d == null) Icons.COMPUTER else iconOf(d.system)
