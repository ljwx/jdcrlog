package com.jdcr.jdcrlog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class LogSinkTest {
    @Test
    fun cancellingOneCloseWaiterDoesNotCancelDrain() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val written = mutableListOf<String>()
        val sink = BufferedLogSink(this, capacity = 2, batchSize = 1, onFailure = { throw it }) {
            started.complete(Unit)
            release.await()
            written += it.single().message
        }
        sink.write(LogEntry(Level.I, "tag", "first", null))
        sink.write(LogEntry(Level.I, "tag", "second", null))
        started.await()
        val waiter = launch { sink.closeAndJoin() }
        yield()
        waiter.cancel()
        waiter.join()
        release.complete(Unit)
        sink.closeAndJoin()
        assertEquals(listOf("first", "second"), written)
    }

    @Test
    fun throwingReporterDoesNotStopWritesOrBreakOverflowingCaller() = runTest {
        val written = mutableListOf<String>()
        var reports = 0
        val sink = BufferedLogSink(this, capacity = 2, batchSize = 1, onFailure = {
            reports++
            throw it
        }) {
            val text = it.single().message
            if (text == "bad") error("storage failed")
            written.add(text)
        }
        for (message in listOf("bad", "ok", "overflow")) sink.write(LogEntry(Level.I, "tag", message, null))
        sink.closeAndJoin()
        assertEquals(2, reports)
        assertEquals(listOf("ok"), written)
    }

    @Test
    fun reporterCancellationAndErrorsPropagateToCaller() = runTest {
        val entry = LogEntry(Level.I, "tag", "payload", null)
        var failure: Throwable = CancellationException("cancel")
        val sink = BufferedLogSink(this, capacity = 1, onFailure = { throw failure }) {}
        sink.write(entry)
        try {
            assertFailsWith<CancellationException> { sink.write(entry) }
            failure = AssertionError("fatal")
            assertFailsWith<AssertionError> { sink.write(entry) }
        } finally {
            sink.closeAndJoin()
        }
    }

    @Test
    fun batchTimeoutReportsOnceAndContinuesDraining() = runTest {
        val errors = mutableListOf<Throwable>()
        val written = mutableListOf<String>()
        val sink = BufferedLogSink(this, batchSize = 1, onFailure = { errors.add(it) }) { batch ->
            val message = batch.single().message
            if (message == "slow") withTimeout(10) { awaitCancellation() }
            written.add(message)
        }
        sink.write(LogEntry(Level.I, "tag", "slow", null))
        sink.write(LogEntry(Level.I, "tag", "next", null))
        sink.closeAndJoin()
        assertIs<TimeoutCancellationException>(errors.single())
        assertEquals(listOf("next"), written)
    }

    @Test
    fun rethrowingOriginalBatchTimeoutKeepsNextBatch() = runTest {
        val reports = mutableListOf<Throwable>()
        val written = mutableListOf<String>()
        val sink = BufferedLogSink(this, batchSize = 1, onFailure = {
            reports.add(it)
            throw it
        }) { batch ->
            val message = batch.single().message
            if (message == "slow") withTimeout(10) { awaitCancellation() }
            written.add(message)
        }
        sink.write(LogEntry(Level.I, "tag", "slow", null))
        sink.write(LogEntry(Level.I, "tag", "next", null))
        sink.closeAndJoin()
        assertIs<TimeoutCancellationException>(reports.single())
        assertEquals(listOf("next"), written)
    }

    @Test
    fun newCancellationFromReporterStillStopsWorkerAfterTimeout() = runTest {
        val attempts = mutableListOf<String>()
        val sink = BufferedLogSink(this, batchSize = 1, onFailure = {
            throw CancellationException("stop reporting")
        }) { batch ->
            attempts.add(batch.single().message)
            withTimeout(10) { awaitCancellation() }
        }
        sink.write(LogEntry(Level.I, "tag", "slow", null))
        sink.write(LogEntry(Level.I, "tag", "next", null))
        sink.closeAndJoin()
        assertEquals(listOf("slow"), attempts)
    }

    @Test
    fun cancellingOwnerWhileRethrowingTimeoutStopsBeforeNextBatch() = runTest {
        val owner = CoroutineScope(coroutineContext + Job(coroutineContext[Job]))
        val attempts = mutableListOf<String>()
        val sink = BufferedLogSink(owner, batchSize = 1, onFailure = {
            owner.cancel()
            throw it
        }) { batch ->
            attempts.add(batch.single().message)
            withTimeout(10) { awaitCancellation() }
        }
        sink.write(LogEntry(Level.I, "tag", "slow", null))
        sink.write(LogEntry(Level.I, "tag", "next", null))
        sink.closeAndJoin()
        assertEquals(listOf("slow"), attempts)
    }

    @Test
    fun cancellingOwnerStopsDrainingWithoutReportingFailure() = runTest {
        val owner = CoroutineScope(coroutineContext + Job(coroutineContext[Job]))
        val started = CompletableDeferred<Unit>()
        val attempts = mutableListOf<String>()
        val sink = BufferedLogSink(owner, batchSize = 1, onFailure = { error("Unexpected failure $it") }) {
            attempts.add(it.single().message)
            started.complete(Unit)
            awaitCancellation()
        }
        sink.write(LogEntry(Level.I, "tag", "active", null))
        sink.write(LogEntry(Level.I, "tag", "queued", null))
        started.await()
        owner.cancel()
        sink.closeAndJoin()
        assertEquals(listOf("active"), attempts)
    }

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
