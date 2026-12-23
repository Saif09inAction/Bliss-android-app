package com.laiza.worker.domain.models

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class LunchRecordStatus {
    IN_PROGRESS,
    COMPLETED
}

data class LunchLocation(
    val status: String = "UNAVAILABLE", // "CAPTURED" | "UNAVAILABLE"
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracy: Double? = null,
    val note: String? = null
) {
    val isCaptured: Boolean
        get() = status == "CAPTURED" && latitude != null && longitude != null

    fun mapsUrl(): String? {
        if (!isCaptured) return null
        return "https://www.google.com/maps?q=$latitude,$longitude"
    }

    fun toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>("status" to if (isCaptured) "CAPTURED" else "UNAVAILABLE")
        if (isCaptured) {
            map["latitude"] = latitude!!
            map["longitude"] = longitude!!
            if (accuracy != null) map["accuracy"] = accuracy
        } else if (!note.isNullOrBlank()) {
            map["note"] = note
        }
        return map
    }

    companion object {
        fun unavailable(note: String? = null) = LunchLocation(status = "UNAVAILABLE", note = note)

        fun fromMap(raw: Any?): LunchLocation? {
            val map = raw as? Map<*, *> ?: return null
            val status = map["status"] as? String ?: "UNAVAILABLE"
            val lat = (map["latitude"] as? Number)?.toDouble()
            val lng = (map["longitude"] as? Number)?.toDouble()
            val acc = (map["accuracy"] as? Number)?.toDouble()
            val note = map["note"] as? String
            return if (status == "CAPTURED" && lat != null && lng != null) {
                LunchLocation("CAPTURED", lat, lng, acc, note)
            } else {
                LunchLocation("UNAVAILABLE", note = note)
            }
        }
    }
}

data class LunchAuditEntry(
    val id: String,
    val action: String, // STARTED | ENDED | ADMIN_CREATED | ADMIN_EDITED | ADMIN_DELETED
    val by: String,
    val byRole: String, // ADMIN | SUPERVISOR | STAFF
    val at: Long,
    val summary: String,
    val changes: List<String> = emptyList(),
    val note: String? = null
) {
    fun toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "id" to id,
            "action" to action,
            "by" to by,
            "byRole" to byRole,
            "at" to at,
            "summary" to summary
        )
        if (changes.isNotEmpty()) map["changes"] = changes
        if (!note.isNullOrBlank()) map["note"] = note
        return map
    }

    companion object {
        fun fromMap(raw: Any?): LunchAuditEntry? {
            val map = raw as? Map<*, *> ?: return null
            return LunchAuditEntry(
                id = map["id"] as? String ?: "",
                action = map["action"] as? String ?: "ADMIN_EDITED",
                by = map["by"] as? String ?: "Unknown",
                byRole = map["byRole"] as? String ?: "ADMIN",
                at = (map["at"] as? Number)?.toLong() ?: 0L,
                summary = map["summary"] as? String ?: "",
                changes = (map["changes"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                note = map["note"] as? String
            )
        }
    }
}

data class EmployeeLunchSettings(
    val employeeId: String,
    val scheduledStartTime: String, // "HH:mm"
    val scheduledEndTime: String,   // "HH:mm"
    val updatedAt: Long = 0L,
    val updatedBy: String = ""
)

data class LunchRecord(
    val id: String,
    val employeeId: String,
    val lunchDate: String, // "YYYY-MM-DD" (IST)
    val scheduledStartSnapshot: String,
    val scheduledEndSnapshot: String,
    val actualStartTime: Long,
    val actualEndTime: Long? = null,
    val startLocation: LunchLocation? = null,
    val endLocation: LunchLocation? = null,
    val totalDuration: Int? = null, // minutes
    val status: LunchRecordStatus = LunchRecordStatus.IN_PROGRESS,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val modifiedBy: String = "",
    val auditHistory: List<LunchAuditEntry> = emptyList()
)

data class LunchTimeDiff(
    val minutes: Int,
    val isEarly: Boolean,
    val isLate: Boolean,
    val label: String
)

object LunchTimeCalculator {
    private val istZone: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private const val IST_OFFSET_MS = 19_800_000L // +05:30

    fun todayIso(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = istZone
        return sdf.format(Date())
    }

    fun normalizeHhMm(raw: String?): String {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return ""
        val ampm = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?\\s*(AM|PM)$", RegexOption.IGNORE_CASE).matchEntire(s)
        if (ampm != null) {
            var h = ampm.groupValues[1].toInt() % 12
            if (ampm.groupValues[3].equals("PM", ignoreCase = true)) h += 12
            val m = ampm.groupValues[2].toInt()
            return String.format(Locale.US, "%02d:%02d", h, m)
        }
        val hm = Regex("^(\\d{1,2}):(\\d{2})(?::\\d{2})?$").matchEntire(s)
        if (hm != null) {
            val h = hm.groupValues[1].toInt()
            val m = hm.groupValues[2].toInt()
            if (h in 0..23 && m in 0..59) {
                return String.format(Locale.US, "%02d:%02d", h, m)
            }
        }
        return ""
    }

    fun formatScheduleTime(hhmm: String?): String {
        val norm = normalizeHhMm(hhmm)
        if (norm.isEmpty()) return "—"
        val parts = norm.split(":")
        val h24 = parts[0].toInt()
        val m = parts[1].toInt()
        val period = if (h24 >= 12) "PM" else "AM"
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        return String.format(Locale.US, "%d:%02d %s", h12, m, period)
    }

    fun formatScheduleRange(start: String?, end: String?): String {
        val s = normalizeHhMm(start)
        val e = normalizeHhMm(end)
        if (s.isEmpty() || e.isEmpty()) return "Not assigned yet"
        return "${formatScheduleTime(s)} - ${formatScheduleTime(e)}"
    }

    fun formatTimestamp(epochMs: Long?): String {
        if (epochMs == null || epochMs <= 0L) return "—"
        val sdf = SimpleDateFormat("h:mm a", Locale.US)
        sdf.timeZone = istZone
        return sdf.format(Date(epochMs))
    }

    fun formatDateLong(lunchDate: String): String {
        return try {
            val inFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = istZone }
            val date = inFmt.parse(lunchDate) ?: return lunchDate
            val outFmt = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.ENGLISH).apply { timeZone = istZone }
            outFmt.format(date)
        } catch (_: Exception) {
            lunchDate
        }
    }

    fun formatDuration(minutes: Int?): String {
        if (minutes == null) return "—"
        val safe = minutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return when {
            h == 0 -> "$m ${if (m == 1) "minute" else "minutes"}"
            m == 0 -> "$h ${if (h == 1) "hour" else "hours"}"
            else -> "$h ${if (h == 1) "hour" else "hours"} $m ${if (m == 1) "minute" else "minutes"}"
        }
    }

    fun formatLiveElapsed(startEpochMs: Long, nowEpochMs: Long): String {
        val totalSec = ((nowEpochMs - startEpochMs) / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%dh %02dm %02ds", h, m, s)
        } else {
            String.format(Locale.US, "%02dm %02ds", m, s)
        }
    }

    fun computeDurationMinutes(startEpochMs: Long?, endEpochMs: Long?): Int? {
        if (startEpochMs == null || endEpochMs == null) return null
        val diff = endEpochMs - startEpochMs
        if (diff < 0L) return 0
        return (diff / 60_000.0).roundToInt()
    }

    fun scheduledEpochFor(lunchDate: String, hhmm: String?): Long? {
        val norm = normalizeHhMm(hhmm)
        if (norm.isEmpty()) return null
        val dMatch = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(lunchDate.trim()) ?: return null
        val cal = java.util.Calendar.getInstance(istZone).apply {
            set(java.util.Calendar.YEAR, dMatch.groupValues[1].toInt())
            set(java.util.Calendar.MONTH, dMatch.groupValues[2].toInt() - 1)
            set(java.util.Calendar.DAY_OF_MONTH, dMatch.groupValues[3].toInt())
            val parts = norm.split(":")
            set(java.util.Calendar.HOUR_OF_DAY, parts[0].toInt())
            set(java.util.Calendar.MINUTE, parts[1].toInt())
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun computeTimeDifference(actualEpochMs: Long?, lunchDate: String, scheduledHhMm: String?): LunchTimeDiff? {
        if (actualEpochMs == null || actualEpochMs <= 0L) return null
        val scheduled = scheduledEpochFor(lunchDate, scheduledHhMm) ?: return null
        val diff = ((actualEpochMs / 60_000L) - (scheduled / 60_000L)).toInt()
        if (diff == 0) {
            return LunchTimeDiff(0, isEarly = false, isLate = false, label = "On time")
        }
        val absDiff = abs(diff)
        val unit = if (absDiff == 1) "minute" else "minutes"
        return if (diff < 0) {
            LunchTimeDiff(diff, isEarly = true, isLate = false, label = "$absDiff $unit early")
        } else {
            LunchTimeDiff(diff, isEarly = false, isLate = true, label = "$absDiff $unit late")
        }
    }

    @Suppress("unused")
    fun roundToSixDecimals(value: Double): Double = (value * 1_000_000.0).roundToLong() / 1_000_000.0
}
