# Dependency upgrade: BPLogger (2026-12-23)

Branch `deps/2026-12-23` from `master`. Each group was applied alone on top of the passing ones and built with `assembleDebug testDebugUnitTest`. Passing groups are committed on the branch; failing ones were reverted and are listed with their errors.

| Group | Result | Changes |
|---|---|---|
| toolchain | passed | agp 9.4.1 -> 9.5.3<br>kotlin 2.4.20 -> 2.5.0<br>gradle 9.8.0 -> 9.9.4 |
| androidx | passed | lifecycle 2.11.0 -> 2.11.1<br>camerax 1.6.2 -> 1.7.0<br>androidxCore 1.19.1 -> 1.20.0<br>activity 1.13.0 -> 1.13.1<br>datastore 1.2.1 -> 1.3.0 |
| compose | fail | compose-bom 2026.09.00 -> 2026.12.00 |
| firebase | passed | mlkit 19.0.1 -> 19.0.2 |
| other | passed | vico 3.3.1 -> 3.4.0-next.2<br>kotlinx-serialization 1.11.0 -> 1.13.0<br>google-api-client 2.9.1 -> 2.9.4<br>google-http-client 2.2.0 -> 2.2.1 |

## compose: fail (reverted)

Upgrades:
- compose-bom 2026.09.00 -> 2026.12.00

What went wrong:
```
Execution failed for task ':app:checkDebugAarMetadata' (registered by plugin 'com.android.internal.application').
> A failure occurred while executing com.android.build.gradle.internal.tasks.CheckAarMetadataWorkAction
   > 6 issues were found when checking AAR metadata:
       1.  Dependency 'androidx.compose.foundation:foundation-android:1.13.1' requires libraries and applications that
           depend on it to compile against version 37.1 or later of the
           Android APIs.
           :app is currently compiled against android-37.0.
           Recommended action: Update this project to use a newer compileSdk
           of at least 37.1, for example 37.2.
           Note that updating a library or application's compileSdk (which
```

Failing tests:
- `> Task :app:checkDebugAarMetadata FAILED`

## Release notes read (AI summary)

Read by haiku outside the session for every major/minor upgrade, then checked against this app's code. Each library links its source; a summary can miss things, so open the source for anything marked **used**.

### Android Gradle Plugin 9.4.1 → 9.5.3
Source: https://developer.android.com/build/releases/past-releases/agp-9-5-0-release-notes?hl=en
- **used** · requirement (9.5.0): AGP 9.5 requires Gradle 9.6.0 as the minimum version, so the project's Gradle wrapper must be upgraded to at least 9.6.0. (`distributionUrl` in gradle/wrapper/gradle-wrapper.properties:4)
- not used · deprecated (9.5.0): The Configuration.setVisible(boolean) method is deprecated in AGP 9.5.0, so build scripts or plugins calling it will see deprecation warnings.
- not used · behavior (9.5.2): Android apps using implementation(project(...)) are warned they will soon fail under Gradle Isolated Projects, so builds with isolated projects enabled may need dependency declarations adjusted.

### Kotlin 2.4.20 → 2.5.0
Source: https://kotlinlang.org/docs/whatsnew25.html
- not used · requirement (2.5.0): The minimum supported Android Gradle plugin version is raised to 8.8.2.
- **used** · requirement (2.5.0): Kotlin 2.5.0 is fully compatible with Gradle 8.14 through 9.8.1, and newer Gradle versions may produce deprecation warnings. (`distributionUrl` in gradle/wrapper/gradle-wrapper.properties:4)
- not used · requirement (2.5.0): The Kotlin compiler now reports an error on JDKs older than 17 unless the -Xallow-pre-17-runtime-jdk option is set, with JDK 17 becoming mandatory in 2.5.20.
- not used · deprecated (2.5.0): Direct integration with the Android Gradle plugin through the kotlin-android plugin and the androidTarget block is unconditionally deprecated, so apps should move to AGP 9.0 or later and its built-in Kotlin support.
- not used · deprecated (2.5.0): The Android NDK Kotlin/Native targets are deprecated and are planned for gradual removal during the 2.5.0 to 2.6.0 cycles.
- not used · behavior (2.5.0): The unused return value checker is enabled by default in check mode, so unused non-Unit return values can now be reported as diagnostics.
- not used · removed (2.5.0): The compiler no longer supports the -language-version=2.0 and -language-version=2.1 options.
- not used · behavior (2.5.0): Type inference generates fewer constraints, so the compiler may infer different types, pick different overloads, or report different diagnostics in edge cases involving builder inference or complex generics; the old behavior can be restored with a compiler option.
- not used · behavior (2.5.0): The Kotlin Gradle and Maven plugins generate the compiler reference index by default for JVM compilations, except on CI builds.
- not used · behavior (2.5.0): Lombok support tightens for Kotlin classes: AccessLevel.MODULE and AccessLevel.PACKAGE now cause a compiler error, and @EqualsAndHashCode generates canEqual() for open, abstract, sealed, or non-Any-supertype classes and uses a distinct hash for null properties.

### AndroidX compose 2026.09.00 → 2026.12.00 (its group was reverted)
Source: https://developer.android.com/jetpack/androidx/releases/compose?hl=en
Nothing that changes how an existing app builds or behaves.

### AndroidX camera 1.6.2 → 1.7.0
Source: https://developer.android.com/jetpack/androidx/releases/camera?hl=en
- not used · requirement (1.7.0-alpha01): CameraX libraries now target Java 11 bytecode (class file version 55), which may require desugaring for apps that do not already support it.
- **used** · requirement (1.7.0-alpha02): Compose usage of CameraX now requires compileSdk 37, which in turn requires Android Gradle Plugin 9.2.0 or later. (`compileSdk` in app/build.gradle.kts:19)
- not used · behavior (1.7.0-alpha02): CameraXViewfinder now enables pinch-to-zoom and tap-to-focus gestures by default, which may conflict with gesture handling an app already implements.
- not used · deprecated (1.7.0-alpha02): ExtensionsManager.getExtensionEnabledCameraSelector() is deprecated in favor of ExtensionSessionConfig.
- not used · deprecated (1.7.0-alpha03): Legacy Camera2Interop V1 classes are deprecated in favor of the Camera2Interop V2 configurator factory methods.
- not used · deprecated (1.7.0-alpha03): Property getters on the Kotlin DSL builders for session configurations are deprecated, so these properties are now write-only.
- not used · behavior (1.7.0-alpha03): ImagePlane.buffer is now a non-nullable ByteBuffer, which can break code that null-checks or handles it as nullable.
- not used · behavior (1.7.0-rc01): UseCaseCamera2Interop, ImageCaptureCamera2Interop, SessionConfigCamera2Interop, and CameraControlCamera2Interop changed from interfaces to abstract classes, which breaks any code that implements them as interfaces.
- not used · behavior (1.7.0-rc01): Low Light Boost and Torch now follow a last-setting-wins policy, so enabling one automatically disables the other instead of rejecting the request.
- not used · behavior (1.7.0-rc01): Querying CameraInfo with a physical CameraSelector now returns the physical camera's CameraInfo instead of the logical camera's CameraInfo.
- not used · behavior (1.7.0-rc01): CameraInfo.getIntrinsicZoomRatio() now rounds the returned ratio to two decimal places.

### com.patrykandpatrick.vico:compose-m3 3.3.1 → 3.4.0-next.2
Source: https://api.github.com/repos/patrykandpatrick/vico/releases?per_page=40
- **used** · requirement (3.4.0-next.1): The minimum Android SDK is raised from 23 to 24 to match AndroidX. (`minSdk` in app/build.gradle.kts:39)
- not used · removed (3.4.0-next.1): The `columnCollectionSpacing` parameter is renamed to `groupSpacing`, and it now spaces groups of columns rather than single columns.
- not used · deprecated (3.4.0-next.1): `mergeMode` and `ColumnCartesianLayer.MergeMode`, including `MergeMode.Grouped` and `MergeMode.Stacked`, are deprecated in favor of `stackKeyProvider` and `stackSpacing`.
- not used · removed (3.4.0-next.1): `PieChart.startAngle`, the `startAngle` parameter of `rememberPieChart`, and the `startAngle` parameter of `PieChart.copy` are removed; the starting angle is now set with `rememberPieRotationState(initialRotation = …)` passed to `PieChartHost`.
- not used · behavior (3.4.0-next.1): Number formatting changes: whole numbers keep trailing zeros on Kotlin/JS, large values no longer use scientific notation on the JVM, minus signs no longer get thousands separators, negative zero is no longer shown, and values are rounded half away from zero instead of truncated.
- not used · behavior (3.4.0-next.1): `CartesianValueFormatter.yPercent` now multiplies by 100, so half of `maxY` is shown as 50% instead of 0.5%.
- not used · behavior (3.4.0-next.1): Pinch-zoom and scroll anchoring behave differently: zoom and scroll compensation are applied atomically, RTL anchoring is corrected, `initialZoom` is no longer suppressed by a pinch clamped at `minZoom`, and a replaced `VicoScrollState` is now picked up without an area.
- **used** · behavior (3.4.0-next.2): Registration between `CartesianChartHost` and `CartesianChartModelProducer` now lasts for as long as the chart is composed, so charts no longer go empty or stale after a race between registration and unregistration. (`CartesianChartHost` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:24, `CartesianChartHost` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:145, `CartesianChartModelProducer` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:27, `CartesianChartModelProducer` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:47)
- **used** · behavior (3.4.0-next.2): When a `CartesianChart`'s identity changes, the restored cached model is recomputed rather than kept from the previous chart. (`CartesianChart` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:24, `CartesianChart` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:27, `CartesianChart` in app/src/main/java/com/bplogger/app/ui/trends/TrendsScreen.kt:31)

### org.jetbrains.kotlinx:kotlinx-serialization-core 1.11.0 → 1.13.0
Source: https://raw.githubusercontent.com/Kotlin/kotlinx.serialization/HEAD/CHANGELOG.md
- not used · deprecated (1.12.0-RC): The ChunkedDecoder interface is deprecated and planned for future removal.
- not used · deprecated (1.12.0-RC): Setters in JsonConfiguration are marked as deprecated and hidden.
- not used · behavior (1.12.0-RC): Json decoding now enforces a maximum nesting depth, so overly deep documents throw a JsonDecodingException instead of a stack overflow error.
- not used · behavior (1.12.0-RC): Unsigned integer types are now encoded as positive integers in CBOR, changing the encoded output.
- not used · behavior (1.12.0-RC): Protobuf schema generation for inlined value classes was fixed, so generated schemas differ for such classes.
- not used · behavior (1.12.0-RC): Protobuf handling of oneof default values was fixed, which changes decoded results for affected messages.
- not used · behavior (1.12.0-RC): Polymorphic deserialization of subclasses using JsonTransformingSerializer was fixed, changing results for those cases.
- not used · behavior (1.12.0-RC): Collection SerialDescriptors were aligned with the contract, which can change descriptor properties for list, set and map serializers.
- not used · behavior (1.12.0): The kotlin.time.Instant and kotlin.uuid.Uuid serializers are no longer annotated with Kotlin experimental opt-in annotations.
- not used · requirement (1.12.0): The library is built with Kotlin 2.4.10, so projects using an older Kotlin compiler may fail to read its metadata.

### AndroidX core 1.19.1 → 1.20.0
Source: https://developer.android.com/jetpack/androidx/releases/core?hl=en
- not used · removed (1.20.0-alpha01): ContentPipCallback methods are renamed to onInit, onPrepare, onAttach and onFinish, and onFinish now takes a FinishReason parameter.
- **used** · behavior (1.20.0-alpha01): ContentPipCallback.onFinish is now invoked when entering picture-in-picture fails, and onError(Throwable) is called instead of onFinish in that case. (`onError` in app/src/main/java/com/bplogger/app/ui/import/ImportScreen.kt:764, `onError` in app/src/main/java/com/bplogger/app/ui/import/ImportScreen.kt:770, `onError` in app/src/main/java/com/bplogger/app/ui/import/ImportScreen.kt:916)
- not used · behavior (1.20.0-alpha01): DisconnectCause.UNKNOWN is normalized to DisconnectCause.LOCAL, and platform call aborts are reported as DisconnectCause.CANCELED in onDisconnect.
- not used · behavior (1.20.0-alpha01): Overlapping call setups through CallsManager are now rejected immediately with CallException(ERROR_CALL_NOT_PERMITTED_AT_PRESENT_TIME) instead of possibly deadlocking or failing silently.
- not used · behavior (1.20.0-alpha01): Exceptions thrown by setPictureInPictureParams are now caught, so callers no longer see them propagate.
- not used · behavior (1.20.0-alpha01): FingerprintManagerCompat is functional again on API 29 and lower, after being a no-op since 1.18.0, so isHardwareDetected, hasEnrolledFingerprints and authenticate delegate to the platform FingerprintManager.
- not used · behavior (1.20.0-alpha01): A MathInfoCompat set via setStructuredDataInfo is now readable through getStructuredDataInfo below API 37, because it is stored in the node's extras.
- not used · deprecated (1.20.0-rc01): ShortcutInfoCompat.Builder.addCapabilityBinding is deprecated.
- not used · behavior (1.20.0-rc01): ShortcutInfoChangeListener is no longer invoked for apps targeting API level 38 or higher.

### AndroidX datastore 1.2.1 → 1.3.0
Source: https://developer.android.com/jetpack/androidx/releases/datastore?hl=en
- not used · behavior (1.3.0-alpha02): GuavaDataStore now enforces strict first-in-first-out ordering for updates, which changes the order in which concurrent updates are applied.
- not used · behavior (1.3.0-alpha11): CorruptionException messages thrown during Preferences DataStore parsing failures now include the underlying file path, so message text changes.

### Gradle 9.8.0 → 9.9.4
Source: https://docs.gradle.org/9.9.0/release-notes.html
- not used · behavior (9.9.0): Test filters now also apply to JUnit Platform tests not declared as methods, such as ArchUnit rules and Spek scopes, so --tests runs only the selected tests instead of all of them.
- not used · behavior (9.9.0): The Test Retry plugin now reruns only the failed non-method-based tests, not every such test in the task.
- **used** · behavior (9.9.0): The wrapper task now preserves existing values in gradle-wrapper.properties when regenerating the wrapper, instead of overwriting them with defaults, and a custom distributionUrl host is not kept. (`distributionUrl` in gradle/wrapper/gradle-wrapper.properties:4, `wrapper` in gradle/wrapper/gradle-wrapper.properties:3, `wrapper` in gradle/wrapper/gradle-wrapper.properties:6)
- not used · removed (9.9.0): The legacy problem groups are removed, and Gradle's own problem group and problem ID names have changed, so tooling that matches problems by ID must be updated.
- not used · behavior (9.9.0): Problems created with ProblemGroup.create() or ProblemId.create() whose name matches a predefined group are now reported as that predefined group.

Patch upgrades, not read: lifecycle 2.11.0 -> 2.11.1; mlkit 19.0.1 -> 19.0.2; google-api-client 2.9.1 -> 2.9.4; google-http-client 2.2.0 -> 2.2.1; activity 1.13.0 -> 1.13.1

## Not covered by the build
A passing build only proves the code compiles and the unit tests pass. The release-notes section above is an AI summary: open the source of anything marked **used**, and run the app on the emulator (never the phone) before merging.
## Follow-up (2026-12-23)
- vico is the **stable 3.4.0** (the tool had picked `3.4.0-next.2`, a preview). Compose BOM is 2026.12.00, KSP 2.3.16, and `compileSdk { version = release(37) { minorApiLevel = 2 } }` (BOM needs 37.1 or later). `targetSdk` stays 37. No Kotlin code, schema, version, permission or dependency change.
- Proven: `assembleDebug`, `testDebugUnitTest`, `assembleDebugAndroidTest` pass with no new warnings; app classes carry Kotlin `mv=[2,5,0]`; minified `assembleRelease` + `lintVitalRelease` pass; R8 reports no missing classes; the merged release manifest (permissions, services, receivers, providers, features) matches master 2.2.0.
- Not changed: google-sheets `v4-rev20260213-2.0.0`; Maven Central has `v4-rev20261202-2.9.4`.
- Emulator drills (Pixel_9, minified release, debug-key signed): update over 2.2.0 keeps readings, medications and settings; Trends chart (3 lines, axes, period change, new reading, rotation, empty state) matches master; camera preview and capture work (ML Kit "scanner downloading" message); CSV and PDF export hold all readings; Sync sign-in shows a message; widget opens the add dialog; reminder notification arrives; updater says up to date; back asks before exit; MigrationTest 5 of 5 pass. Known and unchanged by this upgrade: manual and auto backups copy only the main DB file without the WAL (audit §7), so a backup taken right after new readings contains no tables.
