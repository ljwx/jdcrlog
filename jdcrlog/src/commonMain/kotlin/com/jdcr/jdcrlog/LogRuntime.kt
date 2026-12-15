package com.jdcr.jdcrlog

import kotlin.concurrent.Volatile

internal class LogRuntime(private val platform: LogSink) {
    @Volatile private var sinks = listOf(platform)

    fun setSinks(additional: List<LogSink>, includePlatform: Boolean) {
        sinks = if (includePlatform) listOf(platform) + additional else additional
    }

    @Volatile var prefix: String? = null
    @Volatile private var minimum: Level? = null

    fun enable(debugMode: Boolean) {
        minimum = if (debugMode) Level.V else Level.I
    }

    fun write(level: Level, tag: String, msg: String?, error: Throwable?) {
        val threshold = minimum ?: return
        if (level < threshold || (msg.isNullOrEmpty() && error == null)) return
        val message = when {
            error == null -> msg.orEmpty()
            msg.isNullOrEmpty() -> error.stackTraceToString()
            else -> "$msg\n${error.stackTraceToString()}"
        }
        val entry = LogEntry(level, tag, message, error)
        for (sink in sinks) {
            try {
                sink.write(entry)
            } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                println("jdcr_log_base 日志输出失败 ${failure::class.simpleName}")
            }
        }
    }
}
