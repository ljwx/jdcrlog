package com.jdcr.jdcrlog.util

import java.io.File
import java.io.IOException

/** 读、写和裁剪共用一把锁，游标始终指向下一条未读的物理行。 */
internal class LogFile(private val file: () -> File) {
    private var offset = 0

    @Synchronized
    fun next(): Result<List<String>> = try {
        val page = file().useLines { it.drop(offset).take(100).toList() }
        offset += page.size
        Result.success(page)
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    @Synchronized
    fun reset() {
        offset = 0
    }

    @Synchronized
    fun append(text: String, checkSize: Boolean) {
        val target = file()
        target.parentFile?.mkdirs()
        if (checkSize && target.length() > 1.8 * 1024 * 1024) {
            try {
                trim(target)
            } catch (failure: IOException) {
                android.util.Log.w("jdcr_log_base", "旧日志清理失败，保留原文件", failure)
            }
        }
        target.appendText(text)
    }

    private fun trim(target: File) {
        val tail = ArrayDeque<String>(850)
        var removed = 0
        target.forEachLine { line ->
            if (tail.size == 850) {
                tail.removeFirst()
                removed++
            }
            tail.addLast(line)
        }
        if (removed == 0) return
        val temp = File.createTempFile("log", ".tmp", target.parentFile)
        try {
            temp.bufferedWriter().use { writer ->
                tail.forEach { writer.appendLine(it) }
            }
            if (!temp.renameTo(target)) throw IOException("无法替换日志文件")
            offset = (offset - removed).coerceAtLeast(0)
        } finally {
            temp.delete()
        }
    }
}
