package com.bplogger.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.provider.MediaStore
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bplogger.app.data.db.BpDatabase
import com.bplogger.app.data.db.BpRecord
import com.bplogger.app.data.db.DB_VERSION
import com.bplogger.app.data.db.Medication
import com.bplogger.app.data.db.buildBpDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val TEST_DB = "bp-test-db"
private const val TEST_FOLDER = "BPLogger_TestBackups"

/**
 * Runs against a database and a Downloads folder of its own (never the real ones). Run with
 * `am instrument`, never connectedAndroidTest.
 */
@RunWith(AndroidJUnit4::class)
class BackupManagerTest {

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val config = BackupConfig(dbName = TEST_DB, folder = TEST_FOLDER)
    private lateinit var manager: BackupManager
    private var db: BpDatabase? = null

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), BpDatabase::class.java)

    @Before
    fun setUp() {
        cleanUp()
        manager = BackupManager(ctx, config)
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
    }

    @After
    fun tearDown() = cleanUp()

    private fun cleanUp() {
        runCatching { db?.close() }
        db = null
        ctx.deleteDatabase(TEST_DB)
        ctx.deleteDatabase("mig-src")
        ctx.getDatabasePath(TEST_DB).parentFile?.listFiles { f -> f.name.startsWith("$TEST_DB.") }?.forEach { it.delete() }
        ctx.cacheDir.listFiles()?.forEach { if (it.name.endsWith(".db") || it.name.contains(".db-")) it.delete() }
        // Every entry this install made in the test folder, old-style ones included.
        val uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ctx.contentResolver.delete(uri, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("Download/$TEST_FOLDER%"))
    }

    // ── helpers ──────────────────────────────────────────────────

    private fun addData(readings: Int, medications: Int, startAt: Int = 0) = runBlocking {
        val d = db!!
        repeat(readings) { i ->
            d.bpDao().insert(
                BpRecord(
                    systolic = 120 + i, diastolic = 80, heartRate = 70,
                    notes = if (i == 0) "a note" else "",
                    timestamp = 1_700_000_000_000L + (startAt + i) * 1000L
                )
            )
        }
        repeat(medications) { i ->
            d.medicationDao().insert(Medication(name = "med$i", dosage = "1", frequency = "daily", startDate = 1_700_000_000_000L))
        }
    }

    private fun liveCounts(): Pair<Int, Int> = runBlocking { db!!.bpDao().getCount() to db!!.medicationDao().getCount() }

    /** Counts of a plain database file, read straight with SQLite. */
    private fun fileCounts(file: File): Pair<Int, Int> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
            val r = d.rawQuery("SELECT COUNT(*) FROM bp_records", null).use { it.moveToFirst(); it.getInt(0) }
            val m = d.rawQuery("SELECT COUNT(*) FROM medications", null).use { it.moveToFirst(); it.getInt(0) }
            r to m
        }

    private fun pull(entry: BackupEntry, name: String = "pulled.db"): File {
        val out = File(ctx.cacheDir, name)
        ctx.contentResolver.openInputStream(entry.uri)!!.use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }

    private fun entryNamed(name: String): Boolean {
        val uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return ctx.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf(name, "Download/$TEST_FOLDER%"), null
        )!!.use { it.count > 0 }
    }

    private fun addOldStyleFile(name: String) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$TEST_FOLDER")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        ctx.contentResolver.openOutputStream(uri)!!.use { it.write(ByteArray(10)) }
    }

    private fun stageFile(file: File) = runBlocking { file.inputStream().use { manager.stage(it) } }

    private fun assertRefused(file: File, vararg reasons: BackupException.Reason) {
        val before = liveCounts()
        val result = stageFile(file)
        assertTrue("${file.name} should be refused", result.isFailure)
        val e = result.exceptionOrNull() as? BackupException
        assertNotNull("expected a BackupException but got ${result.exceptionOrNull()}", e)
        assertTrue("${file.name}: reason ${e!!.reason} not in ${reasons.toList()}", e.reason in reasons)
        assertEquals(before, liveCounts())
        assertFalse(File(ctx.cacheDir, "restore_staged_$TEST_DB.db").exists())
        assertFalse(ctx.getDatabasePath("restore_check.db").exists())
        assertFalse(File(ctx.getDatabasePath("restore_check.db").path + "-wal").exists())
    }

    private fun plainDb(name: String, version: Int, build: (SQLiteDatabase) -> Unit): File {
        val f = File(ctx.cacheDir, name)
        f.delete()
        SQLiteDatabase.openOrCreateDatabase(f, null).use { d -> build(d); d.version = version }
        return f
    }

    private fun asideFiles(): List<File> =
        ctx.getDatabasePath(TEST_DB).parentFile!!.listFiles { f -> f.name.startsWith("$TEST_DB.corrupt-") && !f.name.endsWith("-wal") }!!.toList()

    // ── tests ────────────────────────────────────────────────────

    @Test
    fun rowsStillInTheWalAreInTheBackup() {
        addData(5, 2)
        val result = runBlocking { manager.backup(db!!, BackupKind.MANUAL) }.getOrThrow()
        assertEquals(5, result.readings)
        assertEquals(2, result.medications)
        val entry = manager.list(BackupKind.MANUAL).single { it.name == result.name }
        assertEquals(5 to 2, fileCounts(pull(entry)))
    }

    @Test
    fun backupDuringInsertsIsValidAndMatchesItsCounts() {
        addData(10, 1)
        val stop = AtomicBoolean(false)
        val writer = thread {
            var i = 1000
            while (!stop.get()) {
                runBlocking { db!!.bpDao().insert(BpRecord(systolic = 130, diastolic = 85, heartRate = 66, timestamp = 1_800_000_000_000L + i++)) }
                Thread.sleep(20) // a steady writer, not a tight loop that never lets the WAL drain
            }
        }
        try {
            repeat(3) {
                val result = runBlocking { manager.backup(db!!, BackupKind.MANUAL) }.getOrThrow()
                val entry = manager.list(BackupKind.MANUAL).single { it.name == result.name }
                val counts = fileCounts(pull(entry))
                assertEquals(result.readings to result.medications, counts)
                assertTrue(counts.first >= 10)
                entry.let { ctx.contentResolver.delete(it.uri, null, null) }
            }
        } finally {
            stop.set(true)
            writer.join()
        }
    }

    @Test
    fun theEighthAutoBackupPrunesExactlyOneAndLeavesOldStyleFiles() {
        addData(3, 1)
        addOldStyleFile("BPLogger_AutoBackup_20200101_000000.db")
        addOldStyleFile("BPLogger_Backup_20200101_000000.db")
        val names = mutableListOf<String>()
        repeat(7) { names += runBlocking { manager.backup(db!!, BackupKind.AUTO) }.getOrThrow().name!! }
        assertEquals(7, manager.list(BackupKind.AUTO).size)
        names += runBlocking { manager.backup(db!!, BackupKind.AUTO) }.getOrThrow().name!!
        val kept = manager.list(BackupKind.AUTO).map { it.name }
        assertEquals(7, kept.size)
        assertFalse("the oldest must be pruned", names.first() in kept)
        assertEquals(names.drop(1).toSet(), kept.toSet())
        assertTrue(entryNamed("BPLogger_AutoBackup_20200101_000000.db"))
        assertTrue(entryNamed("BPLogger_Backup_20200101_000000.db"))
    }

    @Test
    fun anEmptyDatabaseIsSkippedByAutoAndSafetyAndRefusedByManual() {
        assertTrue(runBlocking { manager.backup(db!!, BackupKind.AUTO) }.getOrThrow().skipped)
        assertTrue(runBlocking { manager.backup(db!!, BackupKind.SAFETY) }.getOrThrow().skipped)
        val manual = runBlocking { manager.backup(db!!, BackupKind.MANUAL) }
        assertEquals(BackupException.Reason.NOTHING_TO_BACK_UP, (manual.exceptionOrNull() as BackupException).reason)
        assertTrue(manager.list().isEmpty())
    }

    @Test
    fun everyRefusedFileLeavesTheDatabaseUnchanged() {
        addData(4, 1)
        // A photo.
        assertRefused(File(ctx.cacheDir, "photo.db").apply { writeBytes(ByteArray(5000) { 0xFF.toByte() }) }, BackupException.Reason.NOT_DATABASE)
        // Empty.
        assertRefused(File(ctx.cacheDir, "empty.db").apply { writeBytes(ByteArray(0)) }, BackupException.Reason.TOO_SMALL)
        // A 4 KB file that starts like SQLite but holds nothing.
        val header = ("SQLite format 3" + 0.toChar()).toByteArray(Charsets.US_ASCII)
        assertRefused(File(ctx.cacheDir, "four.db").apply { writeBytes(header + ByteArray(4096 - header.size)) }, BackupException.Reason.CORRUPT, BackupException.Reason.WRONG_APP, BackupException.Reason.NO_DATA)
        // A valid database with none of our tables.
        assertRefused(plainDb("notours.db", 3) { it.execSQL("CREATE TABLE other(x)"); it.execSQL("INSERT INTO other VALUES (1)") }, BackupException.Reason.WRONG_APP)
        // Right table names, wrong columns, version 3.
        assertRefused(
            plainDb("wrongschema.db", 3) {
                it.execSQL("CREATE TABLE bp_records(id TEXT)")
                it.execSQL("CREATE TABLE medications(id TEXT)")
                it.execSQL("INSERT INTO bp_records VALUES ('x')")
            },
            BackupException.Reason.WRONG_APP
        )
        // From a newer app.
        assertRefused(
            plainDb("newer.db", DB_VERSION + 1) { it.execSQL("CREATE TABLE bp_records(id TEXT)"); it.execSQL("CREATE TABLE medications(id TEXT)") },
            BackupException.Reason.NEWER_VERSION
        )
        // Version 0.
        assertRefused(plainDb("v0.db", 0) { it.execSQL("CREATE TABLE bp_records(id TEXT)") }, BackupException.Reason.WRONG_APP)
        // A genuine backup, truncated.
        val real = runBlocking { manager.backup(db!!, BackupKind.MANUAL) }.getOrThrow()
        val good = pull(manager.list(BackupKind.MANUAL).single { it.name == real.name }, "good.db")
        assertRefused(File(ctx.cacheDir, "cut.db").apply { writeBytes(good.readBytes().copyOf(good.length().toInt() / 2)) }, BackupException.Reason.CORRUPT, BackupException.Reason.TOO_SMALL, BackupException.Reason.WRONG_APP)
        // A genuine database with the right tables and no rows at all.
        helper.createDatabase("mig-src", DB_VERSION).close()
        val emptyDb = File(ctx.cacheDir, "norows.db")
        ctx.getDatabasePath("mig-src").copyTo(emptyDb, overwrite = true)
        assertRefused(emptyDb, BackupException.Reason.NO_DATA)
    }

    @Test
    fun schemaOneAndTwoBackupsRestore() {
        for (version in 1..2) {
            ctx.deleteDatabase("mig-src")
            helper.createDatabase("mig-src", version).use { d ->
                d.execSQL(
                    "INSERT INTO bp_records (id, systolic, diastolic, heartRate, notes, timestamp, syncedAt, source) " +
                        "VALUES ('a', 120, 80, 60, 'n', 1700000000000, NULL, 'manual')"
                )
            }
            val file = File(ctx.cacheDir, "v$version.db")
            ctx.getDatabasePath("mig-src").copyTo(file, overwrite = true)
            val staged = stageFile(file).getOrThrow()
            assertEquals(1, staged.info.readings)
            assertEquals(0, staged.info.medications)
            // The live test database is empty, so no safety copy is taken and the restore is not blocked.
            val info = runBlocking { manager.restore(db!!, staged) }.getOrThrow()
            assertEquals(1, info.readings)
            db = buildBpDatabase(ctx, TEST_DB, forApp = true)
            assertEquals(1 to 0, liveCounts())
            db!!.close()
            ctx.deleteDatabase(TEST_DB)
            db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        }
    }

    @Test
    fun restoreKeepsASafetyCopyAndSwapsTheFile() {
        addData(4, 1)
        val saved = runBlocking { manager.backup(db!!, BackupKind.MANUAL) }.getOrThrow()
        val backupFile = pull(manager.list(BackupKind.MANUAL).single { it.name == saved.name }, "b4.db")
        addData(3, 0, startAt = 100) // live now holds 7
        assertEquals(7 to 1, liveCounts())

        val staged = stageFile(backupFile).getOrThrow()
        assertEquals(4, staged.info.readings)
        val current = runBlocking { manager.currentInfo(db!!) }
        assertEquals(7 to 1, current.readings to current.medications)
        assertEquals(4, runBlocking { manager.restore(db!!, staged) }.getOrThrow().readings)

        val safety = manager.list(BackupKind.SAFETY).single()
        assertEquals(7 to 1, fileCounts(pull(safety, "safety.db")))
        assertFalse(File(ctx.getDatabasePath(TEST_DB).path + ".restoring").exists())
        assertFalse(File(ctx.getDatabasePath(TEST_DB).path + "-wal").exists())
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        assertEquals(4 to 1, liveCounts())
    }

    @Test
    fun aCorruptDatabaseIsSetAsideAndRecovered() {
        addData(6, 2)
        runBlocking { manager.backup(db!!, BackupKind.AUTO) }.getOrThrow()
        db!!.close()
        db = null
        val file = ctx.getDatabasePath(TEST_DB)
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        file.writeBytes(ByteArray(8192) { 0x41 }) // garbage

        val result = manager.recoverIfCorrupt()
        assertTrue("expected Recovered but got $result", result is RecoveryResult.Recovered)
        val aside = asideFiles()
        assertEquals(1, aside.size)
        assertEquals(8192L, aside[0].length())
        assertFalse(File(file.path + ".recovery-pending").exists())
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        assertEquals(6 to 2, liveCounts())
        assertTrue(manager.recoverIfCorrupt() is RecoveryResult.Healthy)
    }

    @Test
    fun anInterruptedRecoveryIsResumedAtNextStart() {
        addData(6, 2)
        runBlocking { manager.backup(db!!, BackupKind.AUTO) }.getOrThrow()
        db!!.close()
        db = null
        val file = ctx.getDatabasePath(TEST_DB)
        // The process died after the damaged file was set aside and before the backup went in.
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        file.delete()
        File(file.parentFile, "$TEST_DB.corrupt-20260101_000000").writeBytes(ByteArray(100))
        File(file.path + ".recovery-pending").writeText("$TEST_DB.corrupt-20260101_000000")

        val result = manager.recoverIfCorrupt()
        assertTrue("expected Recovered but got $result", result is RecoveryResult.Recovered)
        assertFalse(File(file.path + ".recovery-pending").exists())
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        assertEquals(6 to 2, liveCounts())
    }

    @Test
    fun aMarkerNextToAHealthyDatabaseIsJustRemoved() {
        addData(2, 1)
        db!!.close()
        db = null
        val marker = File(ctx.getDatabasePath(TEST_DB).path + ".recovery-pending")
        marker.writeText("whatever")
        assertTrue(manager.recoverIfCorrupt() is RecoveryResult.Healthy)
        assertFalse(marker.exists())
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        assertEquals(2 to 1, liveCounts())
    }

    @Test
    fun aLiveWalIsNotMistakenForDamage() {
        addData(5, 1)
        // The database is still open, so its WAL holds the rows; the startup check must leave it alone.
        assertTrue(manager.recoverIfCorrupt() is RecoveryResult.Healthy)
        assertEquals(5 to 1, liveCounts())
        assertTrue(asideFiles().isEmpty())
    }

    @Test
    fun withoutAValidBackupACorruptFileIsKeptAndTheAppStartsEmpty() {
        db!!.close()
        db = null
        val file = ctx.getDatabasePath(TEST_DB)
        file.parentFile!!.mkdirs()
        file.writeBytes(ByteArray(8192) { 0x42 })
        addOldStyleFile("BPLogger_AutoBackup_20200101_000000.db") // an unusable old-style file must not break recovery

        val result = manager.recoverIfCorrupt()
        assertTrue("expected NoBackup but got $result", result is RecoveryResult.NoBackup)
        assertTrue((result as RecoveryResult.NoBackup).keptAs.isNotEmpty())
        val aside = asideFiles()
        assertEquals(1, aside.size)
        assertEquals(8192L, aside[0].length())
        assertFalse(file.exists())
        assertFalse(File(file.path + ".recovery-pending").exists())
        db = buildBpDatabase(ctx, TEST_DB, forApp = true)
        assertEquals(0 to 0, liveCounts())
    }

    @Test
    fun aLeftoverRestoringFileIsRemovedAtStartup() {
        val left = File(ctx.getDatabasePath(TEST_DB).path + ".restoring")
        left.writeBytes(ByteArray(10))
        manager.recoverIfCorrupt()
        assertFalse(left.exists())
    }
}
