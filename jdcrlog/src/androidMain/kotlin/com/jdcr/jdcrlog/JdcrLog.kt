package com.jdcr.jdcrlog

import android.util.Log
import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrbase.database.IJdcrLogCache
import com.jdcr.jdcrlog.cache.AndroidLogCache

private val cache = AndroidLogCache()
private val platformRuntime = LogRuntime { entry ->
    cache.append(entry)
    entry.message.chunked(4000).forEach { Log.println(entry.level.priority, entry.tag, it) }
}

actual open class JdcrLogBase actual constructor() : TaggedLogger(platformRuntime) {
    actual companion object {
        actual val defaultPrefix = "jdcr"
        actual var globalLogPrefix: String? by platformRuntime::prefix

        var dbServer: IJdcrLogCache? by cache::database
        internal val filePath by lazy { JdcrAppUtils.getAppContext().cacheDir.absolutePath + "/debug/log/log.txt" }
    }

    actual fun setDefaultTag(feature: String, partition: String?) = setTag(feature, partition)

    /** 兼容旧调用，现在每条日志都使用最新前缀。 */
    fun updateDefaultTag() = Unit

    fun setConfig(debug: Boolean) = synchronized(cache) {
        cache.enable(debug)
        platformRuntime.enable(debug)
    }

    override fun enable(debugMode: Boolean) = setConfig(debugMode)

    // 旧版 Android 支持 message 命名参数，共享接口用 msg。位置参数仍优先匹配 String。
    fun v(message: CharSequence?) = v(msg = message?.toString())
    fun vF(feature: String, message: CharSequence?) = vF(feature, msg = message?.toString())
    fun vT(tag: String, message: CharSequence?) = vT(tag, msg = message?.toString())
}
