package com.jdcr.jdcrlog

private val platformRuntime = LogRuntime { println("${it.level}/${it.tag}: ${it.message}") }

actual open class JdcrLogBase actual constructor() : TaggedLogger(platformRuntime) {
    actual companion object {
        actual val defaultPrefix = "jdcr"
        actual var globalLogPrefix: String? by platformRuntime::prefix
    }

    actual fun setDefaultTag(feature: String, partition: String?) = setTag(feature, partition)
}
