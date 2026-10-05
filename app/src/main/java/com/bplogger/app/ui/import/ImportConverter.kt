package com.bplogger.app.ui.import

import com.bplogger.app.data.db.BpRecord
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Turns import rows into [BpRecord]s.
 *
 * Split out of [ImportViewModel] so the conversion can be tested without a database: a row
 * silently dropped here is a reading the user thinks they imported and did not.
 *
 * Note what this deliberately does *not* do: it assigns every row a fresh id, so importing the
 * same rows twice produces two sets of records. There is no de-duplication anywhere in the
 * import path.
 */
internal object ImportConverter {

    private const val MANUAL_DATE_PATTERN = "yyyy-MM-dd HH:mm"

    /** Rows typed in (or corrected) on the manual-import screen. */
    fun manualRowsToRecords(rows: List<BloodPressureRecord>): List<BpRecord> {
        val format = SimpleDateFormat(MANUAL_DATE_PATTERN, Locale.US)
        return rows.mapNotNull { toRecord(it, format) }
    }

    /** Rows recognised from a photo, once the user has confirmed the year. */
    fun cameraRowsToRecords(rows: List<CameraImportRow>): List<BpRecord> =
        rows.mapNotNull { toRecord(it) }

    private fun toRecord(row: BloodPressureRecord, format: SimpleDateFormat): BpRecord? = try {
        val timestamp = format.parse(row.dateTime)?.time ?: System.currentTimeMillis()
        BpRecord(
            systolic = row.systolic.toInt(),
            diastolic = row.diastolic.toInt(),
            heartRate = row.pulse.toIntOrNull() ?: 0,
            timestamp = timestamp,
            source = "manual"
        )
    } catch (e: Exception) {
        null
    }

    private fun toRecord(row: CameraImportRow): BpRecord? = try {
        val month = row.date.substring(0, 2).toInt()
        val day = row.date.substring(2, 4).toInt()
        val hour = row.time.substring(0, 2).toInt()
        val minute = row.time.substring(2, 4).toInt()
        val year = row.year.toInt()

        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1) // Calendar months are 0-based
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        BpRecord(
            systolic = row.systolic.toInt(),
            diastolic = row.diastolic.toInt(),
            heartRate = row.pulse.toIntOrNull() ?: 0,
            timestamp = cal.timeInMillis,
            source = "ocr"
        )
    } catch (e: Exception) {
        null
    }
}
