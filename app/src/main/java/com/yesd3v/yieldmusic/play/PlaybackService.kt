// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.play

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.yesd3v.yieldmusic.MainActivity
import com.yesd3v.yieldmusic.R
import com.yesd3v.yieldmusic.Yield
import com.yesd3v.yieldmusic.data.t

/** Keeps the music going in the background, and shows it on the lock screen and to headphones, watches and cars. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    /** The player as everyone else sees it: the queue is Yield's, so what's next is asked of it. */
    private class Outside(p: Player) : ForwardingPlayer(p) {
        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM).build()
        override fun isCommandAvailable(c: Int) = availableCommands.contains(c)
        override fun hasNextMediaItem() = true
        override fun hasPreviousMediaItem() = true
        override fun seekToNext() = Play.skip(true)
        override fun seekToNextMediaItem() = Play.skip(true)
        override fun seekToPrevious() = Play.previous()
        override fun seekToPreviousMediaItem() = Play.previous()
        override fun play() = Play.on()
    }

    override fun onCreate() {
        super.onCreate()
        Yield.open(applicationContext)
        Play.player()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("player", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, Outside(Engine.player)).setSessionActivity(open).setCallback(object : MediaSession.Callback {
            // The system, headphones, watches and cars may do everything. Any other app only gets to see that something plays.
            override fun onConnect(s: MediaSession, c: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val b = MediaSession.ConnectionResult.AcceptedResultBuilder(s, c)
                if (c.isTrusted) b.setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).add(SHUFFLE).add(REPEAT).build()).setMediaButtonPreferences(buttons())
                return b.build()
            }
            override fun onCustomCommand(s: MediaSession, c: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                when (command.customAction) { LIKE.customAction -> Play.current?.let(Yield::toggleLike); SHUFFLE.customAction -> Play.toggleShuffle(); REPEAT.customAction -> Play.cycleRepeat() }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }).setMediaButtonPreferences(buttons()).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notification) })
        here = this
    }

    private fun buttons(): List<CommandButton> {
        val on = Play.current?.let(Yield::isLiked) == true
        return listOf(
            CommandButton.Builder(if (on) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED).setDisplayName(t(if (on) "Remove from Liked Songs" else "Add to Liked Songs")).setSessionCommand(LIKE).setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
            CommandButton.Builder(if (Play.shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF).setDisplayName(t("Shuffle")).setSessionCommand(SHUFFLE).setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
        )
    }

    override fun onGetSession(c: MediaSession.ControllerInfo) = session

    /** Swiping Yield away closes it, music included. Locking the phone or switching apps keeps playing. */
    override fun onTaskRemoved(i: Intent?) { Play.save(); pauseAllPlayersAndStopSelf() }

    override fun onDestroy() {
        here = null
        session?.release()
        session = null
        Play.asleep()
        super.onDestroy()
    }

    companion object {
        private val LIKE = SessionCommand("yield.like", Bundle.EMPTY)
        private val SHUFFLE = SessionCommand("yield.shuffle", Bundle.EMPTY)
        private val REPEAT = SessionCommand("yield.repeat", Bundle.EMPTY)
        private var here: PlaybackService? = null
        private var last = ""

        /** What the buttons next to Play say has changed. */
        fun refresh() {
            val s = here ?: return
            val now = "${Play.current?.let(Yield::isLiked)} ${Play.shuffle} ${Play.repeat}"
            if (now == last) return
            last = now
            s.session?.setMediaButtonPreferences(s.buttons())
        }

        /** The active player changed after a crossfade. */
        fun swap() {
            val s = here ?: return
            s.session?.player = Outside(Engine.player)
            last = ""
            refresh()
        }

        /** While songs are downloading, the phone is told that Yield is at work. */
        fun downloading(on: Boolean) {
            val c = Yield.context
            val i = Intent(c, DownloadService::class.java)
            runCatching { if (on) c.startForegroundService(i) else c.stopService(i) }
        }
    }
}
