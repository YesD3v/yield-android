// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.yesd3v.yieldmusic.data.Links
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.ui.Root

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // The smoothest the screen can do.
        display?.supportedModes?.maxByOrNull { it.refreshRate }?.let { m -> window.attributes = window.attributes.apply { preferredRefreshRate = m.refreshRate } }
        setContent { Root() }
        if (state == null) take(intent)
    }
    override fun onResume() { super.onResume(); Updates.back() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); take(i) }

    private fun take(i: Intent?) {
        if (i?.getBooleanExtra("player", false) == true && com.yesd3v.yieldmusic.play.Play.current != null) Yield.player = true
        if (BuildConfig.BUILD_TYPE != "release") i?.getStringExtra("try")?.let(Trying::go)
        if (i?.action == HandOver.ACTION) return HandOver.take(i)
        val text = i?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT) ?: return
        if (Links.parse(text) != null) Yield.import(text) else Yield.tell(t("That isn't a link Yield knows"))
    }
}
