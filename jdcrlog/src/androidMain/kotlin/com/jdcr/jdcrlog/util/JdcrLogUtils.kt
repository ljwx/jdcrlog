package com.jdcr.jdcrlog.util

import com.jdcr.jdcrlog.JdcrLogBase
import java.io.File

object JdcrLogUtils {
    internal val logFile = LogFile { File(JdcrLogBase.filePath) }

    /** 保留旧版顺序，从文件头开始，每次最多读取 100 行。 */
    fun getLatest(): Result<List<String>> = logFile.next()
    fun resetReadLine() = logFile.reset()
}
