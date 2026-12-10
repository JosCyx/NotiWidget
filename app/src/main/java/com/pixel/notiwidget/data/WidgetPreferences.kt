package com.pixel.notiwidget.data

import android.content.Context

object WidgetPreferences {

    private const val PREFS_NAME = "noti_widget_prefs"
    private const val KEY_CONTAINER_OPACITY = "container_opacity"
    private const val KEY_CARD_OPACITY = "card_opacity"
    private const val KEY_SHOW_HEADER = "show_header"
    private const val KEY_AUTO_DISMISS = "auto_dismiss_on_tap"
    private const val KEY_HIDE_SYSTEM = "hide_system_notifications"
    private const val KEY_HIDE_LOCKED = "hide_content_when_locked"
    private const val KEY_SHOW_HISTORY_BTN = "show_history_button"
    private const val KEY_SHOW_REFRESH_BTN = "show_refresh_button"
    private const val KEY_SHOW_CLEAR_ALL_BTN = "show_clear_all_button"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun containerOpacity(context: Context): Int =
        prefs(context).getInt(KEY_CONTAINER_OPACITY, 0).coerceIn(0, 100)

    fun setContainerOpacity(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_CONTAINER_OPACITY, value.coerceIn(0, 100)).apply()
    }

    fun cardOpacity(context: Context): Int =
        prefs(context).getInt(KEY_CARD_OPACITY, 90).coerceIn(25, 100)

    fun setCardOpacity(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_CARD_OPACITY, value.coerceIn(25, 100)).apply()
    }

    fun showHeader(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_HEADER, false)

    fun setShowHeader(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_HEADER, value).apply()
    }

    fun autoDismissOnTap(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_DISMISS, true)

    fun setAutoDismissOnTap(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_DISMISS, value).apply()
    }

    fun hideSystemNotifications(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_SYSTEM, true)

    fun setHideSystemNotifications(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_SYSTEM, value).apply()
    }

    fun hideContentWhenLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_LOCKED, false)

    fun setHideContentWhenLocked(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_LOCKED, value).apply()
    }

    fun showHistoryButton(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_HISTORY_BTN, true)

    fun setShowHistoryButton(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_HISTORY_BTN, value).apply()
    }

    fun showRefreshButton(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_REFRESH_BTN, true)

    fun setShowRefreshButton(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_REFRESH_BTN, value).apply()
    }

    fun showClearAllButton(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_CLEAR_ALL_BTN, true)

    fun setShowClearAllButton(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_CLEAR_ALL_BTN, value).apply()
    }
}
