package com.pixel.notiwidget.model

import android.app.PendingIntent
import android.graphics.Bitmap

data class NotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val formattedTime: String,
    val postTime: Long,
    val appIcon: Bitmap?,
    val contentIntent: PendingIntent?,
    val isClearable: Boolean,
    val autoCancel: Boolean,
)
