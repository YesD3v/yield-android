// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.yesd3v.yieldmusic.Open
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.play.Play

/** Back by one page, and the cover flies back to where it came from. */
fun goBack() {
    val o = Yield.top
    if (o?.from != null) Flight.go("page:${o.number}", o.from!!, o.page?.image ?: o.image, true)
    Yield.back()
}

/** Which page is on: a tab's own, or one that was opened in it. */
private class Place(val tab: Tab, val open: Open?, val deep: Int) {
    val key get() = if (open != null) "open ${open.number}" else tab.name
    override fun equals(other: Any?) = other is Place && other.key == key
    override fun hashCode() = key.hashCode()
}

@Composable
fun Root() {
    Colorful()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val set = Yield.set
    Fold.density = density.density
    val light = isLight()
    // The clock and the battery at the top stay readable.
    val view = LocalView.current
    val activity = LocalActivity.current
    val bright = light && Sheet.v.value < 0.5f && !(Yield.top?.let { it.view !is View.Shelf && it.view !is View.Setting } ?: false)
    SideEffect { activity?.window?.let { w -> WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = bright; isAppearanceLightNavigationBars = light } } }
    // The background is made of what's open, or of what plays.
    val shown = Yield.top?.takeIf { !Yield.player }?.let { o -> if (o.view is View.Setting || o.view is View.Shelf) null else o.page?.image ?: o.image }
    LaunchedEffect(shown, Play.current?.key, Yield.coversFound, set.halftone) { Yield.backdrop(shown) }

    CompositionLocalProvider(LocalOverscrollFactory provides remember(density, scope) { RubberFactory(scope, density) }) {
        val ground = rememberBehind()
        val pages = rememberBehind()
        val all = rememberBehind()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().behind(all)) {
                Box(Modifier.fillMaxSize().behind(pages)) {
                    Box(Modifier.fillMaxSize().behind(ground)) { Backdrop() }
                    CompositionLocalProvider(LocalGround provides ground, LocalBehind provides ground) { Box(Modifier.fillMaxSize().nestedScroll(Fold)) { Pages() } }
                }
                CompositionLocalProvider(LocalBehind provides pages) { BottomBar() }
                PlayerLayer()
            }
            CompositionLocalProvider(LocalBehind provides all) {
                FlightLayer()
                Sheets()
                MenuLayer()
                NoticePill()
            }
        }
    }
    BackHandler(Yield.menu == null && !Yield.player && (Yield.top != null || Yield.tab != Tab.Home)) { goBack() }
}

@Composable
private fun Pages() {
    val holder = rememberSaveableStateHolder()
    val at = Place(Yield.tab, Yield.top, Yield.stacks[Yield.tab]!!.size)
    AnimatedContent(at, Modifier.fillMaxSize(), transitionSpec = {
        val (a, b) = initialState to targetState
        if (a.tab != b.tab) {
            val way = if (b.tab.ordinal > a.tab.ordinal) 1 else -1
            ContentTransform(fadeIn(glide(300)) + slideInHorizontally(glide(380)) { it / 14 * way }, fadeOut(glide(140)) + slideOutHorizontally(glide(260)) { -it / 20 * way }, sizeTransform = null)
        } else if (b.deep >= a.deep) ContentTransform(fadeIn(glide(320)) + slideInHorizontally(glide(420)) { it / 7 }, fadeOut(glide(240)) + scaleOut(glide(380), 0.96f), 1f, null)
        else ContentTransform(fadeIn(glide(280)) + scaleIn(glide(380), 0.96f), fadeOut(glide(200)) + slideOutHorizontally(glide(380)) { it / 7 }, -1f, null)
    }, contentKey = { it.key }, label = "pages") { p ->
        holder.SaveableStateProvider(p.key) {
            val o = p.open
            if (o == null) when (p.tab) { Tab.Home -> HomeScreen(); Tab.Explore -> ExploreScreen(); Tab.Library -> LibraryScreen(); Tab.Search -> SearchScreen() }
            else when (val v = o.view) {
                is View.Shelf -> ShelfPage(v)
                is View.Setting -> SettingsPage(v.page)
                else -> PageScreen(o)
            }
        }
    }
}
