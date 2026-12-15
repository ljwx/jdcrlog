package com.jdcr.jdcrlog.cache

import android.util.Log
import com.jdcr.jdcrbase.database.IJdcrLogCache
import com.jdcr.jdcrlog.Level
import com.jdcr.jdcrlog.LogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class CachedLog(val entry: LogEntry, val timestamp: Long = System.currentTimeMillis())

/** 锁内只接收日志和交接批次。每批捕获自己的目标，实际 I/O 在锁外按提交顺序执行。 */
internal class AndroidLogCache(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val write: suspend (IJdcrLogCache?, List<CachedLog>, Boolean) -> Unit = ::writeBatch,
    private val warn: (Exception) -> Unit = { Log.w("jdcr_log_base", "缓存日志写入失败", it) },
) {
    private var enabled = false
    private var firstBatch = true
    private var pending = mutableListOf<CachedLog>()
    private var timer: Job? = null
    private var lastWrite: Job? = null

    @get:Synchronized
    @set:Synchronized
    var database: IJdcrLogCache? = null
        set(value) {
            if (field === value) return
            flush()
            firstBatch = true
            field = value
        }

    @Synchronized
    fun enable(debug: Boolean) {
        if (enabled == debug) return
        if (!debug) flush()
        firstBatch = true
        enabled = debug
    }

    @Synchronized
    fun append(entry: LogEntry) {
        if (!enabled || entry.level < Level.D) return
        pending.add(CachedLog(entry))
        if (timer != null) return
        val interval = if (database == null) 1250L else 1500L
        val batch = pending
        timer = scope.launch {
            delay(interval)
            synchronized(this@AndroidLogCache) {
                if (pending === batch) flush()
            }
        }
    }

    private fun flush() {
        if (pending.isEmpty()) return
        timer?.cancel()
        timer = null
        val batch = pending
        pending = mutableListOf()
        val target = database
        val checkSize = firstBatch
        firstBatch = false
        val previous = lastWrite
        lastWrite = scope.launch {
            previous?.join()
            try {
                write(target, batch, checkSize)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                warn(failure)
            }
        }
    }
}
