# Agent instructions

## Purpose and scope

Fleet Track is a native Kotlin Android app for driver-started vehicle tracking.
It prefers fresh, sufficiently accurate GPS fixes and falls back to network
location. Keep the bounded test history separate from the GPSWOX delivery queue.
OsmAnd over HTTPS is opt-in and awaits live server verification. Never infer
delivery from local storage or use production destinations in tests.

## Before changing code

- Read `docs/handoff.md` when joining the project or changing development environments.
- Read `README.md`, `docs/architecture.md`, `docs/methodology.md` and the relevant
  parts of `docs/testing.md`. Read `docs/gpswox.md` before working on transport.
- Check `git status` and preserve unrelated user changes.
- Keep Android lifecycle/provider code separate from the pure Kotlin selection
  policy. Prefer small explicit components over a new framework for this app.

## Implementation rules

- Write new application code and Gradle configuration in Kotlin.
- On Windows use `gradlew.bat`, a Windows JDK 17 and the Windows Android SDK.
  The Android Studio runtime is separate from Gradle's JDK. Resolve environment
  problems against the pinned baseline before changing dependency/build versions.
  Check the working tree for existing version edits. See `docs/handoff.md` for
  Windows PATH troubleshooting and `docs/testing.md` for native Windows adb
  when another process owns port 5037.
- Tracking belongs to the foreground service, never to the activity lifecycle.
- Start requires a driver's action and precise location permission. Stop must
  remove subscriptions and the foreground notification. Never add covert or
  automatic boot tracking as an incidental change.
- Preserve GPS-first selection, freshness checks, reported accuracy, monotonic
  timing, deduplication and nullable measurements. Do not manufacture missing
  speed, bearing or altitude values or label old fixes as current.
- Keep disk/network work off the main thread. Keep recorded trip coordinates and
  credentials out of console/Logcat output, source control and unrelated external services.
- Keep the map independent of recording and transmission. Retain explicit
  limitations of the archived osmdroid dependency until it is replaced.

## Validation and documentation

- For tracking changes, add behaviour-focused tests and run
  `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`, or
  `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` in Windows PowerShell.
- Device-only claims require device evidence. JVM/Robolectric tests cannot
  prove GNSS accuracy, battery endurance or screen-off behaviour on real phones.
- Update the relevant docs in the same change whenever behaviour, configuration,
  schema, build procedure or test results change. Record meaningful decisions
  and remaining work in `docs/decisions.md`.
- Report what changed, checks actually run and any unverified device behaviour.
