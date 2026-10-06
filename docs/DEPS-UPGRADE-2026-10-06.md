# Dependency upgrade: BPLogger (2026-10-06)

Branch `deps/2026-10-06` from `master`. Each group was applied alone on top of the passing ones and built with `assembleDebug testDebugUnitTest`. Passing groups are committed on the branch; failing ones were reverted and are listed with their errors.

| Group | Result | Changes |
|---|---|---|
| toolchain | passed | gradle 9.7.1 -> 9.8.0 |
| androidx | passed | navigation 2.10.1 -> 2.10.2<br>work 2.11.2 -> 2.12.0<br>androidxCore 1.19.0 -> 1.19.1 |

## Not covered by the build
A passing build only proves the code compiles and the unit tests pass. Behaviour changes that still compile are listed in each library's release notes ("Behavior changes"); read them for every upgraded library before merging, and run the app on the emulator (never the phone) first.