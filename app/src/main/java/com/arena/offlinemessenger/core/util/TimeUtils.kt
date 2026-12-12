package com.arena.offlinemessenger.core.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object TimeUtils {
    fun now(): Long = System.currentTimeMillis()

    fun formatTime(ts: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale("fa", "IR"))
        return sdf.format(Date(ts))
    }

    fun formatDateTime(ts: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR"))
        return sdf.format(Date(ts))
    }

    fun relative(ts: Long?): String {
        if (ts == null) return "هرگز"
        val diff = now() - ts
        return when {
            diff < TimeUnit.MINUTES.toMillis(1) -> "همین الان"
            diff < TimeUnit.HOURS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toMinutes(diff)} دقیقه پیش"
            diff < TimeUnit.DAYS.toMillis(1) -> "${TimeUnit.MILLISECONDS.toHours(diff)} ساعت پیش"
            else -> "${TimeUnit.MILLISECONDS.toDays(diff)} روز پیش"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}
