package com.jdcr.jdcrlog

import com.jdcr.jdcrlog.cache.CachedLog
import com.jdcr.jdcrlog.cache.formatBatch
import com.jdcr.jdcrlog.cache.toLogData
import com.jdcr.jdcrlog.util.LogFile
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LogStorageTest {
    @Test
    fun preserveDatabaseFieldsAndWriteStackOnlyOnceToFile() {
        val error = IllegalStateException("failed")
        val message = "details\n${error.stackTraceToString()}"
        val cached = CachedLog(LogEntry(Level.E, "app_feature_wifi", message, error), 1234L)
        val data = cached.toLogData(42, "1.0")
        assertEquals("app_feature_wifi", data.logTag)
        assertEquals(Triple("app", "feature", "wifi"), data.tagSplit)
        assertEquals(6L, data.level)
        assertEquals(1234L, data.timestamp)
        assertEquals(42L, data.versionCode)
        assertEquals("1.0", data.versionName)
        assertSame(error, data.throwable)
        assertEquals(message, data.message)
        assertTrue(formatBatch(listOf(cached)).endsWith(" E app_feature_wifi: $message\n"))
    }

    @Test
    fun readingAfterShortPageDoesNotSkipAppends() = withLogFile { file, log ->
        file.delete()
        assertTrue(log.next().isFailure)
        log.append((1..102).joinToString("\n", postfix = "\n"), false)
        assertEquals(100, log.next().getOrThrow().size)
        assertEquals(listOf("101", "102"), log.next().getOrThrow())
        assertTrue(log.next().getOrThrow().isEmpty())
        log.append("中文\n", false)
        assertEquals(listOf("中文"), log.next().getOrThrow())
        log.reset()
        assertEquals("1", log.next().getOrThrow().first())
    }

    @Test
    fun trimPreservesUnreadPositionAndLast850Lines() = withLogFile { file, log ->
        file.bufferedWriter().use { writer ->
            val padding = "x".repeat(2200)
            for (i in 1..900) writer.appendLine("$i $padding")
        }
        assertEquals(100, log.next().getOrThrow().size)
        log.append("new\n", true)
        assertEquals(851, file.useLines { it.count() })
        assertTrue(log.next().getOrThrow().first().startsWith("101 "))
        log.reset()
        assertTrue(log.next().getOrThrow().first().startsWith("51 "))
    }

    private fun withLogFile(block: (File, LogFile) -> Unit) {
        val file = File.createTempFile("jdcr-log", ".txt")
        try {
            block(file, LogFile { file })
        } finally {
            file.delete()
        }
    }
}
