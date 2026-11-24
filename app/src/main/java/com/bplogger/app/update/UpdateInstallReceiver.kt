package com.bplogger.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.bplogger.app.R

/** Receives the result of the install session that [UpdateInstaller] committed. */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                // The system takes over from here (confirm screen); our "Installing" dialog is done.
                UpdateState.setInstalling(false)
                if (confirm != null) {
                    // With the app on screen open the confirm screen straight away; from the
                    // background Android won't let us, so a notification carries the tap.
                    if (UpdateState.visibleScreens > 0) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirm)
                    } else {
                        UpdateNotifications.ready(context, confirm)
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Log.d(TAG, "Update installed")
            // Backing out of the confirm screen is not an error; Settings still offers Install.
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Log.d(TAG, "Install cancelled by the user")
                UpdateState.setInstalling(false)
            }
            else -> {
                Log.e(TAG, "Update install failed: status=$status message=$message")
                val text = context.getString(R.string.update_install_failed_message)
                UpdateState.setInstalling(false)
                UpdateState.setReadyPromptShown(true)
                UpdateState.setInstallError(true)
                if (UpdateState.visibleScreens == 0) UpdateNotifications.failed(context, text)
            }
        }
    }

    companion object {
        private const val TAG = "UpdateInstallReceiver"
        const val ACTION = "com.bplogger.app.action.UPDATE_INSTALL_RESULT"
    }
}
