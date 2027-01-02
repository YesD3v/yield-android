// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.yesd3v.yieldmusic.Stage
import com.yesd3v.yieldmusic.Open
import com.yesd3v.yieldmusic.Tab
import com.yesd3v.yieldmusic.View
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.play.Heard

/** Back by one page, and the cover flies back to where it came from. */
fun goBack() {
    val o = Yield.top
    val look = o?.look
    if (o?.from != null && look != null) Flight.go("page:${o.number}", o.from!!, o, look, true)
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
    DisposableEffect(Unit) { Heard.autoDemand = false; onDispose { Heard.autoDemand = true } }
    Colorful()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val set = Yield.set
    Fold.density = density.density
    val light = isLight()
    // The clock and the battery at the top stay readable.
    val view = LocalView.current
    val activity = LocalActivity.current
    val underHalf by remember { derivedStateOf { Sheet.v.value < 0.5f } }
    val bright = light && underHalf && !(Yield.top?.let { it.view !is View.Shelf && it.view !is View.Setting } ?: false)
    SideEffect { activity?.window?.let { w -> WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = bright; isAppearanceLightNavigationBars = light } } }
    // The background is made of what's open, or of what plays.
    val shown = Yield.top?.takeIf { !Yield.player }?.let { o -> if (o.view is View.Setting || o.view is View.Shelf) null else o.page?.image ?: o.image }
    LaunchedEffect(shown, Stage.current?.key, Yield.coversFound, set.halftone) { Yield.backdrop(shown) }
    LaunchedEffect(Yield.mood) { Glare.follow(Yield.mood) }

    CompositionLocalProvider(LocalOverscrollFactory provides remember(density, scope) { RubberFactory(scope, density) }) {
        val ground = rememberBehind()
        val pages = rememberBehind()
        val all = rememberBehind()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().behind(all)) {
                // (With the player all the way up there's nothing to be seen of what's under it.)
                Box(Modifier.fillMaxSize().drawWithContent { if (Sheet.v.value < 1f && !Yield.full) drawContent() }.behind(pages)) {
                    Box(Modifier.fillMaxSize().behind(ground)) { Backdrop() }
                    CompositionLocalProvider(LocalGround provides ground, LocalBehind provides ground) { Box(Modifier.fillMaxSize().nestedScroll(Fold)) { Pages() } }
                }
                CompositionLocalProvider(LocalBehind provides pages) { BottomBar() }
                PlayerLayer()
                FullLayer()
            }
            CompositionLocalProvider(LocalBehind provides all) {
                Sheets()
                MenuLayer()
                NoticePill()
            }
        }
    }
    BackHandler(Yield.menu == null && !Yield.player && (Yield.top != null || Yield.tab != Tab.Home)) { goBack() }
}

/** What the pages are doing right now: going over to another tab (`way`: to which side), into a page, or back out of it. */
private class Turn { var tab = true; var back = false; var way = 1; var last: Place? = null }

@Composable
private fun Pages() {
    val holder = rememberSaveableStateHolder()
    val at = Place(Yield.tab, Yield.top, Yield.stacks[Yield.tab]!!.size)
    val turn = remember { Turn() }
    turn.last.let { was -> if (was != at) { if (was != null) { turn.tab = was.tab != at.tab; turn.back = at.deep < was.deep; turn.way = if (at.tab.ordinal > was.tab.ordinal) 1 else -1 }; turn.last = at } }
    // Each page moves by itself, not as a whole: the cover that flies to it, or from it, is behind its words but doesn't fade or slide with them.
    AnimatedContent(at, Modifier.fillMaxSize(), transitionSpec = { ContentTransform(EnterTransition.None, ExitTransition.None, targetState.deep.toFloat(), null) }, contentKey = { it.key }, label = "pages") { p ->
        val coming = transition.targetState == EnterExitState.Visible
        val v by transition.animateFloat({ glide(if (coming) 340 else if (turn.tab) 170 else 260) }, label = "page") { if (it == EnterExitState.Visible) 1f else 0f }
        // (It stays until its cover has landed.)
        val stay by transition.animateFloat({ tween(if (!coming && turn.back && Flight.trip != null) Flight.LONG + 60 else 1) }, label = "stay") { if (it == EnterExitState.Visible) 1f else 0f }
        val fly = rememberBehind(LocalGround.current)
        Box(Modifier.fillMaxSize().graphicsLayer { stay }) {
            // (What's made of glass on the page sees it as well.)
            Box(Modifier.fillMaxSize().behind(fly)) { Flying(p.open) }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val q = 1 - v
                if (q < 0.001f) return@graphicsLayer
                alpha = v
                val flies = Flight.trip != null
                if (turn.tab) translationX = q * size.width / 16 * turn.way * if (coming) 1 else -1
                else if (coming != turn.back) { if (flies) translationY = q * 22.dp.toPx() else translationX = q * size.width / 7 } // the page itself
                else { val s = 1 - 0.04f * q; scaleX = s; scaleY = s } // the one under it
            }) {
                CompositionLocalProvider(LocalGround provides fly) { holder.SaveableStateProvider(p.key) {
                    val o = p.open
                    if (o == null) when (p.tab) { Tab.Home -> HomeScreen(); Tab.Explore -> ExploreScreen(); Tab.Library -> LibraryScreen(); Tab.Search -> SearchScreen() }
                    else when (val page = o.view) {
                        is View.Shelf -> ShelfPage(page)
                        is View.Setting -> SettingsPage(page.page)
                        else -> PageScreen(o)
                    }
                } }
            }
        }
    }
}
