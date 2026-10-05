package com.bplogger.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.annotation.RequiresApi
import android.provider.MediaStore
import android.util.Log
import java.io.File

/**
 * Writes database backups into the user-visible Downloads/BPLogger_Backups folder.
 *
 * On Android 10+ scoped storage forbids writing there with plain [File] APIs, so this goes
 * through MediaStore instead. The previous implementation used
 * `Environment.getExternalStoragePublicDirectory(...)` on exactly those versions, which meant
 * every backup silently failed on Android 10 and newer.
 */
object BackupStore {

    private const val TAG = "BackupStore"
    private const val FOLDER = "BPLogger_Backups"
    private val RELATIVE_PATH = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER
    private const val MIME_TYPE = "application/octet-stream"

    /** Copies the app database to Downloads/BPLogger_Backups. Returns the file name written. */
    fun writeDatabaseBackup(context: Context, fileName: String): String {
        val dbFile = context.getDatabasePath(DB_NAME)
        require(dbFile.exists()) { "Database file not found" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, MIME_TYPE)
                put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_PATH)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create backup entry in Downloads")
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    dbFile.inputStream().use { input -> input.copyTo(output) }
                } ?: error("Could not open backup file for writing")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
            if (!dir.exists() && !dir.mkdirs()) error("Could not create $FOLDER in Downloads")
            val target = File(dir, fileName)
            dbFile.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        return fileName
    }

    /** Keeps the [maxBackups] most recent files matching [namePrefix], deleting the rest. */
    fun pruneOldBackups(context: Context, namePrefix: String, maxBackups: Int) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                pruneViaMediaStore(context, namePrefix, maxBackups)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
                dir.listFiles { f -> f.name.startsWith(namePrefix) && f.name.endsWith(".db") }
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(maxBackups)
                    ?.forEach { it.delete() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not prune old backups", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun pruneViaMediaStore(context: Context, namePrefix: String, maxBackups: Int) {
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND " +
                "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$FOLDER%", "$namePrefix%")
        val order = "${MediaStore.Downloads.DATE_ADDED} DESC"

        resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, order)
            ?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val stale = mutableListOf<Uri>()
                var index = 0
                while (cursor.moveToNext()) {
                    if (index >= maxBackups) {
                        stale += android.content.ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            cursor.getLong(idColumn)
                        )
                    }
                    index++
                }
                stale.forEach { resolver.delete(it, null, null) }
            }
    }

    const val DB_NAME = "bp-database"
}
