package com.pixel.notiwidget

import com.pixel.notiwidget.util.ErrorLogStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppErrorLoggerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writesReadsAndClearsWithStacktrace() {
        val logFile = File(tempFolder.root, "errors.log")
        val store = ErrorLogStore(logFile, maxEntries = 50)

        store.append("TestTag", "Fallo simulado", IllegalStateException("Boom"))

        assertEquals(1, store.count())
        val content = store.readAll()
        assertTrue(content.contains("[TestTag] Fallo simulado"))
        assertTrue(content.contains("IllegalStateException: Boom"))

        store.clear()
        assertEquals(0, store.count())
        assertEquals("", store.readAll())
    }

    @Test
    fun rotatesEntriesToRespectMaxLimit() {
        val logFile = File(tempFolder.root, "rotated.log")
        val store = ErrorLogStore(logFile, maxEntries = 3)

        for (i in 1..5) {
            store.append("Tag", "Error $i")
        }

        assertEquals(3, store.count())
        val content = store.readAll()
        assertFalse(content.contains("Error 1"))
        assertFalse(content.contains("Error 2"))
        assertTrue(content.contains("Error 3"))
        assertTrue(content.contains("Error 5"))
    }

    @Test
    fun sanitizesNewlinesSoEachEntryCountsAsOneLine() {
        val logFile = File(tempFolder.root, "multiline.log")
        val store = ErrorLogStore(logFile, maxEntries = 10)

        store.append("Tag\nLine", "Primera línea\nSegunda línea\r\nTercera línea")

        assertEquals(1, store.count())
        val content = store.readAll()
        assertTrue(content.contains("[Tag Line] Primera línea Segunda línea  Tercera línea"))
    }
}
