package com.jdcr.jdcrlog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.time.Clock

enum class Level(val priority: Int) { V(2), D(3), I(4), W(5), E(6) }

/** 兼容 Android 日志模型和 KMP 数据库的构造函数。 */
typealias LogRecordFactory<T> = (
    tag: String, message: String, priority: Long, timestamp: Long, error: Throwable?,
    parts: Triple<String?, String?, String?>?, versionCode: Long, versionName: String, extraData: String?,
) -> T

class LogEntry internal constructor(
    val level: Level,
    val tag: String,
    val message: String,
    val error: Throwable?,
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
) {
    fun <T> toRecord(versionCode: Long, versionName: String, create: LogRecordFactory<T>): T {
        val parts = tag.split('_', limit = 4)
        val index = Triple(parts[0], parts.getOrNull(1), parts.getOrNull(2))
        return create(tag, message, level.priority.toLong(), timestamp, error, index, versionCode, versionName, null)
    }
}

/** 在调用线程接收已过滤的日志。慢速 I/O 请使用 BufferedLogSink。 */
fun interface LogSink {
    fun write(entry: LogEntry)
}

/** 单消费者按入队顺序写入。调用方拥有 scope，正常退出前调用 closeAndJoin。 */
class BufferedLogSink(
    scope: CoroutineScope,
    capacity: Int = 1024,
    private val batchSize: Int = 64,
    private val onFailure: (Throwable) -> Unit,
    private val persist: suspend (List<LogEntry>) -> Unit,
) : LogSink {
    init {
        require(capacity in 1 until Int.MAX_VALUE)
        require(batchSize > 0)
    }

    private val queue = Channel<LogEntry>(capacity)
    private val worker = scope.launch {
        for (first in queue) {
            val batch = mutableListOf(first)
            while (batch.size < batchSize) {
                batch.add(queue.tryReceive().getOrNull() ?: break)
            }
            try {
                persist(batch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onFailure(failure)
            }
        }
    }.also { job -> job.invokeOnCompletion { queue.cancel() } }

    override fun write(entry: LogEntry) {
        val result = queue.trySend(entry)
        if (result.isFailure && !result.isClosed) onFailure(IllegalStateException("日志队列已满"))
    }

    suspend fun closeAndJoin() {
        queue.close()
        worker.join()
    }
}
