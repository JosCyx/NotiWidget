package com.pixel.notiwidget.widget

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.data.WidgetPreferences
import com.pixel.notiwidget.util.AppErrorLogger

/**
 * Unexported receiver dedicated to internal widget PendingIntents so third-party apps
 * cannot trigger clear/dismiss/refresh actions on NotiWidgetProvider.
 */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        AppErrorLogger.init(context)
        when (intent.action) {
            ACTION_REFRESH -> {
                syncLockState(context)
                if (!NotificationRepository.requestRefresh(forceWidgetUpdate = true)) {
                    NotiWidgetProvider.notifyDataChanged(context)
                }
            }
            ACTION_CLEAR_ALL -> {
                if (!NotificationRepository.requestClearAll()) {
                    NotiWidgetProvider.notifyDataChanged(context)
                }
            }
            ACTION_WIDGET_ITEM_CLICK -> handleWidgetItemClick(context, intent)
        }
    }

    private fun handleWidgetItemClick(context: Context, intent: Intent) {
        when (intent.getStringExtra(EXTRA_WIDGET_ACTION)) {
            WIDGET_ACTION_REFRESH_LIST -> {
                syncLockState(context)
                if (!NotificationRepository.requestRefresh(forceWidgetUpdate = true)) {
                    NotiWidgetProvider.notifyDataChanged(context)
                }
            }
            WIDGET_ACTION_DISMISS_ITEM -> {
                val key = intent.getStringExtra(EXTRA_NOTI_KEY)
                if (key != null && !NotificationRepository.requestDismiss(key)) {
                    NotiWidgetProvider.notifyDataChanged(context)
                }
            }
            WIDGET_ACTION_CLEAR_ALL_LIST -> {
                if (!NotificationRepository.requestClearAll()) {
                    NotiWidgetProvider.notifyDataChanged(context)
                }
            }
            WIDGET_ACTION_OPEN_HISTORY -> openHistory(context)
            else -> openNotification(context, intent.getStringExtra(EXTRA_NOTI_KEY))
        }
    }

    private fun openHistory(context: Context) {
        val historyIntent = resolveHistoryIntent(context)
        if (historyIntent == null) {
            AppErrorLogger.logError(TAG, "Historial de notificaciones no disponible en este dispositivo")
            return
        }
        runCatching {
            context.startActivity(historyIntent, backgroundStartOptions())
        }.onFailure { err ->
            AppErrorLogger.logError(TAG, "No se pudo abrir Historial de notificaciones", err)
        }
    }

    private fun openNotification(context: Context, key: String?) {
        val item = key?.let { NotificationRepository.getItem(it) } ?: return
        val isDeviceLocked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
        val options = backgroundStartOptions()
        var launched = false

        val contentIntent = item.contentIntent
        if (contentIntent != null) {
            try {
                contentIntent.send(options)
                launched = true
            } catch (err: PendingIntent.CanceledException) {
                AppErrorLogger.logError(TAG, "PendingIntent cancelado para ${item.packageName}", err)
            } catch (err: RuntimeException) {
                AppErrorLogger.logError(TAG, "Error lanzando notificación de ${item.packageName}", err)
            }
        } else if (item.packageName != SHELL_PACKAGE) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(item.packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching {
                    context.startActivity(launchIntent, options)
                    launched = true
                }.onFailure { err ->
                    AppErrorLogger.logError(TAG, "No se pudo abrir app ${item.packageName}", err)
                }
            }
        }

        if (launched &&
            !isDeviceLocked &&
            WidgetPreferences.autoDismissOnTap(context) &&
            (item.isClearable || item.autoCancel)
        ) {
            NotificationRepository.requestDismiss(key)
        }
    }

    private fun syncLockState(context: Context) {
        val locked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
        NotificationRepository.setForceRedacted(locked)
    }

    private fun backgroundStartOptions(): Bundle {
        return ActivityOptions.makeBasic().apply {
            val mode = if (Build.VERSION.SDK_INT >= 36) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
            setPendingIntentBackgroundActivityStartMode(mode)
        }.toBundle()
    }

    companion object {
        private const val TAG = "WidgetActionReceiver"
        private const val SHELL_PACKAGE = "com.android.shell"

        const val ACTION_REFRESH = "com.pixel.notiwidget.ACTION_REFRESH"
        const val ACTION_CLEAR_ALL = "com.pixel.notiwidget.ACTION_CLEAR_ALL"
        const val ACTION_WIDGET_ITEM_CLICK = "com.pixel.notiwidget.ACTION_WIDGET_ITEM_CLICK"

        const val EXTRA_NOTI_KEY = "extra_noti_key"
        const val EXTRA_WIDGET_ACTION = "extra_widget_action"

        const val WIDGET_ACTION_OPEN_ITEM = "open_item"
        const val WIDGET_ACTION_DISMISS_ITEM = "dismiss_item"
        const val WIDGET_ACTION_REFRESH_LIST = "refresh_list"
        const val WIDGET_ACTION_CLEAR_ALL_LIST = "clear_all_list"
        const val WIDGET_ACTION_OPEN_HISTORY = "open_history"

        fun resolveHistoryIntent(context: Context): Intent? {
            val candidates = arrayOf(
                "android.settings.NOTIFICATION_HISTORY",
                Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS,
                Settings.ACTION_SETTINGS,
            )
            for (action in candidates) {
                val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (context.packageManager.resolveActivity(intent, 0) != null) {
                    return intent
                }
            }
            return null
        }
    }
}
