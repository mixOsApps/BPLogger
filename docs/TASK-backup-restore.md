# Task Prompt: BPLogger backups are always complete, and Restore can't damage the readings

> Written by Opus on 2026-12-23. Opus audits the result.
> Starting point: worktree `C:\Users\MixZen\.deps-upgrade\BPLogger\fix`, branch `deps/2026-12-23` at `6732584` **plus the uncommitted, already audited dependency changes** (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `docs/DEPS-UPGRADE-2026-12-23.md`). Work in that worktree, on top of them. Don't touch those three files (they are committed separately) and don't edit the project folder `AndroidStudioProjects\BPLogger`.

## What's wrong, and why
Found by the upgrade drills; the same on 2.2.0, which is on the owner's phone with real health data.

1. **"Backup" writes incomplete files.** `SettingsViewModel.backupToDownloads` → `BackupStore.writeDatabaseBackup` copies only `bp-database`. Room runs in WAL mode, so new rows sit in `bp-database-wal`. On the emulator the live main file was 4,096 bytes with a 120 KB WAL: the "backup" was a 4 KB file with no tables, reported as saved.
2. **The daily backup has the same hole.** `AutoBackupWorker.checkpointWal` opens a second SQLite helper with a hard-coded `DB_VERSION = 3`, closes the PRAGMA cursor without reading it (Android runs a query only when the cursor is read), ignores the busy result, and swallows every exception. The worker also produced a 4 KB file without tables.
3. **"Restore" overwrites the open database with any file.** `SettingsViewModel.importBackup` streams the picked file over `bp-database` while Room has it open: no check, no confirmation, no safety copy, the old `-wal`/`-shm` stay (SQLite can replay them into the new file), no restart, and it always says "Restore complete".
4. **No recovery** from a corrupt database, only a log line; **2 daily backups** kept instead of 7.
5. **Android's cloud backup** (`res/xml/backup_rules.xml`, `data_extraction_rules.xml`) includes `bp-database` but not `bp-database-wal`.

## The target
- A backup file is written only after it is proven complete: same number of readings and medications as the live database. Otherwise the app says the backup failed.
- Restore checks the file, tells the owner what is in it, asks, keeps a safety copy, swaps, restarts, and says what happened. A wrong, damaged, empty or newer file changes nothing.
- A corrupt database is set aside (never deleted) and the newest valid backup comes back by itself, with a notice.
- 7 daily backups. Files made by older versions are never deleted.

Follow `~/.claude/skills/android-data-protection/` (SKILL.md, `reference/`): copy its files, with the changes in Part A. Keep the folder `Download/BPLogger_Backups`, `MIGRATION_1_2`, `MIGRATION_2_3`, schema version 3 and `fallbackToDestructiveMigrationOnDowngrade`.

## Read first
- `CLAUDE.md`; the skill's `SKILL.md`, `reference/BackupManager.kt`, `reference/wiring.md`.
- `BpLoggerApplication.kt`, `data/db/BpDatabase.kt`, everything in `data/backup/`, `ui/settings/SettingsViewModel.kt` lines 34-190, `ui/settings/SettingsScreen.kt` lines 498-585, `ViewModelFactory.kt`, `MainActivity.kt`.
- `app/src/androidTest/.../MigrationTest.kt` (how instrumented tests run here).

Where this prompt and the code disagree, **ask rather than guess**.

---

## Part A: the backup manager
Replace `data/backup/BackupManager.kt` (an unused JSON exporter; confirm nothing calls it), `BackupStore.kt`, `AutoBackupWorker.kt` and `BackupScheduler.kt` with the skill's versions. Config: `dbName = "bp-database"`, `folder = "BPLogger_Backups"`, `prefix = "BPLogger"`, 7 auto / 5 manual / 2 safety, `schemaVersion = DB_VERSION`. `DB_VERSION = 3` becomes one constant in `BpDatabase.kt`, used by `@Database`, the config and the integrity callback.

Differ from the reference in these points:
1. **Prove the copy.** Through Room's own connection: `PRAGMA wal_checkpoint(TRUNCATE)`, reading the result, retried as in the reference. Then begin a transaction (it blocks other writers), check that `bp-database-wal` is missing or 0 bytes (if not: end it and retry), copy the main file to a staged file in `cacheDir`, count `bp_records` and `medications`, end the transaction. Don't suspend or switch threads inside the transaction. Validate the staged file and compare its two counts with the live ones. Only then write it to Downloads. If this can't be reached after the retries, **fail** with a clear message; never write a file that "may trail the last write". Drop the `FULL` fallback.
2. **Empty database** (no readings and no medications): AUTO skips with a log line and counts as success; MANUAL returns "nothing to back up"; SAFETY is skipped and must not block a restore on a new phone.
3. **Return what was saved** (file name, readings, medications).
4. **Never let SQLite delete a corrupt file.** The reference's 3-argument `SQLiteDatabase.openDatabase` uses Android's default error handler, which deletes the file on corruption, so there is nothing left to set aside. Pass a no-op `DatabaseErrorHandler { }` to every direct open (triggerpoint's `KEEP_FILE` does this).
5. **Validation:** `bp_records` is always required; `medications` only when the file's `user_version` is 3 or more (schema 1 and 2 have no such table, and their backups must stay restorable). Refuse version 0, versions above `DB_VERSION`, and a file with no readings and no medications. After those checks, open a copy of the staged file with Room under a temporary name (`restore_check.db`, same migrations, **no** downgrade fallback) and read the counts and the newest reading's date through it: this catches a file with the right names but a wrong schema, which would crash the app after the swap. Delete the temporary files, `-wal`/`-shm` included, on every path.
6. **Atomic swap.** Write the new file as `bp-database.restoring` next to the database and sync it; only then delete `-wal`/`-shm` and rename it over `bp-database`. At startup delete a leftover `.restoring` file. If `renameTo` returns false, that is a failure.
7. Only one of backup, restore and recovery may run at a time (a `Mutex`).
8. Files from older versions (`BPLogger_Backup_*`, `BPLogger_AutoBackup_*`) are never pruned. Recovery may use one if it validates. The new names `BPLogger_Auto_*`, `BPLogger_Manual_*` and `BPLogger_Safety_*` must not match the old ones when pruning.

## Part B: wiring
1. `BpLoggerApplication`: `recoverIfCorrupt()` before the first `Room.databaseBuilder`; expose `database` and `backupManager`; replace `IntegrityCheckCallback` with the reference `IntegrityCallback`. Put the Room builder in one function that Part A.5 also uses.
2. Keep the unique work name `auto_backup_work` and the `KEEP` policy, so the phone's existing daily schedule goes on. WorkManager stores the worker's class name: keep `com.bplogger.app.data.backup.AutoBackupWorker` as it is.
3. **First good backup soon after the update:** when this install owns no `BPLogger_Auto_*` file yet, enqueue one backup right away (unique one-time work, `KEEP`), off the main thread.
4. Cloud backup rules: also include `bp-database-wal` in both XML files (all three sections). Not `-shm`.

## Part C: Settings
1. **Backup:** on success show the file name and "N readings, M medications". On failure show the reason.
2. **Restore:** pick a file → check it (progress shown) → an `AlertDialog`: what the file holds (N readings, M medications, newest reading's date), what the app holds now, that this **replaces** the current data, and that a safety copy is saved first. Buttons "Replace" / "Cancel". Cancel changes nothing.
3. After "Replace": safety backup → close Room → swap → restart the process (`wiring.md`). Once Room is closed, restart on failure as well. Save the outcome before the restart and show it once afterwards ("Restored N readings and M medications" or "Restore failed: ... Your data was not changed.").
4. After a corruption recovery show one notice: which backup was used, and that newer readings may be missing. If there was no valid backup, say that and say the damaged file was kept.
5. Run backup and restore in a scope that survives leaving the screen and rotation; the buttons are disabled meanwhile.
6. All texts in `strings.xml` (plurals for the counts), same wording style as the existing ones. No other visual change.

---

## Verification
- `./gradlew assembleDebug testDebugUnitTest assembleRelease` in the worktree (`-Xmx2g --no-parallel` if memory is short). Test totals before: 46 unit tests, 5 `MigrationTest`.
- **New instrumented tests** (`BackupManagerTest`, own database name and own folder, e.g. `BPLogger_TestBackups`, cleaned up afterwards), run with `am instrument` like `MigrationTest`. **Never `connectedAndroidTest`.** At least: rows still in the WAL are in the backup; a backup taken while another thread keeps inserting is valid and its counts match the counts it returned; the 8th auto backup prunes exactly one and leaves an old-style `BPLogger_AutoBackup_*` file; every refused file from A.5 leaves the database unchanged; schema 1 and 2 files restore; a corrupt database is set aside, still exists, and is recovered.
- **Emulator:** Pixel_9 (`emulator-5554`) only, and only after the auditor says it is free. Never touch `emulator-5556`, the phone or the watch. Set `wm size 1080x2340`, `wm density 480`, `font_scale 0.8`, 3-button nav; put back what you change.
- **Drills on the minified release build** (`com.bplogger.app`, debug-key signed as in the upgrade drills; clear `logcat -b crash` first):
  1. Install master 2.2.0, add 6 readings (one with a note) and 2 medications, then `install -r --user 0` the new build → everything is still there, and one `BPLogger_Auto_*` file appears by itself. Pull it and count with `sqlite3`: 6 and 2.
  2. Add a reading and tap Backup at once → the message says 7 and 2; the pulled file has 7 and 2.
  3. Add an 8th reading, restore the file from drill 2 → the dialog shows 7 against 8; Cancel changes nothing; Replace restarts the app, shows 7 readings and the message; a `BPLogger_Safety_*` file holds 8.
  4. Restore that Safety file → 8 readings again.
  5. Restore a photo, a 4 KB empty backup made by master, and a truncated backup → a clear refusal each time, 8 readings still there.
  6. Uninstall, install fresh, restore the newest file through the picker → the data is back (the empty app takes no safety copy and is not blocked).
  7. Corruption: stop the app, write garbage into `databases/bp-database` (adb is root on this emulator), start → data back, notice shown once, `bp-database.corrupt-*` exists.
  8. The same with no backup files owned by the app → starts empty, says so, the damaged file is kept.
  9. Rotate during the check and with the dialog open → no crash, nothing restored twice.
  10. Dialog and messages readable in light and dark (one screenshot each, or `layout_check` text findings).
  11. Widget, reminder setting and adding a reading still work after a restore; the crash log is empty.

## Non-negotiable constraints
- No schema change, no new dependency, no version bump, no commit, no push, no release.
- Never add `fallbackToDestructiveMigration()`. Never uninstall or clear anything on the phone or watch.
- Don't change the Google Sheet sync or restore, the CSV/PDF exports or the updater.
- Keep the R8 build working: `AutoBackupWorker` must survive minification (the existing worker rule covers it; check).
- Fix the class of the bug: grep for any other direct access to the database file and list it in the report.

## Docs
- `CLAUDE.md`: replace the "Backups:" fact with what is true now (manager, names, counts, Restore, recovery). Leave the version line; it changes with the bump.
- Nothing else; the auditor updates `TODO.md` and `DATA_PROTECTION_AUDIT.md`.

## Report back with
1. A short summary per part (A, B, C).
2. The files changed.
3. Test totals, and each drill: passed, failed or not run, and why.
4. Deviations from this prompt, with the reason.
5. Anything you were unsure about, or saw but left alone.

---

Hand-off line for the Sonnet session:
`Implement docs/TASK-backup-restore.md. Read everything it lists under "Read first" before changing any code. Don't commit or deploy. When you're done, report back as the task describes. Time matters here: do not spend time that can be avoided, and the earlier a correct result is obtained, the better.`

Effort: `high` (real data).
