package com.bplogger.app.ui.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.bplogger.app.R
import com.bplogger.app.data.backup.BackupNotice
import com.bplogger.app.data.backup.BackupNotices

/** Shows what a restore or a recovery did, until the owner taps OK (it then never shows again). */
@Composable
fun BackupNoticeDialog(notices: BackupNotices) {
    var notice by remember { mutableStateOf(notices.peek()) }
    val current = notice ?: return

    val (title, body) = when (current) {
        is BackupNotice.Restored -> {
            val summary = stringResource(
                R.string.backup_summary,
                pluralStringResource(R.plurals.backup_readings, current.readings, current.readings),
                pluralStringResource(R.plurals.backup_medications, current.medications, current.medications)
            )
            stringResource(R.string.notice_title_restored) to stringResource(R.string.restore_done, summary)
        }
        is BackupNotice.RestoreFailed ->
            stringResource(R.string.notice_title_restore_failed) to current.reason
        is BackupNotice.Recovered ->
            stringResource(R.string.notice_title_recovered) to stringResource(R.string.recovery_notice, current.backupName)
        is BackupNotice.RecoveryNoBackup ->
            stringResource(R.string.notice_title_damaged) to
                if (current.keptAs.isEmpty()) stringResource(R.string.recovery_none_unkept_notice)
                else stringResource(R.string.recovery_none_notice, current.keptAs)
    }

    AlertDialog(
        onDismissRequest = {},
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = { notices.clear(); notice = null }) { Text(stringResource(R.string.notice_ok)) }
        }
    )
}
