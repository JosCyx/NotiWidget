package com.pixel.notiwidget.service

import com.pixel.notiwidget.model.NotificationItem

data class RawNotificationCandidate(
    val key: String,
    val packageName: String,
    val groupKey: String?,
    val postTime: Long,
    val isOngoing: Boolean,
    val isGroupSummary: Boolean,
)

object NotificationFilter {

    const val DEFAULT_MAX_ITEMS = 20
    val SYSTEM_PACKAGES = setOf("android", "com.android.systemui")

    fun extractBodyText(
        bigText: CharSequence?,
        text: CharSequence?,
        subText: CharSequence?,
        textLines: Array<CharSequence>?,
    ): String {
        val direct = listOf(bigText, text, subText)
            .firstNotNullOfOrNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        if (direct != null) return direct
        return textLines
            ?.reversed()
            ?.firstNotNullOfOrNull { it.toString().trim().takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
    }

    fun filterAndSort(
        candidates: List<RawNotificationCandidate>,
        ownPackageName: String,
        hideSystemPackages: Boolean,
        maxItems: Int = DEFAULT_MAX_ITEMS,
    ): List<RawNotificationCandidate> {
        val eligible = candidates.filter { candidate ->
            candidate.packageName != ownPackageName &&
                !candidate.isOngoing &&
                (!hideSystemPackages || candidate.packageName !in SYSTEM_PACKAGES)
        }

        val groupsWithChildren = HashSet<String>()
        for (candidate in eligible) {
            if (!candidate.isGroupSummary) {
                candidate.groupKey?.let { groupsWithChildren.add(it) }
            }
        }

        return eligible
            .filter { candidate ->
                !candidate.isGroupSummary || !groupsWithChildren.contains(candidate.groupKey)
            }
            .sortedByDescending { it.postTime }
            .take(maxItems.coerceAtLeast(0))
    }

    fun hasMeaningfulChange(
        previous: List<NotificationItem>,
        current: List<NotificationItem>,
    ): Boolean {
        if (previous.size != current.size) return true
        for (i in previous.indices) {
            val a = previous[i]
            val b = current[i]
            if (a.key != b.key ||
                a.packageName != b.packageName ||
                a.appName != b.appName ||
                a.title != b.title ||
                a.text != b.text ||
                a.formattedTime != b.formattedTime ||
                a.postTime != b.postTime ||
                a.isClearable != b.isClearable ||
                a.autoCancel != b.autoCancel
            ) {
                return true
            }
        }
        return false
    }
}
