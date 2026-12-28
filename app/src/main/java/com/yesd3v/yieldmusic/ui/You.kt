// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.Credit
import com.yesd3v.yieldmusic.data.Listen
import com.yesd3v.yieldmusic.data.Styles
import com.yesd3v.yieldmusic.data.Track
import com.yesd3v.yieldmusic.data.names
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.look.Icons
import com.yesd3v.yieldmusic.look.fade
import com.yesd3v.yieldmusic.play.Play
import com.yesd3v.yieldmusic.play.Stats

/** What was played, added up. */
class Sums(val artists: List<Pair<String, Int>>, val songs: List<Pair<Track, Int>>, val album: Pair<Track, Int>?, val styles: List<Pair<String, Float>>)

fun addUp(all: List<Listen>, library: List<Track>): Sums {
    val heard = all.filter { it.seconds >= 30 || it.fraction >= 0.5 }
    val known = library.associateBy { it.key }
    val artists = HashMap<String, Int>(); val spelled = HashMap<String, String>(); val songs = HashMap<String, Int>(); val one = HashMap<String, Track>(); val albums = HashMap<Pair<String, String>, Int>(); val styles = HashMap<String, Int>()
    for (l in heard) {
        for (n in names(l.artist)) if (!n.equals("unknown artist", true)) { val low = n.lowercase(); artists.merge(low, 1, Int::plus); spelled.putIfAbsent(low, n) }
        songs.merge(l.key, 1, Int::plus)
        val s = one.getOrPut(l.key) { known[l.key] ?: Track(title = l.title, artist = l.artist, image = l.image, spotifyId = l.spotifyId, youtubeId = l.key.takeIf { it.length == 11 && l.spotifyId == null }) }
        if (s.album.isNotEmpty() && s.album != "YouTube") albums.merge(s.album.lowercase() to s.primaryArtist.lowercase(), 1, Int::plus)
        Styles.of(l.artist)?.let { styles.merge(it, 1, Int::plus) }
    }
    fun <K> most(m: Map<K, Int>, n: Int) = m.entries.sortedWith(compareByDescending<Map.Entry<K, Int>> { it.value }.thenBy { it.key.toString() }).take(n).map { it.key to it.value }
    val all_ = styles.values.sum().coerceAtLeast(1).toFloat()
    return Sums(most(artists, 5).map { (a, n) -> (spelled[a] ?: a) to n }, most(songs, 5).mapNotNull { (k, n) -> one[k]?.let { it to n } },
        most(albums, 1).firstOrNull()?.let { (k, n) -> one.values.firstOrNull { it.album.lowercase() == k.first && it.primaryArtist.lowercase() == k.second }?.let { it to n } }, most(styles, 5).map { (s, n) -> s to n / all_ })
}

fun thousands(n: Long): String = "%,d".format(java.util.Locale.ROOT, n).replace(',', '\u202f')
private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
fun month(iso: String): String { val p = iso.split('-'); val m = p.getOrNull(1)?.toIntOrNull() ?: return ""; return MONTHS.getOrNull(m - 1)?.let { "${t(it)} ${p[0]}" } ?: "" }

/** You: how much was played, and who and what the most. */
@Composable
fun YouPage() {
    var you by remember { mutableStateOf<Sums?>(null) }
    LaunchedEffect(Yield.heard.size) { Stats.look(); val (h, l) = Yield.heard to Yield.everySong; Yield.work({ addUp(h, l) }) { r -> you = r.getOrNull() } }
    // The numbers count up as the page opens.
    val up = remember { Animatable(0f) }
    LaunchedEffect(Unit) { up.animateTo(1f, tween(1100, 120, Ease)) }
    val colors = LocalColors.current
    Column {
        val from = month(Stats.since)
        Txt(if (from.isEmpty()) t("What you play shows up here") else tf("What you've played since {0}", from), type(14f, 500), Modifier.padding(horizontal = Side, vertical = 4.dp), 2) { it.subtle }
        Row(Modifier.fillMaxWidth().padding(horizontal = Side, vertical = 16.dp), Arrangement.SpaceBetween) {
            val h = Stats.seconds / 3600
            for ((n, w) in listOf((if (h < 10) "%.1f".format(java.util.Locale.ROOT, h * up.value) else thousands(Math.round(h * up.value))) to "hours listened", thousands(Math.round(Stats.plays * up.value.toDouble())) to "songs played", thousands(Math.round(Stats.songCount * up.value.toDouble())) to "different songs"))
                Column { Txt(n, type(33f, 700, true, 1.12f, 1.15f)) { it.accent }; Txt(t(w), type(12.5f, 600)) { it.subtle } }
        }
        val y = you ?: return
        if (y.songs.isEmpty()) return Group { Words(t("Nothing here yet. Play some music, and your top artists, songs, album and styles appear.")) }
        Group("Top artists") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp)) {
                y.artists.take(4).forEachIndexed { n, (name, plays) ->
                    Column(Modifier.weight(1f).tap(0.94f, name) { Yield.open(Credit(name)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(76.dp), Alignment.Center) {
                            Cover(Yield.face(name), CircleShape, Modifier.size((76 - n * 5).dp), 240)
                            Box(Modifier.align(Alignment.BottomCenter).size(23.dp).graphicsLayer { translationY = 7.dp.toPx() }.drawBehind { drawCircle(colors.p.floor); drawCircle(if (n == 0) colors.p.accent else colors.p.floor.let { colors.p.text.copy(alpha = 0.16f) }, size.minDimension / 2 - 1.5.dp.toPx()) }, Alignment.Center) { Txt("${n + 1}", type(11.5f, 700)) { if (n == 0) it.onAccent else it.text } }
                        }
                        Txt(name, type(13f, 700, align = TextAlign.Center), Modifier.padding(top = 13.dp, start = 4.dp, end = 4.dp))
                        Txt(tf("{0} plays", thousands(plays.toLong())), type(11.5f, 500, align = TextAlign.Center)) { it.subtle }
                    }
                }
                repeat(4 - y.artists.take(4).size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Group("Top songs") {
            val best = y.songs[0].second.coerceAtLeast(1)
            y.songs.forEachIndexed { n, (s, plays) ->
                Row(Modifier.fillMaxWidth().height(62.dp).tap(0.98f, s.title, held = { Yield.menu(s, at = it) }) { if (!Play.staysSilent(s)) Play.list(y.songs.map { it.first }, n, false) }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt("${n + 1}", type(14f, 700), Modifier.width(24.dp)) { if (n == 0) it.accent else it.subtle }
                    SongCover(s, SmallShape, Modifier.size(44.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Txt(s.title, type(14.5f, 700)); Txt(s.artist, type(12.5f, 500)) { it.subtle } }
                    Spacer(Modifier.size(56.dp, 6.dp).drawBehind { val r = CornerRadius(3.dp.toPx()); drawRoundRect(colors.p.raised, cornerRadius = r); drawRoundRect(Brush.horizontalGradient(listOf(colors.p.accent.fade(0.45f), colors.p.accent)), size = Size((size.width * plays / best * up.value).coerceAtLeast(6.dp.toPx()), size.height), cornerRadius = r) })
                    Txt(thousands(plays.toLong()), type(13f, 700, align = TextAlign.End), Modifier.width(36.dp))
                }
            }
        }
        y.album?.let { (s, plays) ->
            Group("Most played album") {
                Row(Modifier.fillMaxWidth().tap(0.98f, s.album) { Yield.openAlbum(s) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Its record looks out behind the cover.
                    Box(Modifier.size(118.dp, 92.dp)) {
                        Spacer(Modifier.size(118.dp, 92.dp).drawBehind { val c = Offset(68.dp.toPx(), center.y); drawCircle(Color(0xFF0A0A0A), 43.dp.toPx(), c); for (r in listOf(36, 29, 22)) drawCircle(Color.White.copy(alpha = 0.08f), r.dp.toPx(), c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())) })
                        SongCover(s, RoundedCornerShape(12.dp), Modifier.size(92.dp), 300)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) { Txt(s.album, type(18f, 800, true), lines = 2); Txt(s.primaryArtist, type(13.5f, 500), Modifier.padding(top = 2.dp)) { it.subtle }; Txt(tf("{0} plays", thousands(plays.toLong())), type(12.5f, 700), Modifier.padding(top = 3.dp)) { it.accent } }
                    Ico(Icons.RIGHT, 16.dp) { it.faint }
                }
            }
        }
        if (y.styles.isNotEmpty()) Group("Your styles") {
            Column(Modifier.padding(vertical = 9.dp)) {
                for ((n, part) in y.styles) Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(t(n), type(13.5f, 700), Modifier.width(112.dp))
                    Spacer(Modifier.weight(1f).height(10.dp).drawBehind { val r = CornerRadius(5.dp.toPx()); drawRoundRect(colors.p.raised, cornerRadius = r); drawRoundRect(Brush.horizontalGradient(listOf(colors.p.accent.fade(0.35f), colors.p.accent)), size = Size((size.width * part / y.styles[0].second * up.value).coerceAtLeast(10.dp.toPx()), size.height), cornerRadius = r) })
                    Txt("${Math.round(part * 100 * up.value)}%", type(13f, 700, align = TextAlign.End), Modifier.width(48.dp)) { it.subtle }
                }
            }
        }
    }
}
