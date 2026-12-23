package com.bplogger.app.data.backup

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bplogger.app.BpLoggerApplication

/** Daily backup through the app's live Room instance (the WAL is folded through Room's own connection). */
class AutoBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as BpLoggerApplication
        return app.backupManager.backup(app.database, BackupKind.AUTO).fold(
            onSuccess = {
                Log.i(TAG, if (it.skipped) "Auto-backup skipped: nothing to back up" else "Auto-backup created: ${it.name}")
                Result.success()
            },
            onFailure = {
                Log.e(TAG, "Auto-backup failed (attempt $runAttemptCount)", it)
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            },
        )
    }

    companion object {
        private const val TAG = "AutoBackupWorker"
        const val WORK_NAME = "auto_backup_work"
    }
}
