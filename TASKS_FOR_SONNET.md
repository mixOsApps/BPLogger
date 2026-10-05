# Handoff tasks — BPLogger

> **Status: T1–T6 implemented in-session on 2026-09-20.** See `PLAY_RELEASE_CHECKLIST.md` for the
> current state. The one thing still outstanding is a config value: T3 needs an OAuth **Web**
> client ID in `local.properties` as `GOOGLE_WEB_CLIENT_ID`, and the on-device verification steps
> in T3/T5's acceptance criteria still need a real device.
>
> The prompts below are kept verbatim as the record of what was asked for.

Each section is a self-contained prompt. Paste one at a time into a fresh Sonnet 5 session.
Do them in order: **T1 is the Play blocker**, T2 is the biggest user-visible win, T3 is the largest
piece of work.

Shared context: Android app `com.bplogger.app`, single `:app` module, Kotlin 2.4.20 / AGP 9.4.1 /
Gradle 9.7.1, `minSdk 26` / `targetSdk 37`, Compose + Room + WorkManager. The build is currently green
with **0 Kotlin warnings and 0 lint errors** — keep it that way. Verify with:

```bash
./gradlew clean :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintRelease
```

---

## T1 — Remove the in-app APK self-updater (Play policy blocker)

> In the BPLogger Android project, remove the in-app APK self-update mechanism. Google Play forbids an
> app distributed through Play from updating itself outside Play, so this currently guarantees rejection.
>
> Delete or neutralise all of it:
> - `app/src/main/java/com/bplogger/app/util/AppUpdateManager.kt`
> - the `AppUpdateManager.checkForUpdate(...)` call in `MainActivity.onCreate`
> - the "Check for Updates" entry in `ui/settings/SettingsScreen.kt` and any ViewModel plumbing behind it
> - `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />` in `AndroidManifest.xml`
> - `app/src/main/res/layout/dialog_update_progress.xml`
> - every `update_*` string in `app/src/main/res/values/strings.xml` that becomes unused
> - `version.json` at the repo root
>
> Keep showing the app version in Settings — read it from `PackageManager`, that part is fine.
>
> The FileProvider in the manifest is still used for CSV/PDF export, so leave the provider and
> `res/xml/file_paths.xml` alone.
>
> Then check whether `okhttp` and `okhttp-logging-interceptor` still have any callers. If
> `di/NetworkModule.kt` is the only remaining user and nothing calls it, remove both dependencies from
> `app/build.gradle.kts` and the `[libraries]` / `[versions]` entries in `gradle/libs.versions.toml`.
>
> Acceptance: `./gradlew clean :app:assembleRelease :app:lintRelease` passes with 0 lint errors and no
> new lint warnings; `grep -ri "REQUEST_INSTALL_PACKAGES\|AppUpdateManager\|version.json"` returns
> nothing outside documentation files.

---

## T2 — Switch ML Kit text recognition to the Play-delivered model

> The BPLogger release APK is ~47 MB, dominated by the bundled ML Kit text-recognition model used by
> the OCR import feature. Switch to the Google Play Services-delivered variant to cut download size.
>
> In `gradle/libs.versions.toml`, replace `com.google.mlkit:text-recognition` with
> `com.google.android.gms:play-services-mlkit-text-recognition` (look up the current version; do not
> guess). Update the `mlkit-text-recognition` alias and `app/build.gradle.kts` accordingly.
>
> Update the OCR call sites — `app/src/main/java/com/bplogger/app/util/OcrParcer.kt` and
> `app/src/main/java/com/bplogger/app/ui/import/` — for the API differences. Add the manifest
> `<meta-data android:name="com.google.mlkit.vision.DEPENDENCIES" android:value="ocr" />` so the model
> downloads at install time.
>
> Crucially, the model is now downloaded rather than bundled, so it can be **absent**. Handle that:
> show a clear message in the import UI if recognition is unavailable, instead of crashing or hanging.
>
> Acceptance: release APK and AAB both build; report the before/after size of
> `app/build/outputs/bundle/release/app-release.aab` (it was 28.5 MB before this change); OCR import
> still works on a device with Play Services.

---

## T3 — Migrate Google Sign-In to Credential Manager + AuthorizationClient

> BPLogger's Google Sheets sync uses the legacy `GoogleSignIn` API. `play-services-auth 22.0.0`
> **removed** `GoogleSignIn` and `GoogleSignInClient` entirely, so the catalog is currently pinned back
> to `21.6.0` in `gradle/libs.versions.toml` with a comment. Migrate the code so the pin can be lifted.
>
> Affected files (all currently carry a `@file:Suppress("DEPRECATION")` header that should come off
> when the migration is done):
> - `ui/sync/SyncViewModel.kt` — sign-in, sign-out, account state
> - `ui/sync/SyncScreen.kt` — the sign-in launcher and `signInIntent`
> - `ui/settings/SettingsViewModel.kt` — `getLastSignedInAccount` usage
> - `data/sync/SyncBackgroundWorker.kt` — account lookup from the worker
> - `data/sync/GoogleSheetsManager.kt` — builds `GoogleAccountCredential` from a `GoogleSignInAccount`
> - `data/sync/SyncStatusManager.kt` — takes `GoogleSignInAccount` parameters
>
> Use `androidx.credentials:credentials` + `credentials-play-services-auth` + `googleid` for
> authentication, and `Identity.getAuthorizationClient()` with the `SheetsScopes.SPREADSHEETS` scope for
> the Sheets authorization. `GoogleAccountCredential` can keep working — it needs an account name,
> which you can carry forward.
>
> Two things that must keep working:
> 1. **Background sync.** `SyncBackgroundWorker` runs with no UI, so it needs a credential path that
>    does not require user interaction. If authorization has lapsed, the worker must fail gracefully and
>    surface a "sign in again" state rather than crashing or retrying forever.
> 2. **Existing users.** Someone already signed in on 2.0.2 must not silently lose sync on upgrade —
>    either carry the account over or prompt them once, clearly.
>
> Then bump `google-auth` to `22.0.0` in the catalog and remove the pin comment.
>
> Acceptance: builds with 0 Kotlin warnings; no `@file:Suppress("DEPRECATION")` left for GoogleSignIn;
> no reference to `com.google.android.gms.auth.api.signin` anywhere; sign in, sync, sign out and
> background sync all verified on a device.

---

## T4 — Extract hardcoded UI strings to resources

> Nearly all of BPLogger's UI text is hardcoded in Compose calls. Extract it to
> `app/src/main/res/values/strings.xml` so the app can be translated and so the Play listing can claim
> language support honestly.
>
> Cover every file under `app/src/main/java/com/bplogger/app/ui/` plus user-facing notification text in
> `worker/BpReminderWorker.kt`, `worker/BpSummaryWorker.kt`, `worker/BpAlertWorker.kt` and
> `data/sync/SyncBackgroundWorker.kt`.
>
> Rules: use `stringResource(R.string....)` in composables and `context.getString(...)` elsewhere; name
> keys by screen (`home_add_record_title`, `settings_backup_button`, ...); use positional format args
> everywhere; use `plurals` for counts like "3 records"; do **not** extract `Log` tags, DB column names,
> date-format patterns or the `BpCategory` enum's internal names.
>
> Do not translate yet — one complete `values/strings.xml` is the deliverable.
>
> Acceptance: `./gradlew :app:lintRelease` reports no `HardcodedText` and no new `UnusedResources`;
> every screen renders identically (spot-check Home, Import, Sync, Trends, Settings, Medication).

---

## T5 — Test coverage for the data-loss-prone paths

> BPLogger has one unit test (`app/src/test/java/com/bplogger/app/domain/model/BpClassifierTest.kt`).
> Test dependencies (JUnit, Espresso, Compose UI test, `room-testing`, `work-testing`,
> `coroutines-test`) are already wired in `app/build.gradle.kts`. Add coverage for the paths where a bug
> silently destroys user health data.
>
> 1. **Room migrations.** `data/db/BpDatabase.kt` defines `MIGRATION_1_2` and `MIGRATION_2_3`, and
>    schemas are exported to `app/schemas/`. Write `MigrationTest` with `MigrationTestHelper` exercising
>    1→2, 2→3 and 1→3, asserting that pre-existing rows survive with correct values.
> 2. **OCR parsing.** `util/OcrParcer.kt` turns recognised text into readings. Write unit tests over
>    realistic monitor output — including multi-line layouts, a missing pulse, and text that should be
>    rejected rather than parsed into a wrong reading.
> 3. **CSV import.** `ui/import/ImportViewModel.kt` — well-formed rows, malformed rows, duplicate
>    detection, empty file. Duplicates must not create double entries.
> 4. **Sync de-duplication.** `data/sync/SyncStatusManager.kt` and `GoogleSheetsManager.fetchExistingIds`
>    decide what gets pushed. Test that an already-synced record is not pushed twice and that a failed
>    push does not mark records as synced.
>
> Refactor for testability where needed (extracting pure functions is fine), but do not change
> behaviour. Unit tests must not need a device; migration tests are instrumented.
>
> Acceptance: `./gradlew :app:testDebugUnitTest` green, `:app:connectedDebugAndroidTest` green on a
> device/emulator; report anything the new tests uncover rather than quietly fixing it.

---

## T6 — Move the theme off AppCompat

> `app/src/main/res/values/themes.xml` declares
> `<style name="Theme.BPLogger" parent="Theme.AppCompat.DayNight.NoActionBar" />`, but BPLogger is pure
> Compose on `ComponentActivity` and never declares an AppCompat dependency — it only resolves
> transitively, which is fragile.
>
> Replace it with a non-AppCompat parent (a `Theme.Material3.DayNight.NoActionBar` if you add
> `com.google.android.material:material`, or a plain `android:Theme.Material.Light.NoActionBar` with a
> `values-night` variant). Keep the launch appearance identical — same window background in light and
> dark, no action bar, no flash of the wrong colour on cold start.
>
> Note `util/AppUpdateManager.kt` uses `android.app.AlertDialog`, and `ui/settings/SettingsScreen.kt`
> may too — confirm any remaining platform dialogs still theme correctly. If T1 has already run,
> `AppUpdateManager` is gone and this is simpler.
>
> Consider adding `androidx.core:core-splashscreen` for a controlled cold start.
>
> Acceptance: builds and runs; no AppCompat reference in `themes.xml`; cold start in both light and dark
> mode shows no wrong-coloured flash; any remaining dialogs look right in both modes.
