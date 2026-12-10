package com.pixel.notiwidget.service

import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.util.LruCache
import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.data.WidgetPreferences
import com.pixel.notiwidget.model.NotificationItem
import com.pixel.notiwidget.util.AppErrorLogger
import com.pixel.notiwidget.widget.NotiWidgetProvider
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

class NotiListenerService : NotificationListenerService() {

    private val appNameCache = ConcurrentHashMap<String, String>()
    private val iconCache = LruCache<String, Bitmap>(32)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val debouncedRefresh = Runnable {
        refreshActiveNotifications(forceWidgetUpdate = false)
    }
    private val unlockCheckToken = Any()

    @Volatile
    private var lockReceiverRegistered = false

    private val lockStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!WidgetPreferences.hideContentWhenLocked(this@NotiListenerService)) {
                NotificationRepository.setForceRedacted(false)
                cancelUnlockChecks()
                return
            }

            Log.i(
                TAG,
                "Lock event action=${intent?.action} locked=${isKeyguardLocked()} interactive=${isScreenInteractive()}",
            )

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    cancelUnlockChecks()
                    NotificationRepository.setForceRedacted(true)
                    NotiWidgetProvider.notifyDataChanged(this@NotiListenerService)
                }
                Intent.ACTION_USER_PRESENT -> {
                    cancelUnlockChecks()
                    NotificationRepository.setForceRedacted(false)
                    NotiWidgetProvider.notifyDataChanged(this@NotiListenerService)
                }
                Intent.ACTION_SCREEN_ON -> {
                    val locked = isKeyguardLocked()
                    if (!locked) {
                        cancelUnlockChecks()
                        NotificationRepository.setForceRedacted(false)
                        NotiWidgetProvider.notifyDataChanged(this@NotiListenerService)
                    } else {
                        NotificationRepository.setForceRedacted(true)
                        NotiWidgetProvider.notifyDataChanged(this@NotiListenerService)
                        scheduleUnlockChecks()
                    }
                }
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        AppErrorLogger.init(this)
        registerLockReceiver()
        LockStateKeepAliveService.sync(this)
        NotificationRepository.setListener(this)
        NotificationRepository.setConnected(true)
        NotificationRepository.setForceRedacted(isKeyguardLocked())
        refreshActiveNotifications(forceWidgetUpdate = true)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        unregisterLockReceiver()
        LockStateKeepAliveService.stop(this)
        cancelUnlockChecks()
        mainHandler.removeCallbacks(debouncedRefresh)
        NotificationRepository.setListener(null)
        NotificationRepository.setConnected(false)
        NotiWidgetProvider.notifyDataChanged(this)
    }

    override fun onDestroy() {
        unregisterLockReceiver()
        cancelUnlockChecks()
        mainHandler.removeCallbacks(debouncedRefresh)
        iconCache.evictAll()
        super.onDestroy()
    }

    private fun isKeyguardLocked(): Boolean {
        return getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
    }

    private fun isScreenInteractive(): Boolean {
        return getSystemService(PowerManager::class.java)?.isInteractive == true
    }

    private fun scheduleUnlockChecks() {
        cancelUnlockChecks()
        val startMs = SystemClock.elapsedRealtime()
        lateinit var pollRunnable: Runnable
        pollRunnable = Runnable {
            if (!WidgetPreferences.hideContentWhenLocked(this)) {
                cancelUnlockChecks()
                NotificationRepository.setForceRedacted(false)
                return@Runnable
            }
            if (!isScreenInteractive()) {
                cancelUnlockChecks()
                return@Runnable
            }
            val elapsed = SystemClock.elapsedRealtime() - startMs
            if (!isKeyguardLocked()) {
                cancelUnlockChecks()
                NotificationRepository.setForceRedacted(false)
                Log.i(TAG, "Unlock detected via poll after ${elapsed}ms")
                NotiWidgetProvider.notifyDataChanged(this)
                return@Runnable
            }
            if (elapsed >= UNLOCK_CHECK_MAX_MS) {
                cancelUnlockChecks()
                return@Runnable
            }
            val nextDelay = if (elapsed < UNLOCK_CHECK_FAST_WINDOW_MS) {
                UNLOCK_CHECK_FAST_INTERVAL_MS
            } else {
                UNLOCK_CHECK_SLOW_INTERVAL_MS
            }
            mainHandler.postDelayed(pollRunnable, unlockCheckToken, nextDelay)
        }
        mainHandler.postDelayed(pollRunnable, unlockCheckToken, UNLOCK_CHECK_FAST_INTERVAL_MS)
    }

    private fun cancelUnlockChecks() {
        mainHandler.removeCallbacksAndMessages(unlockCheckToken)
    }

    private fun registerLockReceiver() {
        if (lockReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            registerReceiver(lockStateReceiver, filter, Context.RECEIVER_EXPORTED)
            lockReceiverRegistered = true
        }.onFailure { err ->
            AppErrorLogger.logError(TAG, "No se pudo registrar receptor de bloqueo", err)
        }
    }

    private fun unregisterLockReceiver() {
        if (!lockReceiverRegistered) return
        runCatching {
            unregisterReceiver(lockStateReceiver)
        }
        lockReceiverRegistered = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (shouldIgnoreEvent(sbn)) return
        scheduleDebouncedRefresh()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (shouldIgnoreEvent(sbn)) return
        scheduleDebouncedRefresh()
    }

    private fun shouldIgnoreEvent(sbn: StatusBarNotification?): Boolean {
        if (sbn == null) return false
        val isOwnOrOngoing = sbn.packageName == packageName ||
            (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        return isOwnOrOngoing && NotificationRepository.getItem(sbn.key) == null
    }

    private fun scheduleDebouncedRefresh() {
        mainHandler.removeCallbacks(debouncedRefresh)
        mainHandler.postDelayed(debouncedRefresh, REFRESH_DEBOUNCE_MS)
    }

    fun dismissNotification(key: String) {
        try {
            cancelNotification(key)
        } catch (err: SecurityException) {
            AppErrorLogger.logError(TAG, "SecurityException al descartar notificación", err)
            return
        } catch (err: RuntimeException) {
            AppErrorLogger.logError(TAG, "RuntimeException al descartar notificación", err)
            return
        }
        refreshActiveNotifications(forceWidgetUpdate = true)
    }

    fun clearAllNotifications() {
        try {
            cancelAllNotifications()
        } catch (err: SecurityException) {
            AppErrorLogger.logError(TAG, "SecurityException al limpiar notificaciones", err)
            return
        } catch (err: RuntimeException) {
            AppErrorLogger.logError(TAG, "RuntimeException al limpiar notificaciones", err)
            return
        }
        refreshActiveNotifications(forceWidgetUpdate = true)
    }

    fun refreshActiveNotifications(forceWidgetUpdate: Boolean = true) {
        if (forceWidgetUpdate) {
            mainHandler.removeCallbacks(debouncedRefresh)
        }

        val rawList = try {
            activeNotifications
        } catch (err: SecurityException) {
            AppErrorLogger.logError(TAG, "Sin permiso al leer activeNotifications", err)
            null
        } catch (err: RuntimeException) {
            AppErrorLogger.logError(TAG, "Error inesperado leyendo activeNotifications", err)
            null
        } ?: return

        val byKey = HashMap<String, StatusBarNotification>(rawList.size)
        val candidates = rawList.map { sbn ->
            byKey[sbn.key] = sbn
            val flags = sbn.notification.flags
            RawNotificationCandidate(
                key = sbn.key,
                packageName = sbn.packageName,
                groupKey = sbn.groupKey,
                postTime = sbn.postTime,
                isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0,
                isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            )
        }

        val filtered = NotificationFilter.filterAndSort(
            candidates = candidates,
            ownPackageName = packageName,
            hideSystemPackages = WidgetPreferences.hideSystemNotifications(this),
        )

        val zone = ZoneId.systemDefault()
        val items = filtered.mapNotNull { candidate ->
            val sbn = byKey[candidate.key] ?: return@mapNotNull null
            runCatching { toNotificationItem(sbn, zone) }
                .onFailure { err ->
                    AppErrorLogger.logError(TAG, "Error procesando notificación de ${candidate.packageName}", err)
                }
                .getOrNull()
        }

        val previous = NotificationRepository.snapshot()
        val changed = NotificationFilter.hasMeaningfulChange(previous, items)
        NotificationRepository.updateAll(items)

        val unlockedCleared = isScreenInteractive() &&
            !isKeyguardLocked() &&
            NotificationRepository.isForceRedacted()
        if (unlockedCleared) {
            NotificationRepository.setForceRedacted(false)
        }

        if (forceWidgetUpdate || changed || unlockedCleared) {
            NotiWidgetProvider.notifyDataChanged(this)
        }
    }

    private fun toNotificationItem(
        sbn: StatusBarNotification,
        zone: ZoneId,
    ): NotificationItem {
        val notification = sbn.notification
        val extras = notification.extras ?: Bundle.EMPTY
        val appName = resolveAppName(sbn.packageName)

        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val title = if (!rawTitle.isNullOrEmpty()) rawTitle else appName

        val text = NotificationFilter.extractBodyText(
            bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            text = extras.getCharSequence(Notification.EXTRA_TEXT),
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES),
        )

        val formattedTime = Instant.ofEpochMilli(sbn.postTime)
            .atZone(zone)
            .format(TIME_FORMATTER)

        return NotificationItem(
            key = sbn.key,
            packageName = sbn.packageName,
            appName = appName,
            title = title,
            text = text,
            formattedTime = formattedTime,
            postTime = sbn.postTime,
            appIcon = resolveAppIcon(sbn.packageName),
            contentIntent = notification.contentIntent,
            isClearable = sbn.isClearable,
            autoCancel = (notification.flags and Notification.FLAG_AUTO_CANCEL) != 0,
        )
    }

    private fun resolveAppName(pkg: String): String {
        appNameCache[pkg]?.let { return it }
        return try {
            val appInfo = packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            val label = packageManager.getApplicationLabel(appInfo).toString()
            appNameCache[pkg] = label
            label
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }

    private fun resolveAppIcon(pkg: String): Bitmap? {
        iconCache.get(pkg)?.let { return it }
        val drawable = try {
            packageManager.getApplicationIcon(pkg)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } ?: return null

        val targetPx = (36f * resources.displayMetrics.density).roundToInt().coerceIn(48, 64)
        val bitmap = runCatching { drawableToScaledBitmap(drawable, targetPx) }
            .onFailure { err ->
                AppErrorLogger.logError(TAG, "Error decodificando ícono de $pkg", err)
            }
            .getOrNull() ?: return null
        iconCache.put(pkg, bitmap)
        return bitmap
    }

    private fun drawableToScaledBitmap(drawable: Drawable, sizePx: Int): Bitmap? {
        if (drawable is BitmapDrawable) {
            val src = drawable.bitmap ?: return null
            if (src.isRecycled) return null
            if (src.config == Bitmap.Config.HARDWARE) {
                val swCopy = src.copy(Bitmap.Config.ARGB_8888, false) ?: return null
                return if (swCopy.width == sizePx && swCopy.height == sizePx) {
                    swCopy
                } else {
                    Bitmap.createScaledBitmap(swCopy, sizePx, sizePx, true).also {
                        if (it !== swCopy) swCopy.recycle()
                    }
                }
            }
            if (src.width == sizePx && src.height == sizePx && src.config == Bitmap.Config.ARGB_8888) {
                return src
            }
            return Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }

    companion object {
        private const val TAG = "NotiListenerService"
        private const val REFRESH_DEBOUNCE_MS = 200L
        private const val UNLOCK_CHECK_FAST_WINDOW_MS = 3_000L
        private const val UNLOCK_CHECK_FAST_INTERVAL_MS = 350L
        private const val UNLOCK_CHECK_SLOW_INTERVAL_MS = 700L
        private const val UNLOCK_CHECK_MAX_MS = 30_000L
        private val TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    }
}
