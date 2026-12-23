package com.bplogger.app.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.bplogger.app.data.db.BpDatabase
import com.bplogger.app.data.db.DB_NAME
import com.bplogger.app.data.db.DB_VERSION
import com.bplogger.app.data.db.buildBpDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One app's backup settings. [schemaVersion] must equal `@Database(version = ...)`. */
data class BackupConfig(
    val dbName: String = DB_NAME,
    /** Backups go to `Download/<folder>` (API 29+) or `Android/data/<pkg>/files/<folder>` below it. */
    val folder: String = "BPLogger_Backups",
    /** File names: `<prefix>_Auto_20261003_120000.db`. */
    val prefix: String = "BPLogger",
    val schemaVersion: Int = DB_VERSION,
    val keepAuto: Int = 7,
    val keepManual: Int = 5,
    val keepSafety: Int = 2,
)

enum class BackupKind(val tag: String) {
    AUTO("Auto"),
    MANUAL("Manual"),

    /** Taken automatically right before a restore overwrites the database. */
    SAFETY("Safety"),
}

data class BackupEntry(val name: String, val uri: Uri, val modifiedMillis: Long, val sizeBytes: Long)

/** What a database file holds. [newestMillis] is the newest reading's timestamp, null without readings. */
data class BackupInfo(val readings: Int, val medications: Int, val newestMillis: Long?)

/** What a backup call did. [name] is null when nothing was written (empty database, AUTO or SAFETY). */
data class BackupResult(val name: String?, val readings: Int, val medications: Int) {
    val skipped: Boolean get() = name == null
}

/** A picked file that passed every check and waits in the cache for the owner's answer. */
class StagedBackup internal constructor(internal val file: File, val info: BackupInfo)

/** What a startup recovery did. */
sealed class RecoveryResult {
    object Healthy : RecoveryResult()
    data class Recovered(val backupName: String) : RecoveryResult()
    data class NoBackup(val keptAs: String) : RecoveryResult()
}

/** A failure the UI can explain in the owner's words; [reason] picks the text. */
class BackupException(
    val reason: Reason,
    val detail: String? = null,
    val roomClosed: Boolean = false,
    cause: Throwable? = null,
) : Exception("$reason${detail?.let { ": $it" }.orEmpty()}", cause) {
    enum class Reason {
        TOO_SMALL, NOT_DATABASE, CORRUPT, NEWER_VERSION, WRONG_APP, NO_DATA, NOTHING_TO_BACK_UP,
        INCOMPLETE, MISMATCH, SAFETY_FAILED, SWAP_FAILED, IO,
    }
}

private object Reasons {
    val TOO_SMALL = BackupException.Reason.TOO_SMALL
    val NOT_DATABASE = BackupException.Reason.NOT_DATABASE
    val CORRUPT = BackupException.Reason.CORRUPT
    val NEWER_VERSION = BackupException.Reason.NEWER_VERSION
    val WRONG_APP = BackupException.Reason.WRONG_APP
    val NO_DATA = BackupException.Reason.NO_DATA
}

/**
 * Backups that are proven complete before they are written, a validated and atomic restore,
 * and recovery from a corrupt file before Room opens it.
 *
 * Everything goes through MediaStore on API 29+ so this install owns its entries.
 * Only one of backup, restore, staging and recovery runs at a time ([mutex]).
 */
class BackupManager(private val context: Context, private val config: BackupConfig = BackupConfig()) {

    private val mutex = Mutex()
    private val dbFile: File get() = context.getDatabasePath(config.dbName)
    private val restoringFile: File get() = File(dbFile.path + ".restoring")
    private val checkName = "restore_check.db"

    /** Per database name, so two managers in one process never share a staging file. */
    private fun stagedFile(prefix: String) = File(context.cacheDir, "${prefix}_${config.dbName}.db")

    // ---------------------------------------------------------------- backup

    suspend fun backup(database: RoomDatabase, kind: BackupKind): Result<BackupResult> = withContext(Dispatchers.IO) {
        mutex.withLock { backupLocked(database, kind) }
    }

    private suspend fun backupLocked(database: RoomDatabase, kind: BackupKind): Result<BackupResult> {
        val staged = stagedFile("backup_staged")
        return runCatching {
            val live = database.openHelper.writableDatabase
            val before = counts(live)
            if (before.first == 0 && before.second == 0) return@runCatching emptyResult(kind)

            val copied = copyProven(live, staged)
            if (copied.first == 0 && copied.second == 0) return@runCatching emptyResult(kind)
            val info = inspect(staged)
            if (info.readings != copied.first || info.medications != copied.second) {
                throw BackupException(
                    BackupException.Reason.MISMATCH,
                    "live ${copied.first}/${copied.second}, copy ${info.readings}/${info.medications}",
                )
            }
            val name = uniqueName(kind)
            write(name, staged)
            val (kept, deleted) = prune(kind)
            Log.i(TAG, "Backup written: $name (${info.readings} readings, ${info.medications} medications; kept $kept, pruned $deleted)")
            BackupResult(name, info.readings, info.medications)
        }.onFailure { Log.e(TAG, "Backup ($kind) failed", it) }
            .also { deleteDbFiles(staged) }
    }

    private fun emptyResult(kind: BackupKind): BackupResult {
        if (kind == BackupKind.MANUAL) throw BackupException(BackupException.Reason.NOTHING_TO_BACK_UP)
        Log.i(TAG, "Database is empty; $kind backup skipped")
        return BackupResult(null, 0, 0)
    }

    /**
     * Folds the WAL into the main file through Room's OWN connection, then, holding a write
     * transaction so nobody can add frames, checks that the WAL file is empty and copies the main
     * file together with the counts of the same snapshot. Retries; fails instead of ever writing
     * a copy that may trail the last write.
     */
    private suspend fun copyProven(db: SupportSQLiteDatabase, target: File): Pair<Int, Int> {
        val wal = File(dbFile.path + "-wal")
        repeat(MAX_ATTEMPTS) { attempt ->
            val busy = db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
                if (c.moveToFirst()) c.getInt(0) else 1
            }
            if (busy == 0) {
                val result = copyInTransaction(db, wal, target)
                if (result != null) return result
                Log.d(TAG, "Attempt ${attempt + 1}: WAL not empty after the checkpoint; retrying")
            } else {
                Log.d(TAG, "Attempt ${attempt + 1}: checkpoint busy; retrying")
            }
            delay(50L * (attempt + 1))
        }
        throw BackupException(BackupException.Reason.INCOMPLETE)
    }

    /** No suspend and no thread switch in here: the transaction belongs to this thread. */
    private fun copyInTransaction(db: SupportSQLiteDatabase, wal: File, target: File): Pair<Int, Int>? {
        db.beginTransaction()
        try {
            if (wal.exists() && wal.length() > 0) return null
            copyFile(dbFile, target)
            return counts(db)
        } finally {
            db.endTransaction()
        }
    }

    private fun counts(db: SupportSQLiteDatabase): Pair<Int, Int> {
        fun count(table: String) = db.query("SELECT COUNT(*) FROM $table").use { if (it.moveToFirst()) it.getInt(0) else 0 }
        return count("bp_records") to count("medications")
    }

    private fun copyFile(from: File, to: File) {
        to.parentFile?.mkdirs()
        FileOutputStream(to).use { out -> FileInputStream(from).use { it.copyTo(out) }; out.fd.sync() }
    }

    // ----------------------------------------------------------- MediaStore

    private fun uniqueName(kind: BackupKind): String {
        val taken = list(kind).map { it.name }.toSet()
        val stamp = stamp()
        var name = "${config.prefix}_${kind.tag}_$stamp.db"
        var n = 1
        while (name in taken) name = "${config.prefix}_${kind.tag}_${stamp}_${n++}.db"
        return name
    }

    private fun write(name: String, source: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) writeMediaStore(name, source) else {
            val target = File(legacyDir().apply { mkdirs() }, name)
            copyFile(source, target)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeMediaStore(name: String, source: File) {
        val resolver = context.contentResolver
        val uri = resolver.insert(
            collection(),
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/${config.folder}")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            },
        ) ?: throw IOException("MediaStore refused $name")
        try {
            val pfd = resolver.openFileDescriptor(uri, "w") ?: throw IOException("Cannot open $name")
            ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                FileInputStream(source).use { it.copyTo(out) }
                out.fd.sync()
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) } // no half-written ghost in Downloads
            throw e
        }
    }

    /** Keeps the newest N of [kind] (new-style names only; old-version files are never touched). */
    private fun prune(kind: BackupKind): Pair<Int, Int> {
        val keep = when (kind) {
            BackupKind.AUTO -> config.keepAuto
            BackupKind.MANUAL -> config.keepManual
            BackupKind.SAFETY -> config.keepSafety
        }
        val all = list(kind)
        var deleted = 0
        for (old in all.drop(keep)) {
            val ok = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) context.contentResolver.delete(old.uri, null, null) > 0
                else File(old.uri.path!!).delete()
            }.getOrElse { Log.w(TAG, "Prune of ${old.name} threw", it); false }
            if (ok) deleted++ else Log.w(TAG, "Could not prune ${old.name}: retention cap not enforced")
        }
        return all.size.coerceAtMost(keep) to deleted
    }

    // ------------------------------------------------------------------ list

    private val newName = Regex("^" + Regex.escape(config.prefix) + "_(Auto|Manual|Safety)_([0-9]{8}_[0-9]{6})(?:_([0-9]+))?[.]db$")
    private val oldName = Regex("^" + Regex.escape(config.prefix) + "_(Backup|AutoBackup)_([0-9]{8}_[0-9]{6})[.]db$")

    private fun sortKey(name: String): String {
        val m = newName.matchEntire(name)
        if (m != null) {
            val n = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            return m.groupValues[2] + "_" + n.toString().padStart(6, '0')
        }
        val o = oldName.matchEntire(name) ?: return name
        return o.groupValues[2] + "_000000"
    }

    /** This install's backups of [kind], newest first; [kind] null = every kind of this version. */
    fun list(kind: BackupKind? = null): List<BackupEntry> =
        queryEntries { name ->
            val m = newName.matchEntire(name)
            m != null && (kind == null || m.groupValues[1] == kind.tag)
        }.sortedByDescending { sortKey(it.name) }

    /** New-style and old-version (`BPLogger_Backup_*`, `BPLogger_AutoBackup_*`) files, newest first: for recovery. */
    private fun listForRecovery(): List<BackupEntry> =
        queryEntries { newName.matches(it) || oldName.matches(it) }
            .sortedWith(compareByDescending<BackupEntry> { it.modifiedMillis }.thenByDescending { sortKey(it.name) })

    private fun queryEntries(accept: (String) -> Boolean): List<BackupEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return legacyDir().listFiles().orEmpty().filter { accept(it.name) }
                .map { BackupEntry(it.name, Uri.fromFile(it), it.lastModified(), it.length()) }
        }
        val out = mutableListOf<BackupEntry>()
        context.contentResolver.query(
            collection(),
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            ),
            "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)",
            arrayOf("Download/${config.folder}/", "Download/${config.folder}"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(4) != context.packageName) continue // another install's file: not ours to touch
                val name = c.getString(1) ?: continue
                // The exact name check happens here (SQL LIKE would treat '_' as a wildcard).
                if (!accept(name)) continue
                out += BackupEntry(name, ContentUris.withAppendedId(collection(), c.getLong(0)), c.getLong(2) * 1000, c.getLong(3))
            }
        }
        return out
    }

    // --------------------------------------------------------------- restore

    /** The live database's counts and newest reading, read through Room. */
    suspend fun currentInfo(database: BpDatabase): BackupInfo = withContext(Dispatchers.IO) {
        BackupInfo(database.bpDao().getCount(), database.medicationDao().getCount(), database.bpDao().getLatestRecord()?.timestamp)
    }

    /** Copies the picked file to the cache and checks it. Nothing of the live data is touched. */
    suspend fun stage(input: InputStream): Result<StagedBackup> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = stagedFile("restore_staged")
            deleteDbFiles(file)
            runCatching {
                try {
                    FileOutputStream(file).use { out -> input.copyTo(out) }
                } catch (e: IOException) {
                    throw BackupException(BackupException.Reason.IO, e.message, cause = e)
                }
                StagedBackup(file, inspect(file))
            }.onFailure { deleteDbFiles(file); Log.w(TAG, "Picked file refused", it) }
        }
    }

    fun discard(staged: StagedBackup) = deleteDbFiles(staged.file)

    /**
     * Safety copy of the current data, then close Room and swap [staged] in. On success the caller
     * MUST restart the process. A failure carries [BackupException.roomClosed]: if true the caller
     * must restart too (Room is closed and cannot be used any more).
     */
    suspend fun restore(database: RoomDatabase, staged: StagedBackup): Result<BackupInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            var closed = false
            runCatching {
                if (!staged.file.exists()) throw BackupException(BackupException.Reason.IO, "staged file is gone")
                backupLocked(database, BackupKind.SAFETY).getOrElse {
                    throw BackupException(BackupException.Reason.SAFETY_FAILED, (it as? BackupException)?.reason?.name ?: it.message, cause = it)
                }
                database.close()
                closed = true
                swapIn(staged.file)
                Log.i(TAG, "Restore swapped into ${config.dbName}: ${staged.info}; restart required")
                staged.info
            }.recoverCatching {
                throw if (it is BackupException) BackupException(it.reason, it.detail, closed, it)
                else BackupException(BackupException.Reason.IO, it.message, closed, it)
            }.onFailure { Log.e(TAG, "Restore failed (roomClosed=$closed)", it) }
                .also { deleteDbFiles(staged.file) }
        }
    }

    /** Atomic: the new file is complete and synced next to the database before it replaces it. */
    private fun swapIn(source: File) {
        val tmp = restoringFile
        tmp.delete()
        copyFile(source, tmp)
        File(dbFile.path + "-wal").delete() // a stale WAL would be replayed into the new file
        File(dbFile.path + "-shm").delete()
        if (!tmp.renameTo(dbFile)) {
            tmp.delete()
            throw BackupException(BackupException.Reason.SWAP_FAILED)
        }
    }

    // -------------------------------------------------------------- recovery

    /**
     * Call in Application.onCreate BEFORE the first Room open (SQLite's default error handler would
     * delete a corrupt file). A corrupt file is renamed aside, never deleted, and the newest valid
     * backup is put in its place.
     */
    fun recoverIfCorrupt(): RecoveryResult = runBlocking {
        mutex.withLock {
            // Leftovers of an interrupted restore, check or backup.
            restoringFile.delete()
            deleteDbFiles(context.getDatabasePath(checkName))
            deleteDbFiles(stagedFile("restore_staged"))
            deleteDbFiles(stagedFile("backup_staged"))

            val file = dbFile
            val marker = File(file.path + ".recovery-pending")
            var keptAs: String
            if (marker.exists() && !file.exists()) {
                // A recovery was interrupted after the damaged file was set aside: carry on with it.
                keptAs = runCatching { marker.readText().trim() }.getOrDefault("")
                Log.w(TAG, "Resuming an interrupted recovery (damaged file kept as '$keptAs')")
            } else if (!file.exists() || !definitelyCorrupt(file)) {
                marker.delete()
                return@withLock RecoveryResult.Healthy
            } else {
                val aside = File(file.parentFile, "${file.name}.corrupt-${stamp()}")
                // The marker is written BEFORE anything moves, so a kill in between cannot lose the recovery.
                marker.writeText(aside.name)
                Log.e(TAG, "Database failed its integrity check; setting it aside as ${aside.name}")
                keptAs = if (keepAside(file, aside)) aside.name else ""
                if (keptAs.isEmpty()) {
                    marker.writeText("")
                    Log.e(TAG, "COULD NOT KEEP the damaged file (rename and copy both failed)")
                }
                val walAside = File(aside.path + "-wal")
                val wal = File(file.path + "-wal")
                if (wal.exists() && !wal.renameTo(walAside)) {
                    runCatching { wal.copyTo(walAside, overwrite = true) }
                        .onFailure { Log.w(TAG, "Could not keep the damaged WAL", it) }
                }
                File(file.path + "-shm").delete()
            }

            for (entry in runCatching { listForRecovery() }.getOrDefault(emptyList())) {
                val staged = stagedFile("recover_staged")
                try {
                    openEntry(entry).use { input -> FileOutputStream(staged).use { input.copyTo(it) } }
                    inspect(staged)
                    swapIn(staged)
                    marker.delete()
                    Log.w(TAG, "Recovered from ${entry.name}")
                    return@withLock RecoveryResult.Recovered(entry.name)
                } catch (e: Exception) {
                    Log.w(TAG, "Backup ${entry.name} unusable", e)
                } finally {
                    deleteDbFiles(staged)
                }
            }
            marker.delete()
            Log.e(TAG, "No valid backup to recover from; starting empty (damaged file kept as '$keptAs')")
            RecoveryResult.NoBackup(keptAs)
        }
    }

    /** Moves [file] to [aside]; if the rename fails, copies it and checks the copy. False = not kept. */
    private fun keepAside(file: File, aside: File): Boolean {
        if (file.renameTo(aside)) return true
        return runCatching {
            file.copyTo(aside, overwrite = true)
            aside.length() == file.length()
        }.getOrDefault(false).also { if (it) Log.w(TAG, "Rename failed; damaged file copied aside instead") }
    }

    private fun openEntry(entry: BackupEntry): InputStream =
        context.contentResolver.openInputStream(entry.uri) ?: throw IOException("Cannot open ${entry.name}")

    // ------------------------------------------------------------ validation

    /**
     * Real SQLite, healthy, this app's tables, not from a newer schema, with data, and openable by
     * Room (a copy under a temporary name). Returns what the file holds.
     */
    private suspend fun inspect(file: File): BackupInfo {
        val reason = Reasons
        if (file.length() < 512) throw BackupException(reason.TOO_SMALL)
        val magic = ("SQLite format 3" + 0.toChar()).toByteArray(Charsets.US_ASCII) // 16 bytes, NUL, not space
        val header = ByteArray(magic.size)
        FileInputStream(file).use { input ->
            var off = 0
            while (off < header.size) {
                val n = input.read(header, off, header.size - off)
                if (n < 0) throw BackupException(reason.TOO_SMALL)
                off += n
            }
        }
        if (!header.contentEquals(magic)) throw BackupException(reason.NOT_DATABASE)

        try {
            openReadOnly(file).use { db ->
                if (!db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) == "ok" }) {
                    throw BackupException(reason.CORRUPT)
                }
                val version = db.version
                if (version > config.schemaVersion) throw BackupException(reason.NEWER_VERSION, version.toString())
                if (version < 1) throw BackupException(reason.WRONG_APP, "version $version")
                fun hasTable(name: String) = db.rawQuery(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name),
                ).use { it.moveToFirst() && it.getInt(0) == 1 }
                if (!hasTable("bp_records")) throw BackupException(reason.WRONG_APP, "no bp_records")
                if (version >= 3 && !hasTable("medications")) throw BackupException(reason.WRONG_APP, "no medications")
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException(reason.CORRUPT, e.message, cause = e)
        } finally {
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }

        val info = roomCheck(file)
        if (info.readings == 0 && info.medications == 0) throw BackupException(reason.NO_DATA)
        return info
    }

    /** Opens a copy through Room (migrations, no downgrade fallback): a wrong schema fails here, not after the swap. */
    private suspend fun roomCheck(file: File): BackupInfo {
        val check = context.getDatabasePath(checkName)
        deleteDbFiles(check)
        try {
            check.parentFile?.mkdirs()
            copyFile(file, check)
            val room = buildBpDatabase(context, checkName, forApp = false)
            try {
                room.openHelper.writableDatabase
                return BackupInfo(
                    room.bpDao().getCount(),
                    room.medicationDao().getCount(),
                    room.bpDao().getLatestRecord()?.timestamp,
                )
            } finally {
                runCatching { room.close() }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.WRONG_APP, e.message, cause = e)
        } finally {
            deleteDbFiles(check)
            File(context.cacheDir, "$checkName.lck").delete() // Room's lock file for the temporary name
        }
    }

    /** SQLite's default error handler DELETES a corrupt file; this one leaves it alone. */
    private val keepFile = DatabaseErrorHandler { }

    private fun openReadOnly(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY, keepFile)

    /** True only on real evidence of damage; a lock or I/O hiccup counts as healthy. */
    private fun definitelyCorrupt(file: File): Boolean = try {
        openReadOnly(file).use { db ->
            db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) != "ok" }
        }
    } catch (e: android.database.sqlite.SQLiteDatabaseCorruptException) {
        true
    } catch (e: android.database.sqlite.SQLiteException) {
        val corrupt = e.message.orEmpty().contains("not a database", ignoreCase = true) ||
            e.message.orEmpty().contains("malformed", ignoreCase = true)
        if (!corrupt) Log.w(TAG, "Startup check inconclusive; leaving the database alone", e)
        corrupt
    }

    private fun deleteDbFiles(file: File) {
        file.delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        File(file.path + "-journal").delete()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun collection(): Uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private fun legacyDir() = File(context.getExternalFilesDir(null), config.folder)

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        private const val TAG = "BackupManager"
        private const val MAX_ATTEMPTS = 10
    }
}
