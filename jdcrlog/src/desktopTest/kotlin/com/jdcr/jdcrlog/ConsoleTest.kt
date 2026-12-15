package com.jdcr.jdcrlog

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleTest {
    @Test
    fun publicLoggerWritesToDesktopConsole() {
        val previous = System.out
        val output = ByteArrayOutputStream()
        val previousPrefix = JdcrLogBase.globalLogPrefix
        try {
            System.setOut(PrintStream(output, true, "UTF-8"))
            JdcrLogBase.globalLogPrefix = "app"
            JdcrLog.enable(true)
            JdcrLog.setDefaultTag("download", "wifi")
            JdcrLog.d("开始")
            JdcrLog.enable(false)
            JdcrLog.d("filtered")
            JdcrLog.iT("raw", "完成")
        } finally {
            System.setOut(previous)
            JdcrLogBase.globalLogPrefix = previousPrefix
            JdcrLog.setDefaultTag()
        }
        assertEquals(listOf("D/app_download_wifi: 开始", "I/raw: 完成"), output.toString("UTF-8").trimEnd().lines())
    }
}
