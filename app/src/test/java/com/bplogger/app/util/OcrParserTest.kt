package com.bplogger.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the line-oriented OCR parser.
 *
 * A misparse here writes a wrong blood-pressure reading into someone's health record, so the
 * cases that matter are the ones where the parser must *refuse* to produce a row, not just the
 * ones where it succeeds.
 */
class OcrParserTest {

    // ── Well-formed monitor output ──────────────────────────────

    @Test
    fun `parses a single fully specified row`() {
        val rows = parseOcrText("0130 0700 120/80 72")

        assertEquals(1, rows.size)
        assertEquals(OcrBpRow("0130", "0700", "120", "80", "72"), rows[0])
    }

    @Test
    fun `parses a multi-line printout`() {
        val raw = """
            0130 0700 120/80 72
            0131 0715 135/88 78
            0201 0630 142/91 81
        """.trimIndent()

        val rows = parseOcrText(raw)

        assertEquals(3, rows.size)
        assertEquals(listOf("0130", "0131", "0201"), rows.map { it.date })
        assertEquals(listOf("120", "135", "142"), rows.map { it.systolic })
        assertEquals(listOf("80", "88", "91"), rows.map { it.diastolic })
        assertEquals(listOf("72", "78", "81"), rows.map { it.pulse })
    }

    @Test
    fun `blank lines between readings are ignored`() {
        val raw = "0130 0700 120/80 72\n\n\n0131 0715 118/76 68"

        assertEquals(2, parseOcrText(raw).size)
    }

    // ── Date carry-forward ──────────────────────────────────────

    @Test
    fun `a row without its own date inherits the previous row's date`() {
        val raw = """
            0130 0700 120/80 72
            1930 118/78 70
        """.trimIndent()

        val rows = parseOcrText(raw)

        assertEquals(2, rows.size)
        assertEquals("0130", rows[1].date)
        assertEquals("1930", rows[1].time)
    }

    @Test
    fun `a row before any date is seen is dropped rather than guessed`() {
        // No date has been established yet, so this reading cannot be placed in time.
        val rows = parseOcrText("0700 120/80 72")

        assertTrue(rows.isEmpty())
    }

    // ── Missing pulse ───────────────────────────────────────────

    @Test
    fun `a reading without a pulse is still accepted with an empty pulse`() {
        val rows = parseOcrText("0130 0700 120/80")

        assertEquals(1, rows.size)
        assertEquals("", rows[0].pulse)
        assertEquals("120", rows[0].systolic)
        assertEquals("80", rows[0].diastolic)
    }

    // ── Text that must be rejected ──────────────────────────────

    @Test
    fun `header text is not parsed into a reading`() {
        val raw = """
            BLOOD PRESSURE MONITOR
            Date Time SYS/DIA Pulse
            ---------------------
        """.trimIndent()

        assertTrue(parseOcrText(raw).isEmpty())
    }

    @Test
    fun `a line with no blood-pressure pair is rejected`() {
        // Four plausible numbers, but nothing says which are systolic and diastolic.
        assertTrue(parseOcrText("0130 0700 120 80").isEmpty())
    }

    @Test
    fun `a summary line with no timestamp is rejected`() {
        assertTrue(parseOcrText("Average 128/82 mmHg").isEmpty())
    }

    @Test
    fun `an empty document yields no rows`() {
        assertTrue(parseOcrText("").isEmpty())
        assertTrue(parseOcrText("   \n  \n").isEmpty())
    }

    @Test
    fun `a malformed line does not stop the rest of the document parsing`() {
        val raw = """
            0130 0700 120/80 72
            garbage ??? ///
            0131 0715 118/76 68
        """.trimIndent()

        val rows = parseOcrText(raw)

        assertEquals(2, rows.size)
        assertEquals(listOf("0130", "0131"), rows.map { it.date })
    }

    // ── OCR misread repair ──────────────────────────────────────

    @Test
    fun `letters commonly misread for digits are repaired outside the BP pair`() {
        // O→0 and l/I→1 in the date and time columns.
        val rows = parseOcrText("Ol30 O7OO 120/80 72")

        assertEquals(1, rows.size)
        assertEquals("0130", rows[0].date)
        assertEquals("0700", rows[0].time)
    }

    @Test
    fun `non-digit characters inside the BP pair are stripped`() {
        val rows = parseOcrText("0130 0700 120/8O 72")

        assertEquals(1, rows.size)
        // Only the digits survive; the stray O is dropped rather than becoming a zero.
        assertEquals("120", rows[0].systolic)
        assertEquals("8", rows[0].diastolic)
    }

    // ── Documented quirks ───────────────────────────────────────
    // These pin down what the parser does today. They are not endorsements — see the notes.

    @Test
    fun `date and time are swapped when the time column also reads as a valid date`() {
        // KNOWN QUIRK: classification is by value, not by column order, and the date is
        // claimed first. "1200" is not a valid MMdd (day 00) so it falls through to the time
        // slot, while "1230" is claimed as 12 December. The columns come out reversed.
        val rows = parseOcrText("1200 1230 120/80 72")

        assertEquals(1, rows.size)
        assertEquals("1230", rows[0].date)
        assertEquals("1200", rows[0].time)
    }

    @Test
    fun `an out-of-range reading is accepted as written`() {
        // KNOWN QUIRK: there is no plausibility check on the numbers themselves, so a
        // misread "1207/80" is stored rather than rejected.
        val rows = parseOcrText("0130 0700 1207/80 72")

        assertEquals(1, rows.size)
        assertEquals("1207", rows[0].systolic)
    }
}
