package com.pixel.notiwidget.widget

import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.pixel.notiwidget.R
import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.data.WidgetPreferences
import com.pixel.notiwidget.model.NotificationItem
import com.pixel.notiwidget.util.AppErrorLogger

class NotiWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        AppErrorLogger.init(context)
        for (appWidgetId in appWidgetIds) {
            runCatching { updateWidget(context, appWidgetManager, appWidgetId) }
                .onFailure { err ->
                    AppErrorLogger.logError(TAG, "Error actualizando widget $appWidgetId", err)
                }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        AppErrorLogger.init(context)
        runCatching { updateWidget(context, appWidgetManager, appWidgetId) }
            .onFailure { err ->
                AppErrorLogger.logError(TAG, "Error actualizando opciones de widget $appWidgetId", err)
            }
    }

    companion object {
        private const val TAG = "NotiWidgetProvider"
        private const val FOOTER_ITEM_ID = -1L

        fun notifyDataChanged(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, NotiWidgetProvider::class.java)
            val ids = appWidgetManager.getAppWidgetIds(componentName)
            if (ids.isEmpty()) return

            for (id in ids) {
                runCatching { updateWidget(context, appWidgetManager, id) }
                    .onFailure { err ->
                        AppErrorLogger.logError(TAG, "Error refrescando widget $id", err)
                    }
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_noti_panel)

            val containerOpacity = WidgetPreferences.containerOpacity(context)
            if (containerOpacity <= 0) {
                views.setViewVisibility(R.id.widget_bg, View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_bg, View.VISIBLE)
                val alpha = ((containerOpacity * 255) / 100).coerceIn(0, 255)
                views.setInt(R.id.widget_bg, "setImageAlpha", alpha)
            }

            val showHeader = WidgetPreferences.showHeader(context)
            views.setViewVisibility(R.id.widget_header, if (showHeader) View.VISIBLE else View.GONE)

            val hostCategory = appWidgetManager.getAppWidgetOptions(appWidgetId).getInt(
                AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD,
            )
            val isHomeScreenWidget = hostCategory == AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            val isDeviceLocked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
            val shouldRedact = !isHomeScreenWidget &&
                WidgetPreferences.hideContentWhenLocked(context) &&
                (NotificationRepository.isForceRedacted() || isDeviceLocked)

            val items = NotificationRepository.snapshot()
            Log.i(
                TAG,
                "updateWidget id=$appWidgetId hostCategory=$hostCategory forceRedacted=${NotificationRepository.isForceRedacted()} isDeviceLocked=$isDeviceLocked shouldRedact=$shouldRedact items=${items.size}",
            )
            val showHistory = WidgetPreferences.showHistoryButton(context)
            val showRefresh = WidgetPreferences.showRefreshButton(context)
            val showClearAll = WidgetPreferences.showClearAllButton(context)
            val cardOpacity = WidgetPreferences.cardOpacity(context)
            val cardAlpha = ((cardOpacity * 255) / 100).coerceIn(0, 255)

            val collectionBuilder = RemoteViews.RemoteCollectionItems.Builder()
                .setHasStableIds(true)
                .setViewTypeCount(2)
            for (item in items) {
                collectionBuilder.addItem(
                    NotificationRepository.stableIdForKey(item.key),
                    buildRowViews(context, item, cardAlpha, shouldRedact),
                )
            }
            if (items.isNotEmpty() && (showHistory || showRefresh || showClearAll)) {
                collectionBuilder.addItem(
                    FOOTER_ITEM_ID,
                    buildFooterRowViews(context, showHistory, showRefresh, showClearAll),
                )
            }

            views.setRemoteAdapter(R.id.noti_list_view, collectionBuilder.build())
            views.setEmptyView(R.id.noti_list_view, R.id.empty_view)
            views.setTextViewText(R.id.widget_count, items.size.toString())

            val itemClickIntent = Intent(context, WidgetActionReceiver::class.java).apply {
                action = WidgetActionReceiver.ACTION_WIDGET_ITEM_CLICK
            }
            val templatePendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId,
                itemClickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            views.setPendingIntentTemplate(R.id.noti_list_view, templatePendingIntent)

            val emptyRefreshIntent = Intent(context, WidgetActionReceiver::class.java).apply {
                action = WidgetActionReceiver.ACTION_REFRESH
            }
            val emptyRefreshPendingIntent = PendingIntent.getBroadcast(
                context,
                appWidgetId + 30_000,
                emptyRefreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.btn_empty_refresh, emptyRefreshPendingIntent)
            views.setViewVisibility(R.id.btn_empty_refresh, if (showRefresh) View.VISIBLE else View.GONE)

            val emptyHistoryIntent = WidgetActionReceiver.resolveHistoryIntent(context)
            val showEmptyHistory = showHistory && emptyHistoryIntent != null
            views.setViewVisibility(R.id.btn_empty_history, if (showEmptyHistory) View.VISIBLE else View.GONE)
            if (emptyHistoryIntent != null) {
                val emptyHistoryPendingIntent = PendingIntent.getActivity(
                    context,
                    appWidgetId + 40_000,
                    emptyHistoryIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(R.id.btn_empty_history, emptyHistoryPendingIntent)
            }

            views.setViewVisibility(
                R.id.empty_actions_row,
                if (showEmptyHistory || showRefresh) View.VISIBLE else View.GONE,
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildRowViews(
            context: Context,
            item: NotificationItem,
            cardAlpha: Int,
            shouldRedact: Boolean,
        ): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_noti_item)
            row.setInt(R.id.noti_card_bg, "setImageAlpha", cardAlpha)
            row.setTextViewText(R.id.noti_app_name, item.appName)
            row.setTextViewText(R.id.noti_time, item.formattedTime)

            if (shouldRedact) {
                row.setTextViewText(R.id.noti_title, context.getString(R.string.noti_hidden_title))
                row.setViewVisibility(R.id.noti_text, View.VISIBLE)
                row.setTextViewText(R.id.noti_text, context.getString(R.string.noti_hidden_text))
            } else {
                row.setTextViewText(R.id.noti_title, item.title)
                if (item.text.isBlank()) {
                    row.setViewVisibility(R.id.noti_text, View.GONE)
                } else {
                    row.setViewVisibility(R.id.noti_text, View.VISIBLE)
                    row.setTextViewText(R.id.noti_text, item.text)
                }
            }

            if (item.appIcon != null) {
                row.setImageViewBitmap(R.id.noti_app_icon, item.appIcon)
            } else {
                row.setImageViewResource(R.id.noti_app_icon, R.mipmap.ic_launcher_round)
            }

            val openIntent = Intent().apply {
                putExtra(WidgetActionReceiver.EXTRA_WIDGET_ACTION, WidgetActionReceiver.WIDGET_ACTION_OPEN_ITEM)
                putExtra(WidgetActionReceiver.EXTRA_NOTI_KEY, item.key)
            }
            row.setOnClickFillInIntent(R.id.noti_item_body, openIntent)

            if (item.isClearable) {
                row.setViewVisibility(R.id.btn_dismiss_item, View.VISIBLE)
                val dismissIntent = Intent().apply {
                    putExtra(WidgetActionReceiver.EXTRA_WIDGET_ACTION, WidgetActionReceiver.WIDGET_ACTION_DISMISS_ITEM)
                    putExtra(WidgetActionReceiver.EXTRA_NOTI_KEY, item.key)
                }
                row.setOnClickFillInIntent(R.id.btn_dismiss_item, dismissIntent)
            } else {
                row.setViewVisibility(R.id.btn_dismiss_item, View.GONE)
            }

            return row
        }

        private fun buildFooterRowViews(
            context: Context,
            showHistory: Boolean,
            showRefresh: Boolean,
            showClearAll: Boolean,
        ): RemoteViews {
            val footer = RemoteViews(context.packageName, R.layout.widget_noti_footer_item)

            footer.setViewVisibility(R.id.btn_history, if (showHistory) View.VISIBLE else View.GONE)
            if (showHistory) {
                val historyIntent = Intent().apply {
                    putExtra(WidgetActionReceiver.EXTRA_WIDGET_ACTION, WidgetActionReceiver.WIDGET_ACTION_OPEN_HISTORY)
                }
                footer.setOnClickFillInIntent(R.id.btn_history, historyIntent)
            }

            footer.setViewVisibility(R.id.btn_refresh, if (showRefresh) View.VISIBLE else View.GONE)
            if (showRefresh) {
                val refreshIntent = Intent().apply {
                    putExtra(WidgetActionReceiver.EXTRA_WIDGET_ACTION, WidgetActionReceiver.WIDGET_ACTION_REFRESH_LIST)
                }
                footer.setOnClickFillInIntent(R.id.btn_refresh, refreshIntent)
            }

            footer.setViewVisibility(R.id.btn_clear_all, if (showClearAll) View.VISIBLE else View.GONE)
            if (showClearAll) {
                val clearAllIntent = Intent().apply {
                    putExtra(WidgetActionReceiver.EXTRA_WIDGET_ACTION, WidgetActionReceiver.WIDGET_ACTION_CLEAR_ALL_LIST)
                }
                footer.setOnClickFillInIntent(R.id.btn_clear_all, clearAllIntent)
            }

            return footer
        }
    }
}
