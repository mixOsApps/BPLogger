package com.bplogger.app

import android.app.Application
import androidx.work.Configuration
import com.bplogger.app.data.backup.BackupKind
import com.bplogger.app.data.backup.BackupManager
import com.bplogger.app.data.backup.BackupNotice
import com.bplogger.app.data.backup.BackupNotices
import com.bplogger.app.data.backup.BackupScheduler
import com.bplogger.app.data.backup.RecoveryResult
import com.bplogger.app.data.db.BpDatabase
import com.bplogger.app.data.db.DB_NAME
import com.bplogger.app.data.db.buildBpDatabase
import com.bplogger.app.data.repository.BpRepository
import com.bplogger.app.data.repository.MedicationRepository
import com.bplogger.app.data.repository.SettingsRepository
import com.bplogger.app.ui.settings.BackupCoordinator
import com.bplogger.app.worker.BpAlertWorker
import com.bplogger.app.worker.BpReminderWorker
import com.bplogger.app.worker.BpSummaryWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BpLoggerApplication : Application(), Configuration.Provider {

    lateinit var bpRepository: BpRepository
    lateinit var medicationRepository: MedicationRepository
    lateinit var settingsRepository: SettingsRepository
    lateinit var database: BpDatabase
    lateinit var backupManager: BackupManager
    lateinit var backupNotices: BackupNotices
    lateinit var backupCoordinator: BackupCoordinator

    /** Work that must outlive any screen (backup, restore). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()

        backupManager = BackupManager(this)
        backupNotices = BackupNotices(this)

        // Before the first Room open: SQLite would delete a corrupt file the moment Room opens it.
        when (val recovery = backupManager.recoverIfCorrupt()) {
            RecoveryResult.Healthy -> {}
            is RecoveryResult.Recovered -> backupNotices.save(BackupNotice.Recovered(recovery.backupName))
            is RecoveryResult.NoBackup -> backupNotices.save(BackupNotice.RecoveryNoBackup(recovery.keptAs))
        }

        database = buildBpDatabase(applicationContext, DB_NAME, forApp = true)
        backupCoordinator = BackupCoordinator(this, backupManager, { database }, appScope, backupNotices)

        bpRepository = BpRepository(database.bpDao())
        medicationRepository = MedicationRepository(database.medicationDao())
        settingsRepository = SettingsRepository(applicationContext)

        // Create notification channels early so the system knows about them
        BpReminderWorker.createNotificationChannel(this)
        BpSummaryWorker.createNotificationChannel(this)
        
        // Schedule automatic database backups
        BackupScheduler.scheduleAutoBackup(this)
        // First good backup soon after the update: when this install owns no Auto backup yet.
        appScope.launch(Dispatchers.IO) {
            if (backupManager.list(BackupKind.AUTO).isEmpty()) BackupScheduler.runFirstBackup(this@BpLoggerApplication)
        }

        // Periodic high-reading check (previously scheduled from an unused Application class,
        // so it never actually ran).
        BpAlertWorker.schedule(this, intervalHours = 6)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
