# Task Prompt: BPLogger gets the in-app updater (update flow v2)

> Written by Opus on 2026-11-24. Opus audits the result.
> Starting point: commit `ee68600` (Version 2.1.0). Clean tree.

## The task
BPLogger has no in-app updater. The owner dropped it when Google Play was the plan, and has since decided against Play. Add it: everything in `../TStoMP4Converter/docs/NEW-updater-v2.md`, which builds on `../TStoMP4Converter/docs/PORT-update-flow-v2.md` (behaviour, checklist A–G, traps, drills, report).

## Read first
- `CLAUDE.md` (this project), both shared docs above, and the Compose reference `../Serio/app/src/main/java/com/example/serio/core/update/` + `../Serio/app/src/main/java/com/example/serio/presentation/update/UpdateDialogs.kt`.
- `app/src/main/java/com/bplogger/app/ui/settings/SettingsScreen.kt`, `SettingsViewModel.kt`; `MainActivity.kt`; the DI / Application class; `AndroidManifest.xml`; `app/build.gradle.kts`.

## This app's facts
- **Compose**, a single activity. Host the update dialogs once at the root, shown only while `visibleScreens > 0` (an observable flow: a stopped activity keeps its Compose tree). The "Updates" section goes on `SettingsScreen`.
- **Feed:** `mixOsApps/bplogger-releases` (it exists, 2.1.0 (15)).
- **Releases are RELEASE-signed** (`assembleRelease`; the debug build is a different app, `com.bplogger.app.debug`). The signature check compares against the installed app, so this works as it is. For the drills use the debug variant for both the base and the code-99 APK (same `.debug` package, same debug key). Never sign anything with the release key and never read its passwords.
- **Real health readings live only on the phone (and the watch):** never touch `RFCWB1NXPJP` or `RFGL70WN8PB`. Nothing here touches the database. Never add `fallbackToDestructiveMigration`. Room data protection stays as it is.
- Strings: `values/strings.xml` (no language folders).
- `CLAUDE.md`: add an "In-app updater" line.

## Emulator
Two emulators can run side by side. Use your own: `mcp__workflows__android_emulator_ready` with `avd: "Pixel_9"` (the auditor may give you another AVD), and pass its serial (`-s emulator-NNNN`) to every adb command. Port 8776 for the test feed. Stop your emulator at the end (`stop: true` with the same `avd`).

Hand-off line: `Implement docs/TASK-in-app-updater.md. Read everything it lists under "Read first" before changing any code. Don't commit or deploy.`
