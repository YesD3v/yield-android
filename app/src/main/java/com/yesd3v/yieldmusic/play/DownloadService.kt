// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.play

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.yesd3v.yieldmusic.Downloads
import com.yesd3v.yieldmusic.MainActivity
import com.yesd3v.yieldmusic.R
import com.yesd3v.yieldmusic.data.t

/** Lets downloads go on while Yield isn't on screen. */
class DownloadService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val m = getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("downloads", t("Downloads"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "downloads").setSmallIcon(R.drawable.ic_notification).setContentTitle(t("Downloading songs")).setContentIntent(open).setOngoing(true).setProgress(0, 0, true).build()
        runCatching { if (Build.VERSION.SDK_INT >= 29) startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(77, n) }
        if (!Downloads.on || Downloads.paused) stopSelf()
        return START_NOT_STICKY
    }
    override fun onTimeout(id: Int, type: Int) { Downloads.pause(); stopSelf() }
}
