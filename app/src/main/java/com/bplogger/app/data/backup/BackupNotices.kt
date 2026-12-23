package com.bplogger.app.data.backup

import android.content.Context

/** A message the owner must see once after a restart: what a restore or a recovery did. */
sealed class BackupNotice {
    data class Restored(val readings: Int, val medications: Int) : BackupNotice()
    data class RestoreFailed(val reason: String) : BackupNotice()
    data class Recovered(val backupName: String) : BackupNotice()
    data class RecoveryNoBackup(val keptAs: String) : BackupNotice()
}

/** Saved synchronously (the process exits right after a restore) and kept until the owner dismisses it. */
class BackupNotices(context: Context) {
    private val prefs = context.getSharedPreferences("backup_notices", Context.MODE_PRIVATE)

    fun save(notice: BackupNotice) {
        val e = prefs.edit().clear()
        when (notice) {
            is BackupNotice.Restored -> e.putString(KIND, "restored").putInt(A, notice.readings).putInt(B, notice.medications)
            is BackupNotice.RestoreFailed -> e.putString(KIND, "failed").putString(TEXT, notice.reason)
            is BackupNotice.Recovered -> e.putString(KIND, "recovered").putString(TEXT, notice.backupName)
            is BackupNotice.RecoveryNoBackup -> e.putString(KIND, "none").putString(TEXT, notice.keptAs)
        }
        e.commit()
    }

    fun peek(): BackupNotice? = when (prefs.getString(KIND, null)) {
        "restored" -> BackupNotice.Restored(prefs.getInt(A, 0), prefs.getInt(B, 0))
        "failed" -> BackupNotice.RestoreFailed(prefs.getString(TEXT, "").orEmpty())
        "recovered" -> BackupNotice.Recovered(prefs.getString(TEXT, "").orEmpty())
        "none" -> BackupNotice.RecoveryNoBackup(prefs.getString(TEXT, "").orEmpty())
        else -> null
    }

    fun clear() {
        prefs.edit().clear().commit()
    }

    private companion object {
        const val KIND = "kind"
        const val A = "a"
        const val B = "b"
        const val TEXT = "text"
    }
}
