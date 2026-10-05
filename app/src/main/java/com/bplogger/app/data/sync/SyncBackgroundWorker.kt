package com.bplogger.app.data.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.bplogger.app.BpLoggerApplication
import com.bplogger.app.R
import com.bplogger.app.data.repository.SettingsRepository
import com.google.api.client.googleapis.extensions.android.gms.auth.UserRecoverableAuthIOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class SyncBackgroundWorker(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createNotificationChannel()
    }

    companion object {
        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "SyncChannel"

        /**
         * After this many failed authorization attempts, stop retrying and ask the user. An
         * account that was removed from the device, or a grant that was revoked, never comes
         * back on its own — retrying it forever just drains the battery.
         */
        private const val MAX_AUTH_ATTEMPTS = 3
    }

    override suspend fun doWork(): Result {
        val app = context.applicationContext as BpLoggerApplication
        val settingsRepository = app.settingsRepository

        // No UI here, so the only account we can use is the one already stored. An account
        // carried over from the old GoogleSignIn flow lands here too.
        val accountName = settingsRepository.settings.first().googleAccountEmail
        if (accountName.isNullOrBlank()) return Result.failure()

        val syncStatusManager = SyncStatusManager(
            app.bpRepository,
            settingsRepository,
            GoogleSheetsManager(context)
        )

        val notification = createNotification(context.getString(R.string.notif_sync_preparing))
        val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
        setForeground(foregroundInfo)

        if (!isNetworkAvailable()) {
            return Result.retry()
        }

        if (syncStatusManager.isSyncInProgress()) {
            return Result.success()
        }

        // Re-check the Sheets grant without any UI. If Google wants the user to approve
        // something we stop here rather than retrying forever against a grant that will never
        // come back on its own.
        when (GoogleAuthManager.authorizeSheets(context, accountName)) {
            is GoogleAuthManager.AuthorizationResult.Granted -> Unit
            is GoogleAuthManager.AuthorizationResult.ConsentRequired ->
                return failNeedingReauth(settingsRepository)
            is GoogleAuthManager.AuthorizationResult.Failure ->
                // Could be a transient Play services problem, so it is worth a few retries —
                // but not indefinitely.
                return if (runAttemptCount + 1 >= MAX_AUTH_ATTEMPTS) {
                    failNeedingReauth(settingsRepository)
                } else {
                    Result.retry()
                }
        }

        return withContext(Dispatchers.IO) {
            try {
                syncStatusManager.startInlineSync(accountName) { message ->
                    val progressNotification = createNotification(message)
                    notificationManager.notify(NOTIFICATION_ID, progressNotification)
                }
                settingsRepository.updateSyncNeedsReauth(false)
                Result.success()
            } catch (e: UserRecoverableAuthIOException) {
                // The token was refused and only the user can fix it.
                failNeedingReauth(settingsRepository)
            } catch (e: Exception) {
                val errorNotification =
                    createNotification(context.getString(R.string.notif_sync_failed))
                notificationManager.notify(NOTIFICATION_ID, errorNotification)
                Result.retry()
            }
        }
    }

    /**
     * Stops retrying and leaves a flag the Sync screen turns into a "sign in again" prompt.
     * [Result.failure] rather than [Result.retry] on purpose: no amount of retrying restores a
     * lapsed authorization.
     */
    private suspend fun failNeedingReauth(settingsRepository: SettingsRepository): Result {
        settingsRepository.updateSyncNeedsReauth(true)
        notificationManager.notify(
            NOTIFICATION_ID,
            createNotification(
                context.getString(R.string.notif_sync_needs_reauth),
                ongoing = false
            )
        )
        return Result.failure()
    }

    private fun isNetworkAvailable(): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return when {
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            else -> false
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_sync),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        notificationManager.createNotificationChannel(channel)
    }

    private fun createNotification(contentText: String, ongoing: Boolean = true) =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_sync_title))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_sync)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .build()
}