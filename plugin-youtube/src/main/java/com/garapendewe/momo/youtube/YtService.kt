package com.garapendewe.momo.youtube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.garapendewe.momo.plugin.PluginEntry

/**
 * Keeps the add-on's process alive, and visible as an ongoing notification, while [YtController] is playing, so a
 * video keeps showing on the dash with the phone's screen off. It owns no player itself: [YtController] starts it
 * when a link is opened and stops it on stop / revoke.
 */
class YtService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            YtController.stop() // tears the pipeline down and calls stop(this) -> stopService
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
        return START_NOT_STICKY // the pipeline lives in-process; if we're killed there's nothing to restart
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val mgr = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr.getNotificationChannel(CHANNEL) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.yt_notif_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            PluginEntry.ownPage(this, YtActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, YtService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.yt_notif_title))
            .setContentText(getString(R.string.yt_notif_text))
            .setSmallIcon(R.drawable.ic_web_video)
            .setContentIntent(open)
            .addAction(0, getString(R.string.yt_notif_stop), stop)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "yt_playback"
        private const val NOTIF_ID = 43
        private const val ACTION_STOP = "com.garapendewe.momo.youtube.action.STOP"

        fun start(context: Context) {
            val i = Intent(context, YtService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, YtService::class.java))
        }
    }
}
