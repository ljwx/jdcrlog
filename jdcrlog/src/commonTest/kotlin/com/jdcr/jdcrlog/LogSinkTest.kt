package com.jdcr.jdcrlog

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LogSinkTest {
    @Test
    fun overflowDoesNotBlockConsoleAndClosingDrainsInOrder() = runTest {
        val console = mutableListOf<String>()
        val persisted = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val sink = BufferedLogSink(this, capacity = 2, batchSize = 1, onFailure = { errors.add(it) }) {
            persisted.add(it.single().message)
        }
        val runtime = LogRuntime { console.add(it.message) }
        runtime.setSinks(listOf(sink), true)
        runtime.enable(true)
        for (message in listOf("one", "two", "three")) runtime.write(Level.I, "tag", message, null)
        runtime.setSinks(emptyList(), true)
        sink.closeAndJoin()
        assertEquals(listOf("one", "two", "three"), console)
        assertEquals(listOf("one", "two"), persisted)
        assertEquals(1, errors.size)
    }

    @Test
    fun failedBatchDoesNotLoseNextBatch() = runTest {
        val persisted = mutableListOf<String>()
        val errors = mutableListOf<Throwable>()
        val sink = BufferedLogSink(this, batchSize = 1, onFailure = { errors.add(it) }) {
            if (it.single().message == "bad") error("failed")
            persisted.add(it.single().message)
        }
        val runtime = LogRuntime { error("platform disabled") }
        runtime.setSinks(listOf(sink), false)
        runtime.enable(false)
        runtime.write(Level.D, "tag", "filtered", null)
        runtime.write(Level.I, "tag", "bad", null)
        runtime.write(Level.I, "tag", "ok", null)
        sink.closeAndJoin()
        assertEquals(listOf("ok"), persisted)
        assertEquals("failed", errors.single().message)
    }
}
