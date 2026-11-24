package com.bplogger.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.bplogger.app.R
import com.bplogger.app.MainActivity

/** Notifications for the background update: a quiet progress one, and loud ones for "ready" and "failed". */
object UpdateNotifications {
    const val PROGRESS_CHANNEL = "UpdateProgress"
    const val ALERT_CHANNEL = "UpdateAlerts"
    const val PROGRESS_ID = 20
    private const val ALERT_ID = 21

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(PROGRESS_CHANNEL, context.getString(R.string.update_channel_progress), NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL, context.getString(R.string.update_channel_alerts), NotificationManager.IMPORTANCE_HIGH)
        )
    }

    /** Opens Settings, where the update progress, Retry and Install live. */
    fun openSettings(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 20,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    const val EXTRA_SHOW_UPDATE_PROGRESS = "showUpdateProgress"
    const val EXTRA_SHOW_UPDATE_READY = "showUpdateReady"
    private const val ALERT_ID_READY = 22

    private fun openMain(context: Context, extra: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context, requestCode,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(extra, true),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** The progress notification: a tap opens the app with the "Downloading update" dialog showing again. */
    fun openProgress(context: Context): PendingIntent = openMain(context, EXTRA_SHOW_UPDATE_PROGRESS, 22)

    /** The download finished while the app was away: a tap opens the app with the "Update ready" dialog. Nothing installs by itself. */
    fun readyToInstall(context: Context, versionName: String) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_ready_title))
            .setContentText(context.getString(R.string.update_ready_notification_text, versionName))
            .setContentIntent(openMain(context, EXTRA_SHOW_UPDATE_READY, 23))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID_READY, notification)
    }

    fun cancelReadyToInstall(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(ALERT_ID_READY)
    }

    /** After the update was installed: a tap opens the new version. */
    fun updated(context: Context, versionName: String) {
        ensureChannels(context)
        val open = PendingIntent.getActivity(
            context, 24,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_done_title, versionName))
            .setContentText(context.getString(R.string.update_done_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID_READY, notification)
    }

    /** The install screen is waiting but the app is not on show: a tap on this opens it. */
    fun ready(context: Context, confirm: Intent) {
        ensureChannels(context)
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(context, 21, confirm, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_ready_title))
            .setContentText(context.getString(R.string.update_ready_message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
    }

    fun failed(context: Context, text: String) {
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.update_failed_title))
            .setContentText(text.ifBlank { context.getString(R.string.update_failed_message) })
            .setContentIntent(openSettings(context))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
    }
}
