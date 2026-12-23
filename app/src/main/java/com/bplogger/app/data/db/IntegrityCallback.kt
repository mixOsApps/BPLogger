package com.bplogger.app.data.db

import android.util.Log
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.bplogger.app.BuildConfig

/**
 * Detection on every open: quick_check shows damage in the log the first time, and the schema
 * version must equal [DB_VERSION] (a debug build fails loudly on drift; release only logs).
 */
class IntegrityCallback(private val expectedSchemaVersion: Int) : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        runCatching {
            db.query("PRAGMA quick_check(1)").use { c ->
                val result = if (c.moveToFirst()) c.getString(0) else "no result"
                if (result != "ok") Log.e(TAG, "Integrity check failed: $result")
            }
        }.onFailure { Log.e(TAG, "Integrity check error", it) }

        if (db.version != expectedSchemaVersion) {
            val message = "Schema version $expectedSchemaVersion expected but the database is at ${db.version}"
            if (BuildConfig.DEBUG) error(message) else Log.e(TAG, message)
        }
    }

    private companion object {
        const val TAG = "IntegrityCallback"
    }
}
