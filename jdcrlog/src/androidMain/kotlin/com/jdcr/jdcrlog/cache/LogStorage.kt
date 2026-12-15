package com.jdcr.jdcrlog.cache

import com.jdcr.jdcrbase.app.JdcrAppUtils
import com.jdcr.jdcrbase.database.IJdcrLogCache
import com.jdcr.jdcrbase.log.JdcrLogData
import com.jdcr.jdcrlog.LogEntry
import com.jdcr.jdcrlog.util.JdcrLogUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal suspend fun writeBatch(database: IJdcrLogCache?, batch: List<LogEntry>) {
    if (database == null) {
        JdcrLogUtils.logFile.append(formatBatch(batch))
    } else {
        database.write(batch.map { it.toRecord(JdcrAppUtils.versionCode, JdcrAppUtils.versionName, ::JdcrLogData) }).getOrThrow()
    }
}

internal fun formatBatch(batch: List<LogEntry>) = buildString {
    val format = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    for (entry in batch) {
        append(format.format(Date(entry.timestamp)))
        append(" ${entry.level} ${entry.tag}: ${entry.message}\n")
    }
}
