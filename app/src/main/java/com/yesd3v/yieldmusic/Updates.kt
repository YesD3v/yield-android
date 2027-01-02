// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Net
import com.yesd3v.yieldmusic.data.Store
import com.yesd3v.yieldmusic.data.Trouble
import com.yesd3v.yieldmusic.data.obj
import com.yesd3v.yieldmusic.data.t
import com.yesd3v.yieldmusic.data.tf
import com.yesd3v.yieldmusic.play.Play
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant

/**
 * Updates. Yield looks for a newer release on GitHub when it opens and every few hours. Getting one goes on behind whatever you do and can be
 * paused: it carries on from what's there after a pause or a lost connection, has to match GitHub's checksum, and has to be Yield itself, made
 * with the same key. It only goes in when you say so.
 */
@Stable
object Updates {
    /** Where releases are listed, and how the address of a release's file has to start. (A version for trying things out can be pointed at a stand-in.) */
    var list = "https://api.github.com/repos/YesD3v/yield-android/releases?per_page=20"
    var files = "https://github.com/YesD3v/yield-android/releases/download/"

    data class Info(val tag: String, val title: String, val tagline: String, val published: String, val size: Long, /** Markdown. */ val notes: String, val url: String, val sha256: String, /** How many versions newer than this one there are. */ val behind: Int) {
        fun json() = obj("tag" to tag, "title" to title, "tagline" to tagline, "published" to published, "size" to size, "notes" to notes, "url" to url, "sha256" to sha256, "behind" to behind)
        companion object { fun read(j: Json) = Info(j["tag"].str ?: "", j["title"].str ?: "", j["tagline"].str ?: "", j["published"].str ?: "", j["size"].long ?: 0, j["notes"].str ?: "", j["url"].str ?: "", j["sha256"].str ?: "", j["behind"].int ?: 1) }
    }

    enum class Step { /** There's none, or it was skipped. */ None, Found, Getting, Paused, /** The connection is gone; it carries on by itself. */ Waiting, Checking, /** It's here, and goes in when you say so. */ Ready,
        /** Android has to be told that Yield may install its own updates. */ Allow, /** Android is putting it in. */ Installing, /** It has gone in: what's new in the version that's running. */ Installed }

    var step by mutableStateOf(Step.None)
        private set
    var info by mutableStateOf<Info?>(null)
        private set
    var part by mutableStateOf<Float?>(null)
        private set
    var detail by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var said by mutableStateOf("")
    /** What Settings says about it. */
    val status get() = said.ifEmpty { t("Looks for a newer version when it opens, and every few hours") }
    /** Its sheet is open. */
    var shown by mutableStateOf(false)
    var looking by mutableStateOf(false)
        private set
    val some get() = step != Step.None && step != Step.Installed

    private var looked = 0L
    @Volatile private var run = 0
    private val dir get() = File(Store.local, "update")
    private val file get() = File(dir, "Yield.apk")
    private val coming get() = File(dir, "Yield.apk.part")

    // ---------------------------------------------------------------- versions and releases

    private fun numbers(v: String) = v.trim().trimStart('v', 'V').substringBefore(' ').split('.', '-', '+').map { it.toIntOrNull() }.takeWhile { it != null }.map { it!! }
    private fun compare(a: List<Int>, b: List<Int>): Int { for (i in 0 until maxOf(a.size, b.size)) { val d = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0); if (d != 0) return d }; return 0 }
    /** Whether one version comes after another: 2026.12.19.2 after 2026.12.19, which is after 2026.12.9. */
    fun newer(a: String, than: String) = compare(numbers(a), numbers(than)) > 0

    /** "Yield 2026.12.24 — an updater" is a name and what's in it. */
    private fun split(name: String): Pair<String, String> { for (s in listOf(" — ", " – ", " - ", ": ")) { val i = name.indexOf(s); if (i > 0) return name.take(i).trim() to name.drop(i + s.length).trim() }; return name.trim() to "" }

    /** Just the "what's new" part of a release's notes: no download instructions or checksums. */
    private fun clean(body: String): String {
        val l = body.lines()
        val from = l.indexOfFirst { it.trimStart('#', ' ').lowercase().startsWith("new in") } + 1
        return l.drop(from).filter { !it.trimStart().lowercase().startsWith("sha-256") }.joinToString("\n").trim()
    }

    /** The newest release after this version, with the notes of every one in between. Only ones whose file is where it should be and has a checksum count. */
    fun pick(releases: Json, mine: String, from: String): Info? {
        val found = releases.list.mapNotNull { r ->
            if (r["draft"].bool == true || r["prerelease"].bool == true) return@mapNotNull null
            val tag = r["tag_name"].str?.takeIf { numbers(it).isNotEmpty() && newer(it, mine) } ?: return@mapNotNull null
            val apks = r["assets"].list.filter { it["name"].str?.endsWith(".apk", true) == true }
            val f = apks.firstOrNull { it["name"].str.equals("Yield.apk", true) } ?: apks.firstOrNull() ?: return@mapNotNull null
            val sha = f["digest"].str?.takeIf { it.startsWith("sha256:") }?.substring(7)?.lowercase()?.takeIf { s -> s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' } } ?: return@mapNotNull null
            val url = f["browser_download_url"].str?.takeIf { it.startsWith(from) } ?: return@mapNotNull null
            val size = f["size"].long?.takeIf { it in 1..(200L shl 20) } ?: return@mapNotNull null
            val (title, tagline) = split(r["name"].str?.ifEmpty { null } ?: "Yield ${tag.trimStart('v', 'V')}")
            Info(tag, title, tagline, r["published_at"].str ?: "", size, clean(r["body"].str ?: ""), url, sha, 1)
        }.sortedWith { a, b -> compare(numbers(b.tag), numbers(a.tag)) }
        val newest = found.firstOrNull() ?: return null
        // Several versions behind: what's new in each of them.
        return newest.copy(behind = found.size, notes = if (found.size == 1) newest.notes else found.joinToString("\n") { "## ${it.title}${if (it.tagline.isEmpty()) "" else ": ${it.tagline}"}\n${it.notes}" })
    }

    fun megabytes(n: Long): String { val m = n / 1_048_576.0; return if (m >= 10) "${Math.round(m)} MB" else "%.1f MB".format(java.util.Locale.ROOT, m) }
    fun ago(iso: String): String {
        val h = runCatching { Duration.between(Instant.parse(iso), Instant.now()).toHours() }.getOrNull() ?: return ""
        return if (h < 1) t("just now") else if (h < 24) tf("{0} h ago", h) else if (h < 48) t("yesterday") else tf("{0} days ago", h / 24)
    }

    // ---------------------------------------------------------------- looking

    internal fun shouldAuto(appId: String, buildType: String, debug: Boolean) = appId == "com.yesd3v.yield" && buildType != "dev" && !debug
    private val auto get() = shouldAuto(BuildConfig.APPLICATION_ID, BuildConfig.BUILD_TYPE, BuildConfig.DEBUG)

    /** When Yield opens: what came of an update that went in, one that's still here, and whether there's a newer one. */
    fun open() {
        val now = Store.load("updated.json")
        if (now["tag"].str?.let { compare(numbers(it), numbers(BuildConfig.VERSION_NAME)) } == 0) {
            Store.save("updated.json") { emptyMap<String, Any?>() }
            info = Info.read(now)
            step = Step.Installed
            Yield.offer("${tf("{0} is in", info!!.title)}  ·  ${t("What's new")}") { shown = true }
            Yield.work({ dir.deleteRecursively() }) {}
            if (now["playing"].bool == true) Yield.later(900) { if (!Play.playing) Play.toggle() } // the song that was on carries on
        }
        if (auto) Yield.later(3000) { look(false) }
    }

    /** Every now and then while Yield is open. */
    fun watch() { if (auto && looked > 0 && SystemClock.elapsedRealtime() - looked > 6 * 3600_000L) look(false) }

    fun look(asked: Boolean) {
        if (looking || step in listOf(Step.Getting, Step.Checking, Step.Installing)) return
        if (Yield.cutOff) { if (asked) Yield.fail(t("No internet")); return }
        looking = true
        looked = SystemClock.elapsedRealtime()
        said = t("Looking for a newer version")
        Yield.work({
            try { pick(Net.json(list, "User-Agent" to "Yield-Updater", "Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28"), BuildConfig.VERSION_NAME, files) } catch (e: Trouble.Status) { if (e.code == 404) null else throw e } // (404: no release yet)
        }) { r ->
            looking = false
            r.onFailure { said = t("Couldn't reach GitHub"); Store.log("update: ${it.message}"); if (asked) Yield.fail(t("Couldn't look for updates"), it) }
                .onSuccess { new -> found(new, asked) }
        }
    }

    private fun found(new: Info?, asked: Boolean) {
        if (new == null) {
            said = t("You have the newest version")
            if (step == Step.Found || step == Step.Paused) { step = Step.None; info = null }
            if (asked) Yield.done(said)
            return
        }
        if (!asked && Yield.set.skippedUpdate == new.tag) { said = tf("{0} is out. You skipped it", new.title); return }
        said = tf("{0} is out", new.title)
        if (info?.sha256 == new.sha256 && step == Step.Ready) return
        info = new
        error = null
        part = coming.length().takeIf { it > 0 && keptSha() == new.sha256 }?.let { it.toFloat() / new.size }
        // It may be here already, from before Yield was closed.
        Yield.work({ file.length() == new.size && sum(file) == new.sha256 }) { r ->
            step = if (r.getOrDefault(false)) Step.Ready else if (part != null) Step.Paused else Step.Found
            detail = if (step == Step.Paused) paused() else ""
            if (asked) shown = true
            else if (step == Step.Ready) Yield.offer(t("Update ready")) { shown = true }
            else if (Yield.set.updatesAuto && !metered()) get(true)
            else Yield.offer("${said}  ·  ${t("What's new")}") { shown = true }
        }
    }

    private fun metered() = Yield.context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false
    private fun paused() = info?.let { i -> part?.let { tf("Paused at {0} of {1}", megabytes((it * i.size).toLong()), megabytes(i.size)) } } ?: t("Paused")

    fun skip() { val i = info ?: return; Yield.change { copy(skippedUpdate = i.tag) }; said = tf("{0} is out. You skipped it", i.title); drop() }
    /** Calls it off, and throws away what there is of it. */
    fun drop() { run++; shown = false; step = Step.None; part = null; error = null; Yield.work({ dir.deleteRecursively() }) {} }

    // ---------------------------------------------------------------- getting it

    private fun keptSha() = runCatching { File(dir, "sha256").readText() }.getOrNull()
    private fun sum(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }

    private class Stopped : Exception()
    private class No(m: String) : Exception(m)

    /** Fetches it, or the rest of it. `quiet`: it started by itself. */
    fun get(quiet: Boolean = false) {
        val i = info ?: return
        val mine = ++run
        step = Step.Getting
        error = null
        detail = t("Getting ready")
        Yield.change { copy(skippedUpdate = null) }
        fun say(s: Step, p: Float?, words: String) = Yield.later(0) { if (mine == run) { step = s; part = p; detail = words } }
        Yield.work({
            dir.mkdirs()
            if (keptSha() != i.sha256) { file.delete(); coming.delete(); File(dir, "sha256").writeText(i.sha256) }
            var tries = 0
            while (!file.exists()) {
                try { rest(i, { mine != run }) { p, w -> say(Step.Getting, p, w) }; tries = 0
                    say(Step.Checking, 1f, t("Comparing it with GitHub's checksum"))
                    if (sum(coming) != i.sha256) { coming.delete(); throw No(t("The download didn't match GitHub's checksum, so it was thrown away.")) }
                    coming.renameTo(file)
                } catch (e: IOException) {
                    // No answer, or one that stopped partway: it's tried again, a little later each time.
                    if (mine != run) throw Stopped()
                    Store.log("update: ${e.message}")
                    say(Step.Waiting, coming.length().toFloat() / i.size, t("Waiting for a connection"))
                    repeat(minOf(++tries * 4, 60)) { Thread.sleep(500); if (mine != run) throw Stopped() }
                }
            }
            proper(file)
        }) { r ->
            if (mine != run) return@work
            r.onSuccess { step = Step.Ready; part = null; detail = ""; said = tf("{0} is ready to go in", i.title); if (!shown) Yield.offer(t("Update ready")) { shown = true } }
                .onFailure { e -> if (e is Stopped) return@onFailure; step = Step.Found; part = null; error = (e as? No)?.message ?: t("GitHub didn't give out the update. Try again in a moment."); Store.log("update: ${e.message}"); if (!shown && !quiet) Yield.fail(t("Couldn't get the update"), e) }
        }
    }

    fun pause() { run++; step = Step.Paused; detail = paused() }

    private fun rest(i: Info, stop: () -> Boolean, say: (Float, String) -> Unit) {
        if (Net.gone) throw IOException("no internet")
        val had = coming.length()
        val q = okhttp3.Request.Builder().url(i.url).header("User-Agent", "Yield-Updater").header("Accept-Encoding", "identity").apply { if (had > 0) header("Range", "bytes=$had-") }.build()
        Net.client.newCall(q).execute().use { a ->
            if (a.code == 416) { coming.delete(); throw IOException("not a part of this file") }
            if (a.code == 408 || a.code == 429 || a.code >= 500) throw IOException("GitHub answered ${a.code}")
            if (a.code != 200 && a.code != 206) throw No(t("GitHub didn't give out the update. Try again in a moment."))
            val on = a.code == 206
            var done = if (on) had else 0
            val (from, began) = done to SystemClock.elapsedRealtime()
            var last = 0L
            FileOutputStream(coming, on).use { out ->
                val b = ByteArray(1 shl 16)
                val s = a.body.byteStream()
                while (true) {
                    if (stop()) throw Stopped()
                    val n = s.read(b)
                    if (n < 0) break
                    done += n
                    if (done > i.size) { coming.delete(); throw No(t("The download didn't match GitHub's checksum, so it was thrown away.")) }
                    out.write(b, 0, n)
                    val now = SystemClock.elapsedRealtime()
                    if (now - last > 120) {
                        last = now
                        val speed = (done - from) * 1000 / (now - began).coerceAtLeast(1)
                        say(done.toFloat() / i.size, tf("{0} of {1}", megabytes(done), megabytes(i.size)) + if (now - began > 800 && speed > 1000) "  ·  ${megabytes(speed)}/s" else "")
                    }
                }
            }
            if (done < i.size) throw IOException("it stopped at $done of ${i.size}")
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> = (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory } else p.signatures)?.mapTo(HashSet()) { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } } ?: emptySet()

    /** What came has to be Yield, newer than this one, and made with the same key: Android would only say no at the very end. */
    @Suppress("DEPRECATION")
    private fun proper(f: File) {
        val m = Yield.context.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val new = m.getPackageArchiveInfo(f.path, flag)
        val old = m.getPackageInfo(Yield.context.packageName, flag)
        fun no(why: String): Nothing { f.delete(); throw No(t(why)) }
        if (new == null || new.packageName != old.packageName) no("That file isn't Yield, so it was thrown away.")
        val (a, b) = signers(new) to signers(old)
        if (a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()) no("It was made with another key than this Yield, so Android wouldn't put it in.")
        val (x, y) = if (Build.VERSION.SDK_INT >= 28) new.longVersionCode to old.longVersionCode else new.versionCode.toLong() to old.versionCode.toLong()
        if (x <= y) no("It isn't newer than this Yield, so Android wouldn't put it in.")
    }

    // ---------------------------------------------------------------- putting it in

    /** Android's question whether it may, to show again if it was put away. */
    private var question: Intent? = null

    fun install() {
        val i = info ?: return
        val c = Yield.context
        error = null
        if (!c.packageManager.canRequestPackageInstalls()) { step = Step.Allow; return }
        question?.let { q -> if (step == Step.Installing) { runCatching { c.startActivity(q) }; return } }
        step = Step.Installing
        val playing = Play.playing
        Play.save()
        Store.save("updated.json") { i.json() + ("playing" to playing) }
        Yield.work({
            Store.settle()
            val p = c.packageManager.packageInstaller
            p.mySessions.forEach { s -> runCatching { p.abandonSession(s.sessionId) } }
            val id = p.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(c.packageName)
                setSize(file.length())
                // An app that updates itself needs no tap, once it may install at all.
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            })
            p.openSession(id).use { s ->
                s.openWrite("Yield.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out, 1 shl 17) }; s.fsync(out) }
                s.commit(PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java).setAction(UpdateReceiver.SAID), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender)
            }
        }) { r -> r.onFailure { failed(it.message) } }
    }

    /** Opens Android's page where Yield is allowed to install its updates. */
    fun allow() {
        val c = Yield.context
        val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(i) }.onFailure { runCatching { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    /** Yield is in front again: if it was just allowed, it goes on by itself. */
    fun back() { if (step == Step.Allow && Yield.context.packageManager.canRequestPackageInstalls()) install() }

    internal fun asks(q: Intent) { question = q.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); runCatching { Yield.context.startActivity(question) } }
    internal fun failed(why: String?) {
        question = null
        Store.save("updated.json") { emptyMap<String, Any?>() }
        if (step != Step.Installing) return
        step = Step.Ready
        error = if (why == null) t("It was called off. You can put it in any time.") else tf("Android couldn't put it in: {0}", why)
        shown = true
    }

    /** What stands under its name. */
    val line: String get() {
        val i = info ?: return ""
        return when (step) {
            Step.Found -> listOfNotNull(ago(i.published).ifEmpty { null }?.let { tf("Released {0}", it) }, megabytes(i.size), if (i.behind > 1) tf("{0} versions since yours", i.behind) else null).joinToString("  ·  ")
            Step.Ready, Step.Allow -> t("Downloaded and checked")
            Step.Installing -> t("Android is putting it in")
            Step.Installed -> t("You're on it now")
            else -> detail
        }
    }

    /** For trying out how it looks. */
    fun pretend(s: String) { info = Info("v2099.1.1", "Yield 2099.1.1", "a pretend update", Store.now(), 9_105_472, "### Something new\n- **Bold** news, and what it does for you\n- Another one, a little longer, so it goes on in a second line\n\n### Fixed\n- Small things", "", "", 2); step = Step.valueOf(s); part = 0.62f; detail = "5.4 MB of 8.7 MB  ·  3.1 MB/s"; shown = true }
}

/** Hears from Android how an update went, and runs once more when Yield has been replaced by its new version, to open it again. */
class UpdateReceiver : BroadcastReceiver() {
    companion object { val SAID = "${BuildConfig.APPLICATION_ID}.UPDATE" }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) return replaced(c)
        if (i.action != SAID) return
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT))?.let(Updates::asks)
            PackageInstaller.STATUS_SUCCESS -> {} // it's being replaced right now
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.failed(null)
            else -> Updates.failed(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "?")
        }
    }

    private fun replaced(c: Context) {
        // Only after an update that was started in Yield: one from a store or a computer opens nothing.
        if (Store.load("updated.json")["tag"].isNull) return
        val open = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { c.startActivity(open) }
        // Where Android doesn't let it open by itself, a tap here does.
        val n = NotificationManagerCompat.from(c)
        n.createNotificationChannel(androidx.core.app.NotificationChannelCompat.Builder("updated", NotificationManagerCompat.IMPORTANCE_HIGH).setName(t("Updates")).build())
        runCatching { @Suppress("MissingPermission") n.notify(78, NotificationCompat.Builder(c, "updated").setSmallIcon(R.drawable.ic_notification).setContentTitle(tf("{0} is in", "Yield ${BuildConfig.VERSION_NAME}")).setContentText(t("Tap to open it")).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).setAutoCancel(true).setTimeoutAfter(120_000).build()) }
    }
}
