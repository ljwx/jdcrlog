package com.jdcr.jdcrlogcommon

import com.jdcr.jdcrlog.*
import com.jdcr.jdcrlog.util.JdcrLogUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val exclusive = Mutex()

private fun scenario(group: String, name: String, expected: String, run: suspend () -> String) =
    DemoCase(group, name, expected) {
        exclusive.withLock {
            val prefix = JdcrLogBase.globalLogPrefix
            try {
                JdcrLogBase.globalLogPrefix = "lab"
                JdcrLog.enable(true)
                run()
            } finally {
                JdcrLog.setSinks()
                JdcrLogBase.globalLogPrefix = prefix
                JdcrLog.enable(false)
            }
        }
    }

private fun capture(): List<LogEntry> {
    val entries = mutableListOf<LogEntry>()
    JdcrLog.setSinks(LogSink { entries.add(it) }, includePlatform = false)
    return entries
}

internal fun logCases() = listOf(
    scenario("输出规则", "调试与正式模式", "调试输出五级，正式只保留 I、W、E") {
        val entries = capture()
        fun emit() = with(JdcrLog) {
            v("verbose")
            d("debug")
            i("info")
            w("warn")
            e("error", null)
        }
        emit()
        JdcrLog.enable(false)
        emit()
        val levels = entries.map { it.level }
        check(levels == Level.entries + listOf(Level.I, Level.W, Level.E)) { levels.toString() }
        levels.joinToString(" → ")
    },
    scenario("输出规则", "标签与分区", "验证五个等级的 F、T 方法与两个不同实例") {
        val entries = capture()
        with(JdcrLogBase()) {
            setDefaultTag("media", "wifi")
            i("开始")
            vF("db", "v")
            dF("db", "d")
            iF("db", "i")
            wF("db", "w")
            eF("db", "e", null)
            vT("raw", "v")
            dT("raw", "d")
            iT("raw", "i")
            wT("raw", "w")
            eT("raw", "e", null)
        }
        JdcrLogBase().apply { setDefaultTag("other") }.d("另一个实例")
        val tags = entries.map { it.tag }
        check(tags == listOf("lab_media_wifi") + List(5) { "lab_db" } + List(5) { "raw" } + "lab_other") { tags.toString() }
        tags.distinct().joinToString()
    },
    scenario("输出规则", "空消息与异常", "过滤空输入，保留异常对象") {
        val entries = capture()
        val error = IllegalStateException("示例异常")
        JdcrLog.i(msg = null)
        JdcrLog.e(msg = null, t = error)
        check(entries.single().error === error)
        "收到 1 条异常记录"
    },
    scenario("输出与缓存", "双路输出与卸载", "替换后旧接收器不再收到记录") {
        val a = mutableListOf<String>()
        val b = mutableListOf<String>()
        val first = LogSink { a += it.message }
        val second = LogSink { b += it.message }
        JdcrLog.setSinks(first, second, includePlatform = false)
        JdcrLog.i("1")
        JdcrLog.setSinks(second, includePlatform = false)
        JdcrLog.i("2")
        check(a == listOf("1") && b == listOf("1", "2"))
        "A 收到 $a，B 收到 $b"
    },
    scenario("输出与缓存", "文件回查", "写入唯一标记，重置读游标并分页找到该记录") {
        val marker = "demo-${System.nanoTime()}"
        JdcrLog.i(marker)
        JdcrLog.enable(false)
        try {
            withTimeoutOrNull(6000) {
                while (true) {
                    JdcrLogUtils.resetReadLine()
                    var pages = 0
                    while (true) {
                        val lines = JdcrLogUtils.getLatest().getOrElse { error ->
                            // 首次启用时，异步写入可能还没有创建文件。
                            if (error is java.io.FileNotFoundException && pages == 0) {
                                emptyList()
                            } else throw error
                        }
                        if (lines.isEmpty()) break
                        pages++
                        if (lines.any { marker in it }) return@withTimeoutOrNull "第 $pages 页找到 $marker"
                    }
                    delay(150)
                }
            } as? String ?: error("等待缓存落盘超时")
        } finally {
            JdcrLogUtils.resetReadLine()
        }
    },
    scenario("异步批写", "按序排空", "连续写入 25 条，每批最多 4 条，关闭后不丢失") {
        coroutineScope {
            val saved = mutableListOf<String>()
            val sizes = mutableListOf<Int>()
            val sink = BufferedLogSink(this, batchSize = 4, onFailure = { throw it }) { batch ->
                saved.addAll(batch.map { it.message })
                sizes.add(batch.size)
            }
            JdcrLog.setSinks(sink, includePlatform = false)
            repeat(25) { JdcrLog.d("$it") }
            JdcrLog.setSinks()
            sink.closeAndJoin()
            check(saved == List(25) { "$it" } && sizes.all { it in 1..4 })
            "写入 ${saved.size} 条，分 ${sizes.size} 批"
        }
    },
    scenario("异步批写", "失败恢复与容量", "首批写入失败，等待区只留一条，溢出时通知调用方") {
        coroutineScope {
            val started = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val errors = java.util.concurrent.atomic.AtomicInteger()
            val saved = mutableListOf<String>()
            val sink = BufferedLogSink(this, capacity = 1, batchSize = 1, onFailure = { errors.incrementAndGet() }) {
                if (started.complete(Unit)) {
                    resume.await()
                    error("模拟写入失败")
                }
                saved += it.single().message
            }
            JdcrLog.setSinks(sink, includePlatform = false)
            JdcrLog.i("首批")
            started.await()
            JdcrLog.i("保留")
            JdcrLog.i("溢出")
            resume.complete(Unit)
            sink.closeAndJoin()
            check(errors.get() == 2 && saved == listOf("保留")) { "错误 $errors，写入 $saved" }
            "2 次预期通知，恢复后写入 1 条"
        }
    },
)
