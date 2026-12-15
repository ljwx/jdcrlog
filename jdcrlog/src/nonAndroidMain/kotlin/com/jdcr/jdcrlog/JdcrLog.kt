package com.jdcr.jdcrlog

private val runtime = LogRuntime { println("${it.level}/${it.tag}: ${it.message}") }

actual open class JdcrLogBase actual constructor() : TaggedLogger(runtime) {
    actual companion object {
        actual val defaultPrefix = "jdcr"
        actual var globalLogPrefix: String? by runtime::prefix
    }

    actual fun setDefaultTag(feature: String, partition: String?) = setTag(feature, partition)
}
