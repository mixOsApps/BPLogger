package com.bplogger.app.ui.settings

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.bplogger.app.R
import com.bplogger.app.data.backup.BackupException
import com.bplogger.app.data.backup.BackupInfo
import com.bplogger.app.data.backup.BackupKind
import com.bplogger.app.data.backup.BackupManager
import com.bplogger.app.data.backup.BackupNotice
import com.bplogger.app.data.backup.BackupNotices
import com.bplogger.app.data.backup.StagedBackup
import com.bplogger.app.data.db.BpDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** A checked file waiting for the owner's "Replace" or "Cancel". */
class RestorePrompt(val staged: StagedBackup, val current: BackupInfo) {
    val backup: BackupInfo get() = staged.info
}

/**
 * Runs backup and restore in the application's scope, so leaving the screen or rotating never
 * stops or repeats them. Its state flows are what Settings shows.
 */
class BackupCoordinator(
    private val app: Application,
    private val manager: BackupManager,
    private val database: () -> BpDatabase,
    private val scope: CoroutineScope,
    private val notices: BackupNotices,
) {
    /** Also used by the CSV/PDF exports, which report through the same card. */
    val status = MutableStateFlow<BackupStatus>(BackupStatus.Idle)

    private val _prompt = MutableStateFlow<RestorePrompt?>(null)
    val prompt: StateFlow<RestorePrompt?> = _prompt

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private fun claim(): Boolean = _prompt.value == null && _busy.compareAndSet(false, true)

    fun backupNow() {
        if (!claim()) return
        status.value = BackupStatus.InProgress(app.getString(R.string.backup_in_progress))
        scope.launch {
            try {
                status.value = manager.backup(database(), BackupKind.MANUAL).fold(
                    onSuccess = {
                        BackupStatus.Success(app.getString(R.string.backup_saved, it.name.orEmpty(), summary(it.readings, it.medications)))
                    },
                    onFailure = { BackupStatus.Error(app.getString(R.string.backup_failed, describe(it))) },
                )
            } finally {
                _busy.value = false
            }
        }
    }

    /** The owner picked a file: check it, then show the dialog. Nothing is changed. */
    fun checkFile(uri: Uri) {
        if (!claim()) return
        status.value = BackupStatus.InProgress(app.getString(R.string.backup_checking))
        scope.launch {
            try {
                val input = app.contentResolver.openInputStream(uri)
                    ?: throw BackupException(BackupException.Reason.IO, "cannot open the file")
                val staged = input.use { manager.stage(it) }.getOrThrow()
                val current = manager.currentInfo(database())
                _prompt.value = RestorePrompt(staged, current)
                status.value = BackupStatus.Idle
            } catch (e: Exception) {
                status.value = BackupStatus.Error(app.getString(R.string.restore_failed, describe(e)))
            } finally {
                _busy.value = false
            }
        }
    }

    fun cancelRestore() {
        val p = _prompt.value ?: return
        _prompt.value = null
        manager.discard(p.staged)
        status.value = BackupStatus.Idle
    }

    fun confirmRestore() {
        val p = _prompt.value ?: return
        if (!_busy.compareAndSet(false, true)) return
        _prompt.value = null
        status.value = BackupStatus.InProgress(app.getString(R.string.backup_restoring))
        scope.launch {
            var restart = false
            try {
                manager.restore(database(), p.staged).fold(
                    onSuccess = {
                        notices.save(BackupNotice.Restored(it.readings, it.medications))
                        restart = true
                    },
                    onFailure = {
                        val text = app.getString(R.string.restore_failed, describe(it))
                        if ((it as? BackupException)?.roomClosed == true) {
                            // Room is closed and unusable: the only way on is a restart.
                            notices.save(BackupNotice.RestoreFailed(text))
                            restart = true
                        } else {
                            status.value = BackupStatus.Error(text)
                        }
                    },
                )
            } catch (e: Exception) {
                status.value = BackupStatus.Error(app.getString(R.string.restore_failed, describe(e)))
            } finally {
                if (!restart) _busy.value = false
            }
            if (restart) restartApp()
        }
    }

    fun summary(readings: Int, medications: Int): String = app.getString(
        R.string.backup_summary,
        app.resources.getQuantityString(R.plurals.backup_readings, readings, readings),
        app.resources.getQuantityString(R.plurals.backup_medications, medications, medications),
    )

    /** Every reason ends with a full stop, so it reads right before "Your data was not changed." */
    fun describe(e: Throwable): String {
        val text = describeRaw(e).trim()
        return if (text.last() in ".!?") text else "$text."
    }

    private fun describeRaw(e: Throwable): String {
        if (e !is BackupException) return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        val d = e.detail.orEmpty()
        return when (e.reason) {
            BackupException.Reason.TOO_SMALL -> app.getString(R.string.backup_err_too_small)
            BackupException.Reason.NOT_DATABASE -> app.getString(R.string.backup_err_not_database)
            BackupException.Reason.CORRUPT -> app.getString(R.string.backup_err_corrupt)
            BackupException.Reason.NEWER_VERSION -> app.getString(R.string.backup_err_newer, d)
            BackupException.Reason.WRONG_APP -> app.getString(R.string.backup_err_wrong_app)
            BackupException.Reason.NO_DATA -> app.getString(R.string.backup_err_no_data)
            BackupException.Reason.NOTHING_TO_BACK_UP -> app.getString(R.string.backup_err_nothing)
            BackupException.Reason.INCOMPLETE -> app.getString(R.string.backup_err_incomplete)
            BackupException.Reason.MISMATCH -> app.getString(R.string.backup_err_mismatch)
            BackupException.Reason.SAFETY_FAILED -> app.getString(R.string.backup_err_safety, d)
            BackupException.Reason.SWAP_FAILED -> app.getString(R.string.backup_err_swap)
            BackupException.Reason.IO -> app.getString(R.string.backup_err_io, d.trimEnd('.'))
        }
    }

    /** Live DAOs and Flows still point at the old connection, so the whole process restarts. */
    private fun restartApp() {
        val intent = app.packageManager.getLaunchIntentForPackage(app.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (intent != null) app.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}
