package com.bplogger.app.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The downloaded update on disk: named by versionCode (with a `.part` beside it while downloading),
 * verified before use, and remembered in preferences so a finished download survives app restarts
 * and is never fetched twice. Everything here is plain file / prefs work; call it off the main thread.
 */
object UpdateFiles {
    private const val TAG = "UpdateFiles"
    private const val PREFS = "AppUpdatePrefs"
    private const val KEY_READY_CODE = "readyCode"
    private const val KEY_READY_NAME = "readyName"
    private const val KEY_READY_NOTES = "readyNotes"
    private const val KEY_READY_FORCE = "readyForce"
    private const val KEY_JUST_UPDATED = "justUpdatedName"

    fun installedVersionCode(context: Context): Int = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
    } catch (e: Exception) {
        0
    }

    private fun apkDir(context: Context): File =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir

    fun apkFile(context: Context, versionCode: Int): File = File(apkDir(context), "app-update-$versionCode.apk")

    fun partFile(context: Context, versionCode: Int): File = File(apkDir(context), "app-update-$versionCode.apk.part")

    /** Deletes every downloaded update (and half-finished one) except those of [keepCode]. */
    fun cleanApks(context: Context, keepCode: Int?) {
        val keep = keepCode?.let { setOf(apkFile(context, it).name, partFile(context, it).name) }.orEmpty()
        apkDir(context).listFiles()?.forEach { file ->
            if (file.name.startsWith("app-update-") && file.name !in keep) file.delete()
        }
    }

    /**
     * Start-up tidy when no verified update is waiting: every finished APK goes (none is ready), and
     * so does any `.part` of a version that is already installed. A newer version's `.part` stays,
     * so a cancelled download can still be resumed after the app was reopened.
     */
    private fun cleanStale(context: Context, installedCode: Int) {
        apkDir(context).listFiles()?.forEach { file ->
            val name = file.name
            if (!name.startsWith("app-update-")) return@forEach
            val code = name.removePrefix("app-update-").substringBefore(".apk").toIntOrNull()
            val isPart = name.endsWith(".part")
            if (!isPart || code == null || code <= installedCode) file.delete()
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun saveReady(context: Context, info: VersionInfo) {
        prefs(context).edit()
            .putInt(KEY_READY_CODE, info.versionCode)
            .putString(KEY_READY_NAME, info.versionName)
            .putString(KEY_READY_NOTES, info.releaseNotes)
            .putBoolean(KEY_READY_FORCE, info.forceUpdate)
            .apply()
    }

    fun clearReady(context: Context) {
        prefs(context).edit().remove(KEY_READY_CODE).remove(KEY_READY_NAME).remove(KEY_READY_NOTES).remove(KEY_READY_FORCE).apply()
    }

    /** The saved "ready" record (it has no download address), or null. */
    fun readyInfo(context: Context): VersionInfo? {
        val p = prefs(context)
        val code = p.getInt(KEY_READY_CODE, 0)
        if (code <= 0) return null
        return VersionInfo(
            versionCode = code,
            versionName = p.getString(KEY_READY_NAME, "").orEmpty(),
            apkUrl = "",
            releaseNotes = p.getString(KEY_READY_NOTES, "").orEmpty(),
            forceUpdate = p.getBoolean(KEY_READY_FORCE, false),
        )
    }

    fun justUpdatedName(context: Context): String? = prefs(context).getString(KEY_JUST_UPDATED, null)

    fun setJustUpdatedName(context: Context, name: String?) {
        prefs(context).edit().apply { if (name == null) remove(KEY_JUST_UPDATED) else putString(KEY_JUST_UPDATED, name) }.apply()
    }

    /** Signing certificates of the installed app ([path] null) or of the APK at [path]; null if unreadable. */
    private fun signers(context: Context, path: String?): Set<List<Byte>>? = try {
        val pm = context.packageManager
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        @Suppress("DEPRECATION")
        val flags = if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = if (path == null) pm.getPackageInfo(context.packageName, flags) else pm.getPackageArchiveInfo(path, flags)
        @Suppress("DEPRECATION")
        val sigs = if (modern) info?.signingInfo?.apkContentsSigners else info?.signatures
        sigs?.map { it.toByteArray().toList() }?.toSet()
    } catch (e: Exception) {
        null
    }

    /**
     * The finished APK for [versionCode] if it is complete and really is this app's next version
     * (same package, that version code, same signing certificate). Anything else is deleted.
     */
    fun verifiedApk(context: Context, versionCode: Int): File? {
        val file = apkFile(context, versionCode)
        if (!file.exists()) return null
        val ok = try {
            val info = if (file.length() > 0) context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) else null
            val code = info?.let { PackageInfoCompat.getLongVersionCode(it) }
            val ours = signers(context, null)
            info?.packageName == context.packageName && code == versionCode.toLong() &&
                ours != null && ours == signers(context, file.absolutePath)
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            Log.w(TAG, "Downloaded update $versionCode failed verification; deleting it")
            file.delete()
            return null
        }
        return file
    }

    /** The saved ready record, only while its verified APK is still on disk. */
    fun verifiedReady(context: Context): VersionInfo? =
        readyInfo(context)?.takeIf { verifiedApk(context, it.versionCode) != null }

    /**
     * On app start: if a verified APK newer than the installed version is on disk, the update is
     * READY (no network, no download). Otherwise leftovers are removed. Skipped while anything is in progress.
     */
    suspend fun restoreReadyState(context: Context) {
        val app = context.applicationContext
        if (UpdateState.state.value.phase != UpdatePhase.IDLE) return
        val installed = installedVersionCode(app)
        val restored = withContext(Dispatchers.IO) {
            val ready = readyInfo(app)
            if (ready != null && ready.versionCode > installed && verifiedApk(app, ready.versionCode) != null) {
                cleanApks(app, keepCode = ready.versionCode)
                ready
            } else {
                clearReady(app)
                cleanStale(app, installed)
                null
            }
        }
        if (restored != null && UpdateState.state.value.phase == UpdatePhase.IDLE) UpdateState.ready(restored)
    }
}
