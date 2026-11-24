package com.bplogger.app.ui.update

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.bplogger.app.update.ManualResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.bplogger.app.R
import com.bplogger.app.update.UpdateDialog
import com.bplogger.app.update.UpdateLogic
import com.bplogger.app.update.UpdateNotifications
import com.bplogger.app.update.UpdatePhase
import com.bplogger.app.update.UpdateSnapshot
import com.bplogger.app.update.UpdateState
import com.bplogger.app.update.UpdateViewModel
import com.bplogger.app.update.VersionInfo

private val NoDismiss = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)

/**
 * The update dialogs, hosted once at the root of MainActivity so they show on every screen:
 * "Installing update…", "Install failed", "Downloading update" (Background / Cancel), "Update ready"
 * (Install / Later) and "Update available". At most one at a time, in that order. [suppressed] hides
 * them while the confirm-exit dialog is showing, so the two never stack; the state is kept and they
 * come back when it closes.
 */
@Composable
fun UpdateDialogs(viewModel: UpdateViewModel, suppressed: Boolean) {
    val snapshot by UpdateState.state.collectAsState()
    val progressHidden by UpdateState.progressHidden.collectAsState()
    val readyPromptShown by UpdateState.readyPromptShown.collectAsState()
    val installing by UpdateState.installing.collectAsState()
    val installError by UpdateState.installError.collectAsState()
    val uiState = viewModel.state.collectAsState().value
    val available = uiState.dialog
    // A stopped activity keeps its composition: without this a dialog would compose in the background
    // (and, for Ready, cancel the "Update ready" notification at once).
    val screenOnShow by UpdateState.visibleScreensFlow.collectAsState()
    if (suppressed || screenOnShow <= 0) return
    when {
        installing -> InstallingDialog()
        installError -> InstallFailedDialog(viewModel)
        snapshot.phase == UpdatePhase.DOWNLOADING && !progressHidden -> ProgressDialog(snapshot, viewModel)
        snapshot.phase == UpdatePhase.READY && !readyPromptShown && snapshot.info != null ->
            ReadyDialog(snapshot.info!!, viewModel)
        available is UpdateDialog.Available -> AvailableDialog(available.info, viewModel)
        uiState.manualResult == ManualResult.Failed -> CheckFailedDialog(viewModel)
    }
}

/** A manual "Check for updates" could not reach the feed. */
@Composable
private fun CheckFailedDialog(viewModel: UpdateViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::dismissManualResult,
        title = { Text(stringResource(R.string.update_check_failed_title)) },
        text = { Text(stringResource(R.string.update_check_failed), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = viewModel::manualCheck) {
                Text(stringResource(R.string.update_retry), color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::dismissManualResult) {
                Text(stringResource(R.string.update_close), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun AvailableDialog(info: VersionInfo, viewModel: UpdateViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    // Android 13+: ask for notification permission at the first Update tap (the progress notification
    // needs it); the download starts whatever the answer.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.startUpdate(info)
    }
    AlertDialog(
        onDismissRequest = { if (!info.forceUpdate) viewModel.later() },
        properties = if (info.forceUpdate) NoDismiss else DialogProperties(),
        title = { Text(stringResource(R.string.update_title)) },
        text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.update_message, info.versionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(info.releaseNotes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val needAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (needAsk) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else viewModel.startUpdate(info)
            }) {
                Text(stringResource(R.string.update_now), color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            if (info.forceUpdate) {
                TextButton(onClick = { activity?.finishAffinity() }) {
                    Text(stringResource(R.string.update_exit_app), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                TextButton(onClick = viewModel::later) {
                    Text(stringResource(R.string.update_later), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    )
}

/** Thin bar and one "X of Y MB … N%" row, the look of the Profile card. Back / outside = Background. */
@Composable
private fun ProgressDialog(snapshot: UpdateSnapshot, viewModel: UpdateViewModel) {
    val percent = UpdateLogic.percent(snapshot.done, snapshot.total)
    val background = { UpdateState.setProgressHidden(true) }
    AlertDialog(
        onDismissRequest = background,
        title = { Text(stringResource(R.string.update_downloading_title)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (percent < 0) {
                    LinearProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().height(4.dp))
                } else {
                    LinearProgressIndicator(progress = { percent / 100f }, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().height(4.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        if (percent >= 0) {
                            stringResource(
                                R.string.update_download_progress,
                                UpdateLogic.megabytes(snapshot.done), UpdateLogic.megabytes(snapshot.total)
                            )
                        } else {
                            stringResource(R.string.update_download_progress_unknown, UpdateLogic.megabytes(snapshot.done))
                        },
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (percent >= 0) Text("$percent%", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = background) { Text(stringResource(R.string.update_background), color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            TextButton(onClick = viewModel::cancelDownload) { Text(stringResource(R.string.update_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    )
}

/** The download is finished and verified; nothing installs until the owner taps Install. */
@Composable
private fun ReadyDialog(info: VersionInfo, viewModel: UpdateViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    // The "Update ready" notification, if one was posted, is answered by this dialog.
    LaunchedEffect(Unit) { UpdateNotifications.cancelReadyToInstall(context) }
    AlertDialog(
        onDismissRequest = { if (!info.forceUpdate) UpdateState.setReadyPromptShown(true) },
        properties = if (info.forceUpdate) NoDismiss else DialogProperties(),
        title = { Text(stringResource(R.string.update_ready_title)) },
        text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.update_ready_dialog_message, info.versionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (info.releaseNotes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(info.releaseNotes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                UpdateState.setReadyPromptShown(true)
                viewModel.install()
            }) { Text(stringResource(R.string.update_dialog_install), color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            if (info.forceUpdate) {
                TextButton(onClick = { activity?.finishAffinity() }) {
                    Text(stringResource(R.string.update_exit_app), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                TextButton(onClick = { UpdateState.setReadyPromptShown(true) }) {
                    Text(stringResource(R.string.update_later), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    )
}

@Composable
private fun InstallingDialog() {
    AlertDialog(
        onDismissRequest = {},
        properties = NoDismiss,
        title = { Text(stringResource(R.string.update_installing_title)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.update_installing_message), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().height(4.dp))
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun InstallFailedDialog(viewModel: UpdateViewModel) {
    AlertDialog(
        onDismissRequest = { UpdateState.setInstallError(false) },
        title = { Text(stringResource(R.string.update_install_failed_title)) },
        text = { Text(stringResource(R.string.update_install_failed_message), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = viewModel::install) { Text(stringResource(R.string.update_retry), color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            TextButton(onClick = { UpdateState.setInstallError(false) }) {
                Text(stringResource(R.string.update_close), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
