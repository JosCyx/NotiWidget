package com.pixel.notiwidget.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ErrorLogStore(
    private val file: File,
    private val maxEntries: Int = 150,
) {
    private val lock = Any()

    fun append(tag: String, message: String, throwable: Throwable? = null) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val safeTag = sanitizeSingleLine(tag)
        val safeMessage = sanitizeSingleLine(message)
        val stackSnippet = throwable?.let { err ->
            val sw = StringWriter()
            err.printStackTrace(PrintWriter(sw))
            sw.toString().lineSequence().take(8).joinToString(" | ").trim()
        }

        val line = buildString {
            append("[$timestamp] [$safeTag] $safeMessage")
            if (!stackSnippet.isNullOrEmpty()) {
                append(" :: ").append(sanitizeSingleLine(stackSnippet))
            }
        }

        synchronized(lock) {
            file.parentFile?.mkdirs()
            val existing = if (file.exists()) {
                file.readLines().filter { it.isNotBlank() }
            } else {
                emptyList()
            }
            val trimmed = (existing + line).takeLast(maxEntries)
            file.writeText(trimmed.joinToString("\n", postfix = "\n"))
        }
    }

    fun readAll(): String = synchronized(lock) {
        if (!file.exists()) return ""
        file.readText().trim()
    }

    fun count(): Int = synchronized(lock) {
        if (!file.exists()) return 0
        file.readLines().count { it.isNotBlank() }
    }

    fun clear() = synchronized(lock) {
        if (file.exists()) {
            file.delete()
        }
    }

    private fun sanitizeSingleLine(raw: String): String =
        raw.replace('\r', ' ').replace('\n', ' ').trim()
}

object AppErrorLogger {

    private const val LOG_FILE_NAME = "notiwidget_errors.log"

    @Volatile
    private var store: ErrorLogStore? = null

    @Volatile
    private var crashHandlerInstalled = false

    fun init(context: Context) {
        if (store == null) {
            synchronized(this) {
                if (store == null) {
                    val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
                    store = ErrorLogStore(file)
                }
            }
        }
    }

    fun installCrashHandler(context: Context) {
        init(context)
        if (crashHandlerInstalled) return
        synchronized(this) {
            if (crashHandlerInstalled) return
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                logError(
                    tag = "CRASH",
                    message = "Uncaught exception on thread ${thread.name}",
                    throwable = throwable,
                )
                previous?.uncaughtException(thread, throwable)
            }
            crashHandlerInstalled = true
        }
    }

    fun logError(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            store?.append(tag, message, throwable)
        }
    }

    fun readLog(): String = runCatching {
        store?.readAll().orEmpty()
    }.getOrDefault("")

    fun entryCount(): Int = runCatching {
        store?.count() ?: 0
    }.getOrDefault(0)

    fun clear() {
        runCatching {
            store?.clear()
        }
    }
}
