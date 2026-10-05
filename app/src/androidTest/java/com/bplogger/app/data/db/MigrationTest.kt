package com.bplogger.app.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TEST_DB = "migration-test"

/**
 * Exercises every migration path a real upgrade can take.
 *
 * These are the tests that matter most in this app: a migration that drops or corrupts
 * `bp_records` destroys health history the user cannot recover, and nothing else in the app
 * would report it. Each case therefore writes a row *before* migrating and asserts the exact
 * values afterwards, rather than only checking that the schema is well formed.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        BpDatabase::class.java
    )

    // ── 1 → 2: adds weight and spO2 to bp_records ───────────────

    @Test
    fun migrate1To2_preservesExistingReadings() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.insertV1Record(id = "rec-1", systolic = 128, diastolic = 84, heartRate = 71)
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)

        db.readSingleRecord().let { row ->
            assertEquals("rec-1", row.id)
            assertEquals(128, row.systolic)
            assertEquals(84, row.diastolic)
            assertEquals(71, row.heartRate)
            assertEquals("morning reading", row.notes)
            assertEquals(1_700_000_000_000L, row.timestamp)
            assertEquals("manual", row.source)
            // The new columns exist and default to "not recorded", not to 0.
            assertNull(row.weight)
            assertNull(row.spO2)
        }
    }

    // ── 2 → 3: adds the medications table ───────────────────────

    @Test
    fun migrate2To3_preservesReadingsAndAddsMedications() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.insertV2Record(
                id = "rec-2",
                systolic = 145,
                diastolic = 93,
                heartRate = 80,
                weight = 78.5f,
                spO2 = 97
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)

        db.readSingleRecord().let { row ->
            assertEquals("rec-2", row.id)
            assertEquals(145, row.systolic)
            assertEquals(93, row.diastolic)
            assertEquals(80, row.heartRate)
            assertEquals(78.5f, row.weight!!, 0.001f)
            assertEquals(97, row.spO2)
        }

        assertTrue("medications table should exist after 2 -> 3", db.hasTable("medications"))
        assertEquals(0, db.countOf("medications"))
    }

    @Test
    fun migrate2To3_doesNotDisturbAnExistingMedicationlessDatabase() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.insertV2Record(id = "a", systolic = 120, diastolic = 80, heartRate = 60)
            db.insertV2Record(id = "b", systolic = 121, diastolic = 81, heartRate = 61)
            db.insertV2Record(id = "c", systolic = 122, diastolic = 82, heartRate = 62)
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)

        assertEquals(3, db.countOf("bp_records"))
    }

    // ── 1 → 3: the full path a long-installed app takes ─────────

    @Test
    fun migrate1To3_preservesReadingsAcrossBothSteps() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.insertV1Record(id = "rec-3", systolic = 152, diastolic = 99, heartRate = 88)
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_1_2, MIGRATION_2_3)

        db.readSingleRecord().let { row ->
            assertEquals("rec-3", row.id)
            assertEquals(152, row.systolic)
            assertEquals(99, row.diastolic)
            assertEquals(88, row.heartRate)
            assertNull(row.weight)
            assertNull(row.spO2)
        }
        assertTrue(db.hasTable("medications"))
    }

    @Test
    fun migrate1To3_leavesSyncStateAlone() {
        // A record already pushed to Google Sheets must not come back as unsynced, or the next
        // sync will duplicate it on the sheet.
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.insertV1Record(
                id = "synced",
                systolic = 118,
                diastolic = 76,
                heartRate = 64,
                syncedAt = 1_700_000_500_000L
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_1_2, MIGRATION_2_3)

        assertEquals(1_700_000_500_000L, db.readSingleRecord().syncedAt)
    }
}

// ── Test helpers ────────────────────────────────────────────────

private data class StoredRecord(
    val id: String,
    val systolic: Int,
    val diastolic: Int,
    val heartRate: Int,
    val notes: String,
    val timestamp: Long,
    val syncedAt: Long?,
    val source: String,
    val weight: Float?,
    val spO2: Int?
)

private fun SupportSQLiteDatabase.insertV1Record(
    id: String,
    systolic: Int,
    diastolic: Int,
    heartRate: Int,
    syncedAt: Long? = null
) {
    execSQL(
        "INSERT INTO bp_records (id, systolic, diastolic, heartRate, notes, timestamp, syncedAt, source) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(id, systolic, diastolic, heartRate, "morning reading", 1_700_000_000_000L, syncedAt, "manual")
    )
}

private fun SupportSQLiteDatabase.insertV2Record(
    id: String,
    systolic: Int,
    diastolic: Int,
    heartRate: Int,
    weight: Float? = null,
    spO2: Int? = null,
    syncedAt: Long? = null
) {
    execSQL(
        "INSERT INTO bp_records (id, systolic, diastolic, heartRate, notes, timestamp, syncedAt, source, weight, spO2) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(
            id, systolic, diastolic, heartRate, "morning reading",
            1_700_000_000_000L, syncedAt, "manual", weight, spO2
        )
    )
}

private fun SupportSQLiteDatabase.readSingleRecord(): StoredRecord {
    query("SELECT * FROM bp_records").use { c ->
        assertTrue("expected exactly one row, found ${c.count}", c.count == 1)
        assertTrue(c.moveToFirst())
        fun idx(name: String) = c.getColumnIndexOrThrow(name)
        val weightIdx = idx("weight")
        val spO2Idx = idx("spO2")
        val syncedIdx = idx("syncedAt")
        return StoredRecord(
            id = c.getString(idx("id")),
            systolic = c.getInt(idx("systolic")),
            diastolic = c.getInt(idx("diastolic")),
            heartRate = c.getInt(idx("heartRate")),
            notes = c.getString(idx("notes")),
            timestamp = c.getLong(idx("timestamp")),
            syncedAt = if (c.isNull(syncedIdx)) null else c.getLong(syncedIdx),
            source = c.getString(idx("source")),
            weight = if (c.isNull(weightIdx)) null else c.getFloat(weightIdx),
            spO2 = if (c.isNull(spO2Idx)) null else c.getInt(spO2Idx)
        )
    }
}

private fun SupportSQLiteDatabase.hasTable(name: String): Boolean =
    query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use {
        it.count > 0
    }

private fun SupportSQLiteDatabase.countOf(table: String): Int =
    query("SELECT COUNT(*) FROM $table").use {
        it.moveToFirst()
        it.getInt(0)
    }
