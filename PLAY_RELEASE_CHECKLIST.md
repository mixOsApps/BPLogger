# BPLogger — Google Play readiness

Status as of the dependency/Gradle upgrade audit. Version in tree: **2.0.2 (versionCode 15)**,
`minSdk 26`, `targetSdk 37`, AGP 9.4.1 / Gradle 9.7.1 / Kotlin 2.4.20.

**Verdict: the code-side blocker is cleared.** The in-app APK self-updater is gone. What remains
is paperwork: restricted-permission declarations, the Data safety form and the store listing.

---

## Done (fixed during the audit)

| Area | What was wrong | Fix |
|---|---|---|
| Build | `play-services-auth 22.0.0` removed `GoogleSignIn`/`GoogleSignInClient` — project did not compile | Pinned to `21.6.0`, the last release that ships them |
| Build | Vico 3 folded the `core` artifact into `compose` and moved the axis factories | Migrated `TrendsScreen.kt` imports + `fill()` → `Fill()`, `lineSeries` → `lineModel` |
| **Signing** | The upgrade dropped `signingConfig = …` from the release build type — **release output was unsigned** | Re-wired, and guarded so clones without the keystore can still build debug/lint |
| Build | Root `buildscript` pinned kotlin-gradle-plugin 2.4.0 against catalog 2.4.20 | Removed |
| Build | `gradle/wrapper/gradle.properties` — Gradle never reads that path | Deleted |
| Backup | `AutoBackupWorker` + `SettingsViewModel` wrote to public Downloads with `File` APIs — **silently failed on every Android 10+ device** | New `BackupStore` writes via MediaStore on Q+, legacy `File` below |
| Reminders | BOOT_COMPLETED receiver was `exported="false"`, so the system never delivered it — reminders died on reboot | `exported="true"` |
| Dead code | A second `Application` class (`BPLoggerApp`) opened a **second Room DB** (`bp-logger-db`) with no migrations, and was never registered | Deleted; `BpAlertWorker`, which it alone scheduled, moved into the real `BpLoggerApplication` |
| Privacy | `NetworkModule` logged full request/response **bodies** unconditionally — health records + auth headers into logcat | BASIC in debug, NONE in release |
| Security | `file_paths.xml` exposed the entire external-storage root through FileProvider | Scoped to the app's own dirs |
| Security | `assets/adi-registration.properties` shipped an opaque token, referenced nowhere | Deleted |
| Quality | Lint was never enforced | `abortOnError`, `checkDependencies`; **11 errors → 0** |
| Quality | Kotlin compiler warnings | **30 → 0** |
| Release | No App Bundle config, no test deps despite a declared test runner | `bundle {}` splits, JUnit/Espresso/Compose/Room/Work test deps, first unit test |

---

## Blockers — must be resolved before submission

### 1. In-app APK self-updater ✅ removed
`util/AppUpdateManager.kt`, `REQUEST_INSTALL_PACKAGES`, `res/layout/dialog_update_progress.xml`,
every `update_*` string and the repo-root `version.json` are gone. `di/NetworkModule.kt` went with
them (it had no other caller), and with it the `okhttp` / `okhttp-logging-interceptor`
dependencies and their ProGuard rules.

Settings still shows the installed version, now read from `PackageManager`. The FileProvider and
`res/xml/file_paths.xml` were left alone — CSV/PDF export still use them.

If you later want update prompts on Play, use the Play In-App Updates API
(`com.google.android.play:app-update-ktx`), never a self-download.

### 2. Restricted permission declarations 📋
Both need a declaration in Play Console → App content, with a demo video:
- `SCHEDULE_EXACT_ALARM` — reminders. Code already degrades to an inexact alarm when denied, so
  dropping it is a viable fallback if the declaration is refused.
- `FOREGROUND_SERVICE_DATA_SYNC` — the sheets sync worker.

### 3. Health data / Data safety form 🩺
The app stores blood pressure, weight, SpO2 and medication records, syncs them to the user's Google
Sheets, and allows cloud backup (`backup_rules.xml` includes the database). You must declare all of it
in the Data safety form and publish a privacy policy URL. Play also asks health apps to confirm they
are not providing medical diagnoses — the app shows AHA categories and a "consult your doctor"
banner, so add a visible in-app medical disclaimer to be safe.

---

## Required before you can complete the store listing

- [ ] **Privacy policy URL** (public, reachable)
- [ ] **Data safety form** — collection, sharing, encryption in transit, deletion request path
- [ ] Store listing: short + full description, app icon 512×512, feature graphic 1024×500
- [ ] Screenshots: ≥2 phone (16:9 or 9:16, min 320px); add 7" and 10" tablet if you declare tablet support
- [ ] Content rating questionnaire
- [ ] Target audience / ads declaration (app serves no ads — declare that)
- [ ] App category: Medical or Health & Fitness
- [ ] Enable **Play App Signing** and upload with the `upload` key already in `local.properties`

---

## Recommended (not blocking)

- **Theme** ✅ done. `themes.xml` now uses `android:Theme.Material.Light.NoActionBar` with a
  `values-night` counterpart, and `windowBackground` is pinned to the exact colour Compose paints.
  No AppCompat reference remains.
- **APK size** ✅ done. Switched to `com.google.android.gms:play-services-mlkit-text-recognition`
  (Play-delivered model). Release APK **47.35 MB → 4.91 MB**, AAB **28.15 MB → 9.88 MB**. The model
  now downloads via Play services, and the OCR import screen shows an explanatory card when it is
  not there yet instead of reporting a failed capture.
- **Localization** ✅ done. Every screen under `ui/`, the four notification workers and the widget
  read from `res/values/strings.xml` (~180 strings, plurals for counts). Still untranslated — one
  complete English `strings.xml` is the deliverable. Date/time *patterns* and `Log` tags were left
  as literals on purpose. Not yet extracted: `data/sync/SyncStatusManager.kt`'s progress messages
  and `data/db/Medication.FREQUENCIES` (the UI maps the codes to resources instead).
- **Sign-in** ✅ migrated. Credential Manager + `AuthorizationClient`; `play-services-auth` is back
  on **22.0.0** and the pin comment is gone. No `com.google.android.gms.auth.api.signin` reference
  remains. ⚠️ **Needs one config value**: put an OAuth *Web* client ID in `local.properties` as
  `GOOGLE_WEB_CLIENT_ID`. Sign-in reports "not configured" until you do.
- **Tests**: 41 unit tests (classifier, OCR parser, import conversion, sync de-duplication) plus an
  instrumented `MigrationTest` covering 1→2, 2→3 and 1→3. The historical `app/schemas/1.json` and
  `2.json` were missing and had to be reconstructed.
- **`git`**: `app/release/` (a 47 MB APK) is tracked. Now gitignored, but still in history —
  `git rm -r --cached app/release` to stop tracking it.
- **Signature scheme**: the APK verifies with v2 only. Play App Signing re-signs anyway, so this is cosmetic.

---

## Current build state

```
./gradlew clean :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintRelease
```

**Kotlin warnings: 0 · Lint: 0 errors, 9 warnings** (was 10 — the `play-services-auth` pin warning
is gone and nothing new was introduced). The nine that remain are all pre-existing: four
forward-compatibility `UnusedAttribute`s, two `TrustAllX509TrustManager`s inside
`google-http-client`, one `ObsoleteSdkInt` on `mipmap-anydpi-v26`, and two unused launcher assets.

Release APK **4.97 MB**, AAB **9.94 MB**.

Tests: **41 unit tests** (`:app:testDebugUnitTest`) and **5 instrumented migration tests**
(`:app:connectedDebugAndroidTest`, verified on an API 37 emulator) — all green.

### Known gaps found while testing, deliberately not fixed

1. **No duplicate detection anywhere in the import path.** `ImportConverter` assigns every row a
   fresh UUID, so importing the same file twice doubles the user's history. Pinned by
   `ImportConverterTest.importing the same row twice produces two separate records`.
2. **`GoogleSheetsManager.fetchExistingIds` swallows every exception and returns an empty set.**
   A failed read is therefore indistinguishable from an empty sheet, and the next sync re-pushes
   the entire history onto a sheet that already has it. Noted in `SyncPlannerTest`.
3. **The OCR parser classifies columns by value, not position.** `1200 1230 120/80` comes out with
   the date and time swapped, and there is no plausibility check on the numbers themselves.
   Both pinned as documented behaviour in `OcrParserTest`.
