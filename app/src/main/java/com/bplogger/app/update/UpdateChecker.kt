package com.bplogger.app.update

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import com.bplogger.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads `version.json` from the public releases repo (no token, no private repo). Its few
 * settings live in the same small prefs file as the downloaded-update record.
 */
class UpdateChecker(private val context: Context) {
    companion object {
        private const val REAL_VERSION_URL = "https://raw.githubusercontent.com/mixOsApps/bplogger-releases/main/version.json"

        // Only a build made with -PupdateTestFeed (the update drills) has this set; published builds use the real feed.
        val VERSION_URL: String = BuildConfig.UPDATE_FEED_URL.ifEmpty { REAL_VERSION_URL }
        const val CHECK_INTERVAL_MS = 10 * 60 * 1000L
        private const val PREFS = "AppUpdatePrefs"
        private const val LAST_CHECK = "lastCheck"
        private const val AUTO_CHECK = "autoCheck"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun installedVersionCode(): Long = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    } catch (e: Exception) {
        0L
    }

    @Suppress("DEPRECATION")
    fun installedVersionName(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    /** "Check for updates when the app opens" switch; on by default. */
    private val _autoCheckEnabled = MutableStateFlow(prefs.getBoolean(AUTO_CHECK, true))
    val autoCheckEnabled: StateFlow<Boolean> = _autoCheckEnabled

    fun setAutoCheck(enabled: Boolean) {
        prefs.edit().putBoolean(AUTO_CHECK, enabled).apply()
        _autoCheckEnabled.value = enabled
    }

    fun shouldAutoCheck(): Boolean = System.currentTimeMillis() - prefs.getLong(LAST_CHECK, 0L) > CHECK_INTERVAL_MS

    /** The parsed file, or null when offline, on an HTTP error, or when the file is unreadable. */
    suspend fun fetch(): VersionInfo? = withContext(Dispatchers.IO) {
        try {
            val conn = URL(VERSION_URL).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Cache-Control", "no-cache")
            try {
                if (conn.responseCode !in 200..299) return@withContext null
                parseVersionInfo(conn.inputStream.bufferedReader().use { it.readText() })
            } finally {
                conn.disconnect()
            }?.also { prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply() }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }
}
