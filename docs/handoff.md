# Android Studio agent handoff

Snapshot: 2026-12-23. Application baseline: commit `42ad576` on `main`.
Read the current source and later commits before treating this snapshot as current.

## User intent and agreed scope

The owner is a TypeScript and Python developer building an Android vehicle tracker.
The phone will stay in the vehicle. The final goal is accurate tracking while the
screen is off, with locations sent to the owner's GPSWOX instance over a data SIM.

Decisions already made with the owner:

- Native Kotlin Android development. The original small Java app was rewritten;
  this is an existing implementation to validate and extend.
- The driver explicitly starts and stops tracking for now.
- Prefer usable GPS locations; use network locations when GPS is unavailable,
  and return to GPS when it recovers. Keep source and accuracy visible.
- Capture speed, heading and altitude when supplied by the provider. Heading is
  direction of travel; altitude is WGS84 ellipsoid height. Missing values stay null.
- Current milestone: on-device logging for testing. GPSWOX transmission is deferred.
- Maintain agent and repository documentation, including methodology and functioning,
  alongside implementation changes. Explain Android-specific concepts clearly.

## Read these files explicitly

Do not assume the IDE automatically loads repository instructions.

1. [AGENTS.md](../AGENTS.md) — implementation and documentation rules.
2. [README.md](../README.md) — build, driver controls, scope and limitations.
3. [architecture.md](architecture.md) — selection policy, lifecycle and data semantics.
4. [methodology.md](methodology.md) — workflow and documentation responsibilities.
5. [testing.md](testing.md) — commands, recorded results, emulator and device procedures.
6. [decisions.md](decisions.md) — choices already made and remaining milestones.
7. [gpswox.md](gpswox.md) — future transport requirements and unanswered questions.

## Current implementation and evidence

`MainActivity` displays controls, the local history and the existing map.
`TrackingService` owns a location foreground service and its ongoing notification,
independently of the activity. Named `LocationManager` GPS/network providers feed
`AndroidLocationMapper` and the pure Kotlin `FixSelector`; `TrackingRepository`
serializes SQLite writes through `TrackLogDatabase` off the main thread.

Initial policy: five-second update requests/minimum recording interval, maximum
fix age 15 seconds, GPS fallback grace 30 seconds, and GPS horizontal accuracy
estimate at most 50 metres. GPS disabled/missing permits immediate fresh network
fallback. These are provisional settings for real-device testing. The source of
truth is `TrackingConfig` in `tracking/LocationFix.kt` and the selection tests.

Keep the newest 1,000 points across sessions and display the newest 100. The test
history is private and can be cleared while stopped. It is **not an upload outbox**:
its retention policy discards old points without checking delivery.

The dashboard refresh adds a pinned Start tracking / Stop tracking action and
a scrollable last-fix card. See [testing.md](testing.md) for the 34-test run.
Next, install the debug APK on a physical phone using the README instructions.

Windows PowerShell verification at `ec01f42` passed on the committed baseline
and with the checkout's existing Gradle 8.13 / AGP 8.13.2 edits. See the
[Windows record](testing.md#windows-validation) for lint differences, emulator
coverage and the separate historical WSL run. IDE sync and physical-phone
GPS, locked-screen and endurance checks remain unverified.

Important limits:

- `START_NOT_STICKY`: no automatic recovery after process death or reboot. The
  driver must press Start again. Screen-off operation and process-death recovery
  are different requirements.
- No `ACCESS_BACKGROUND_LOCATION` request in the current driver-started foreground
  service design. Preserve working permission behaviour while investigating issues.
- Speed/course/altitude and their uncertainty are optional; preserve real zero
  values, original fix times, monotonic timing and the mock-location flag.
- osmdroid 6.1.20 is archived. Its replacement is planned before production;
  the map is separate from recording.
- No GPSWOX endpoint, device credentials, protocol encoder or upload worker exists.
  Confirm the instance's ingestion protocol, port, identity and acknowledgement
  semantics before implementing transport. Do not invent a JSON API endpoint.

## Windows transition and toolchain

The owner chose to clone the committed repository into Windows and use an agent
inside Windows Android Studio. The previous agent did **not** create a Windows
working copy or move the WSL project. Let the owner choose the clone location.
Use that Windows clone as the active checkout and keep the IDE/agent on the same
files. Preserve unrelated local changes.

Windows Android Studio showed a write-permissions warning when opening
`\\wsl.localhost\RecoveredWSL2\home\erlo\fleet_track_app`. The folder belonged to
the WSL user, and an actual Windows create/delete-file probe succeeded. An ordinary
Linux write-permission denial was therefore not demonstrated. The agreed next
step is a native Windows clone, not broad permission changes to the old directory.

Build baseline:

| Component | Required/current project setting |
| --- | --- |
| Gradle runtime and Java/Kotlin toolchain | JDK 17 |
| Gradle wrapper | 8.9 |
| Android Gradle Plugin | 8.7.3 |
| Kotlin plugin | 2.1.10 |
| Android compile/target SDK | 35 |
| Android build tools | 34.0.0 |
| Minimum device API | 23 |

The Windows setup observed earlier on 2026-12-23 had Android Studio Rabbit 3
2026.2.3 Patch 1, bundled JBR **25.0.4.1**, SDK platform **37.0** and build tools
**36.0.0**. Recheck what is installed; the owner may have changed it since then.

Configure a Windows **JDK 17 for Gradle**. Leave the IDE itself on its bundled JBR;
the IDE runtime and project build runtime are different settings. Gradle 8.9 is
not supported on Java 25: Java 25 requires Gradle 9.1+ according to the
[Gradle compatibility matrix](https://docs.gradle.org/current/userguide/compatibility.html).
Use the tested JDK 17 baseline rather than upgrading the build stack just to use
Studio's bundled runtime. See [Android's JDK configuration guide](https://developer.android.com/build/jdks).

Set the project's Gradle JDK in **Settings > Build, Execution, Deployment > Build
Tools > Gradle**, or its equivalent JVM selection in the installed Studio version.
If the IDE offers migration to Gradle Daemon JVM criteria, retain Java 17.
For PowerShell, point `JAVA_HOME` to the Windows JDK 17. If the test executor
exits with a PATH fragment as the main class, remove embedded double quotes
from PATH for that shell and use a fresh Gradle process. For example:

```powershell
$env:JAVA_HOME = "$HOME\.jdks\openjdk-17.0.2" # adjust to the installed JDK 17
$env:Path = $env:Path.Replace('"', '')
.\gradlew.bat --version
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon --continue
```

These settings last only for this shell. The fresh process avoids reusing an
old JVM's native library path. Independent checks continue if another fails.

Install SDK platform 35 and build tools 34.0.0 through SDK Manager if absent;
having a newer SDK installed does not supply these requested packages. Use the
Windows Android SDK path in the ignored `local.properties` file. Do not reuse
Linux `/tmp/fleet-track-tools` paths, WSL build caches or Linux SDK executables.
Do not commit machine-specific SDK/JDK paths or generated IDE/build files.

## First session for the incoming agent

1. Read the files above, inspect the actual source and `git status`, and identify
   the checked-out commit. Summarize the app and remaining work briefly.
2. Verify Windows project location, Gradle JDK 17 and required SDK packages.
   Resolve setup/sync issues against the existing pinned build configuration.
3. From the repository root in PowerShell run:

   ```powershell
   .\gradlew.bat --version
   .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   ```

4. If emulator/device control is available, run the app on an Android 15/API 35
   emulator and exercise permissions, simulated routes, screen transitions,
   Stop and Clear. Otherwise provide exact manual steps and mark them unverified.
5. Record new results in `testing.md`. Preserve the previous WSL record and clearly
   separate Windows build, emulator simulation and real-device verification.
6. Recommend the next concrete task from `decisions.md`; the immediate priority is
   testing and correcting the current prototype. GPSWOX transport and broader
   architecture changes are later milestones, not automatic additions to this handoff.

Keep this handoff updated when the build baseline, active workflow, validation
status or immediate milestone changes. The current source takes precedence over
outdated snapshots; update the docs when finding a discrepancy.
