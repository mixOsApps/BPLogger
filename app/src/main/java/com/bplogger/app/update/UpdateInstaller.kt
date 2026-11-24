package com.bplogger.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File

/** Hands the downloaded APK to the system installer. Only ever started by the owner's tap. */
object UpdateInstaller {
    private const val TAG = "UpdateInstaller"
    private const val INSTALL_TIMEOUT_MS = 20_000L

    /**
     * The Install tap (Ready dialog, Install-failed Retry, Profile card): shows "Installing update…"
     * and hands the verified APK to the system installer. The receiver closes the dialog when the
     * installer answers; after 20 s with no answer it closes anyway.
     */
    fun beginInstall(context: Context) {
        val app = context.applicationContext
        UpdateState.setInstalling(true)
        UpdateState.setInstallError(false)
        Handler(Looper.getMainLooper()).postDelayed({ UpdateState.setInstalling(false) }, INSTALL_TIMEOUT_MS)
        Thread {
            if (!installDownloaded(app)) {
                UpdateState.setInstalling(false)
                UpdateState.setReadyPromptShown(true)
                UpdateState.setInstallError(true)
            }
        }.start()
    }

    /** False if there is no verified download to install. Called only from [beginInstall]. */
    private fun installDownloaded(context: Context): Boolean {
        val info = UpdateState.state.value.info?.takeIf { UpdateState.state.value.phase == UpdatePhase.READY }
            ?: UpdateFiles.readyInfo(context) ?: return false
        val apk = UpdateFiles.verifiedApk(context, info.versionCode) ?: return false
        if (commitInstallSession(context, apk)) return true
        return installViaIntent(context, apk)
    }

    /**
     * A PackageInstaller session declared as a store install: an ACTION_VIEW install is recorded as
     * a local file, which can turn on "restricted settings" for the app after the update.
     */
    private fun commitInstallSession(context: Context, apk: File): Boolean {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        var session: PackageInstaller.Session? = null
        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            params.setSize(apk.length())
            sessionId = installer.createSession(params)
            session = installer.openSession(sessionId)
            apk.inputStream().use { input ->
                session.openWrite("app-update.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val status = Intent(context, UpdateInstallReceiver::class.java)
                .setAction(UpdateInstallReceiver.ACTION)
                .setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, status, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pending.intentSender)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Install session failed before commit, falling back to ACTION_VIEW", e)
            if (sessionId != -1) {
                try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) {
                }
            }
            false
        } finally {
            try {
                session?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun installViaIntent(context: Context, apk: File): Boolean = try {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        true
    } catch (e: Exception) {
        Log.e(TAG, "Could not open the installer", e)
        false
    }
}
