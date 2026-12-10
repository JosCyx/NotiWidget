package com.pixel.notiwidget

import com.pixel.notiwidget.data.NotificationRepository
import com.pixel.notiwidget.model.NotificationItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRepositoryTest {

    @After
    fun tearDown() {
        NotificationRepository.setConnected(false)
        NotificationRepository.setForceRedacted(false)
        NotificationRepository.setKeepAliveRunning(false)
    }

    @Test
    fun forceRedactedTogglesCleanly() {
        assertFalse(NotificationRepository.isForceRedacted())
        NotificationRepository.setForceRedacted(true)
        assertTrue(NotificationRepository.isForceRedacted())
        NotificationRepository.setForceRedacted(false)
        assertFalse(NotificationRepository.isForceRedacted())
    }

    @Test
    fun updateAllAndGetItemWorkInMemory() {
        val item1 = sampleItem("k1", "App A", "Hola")
        val item2 = sampleItem("k2", "App B", "Mundo")

        NotificationRepository.setConnected(true)
        NotificationRepository.updateAll(listOf(item1, item2))

        assertTrue(NotificationRepository.isListenerConnected.value)
        assertEquals(2, NotificationRepository.snapshot().size)
        assertEquals("Hola", NotificationRepository.getItem("k1")?.title)
        assertEquals("Mundo", NotificationRepository.getItem("k2")?.title)
    }

    @Test
    fun disconnectClearsCachedItems() {
        NotificationRepository.setConnected(true)
        NotificationRepository.updateAll(listOf(sampleItem("k1", "App A", "Hola")))

        NotificationRepository.setConnected(false)

        assertFalse(NotificationRepository.isListenerConnected.value)
        assertTrue(NotificationRepository.snapshot().isEmpty())
        assertNull(NotificationRepository.getItem("k1"))
    }

    @Test
    fun stableIdForKeyIsUniquePositiveAndCleanedOnDisconnect() {
        NotificationRepository.setConnected(true)
        val id1First = NotificationRepository.stableIdForKey("k1")
        val id2 = NotificationRepository.stableIdForKey("k2")
        val id1Second = NotificationRepository.stableIdForKey("k1")

        assertTrue(id1First > 0L)
        assertTrue(id2 > 0L)
        assertNotEquals(-1L, id1First)
        assertNotEquals(-1L, id2)
        assertEquals(id1First, id1Second)
        assertNotEquals(id1First, id2)

        NotificationRepository.setConnected(false)
        val id1AfterDisconnect = NotificationRepository.stableIdForKey("k1")
        assertTrue(id1AfterDisconnect > id2)
    }

    @Test
    fun keepAliveRunningStateTogglesCleanly() {
        assertFalse(NotificationRepository.isKeepAliveRunning.value)
        NotificationRepository.setKeepAliveRunning(true)
        assertTrue(NotificationRepository.isKeepAliveRunning.value)
        NotificationRepository.setKeepAliveRunning(false)
        assertFalse(NotificationRepository.isKeepAliveRunning.value)
    }

    private fun sampleItem(key: String, appName: String, title: String) = NotificationItem(
        key = key,
        packageName = "com.example.test",
        appName = appName,
        title = title,
        text = "Body",
        formattedTime = "12:00",
        postTime = 1000L,
        appIcon = null,
        contentIntent = null,
        isClearable = true,
        autoCancel = true,
    )
}
