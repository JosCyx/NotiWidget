package com.pixel.notiwidget.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import com.pixel.notiwidget.R
import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.data.WidgetPreferences
import com.pixel.notiwidget.ui.MainActivity
import com.pixel.notiwidget.util.AppErrorLogger

/**
 * Silent specialUse Foreground Service that keeps oom_adj=200 so Android 17's
 * cached-app freezer never suspends lock/unlock broadcast delivery. Because the app
 * does not request POST_NOTIFICATIONS and uses IMPORTANCE_MIN + VISIBILITY_SECRET,
 * Android suppresses the status-bar icon while keeping the process active, and the
 * running state is surfaced inside MainActivity.
 */
class LockStateKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!WidgetPreferences.hideContentWhenLocked(this)) {
            NotificationRepository.setKeepAliveRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val promoted = runCatching {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        }
        return promoted.fold(
            onSuccess = {
                NotificationRepository.setKeepAliveRunning(true)
                START_STICKY
            },
            onFailure = { err ->
                AppErrorLogger.logError(
                    TAG,
                    "No se pudo promover LockStateKeepAliveService a primer plano",
                    err,
                )
                NotificationRepository.setKeepAliveRunning(false)
                stopSelf()
                START_NOT_STICKY
            },
        )
    }

    override fun onDestroy() {
        NotificationRepository.setKeepAliveRunning(false)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null && existing.importance == NotificationManager.IMPORTANCE_MIN) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.keepalive_channel_name),
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notifications_empty)
            .setContentTitle(getString(R.string.keepalive_noti_title))
            .setContentText(getString(R.string.keepalive_noti_text))
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(openAppIntent)
            .build()
    }

    companion object {
        private const val TAG = "LockStateKeepAliveSvc"
        private const val CHANNEL_ID = "lock_privacy_keepalive"
        private const val NOTIFICATION_ID = 1001

        fun sync(context: Context) {
            val intent = Intent(context, LockStateKeepAliveService::class.java)
            if (WidgetPreferences.hideContentWhenLocked(context)) {
                runCatching { context.startForegroundService(intent) }
                    .onFailure { err ->
                        Log.w(TAG, "No se pudo iniciar LockStateKeepAliveService: ${err.message}")
                    }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            NotificationRepository.setKeepAliveRunning(false)
            runCatching {
                context.stopService(Intent(context, LockStateKeepAliveService::class.java))
            }
        }
    }
}
