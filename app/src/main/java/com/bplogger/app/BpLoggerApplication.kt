package com.bplogger.app

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.Configuration
import com.bplogger.app.data.db.BpDatabase
import com.bplogger.app.data.db.MIGRATION_1_2
import com.bplogger.app.data.db.MIGRATION_2_3
import com.bplogger.app.data.repository.BpRepository
import com.bplogger.app.data.repository.MedicationRepository
import com.bplogger.app.data.repository.SettingsRepository
import com.bplogger.app.worker.BpAlertWorker
import com.bplogger.app.worker.BpReminderWorker
import com.bplogger.app.worker.BpSummaryWorker
import com.bplogger.app.data.backup.BackupScheduler

class BpLoggerApplication : Application(), Configuration.Provider {

    lateinit var bpRepository: BpRepository
    lateinit var medicationRepository: MedicationRepository
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate() {
        super.onCreate()

        val database = Room.databaseBuilder(
            applicationContext,
            BpDatabase::class.java, "bp-database"
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .addCallback(IntegrityCheckCallback())
            .build()

        bpRepository = BpRepository(database.bpDao())
        medicationRepository = MedicationRepository(database.medicationDao())
        settingsRepository = SettingsRepository(applicationContext)

        // Create notification channels early so the system knows about them
        BpReminderWorker.createNotificationChannel(this)
        BpSummaryWorker.createNotificationChannel(this)
        
        // Schedule automatic database backups
        BackupScheduler.scheduleAutoBackup(this)

        // Periodic high-reading check (previously scheduled from an unused Application class,
        // so it never actually ran).
        BpAlertWorker.schedule(this, intervalHours = 6)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}

private class IntegrityCheckCallback : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        try {
            val cursor = db.query("PRAGMA integrity_check")
            if (cursor.moveToFirst()) {
                val result = cursor.getString(0)
                if (result != "ok") {
                    android.util.Log.e("BpDatabase", "Database integrity check failed: $result")
                }
            }
            cursor.close()
        } catch (e: Exception) {
            android.util.Log.e("BpDatabase", "Integrity check error", e)
        }
    }
}