package com.bplogger.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE bp_records ADD COLUMN weight REAL DEFAULT NULL")
        db.execSQL("ALTER TABLE bp_records ADD COLUMN spO2 INTEGER DEFAULT NULL")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS medications (
                id TEXT NOT NULL PRIMARY KEY,
                name TEXT NOT NULL,
                dosage TEXT NOT NULL,
                frequency TEXT NOT NULL,
                startDate INTEGER NOT NULL,
                endDate INTEGER,
                notes TEXT NOT NULL DEFAULT '',
                isActive INTEGER NOT NULL DEFAULT 1
            )"""
        )
    }
}

/** The one place the schema version lives: @Database, the backup config and the integrity callback use it. */
const val DB_VERSION = 3

/** File name of the live database in `databases/`. */
const val DB_NAME = "bp-database"

@Database(
    entities = [BpRecord::class, Medication::class],
    version = DB_VERSION,
    exportSchema = true
)
abstract class BpDatabase : RoomDatabase() {
    abstract fun bpDao(): BpDao
    abstract fun medicationDao(): MedicationDao
}

/**
 * The one Room builder. [forApp] = the live database (downgrade fallback + integrity callback);
 * otherwise a strict copy used to check a backup file: same migrations, but no downgrade fallback,
 * so a file Room cannot open fails loudly instead of being wiped.
 * Never add fallbackToDestructiveMigration().
 */
fun buildBpDatabase(context: Context, name: String, forApp: Boolean): BpDatabase {
    val builder = Room.databaseBuilder(context.applicationContext, BpDatabase::class.java, name)
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
    if (forApp) {
        builder.fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
            .addCallback(IntegrityCallback(DB_VERSION))
    }
    return builder.build()
}
