package com.jdcr.jdcrlog

import com.jdcr.jdcrlog.log.LogBase
import kotlin.concurrent.Volatile

expect open class JdcrLogBase() : TaggedLogger {
    companion object {
        val defaultPrefix: String
        var globalLogPrefix: String?
    }

    fun setDefaultTag(feature: String = "log", partition: String? = null)
}

object JdcrLog : JdcrLogBase() {
    /** 整体替换附加输出。旧输出由创建者关闭。空参数恢复默认值。 */
    fun setSinks(vararg sinks: LogSink, includePlatform: Boolean = true) {
        runtime.setSinks(sinks.toList(), includePlatform)
    }
}

/** 各实例独立持有默认标签，所有实例共享输出配置。保留经由 *T 方法的虚调用。 */
abstract class TaggedLogger internal constructor(internal val runtime: LogRuntime) : LogBase {
    @Volatile
    private var suffix = "log"

    internal fun setTag(feature: String, partition: String?) {
        suffix = if (partition.isNullOrEmpty()) feature else "${feature}_$partition"
    }

    private fun tag(feature: String) = "${runtime.prefix ?: JdcrLogBase.defaultPrefix}_$feature"

    override fun enable(debugMode: Boolean) = runtime.enable(debugMode)

    override fun v(msg: String?) = vT(tag(suffix), msg)
    override fun vF(feature: String, msg: String?) = vT(tag(feature), msg)
    override fun vT(tag: String, msg: String?) = runtime.write(Level.V, tag, msg, null)

    override fun d(msg: String?, t: Throwable?) = dT(tag(suffix), msg, t)
    override fun dF(feature: String, msg: String?, t: Throwable?) = dT(tag(feature), msg, t)
    override fun dT(tag: String, msg: String?, t: Throwable?) = runtime.write(Level.D, tag, msg, t)

    override fun i(msg: String?, t: Throwable?) = iT(tag(suffix), msg, t)
    override fun iF(feature: String, msg: String?, t: Throwable?) = iT(tag(feature), msg, t)
    override fun iT(tag: String, msg: String?, t: Throwable?) = runtime.write(Level.I, tag, msg, t)

    override fun w(msg: String?, t: Throwable?) = wT(tag(suffix), msg, t)
    override fun wF(feature: String, msg: String?, t: Throwable?) = wT(tag(feature), msg, t)
    override fun wT(tag: String, msg: String?, t: Throwable?) = runtime.write(Level.W, tag, msg, t)

    override fun e(msg: String?, t: Throwable?) = eT(tag(suffix), msg, t)
    override fun eF(feature: String, msg: String?, t: Throwable?) = eT(tag(feature), msg, t)
    override fun eT(tag: String, msg: String?, t: Throwable?) = runtime.write(Level.E, tag, msg, t)
}
