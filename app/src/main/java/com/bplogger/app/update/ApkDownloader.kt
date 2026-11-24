package com.bplogger.app.update

import android.content.Context
import android.util.Log
import com.bplogger.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** The downloaded file did not pass the package / versionCode / signature check. */
class UpdateVerifyException(message: String) : IOException(message)

/**
 * Downloads the release APK into the app's own external Downloads folder (served by the FileProvider).
 * The file is kept by versionCode: a finished, verified one is reused, an interrupted `.part` is resumed.
 * Redirects are followed by hand so every hop is checked against the trusted hosts.
 */
class ApkDownloader(private val context: Context) {

    /** [onProgress] gets (bytes done, total bytes or 0 when unknown). Cancelling the coroutine keeps the `.part`. */
    suspend fun download(info: VersionInfo, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        if (!isAllowedApkUrl(info.apkUrl)) throw IllegalArgumentException("Refusing apkUrl: ${info.apkUrl}")
        val target = UpdateFiles.apkFile(context, info.versionCode)
        val part = UpdateFiles.partFile(context, info.versionCode)
        target.parentFile?.mkdirs()
        // Files of other versions go; this version's finished file or .part stays.
        UpdateFiles.cleanApks(context, keepCode = info.versionCode)
        UpdateFiles.verifiedApk(context, info.versionCode)?.let {
            Log.i(TAG, "Update ${info.versionCode} is already on disk; not downloading again")
            return@withContext it
        }

        var restarted = false
        while (true) {
            val startAt = if (part.exists()) part.length() else 0L
            val conn = open(info.apkUrl, startAt)
            val again = try {
                val code = conn.responseCode
                Log.i(TAG, "APK request from byte $startAt answered HTTP $code")
                val plan = UpdateLogic.resumePlan(startAt, code)
                if (plan == ResumePlan.RESTART_ONCE) {
                    part.delete()
                    if (restarted) throw IOException("HTTP $code")
                    restarted = true
                    true
                } else {
                    if (code !in 200..299) throw IOException("HTTP $code")
                    val append = plan == ResumePlan.APPEND
                    val offset = if (append) startAt else 0L
                    val length = conn.contentLengthLong
                    val total = if (length > 0) offset + length else 0L
                    conn.inputStream.use { input ->
                        FileOutputStream(part, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = offset
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                done += read
                                onProgress(done, total)
                            }
                            onProgress(done, total)
                            if (total > 0 && done != total) throw IOException("Incomplete download ($done of $total bytes)")
                        }
                    }
                    false
                }
            } finally {
                conn.disconnect()
            }
            if (!again) break
        }
        if (!part.renameTo(target)) throw IOException("Could not save the update")
        UpdateFiles.verifiedApk(context, info.versionCode)
            ?: throw UpdateVerifyException(context.getString(R.string.update_verify_failed_message))
    }

    /** Opens [start], following up to 5 redirects; every hop must be a trusted URL. */
    private fun open(start: String, startAt: Long): HttpURLConnection {
        var url = start
        repeat(6) {
            if (!isAllowedApkUrl(url)) throw IOException("Refusing to download from $url")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (startAt > 0) conn.setRequestProperty("Range", "bytes=$startAt-")
            val code = conn.responseCode
            if (code in 300..399) {
                val next = conn.getHeaderField("Location")
                conn.disconnect()
                if (next.isNullOrBlank()) throw IOException("Redirect without Location")
                url = URL(URL(url), next).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects")
    }

    private companion object {
        const val TAG = "ApkDownloader"
    }
}
