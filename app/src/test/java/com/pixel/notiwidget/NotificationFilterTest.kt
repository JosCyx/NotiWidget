package com.pixel.notiwidget

import com.pixel.notiwidget.model.NotificationItem
import com.pixel.notiwidget.service.NotificationFilter
import com.pixel.notiwidget.service.RawNotificationCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFilterTest {

    private val ownPkg = "com.pixel.notiwidget"

    @Test
    fun excludesOwnPackageAndOngoingNotifications() {
        val input = listOf(
            candidate("own", ownPkg, postTime = 300),
            candidate("ongoing", "com.spotify.music", postTime = 200, isOngoing = true),
            candidate("msg", "com.whatsapp", postTime = 100),
        )

        val result = NotificationFilter.filterAndSort(
            candidates = input,
            ownPackageName = ownPkg,
            hideSystemPackages = true,
        )

        assertEquals(listOf("msg"), result.map { it.key })
    }

    @Test
    fun hidesGroupSummaryWhenChildrenExistButKeepsOrphanSummary() {
        val input = listOf(
            candidate("wa_summary", "com.whatsapp", groupKey = "g_wa", postTime = 400, isGroupSummary = true),
            candidate("wa_child_1", "com.whatsapp", groupKey = "g_wa", postTime = 300, isGroupSummary = false),
            candidate("gm_orphan_summary", "com.google.android.gm", groupKey = "g_gm", postTime = 200, isGroupSummary = true),
        )

        val result = NotificationFilter.filterAndSort(
            candidates = input,
            ownPackageName = ownPkg,
            hideSystemPackages = true,
        )

        assertEquals(listOf("wa_child_1", "gm_orphan_summary"), result.map { it.key })
    }

    @Test
    fun respectsHideSystemPackagesToggle() {
        val input = listOf(
            candidate("sys", "android", postTime = 300),
            candidate("sysui", "com.android.systemui", postTime = 200),
            candidate("app", "com.google.android.apps.messaging", postTime = 100),
        )

        val hidden = NotificationFilter.filterAndSort(input, ownPkg, hideSystemPackages = true)
        assertEquals(listOf("app"), hidden.map { it.key })

        val shown = NotificationFilter.filterAndSort(input, ownPkg, hideSystemPackages = false)
        assertEquals(listOf("sys", "sysui", "app"), shown.map { it.key })
    }

    @Test
    fun sortsDescendingByPostTimeAndCapsMaxItems() {
        val input = (1..40).map { idx ->
            candidate("k_$idx", "com.example.app", postTime = idx.toLong() * 1000L)
        }

        val result = NotificationFilter.filterAndSort(input, ownPkg, hideSystemPackages = true, maxItems = 30)

        assertEquals(30, result.size)
        assertEquals("k_40", result.first().key)
        assertEquals("k_11", result.last().key)
    }

    @Test
    fun hasMeaningfulChangeDetectsIdenticalTextUpdateAndSizeChanges() {
        val item1 = item("k1", "Hola")
        val item1Copy = item("k1", "Hola")
        val item1Updated = item("k1", "Nuevo mensaje")
        val item2 = item("k2", "Otro")

        assertFalse(NotificationFilter.hasMeaningfulChange(listOf(item1), listOf(item1Copy)))
        assertTrue(NotificationFilter.hasMeaningfulChange(listOf(item1), listOf(item1Updated)))
        assertTrue(NotificationFilter.hasMeaningfulChange(listOf(item1), listOf(item1, item2)))
    }

    @Test
    fun extractBodyTextFallsBackToLastNonBlankTextLine() {
        assertEquals(
            "Big",
            NotificationFilter.extractBodyText("Big", "Normal", "Sub", arrayOf("Line1", "Line2")),
        )
        assertEquals(
            "Normal",
            NotificationFilter.extractBodyText(null, "Normal", "Sub", arrayOf("Line1", "Line2")),
        )
        assertEquals(
            "Sub",
            NotificationFilter.extractBodyText("  ", null, "Sub", arrayOf("Line1", "Line2")),
        )
        assertEquals(
            "Mensaje final",
            NotificationFilter.extractBodyText(null, "", " ", arrayOf("Mensaje inicial", "Mensaje final", "  ")),
        )
        assertEquals(
            "",
            NotificationFilter.extractBodyText(null, null, null, null),
        )
    }

    private fun candidate(
        key: String,
        pkg: String,
        groupKey: String? = null,
        postTime: Long = 0L,
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
    ) = RawNotificationCandidate(
        key = key,
        packageName = pkg,
        groupKey = groupKey,
        postTime = postTime,
        isOngoing = isOngoing,
        isGroupSummary = isGroupSummary,
    )

    private fun item(key: String, text: String) = NotificationItem(
        key = key,
        packageName = "com.example.app",
        appName = "App",
        title = "Título",
        text = text,
        formattedTime = "18:00",
        postTime = 1000L,
        appIcon = null,
        contentIntent = null,
        isClearable = true,
        autoCancel = true,
    )
}
