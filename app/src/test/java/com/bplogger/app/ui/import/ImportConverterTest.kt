package com.bplogger.app.ui.import

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Covers the row → record conversion both import paths run through.
 *
 * A row silently dropped here is a reading the user believes they imported; a row converted
 * with the wrong timestamp lands in the wrong place in their history. Both fail quietly, so
 * they are pinned.
 */
class ImportConverterTest {

    private fun localMillis(pattern: String, value: String): Long =
        SimpleDateFormat(pattern, Locale.US)
            .apply { timeZone = TimeZone.getDefault() }
            .parse(value)!!
            .time

    // ── Manual import ───────────────────────────────────────────

    @Test
    fun `well-formed manual rows convert to records`() {
        val rows = listOf(
            BloodPressureRecord("2026-01-30 07:00", "120", "80", "72"),
            BloodPressureRecord("2026-01-31 19:30", "135", "88", "78")
        )

        val records = ImportConverter.manualRowsToRecords(rows)

        assertEquals(2, records.size)
        assertEquals(listOf(120, 135), records.map { it.systolic })
        assertEquals(listOf(80, 88), records.map { it.diastolic })
        assertEquals(listOf(72, 78), records.map { it.heartRate })
        assertTrue(records.all { it.source == "manual" })
        assertEquals(localMillis("yyyy-MM-dd HH:mm", "2026-01-30 07:00"), records[0].timestamp)
    }

    @Test
    fun `a malformed row is dropped without taking the good rows with it`() {
        val rows = listOf(
            BloodPressureRecord("2026-01-30 07:00", "120", "80", "72"),
            BloodPressureRecord("not-a-date", "118", "76", "70"),      // unparseable timestamp
            BloodPressureRecord("2026-01-31 08:00", "abc", "80", "70"), // non-numeric systolic
            BloodPressureRecord("2026-02-01 09:00", "130", "85", "75")
        )

        val records = ImportConverter.manualRowsToRecords(rows)

        assertEquals(2, records.size)
        assertEquals(listOf(120, 130), records.map { it.systolic })
    }

    @Test
    fun `a missing pulse becomes zero rather than dropping the reading`() {
        val records = ImportConverter.manualRowsToRecords(
            listOf(BloodPressureRecord("2026-01-30 07:00", "120", "80", ""))
        )

        assertEquals(1, records.size)
        assertEquals(0, records[0].heartRate)
    }

    @Test
    fun `an empty import produces no records`() {
        assertTrue(ImportConverter.manualRowsToRecords(emptyList()).isEmpty())
    }

    @Test
    fun `a file of nothing but malformed rows produces no records`() {
        val rows = listOf(
            BloodPressureRecord("", "", "", ""),
            BloodPressureRecord("garbage", "x", "y", "z")
        )

        assertTrue(ImportConverter.manualRowsToRecords(rows).isEmpty())
    }

    // ── Camera import ───────────────────────────────────────────

    @Test
    fun `camera rows convert using the year the user confirmed`() {
        val rows = listOf(CameraImportRow("0130", "0700", "120", "80", "72", "2026"))

        val records = ImportConverter.cameraRowsToRecords(rows)

        assertEquals(1, records.size)
        assertEquals(120, records[0].systolic)
        assertEquals("ocr", records[0].source)
        assertEquals(localMillis("yyyy-MM-dd HH:mm", "2026-01-30 07:00"), records[0].timestamp)
    }

    @Test
    fun `a camera row with a truncated date is dropped`() {
        val rows = listOf(
            CameraImportRow("013", "0700", "120", "80", "72", "2026"),   // date too short
            CameraImportRow("0130", "07", "120", "80", "72", "2026"),    // time too short
            CameraImportRow("0130", "0700", "120", "80", "72", "20x6"),  // bad year
            CameraImportRow("0130", "0700", "120", "80", "72", "2026")   // good
        )

        val records = ImportConverter.cameraRowsToRecords(rows)

        assertEquals(1, records.size)
    }

    // ── Duplicate handling ──────────────────────────────────────

    @Test
    fun `importing the same row twice produces two separate records`() {
        // KNOWN GAP, not an endorsement: every converted row gets a fresh UUID, so nothing in
        // the import path recognises a re-import. Importing the same file twice doubles the
        // user's history. De-duplication would have to key on (timestamp, systolic, diastolic)
        // or on a stable id derived from the row.
        val row = BloodPressureRecord("2026-01-30 07:00", "120", "80", "72")

        val first = ImportConverter.manualRowsToRecords(listOf(row))
        val second = ImportConverter.manualRowsToRecords(listOf(row))

        assertEquals(1, first.size)
        assertEquals(1, second.size)
        assertNotEquals(first[0].id, second[0].id)
        // Same reading, same instant — only the id differs.
        assertEquals(first[0].timestamp, second[0].timestamp)
        assertEquals(first[0].systolic, second[0].systolic)
    }

    @Test
    fun `duplicate rows within one import are both kept`() {
        val row = BloodPressureRecord("2026-01-30 07:00", "120", "80", "72")

        val records = ImportConverter.manualRowsToRecords(listOf(row, row))

        assertEquals(2, records.size)
        assertNotEquals(records[0].id, records[1].id)
    }
}
