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

/** 锁内只接收日志和交接批次。每批捕获自己的目标，实际 I/O 在锁外按提交顺序执行。 */
internal class AndroidLogCache(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val write: suspend (IJdcrLogCache?, List<LogEntry>) -> Unit = ::writeBatch,
    private val capacity: Int = 1024,
    private val warn: (Exception) -> Unit = { Log.w("jdcr_log_base", "缓存日志写入失败", it) },
) {
    private var enabled = false
    private var outstanding = 0
    private var overflowReported = false
    private var pending = mutableListOf<LogEntry>()
    private var timer: Job? = null
    private var lastWrite: Job? = null

    @get:Synchronized
    @set:Synchronized
    var database: IJdcrLogCache? = null
        set(value) {
            if (field === value) return
            flush()
            field = value
        }

    @Synchronized
    fun enable(debug: Boolean) {
        if (enabled == debug) return
        if (!debug) flush()
        enabled = debug
    }

    @Synchronized
    fun append(entry: LogEntry) {
        if (!enabled || entry.level < Level.D) return
        if (outstanding >= capacity) {
            if (!overflowReported) {
                overflowReported = true
                warn(IllegalStateException("日志缓存已满，跳过新记录"))
            }
            return
        }
        outstanding++
        pending.add(entry)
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
        val previous = lastWrite
        lastWrite = scope.launch {
            try {
                previous?.join()
                write(target, batch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                warn(failure)
            } finally {
                synchronized(this@AndroidLogCache) {
                    outstanding -= batch.size
                    overflowReported = false
                }
            }
        }
    }
}
