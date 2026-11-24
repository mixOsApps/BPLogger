package com.bplogger.app.update

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.bplogger.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Downloads the new APK in the background, with a progress notification, so you can leave the app
 * (or the screen) while it runs. When the file is complete it is only marked READY: the install
 * starts from the owner's tap, never from here. Progress is published through [UpdateState].
 */
class UpdateService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    @Volatile
    private var cancelled = false

    private var finished = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelled = true
                job?.cancel()
                if (job?.isActive != true) stopSelf()
            }
            ACTION_START -> start(intent)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(intent: Intent) {
        if (job?.isActive == true) return
        val info = VersionInfo(
            versionCode = intent.getIntExtra(EXTRA_VERSION_CODE, 0),
            versionName = intent.getStringExtra(EXTRA_VERSION_NAME).orEmpty(),
            apkUrl = intent.getStringExtra(EXTRA_APK_URL).orEmpty(),
            releaseNotes = intent.getStringExtra(EXTRA_NOTES).orEmpty(),
            forceUpdate = intent.getBooleanExtra(EXTRA_FORCE, false),
        )
        cancelled = false
        finished = false
        UpdateNotifications.ensureChannels(this)
        ServiceCompat.startForeground(
            this, UpdateNotifications.PROGRESS_ID, notification(getString(R.string.update_starting), -1),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        UpdateState.started(info)

        job = scope.launch {
            try {
                var lastReport = 0L
                ApkDownloader(this@UpdateService).download(info) { done, total ->
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 500) {
                        lastReport = now
                        report(done, total)
                    }
                }
                // Nothing installs by itself: the owner taps Install (dialog on screen, or the notification).
                UpdateFiles.saveReady(this@UpdateService, info)
                UpdateState.ready(info)
                if (UpdateState.visibleScreens == 0) UpdateNotifications.readyToInstall(this@UpdateService, info.versionName)
            } catch (e: Exception) {
                if (cancelled) {
                    // The .part stays so a later Update of the same version resumes it.
                    UpdateState.cancelled()
                } else {
                    Log.e(TAG, "Update download failed", e)
                    if (e is UpdateVerifyException) UpdateFiles.clearReady(this@UpdateService)
                    val text = if (e is UpdateVerifyException) getString(R.string.update_verify_failed_message)
                    else getString(R.string.update_failed_message)
                    UpdateState.failed(text)
                    UpdateNotifications.failed(this@UpdateService, text)
                }
            } finally {
                finished = true
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun report(done: Long, total: Long) {
        UpdateState.progress(done, total)
        val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
        val text = if (total > 0) {
            getString(R.string.update_progress_text, mb(done), mb(total), percent)
        } else {
            getString(R.string.update_download_progress_unknown, mb(done))
        }
        getSystemService(NotificationManager::class.java).notify(UpdateNotifications.PROGRESS_ID, notification(text, percent))
    }

    private fun mb(bytes: Long) = String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))

    /** [percent] < 0 shows an indeterminate bar. */
    private fun notification(text: String, percent: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 20, Intent(this, UpdateService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, UpdateNotifications.PROGRESS_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.update_downloading_title))
            .setContentText(text)
            .setProgress(100, percent.coerceAtLeast(0), percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(UpdateNotifications.openProgress(this))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.update_cancel), cancel)
            .build()
    }

    // Android 15 caps dataSync foreground services at about 6 hours a day; stop cleanly.
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timed out")
        cancelled = true
        job?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        // Torn down mid-download: don't leave Settings showing a progress bar that never moves.
        if (!finished && UpdateState.state.value.phase == UpdatePhase.DOWNLOADING) {
            UpdateState.failed(getString(R.string.update_failed_message))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "START_UPDATE_DOWNLOAD"
        const val ACTION_CANCEL = "CANCEL_UPDATE_DOWNLOAD"
        const val EXTRA_VERSION_CODE = "versionCode"
        const val EXTRA_VERSION_NAME = "versionName"
        const val EXTRA_APK_URL = "apkUrl"
        const val EXTRA_NOTES = "notes"
        const val EXTRA_FORCE = "force"
        private const val TAG = "UpdateService"

        /** Starts the background download and returns at once; progress is in [UpdateState] and the notification. */
        fun start(context: Context, info: VersionInfo) {
            if (!isAllowedApkUrl(info.apkUrl)) {
                UpdateState.started(info)
                UpdateState.failed(context.getString(R.string.update_failed_message))
                return
            }
            val intent = Intent(context, UpdateService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VERSION_CODE, info.versionCode)
                putExtra(EXTRA_VERSION_NAME, info.versionName)
                putExtra(EXTRA_APK_URL, info.apkUrl)
                putExtra(EXTRA_NOTES, info.releaseNotes)
                putExtra(EXTRA_FORCE, info.forceUpdate)
            }
            try {
                UpdateState.started(info)
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.e(TAG, "Could not start the update service", e)
                UpdateState.failed(context.getString(R.string.update_failed_message))
            }
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, UpdateService::class.java).setAction(ACTION_CANCEL))
        }
    }
}
