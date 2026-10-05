package com.bplogger.app.data.backup

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutoBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val dbFile = applicationContext.getDatabasePath(BackupStore.DB_NAME)
            if (!dbFile.exists()) {
                Log.w(TAG, "Database file not found for backup")
                return@withContext Result.failure()
            }

            checkpointWal()

            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val name = BackupStore.writeDatabaseBackup(
                applicationContext,
                "${NAME_PREFIX}$timestamp.db"
            )

            // Prune after a successful write so a failed backup never destroys the old copies.
            BackupStore.pruneOldBackups(applicationContext, NAME_PREFIX, maxBackups = 2)

            Log.i(TAG, "Auto-backup created: $name")
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Auto-backup failed", e)
            Result.retry()
        }
    }

    /** Flushes the WAL so the copied database file is complete. */
    private fun checkpointWal() {
        try {
            val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory()
                .create(
                    androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(applicationContext)
                        .name(BackupStore.DB_NAME)
                        .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(DB_VERSION) {
                            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {}
                            override fun onUpgrade(
                                db: androidx.sqlite.db.SupportSQLiteDatabase,
                                oldVersion: Int,
                                newVersion: Int
                            ) {}
                        })
                        .build()
                )
            helper.use {
                it.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").close()
            }
        } catch (e: Exception) {
            Log.w(TAG, "WAL checkpoint warning", e)
        }
    }

    companion object {
        private const val TAG = "AutoBackupWorker"
        private const val NAME_PREFIX = "BPLogger_AutoBackup_"
        private const val DB_VERSION = 3
        const val WORK_NAME = "auto_backup_work"
    }
}
