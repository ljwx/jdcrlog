package com.jdcr.jdcrlog.cache

import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrbase.database.IJdcrLogCache
import com.jdcr.jdcrbase.log.JdcrLogData
import com.jdcr.jdcrlog.util.JdcrLogUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal suspend fun writeBatch(database: IJdcrLogCache?, batch: List<CachedLog>, checkSize: Boolean) {
    if (database == null) {
        JdcrLogUtils.logFile.append(formatBatch(batch), checkSize)
    } else {
        database.write(batch.map { it.toLogData(JdcrAppUtils.versionCode, JdcrAppUtils.versionName) }).getOrThrow()
    }
}

internal fun CachedLog.toLogData(versionCode: Long, versionName: String): JdcrLogData {
    val parts = entry.tag.split('_', limit = 4)
    return JdcrLogData(
        logTag = entry.tag,
        message = entry.message,
        level = entry.level.priority.toLong(),
        timestamp = timestamp,
        throwable = entry.error,
        tagSplit = Triple(parts[0], parts.getOrNull(1), parts.getOrNull(2)),
        versionCode = versionCode,
        versionName = versionName,
    )
}

internal fun formatBatch(batch: List<CachedLog>) = buildString {
    val format = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    for ((entry, timestamp) in batch) {
        append(format.format(Date(timestamp)))
        append(" ${entry.level} ${entry.tag}: ${entry.message}\n")
    }
}
