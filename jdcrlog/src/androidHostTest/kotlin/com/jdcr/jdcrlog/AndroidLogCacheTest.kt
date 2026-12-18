package com.jdcr.jdcrlog

import com.jdcr.jdcrbase.database.IJdcrLogCache
import com.jdcr.jdcrlog.cache.AndroidLogCache
import com.jdcr.jdcrlog.cache.cacheWarning
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidLogCacheTest {
    private fun entry(text: String, level: Level = Level.D) = LogEntry(level, "tag", text, null)

    // 只比较写入目标的实例身份，不调用 Android 数据库。
    private fun database() = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(IJdcrLogCache::class.java)
    ) { _, method, _ -> error("Unexpected call to $method") } as IJdcrLogCache

    @Test
    fun repeatedEnableKeepsOneTimerAndVerboseStaysOutOfCache() = runTest {
        val writes = mutableListOf<List<String>>()
        val cache = AndroidLogCache(this, write = { _, batch ->
            writes.add(batch.map { it.message })
        })
        cache.append(entry("before"))
        cache.enable(true)
        cache.append(entry("verbose", Level.V))
        cache.append(entry("one"))
        advanceTimeBy(1000)
        cache.enable(true)
        cache.append(entry("two"))
        advanceTimeBy(250)
        assertTrue(writes.isEmpty())
        runCurrent()
        cache.append(entry("three"))
        advanceUntilIdle()
        assertEquals(listOf(listOf("one", "two"), listOf("three")), writes)
    }

    @Test
    fun switchAndDisableDrainToOriginalTargetInOrder() = runTest {
        val first = database()
        val second = database()
        val gate = CompletableDeferred<Unit>()
        val targets = mutableListOf<IJdcrLogCache?>()
        val messages = mutableListOf<String>()
        val cache = AndroidLogCache(this, write = { target, batch ->
            targets.add(target)
            if (target === first) gate.await()
            messages.addAll(batch.map { it.message })
        })
        cache.database = first
        cache.enable(true)
        cache.append(entry("first"))
        cache.database = first
        advanceTimeBy(1499)
        assertTrue(targets.isEmpty())
        cache.database = second
        cache.append(entry("second"))
        cache.database = null
        cache.append(entry("file"))
        cache.enable(false)
        cache.append(entry("release", Level.E))
        runCurrent()
        assertSame(first, targets.single())
        gate.complete(Unit)
        advanceUntilIdle()
        assertSame(second, targets[1])
        assertEquals(null, targets[2])
        assertEquals(listOf("first", "second", "file"), messages)
    }

    @Test
    fun batchTimeoutWarnsAndRestoresCapacity() = runTest {
        val warnings = mutableListOf<Exception>()
        val messages = mutableListOf<String>()
        val cache = AndroidLogCache(this, capacity = 1, warn = { warnings.add(it) }, write = { _, batch ->
            val message = batch.single().message
            if (message == "slow") withTimeout(10) { awaitCancellation() }
            messages.add(message)
        })
        cache.enable(true)
        cache.append(entry("slow"))
        advanceUntilIdle()
        cache.append(entry("next"))
        advanceUntilIdle()
        assertTrue(warnings.single() is TimeoutCancellationException)
        assertEquals(listOf("next"), messages)
    }

    @Test
    fun failedBatchDoesNotStopLaterWrites() = runTest {
        val warnings = mutableListOf<Exception>()
        val messages = mutableListOf<String>()
        val cache = AndroidLogCache(this, write = { _, batch ->
            val message = batch.single().message
            if (message == "bad") error("unavailable")
            messages.add(message)
        }, warn = { warnings.add(it) })
        cache.database = database()
        cache.enable(true)
        cache.append(entry("bad"))
        advanceUntilIdle()
        assertEquals(1500L, testScheduler.currentTime)
        cache.append(entry("ok"))
        advanceUntilIdle()
        assertEquals("unavailable", warnings.single().message)
        assertEquals("缓存日志写入失败 IllegalStateException", cacheWarning(warnings.single()))
        assertEquals(listOf("ok"), messages)
    }

    @Test
    fun oldAndroidNamesAndCommonNamesBothCompile() {
        val calls = mutableListOf<String?>()
        val logger = object : JdcrLogBase() {
            override fun vT(tag: String, msg: String?) { calls.add(msg) }
        }
        logger.v(message = "one")
        logger.vF("feature", message = "two")
        logger.vT("tag", message = "three")
        logger.v(msg = "four")
        assertEquals(listOf("one", "two", "three", "four"), calls.toList())
    }

    @Test
    fun blockedWriteCountsTowardsCapacityAndRecovers() = runTest {
        val gate = CompletableDeferred<Unit>()
        val messages = mutableListOf<String>()
        val warnings = mutableListOf<Exception>()
        val cache = AndroidLogCache(this, capacity = 2, warn = { warnings.add(it) }, write = { _, batch ->
            gate.await()
            messages.addAll(batch.map { it.message })
        })
        cache.enable(true)
        cache.append(entry("1"))
        advanceUntilIdle()
        cache.append(entry("2"))
        repeat(100) { cache.append(entry("overflow")) }
        gate.complete(Unit)
        advanceUntilIdle()
        cache.append(entry("3"))
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), messages)
        assertEquals(1, warnings.size)
        assertEquals("日志缓存已满，跳过新记录", cacheWarning(warnings.single()))
    }
}
