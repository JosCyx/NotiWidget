package com.pixel.notiwidget.data

import android.app.PendingIntent
import com.pixel.notiwidget.model.NotificationItem
import com.pixel.notiwidget.service.NotiListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

object NotificationRepository {

    private val _notifications = MutableStateFlow<List<NotificationItem>>(emptyList())
    val notifications: StateFlow<List<NotificationItem>> = _notifications.asStateFlow()

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _isKeepAliveRunning = MutableStateFlow(false)
    val isKeepAliveRunning: StateFlow<Boolean> = _isKeepAliveRunning.asStateFlow()

    private val forceRedacted = AtomicBoolean(false)
    private val itemCache = ConcurrentHashMap<String, NotificationItem>()
    private val stableIds = ConcurrentHashMap<String, Long>()
    private val nextStableId = AtomicLong(1L)
    private val listenerRef = AtomicReference<WeakReference<NotiListenerService>?>(null)

    fun updateAll(items: List<NotificationItem>) {
        val freshItems = HashMap<String, NotificationItem>(items.size)
        for (item in items) {
            freshItems[item.key] = item
        }
        itemCache.clear()
        itemCache.putAll(freshItems)
        stableIds.keys.retainAll(freshItems.keys)
        _notifications.value = items
    }

    fun stableIdForKey(key: String): Long =
        stableIds.computeIfAbsent(key) { nextStableId.getAndIncrement() }

    fun snapshot(): List<NotificationItem> = _notifications.value

    fun getItem(key: String): NotificationItem? = itemCache[key]

    fun getContentIntent(key: String): PendingIntent? = itemCache[key]?.contentIntent

    fun setListener(service: NotiListenerService?) {
        listenerRef.set(service?.let { WeakReference(it) })
    }

    fun setConnected(connected: Boolean) {
        _isListenerConnected.value = connected
        if (!connected) {
            stableIds.clear()
            updateAll(emptyList())
        }
    }

    fun setKeepAliveRunning(running: Boolean) {
        _isKeepAliveRunning.value = running
    }

    fun setForceRedacted(value: Boolean) {
        forceRedacted.set(value)
    }

    fun isForceRedacted(): Boolean = forceRedacted.get()

    fun requestRefresh(forceWidgetUpdate: Boolean = true): Boolean {
        val service = listenerRef.get()?.get() ?: return false
        service.refreshActiveNotifications(forceWidgetUpdate)
        return true
    }

    fun requestDismiss(key: String): Boolean {
        val service = listenerRef.get()?.get() ?: return false
        service.dismissNotification(key)
        return true
    }

    fun requestClearAll(): Boolean {
        val service = listenerRef.get()?.get() ?: return false
        service.clearAllNotifications()
        return true
    }
}
