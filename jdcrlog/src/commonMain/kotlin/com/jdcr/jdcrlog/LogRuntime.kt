package com.jdcr.jdcrlog

import kotlin.concurrent.Volatile

internal enum class Level(val priority: Int) { V(2), D(3), I(4), W(5), E(6) }

internal class LogEntry(
    val level: Level,
    val tag: String,
    val message: String,
    val error: Throwable?,
)

internal class LogRuntime(private val console: (LogEntry) -> Unit) {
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
        console(LogEntry(level, tag, message, error))
    }
}
