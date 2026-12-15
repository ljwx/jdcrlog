package com.jdcr.jdcrlog

import com.jdcr.jdcrlog.log.LogBase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LogTest {
    private val entries = mutableListOf<LogEntry>()
    private val runtime = LogRuntime { entries.add(it) }
    private val log = object : TaggedLogger(runtime) {}

    @Test
    fun explicitInitializationAndReleaseThreshold() {
        log.e("before", null)
        assertTrue(entries.isEmpty())
        log.enable(true)
        log.v("verbose")
        log.d("debug")
        log.enable(false)
        log.d("filtered")
        log.i("info")
        log.w("warning")
        log.e("error", null)
        assertEquals(Level.entries.toList(), entries.map { it.level })
    }

    @Test
    fun tagScopesAndExistingInstancesFollowPrefix() {
        val other = object : TaggedLogger(runtime) {}
        log.enable(true)
        log.setTag("download", "wifi")
        log.i("one")
        runtime.prefix = "app"
        log.wF("browser", "two")
        log.vT("literal", "three")
        log.d("four")
        other.i("five")
        log.setTag("download", "")
        log.e("six", null)
        assertEquals(
            listOf("jdcr_download_wifi", "app_browser", "literal", "app_download_wifi", "app_log", "app_download"),
            entries.map { it.tag },
        )
    }

    @Test
    fun emptyMessagesAndExceptions() {
        log.enable(true)
        log.d(null)
        log.e("", null)
        val error = IllegalArgumentException("bad input")
        log.e(null, error)
        log.w("context", error)
        assertEquals(listOf(error.stackTraceToString(), "context\n${error.stackTraceToString()}"), entries.map { it.message })
        assertSame(error, entries.first().error)
    }

    @Test
    fun publicApiKeepsDefaultsAndVirtualCalls() {
        val tags = mutableListOf<String>()
        val instance = object : JdcrLogBase() {
            override fun iT(tag: String, msg: String?, t: Throwable?) {
                tags.add(tag)
            }
        }
        val log: LogBase = instance
        instance.setDefaultTag()
        log.i("one")
        instance.setDefaultTag("task", "local")
        log.i("two")
        log.iF("ssh", "three")
        assertEquals(listOf("jdcr_log", "jdcr_task_local", "jdcr_ssh"), tags)
    }
}
