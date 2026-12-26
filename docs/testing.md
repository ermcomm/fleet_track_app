# Testing and validation

## OsmAnd upload validation — 2026-12-26

Windows JDK 17, Gradle 8.13, AGP 8.13.2. The combined debug test, lint and
assembly command with the handoff PATH workaround and `--no-daemon --continue`
passed 42 tests with zero skips. Lint reported zero errors and three existing
version warnings. The debug APK was built.

Seven additional tests cover form encoding and units, endpoint and response
checks, v1 migration, retention and destination isolation, Stop and resume,
timed retry ordering, and one-shot delivery with automatic uploads off.
These use simulated delivery results. No real server, mobile network, physical
phone or emulator verification of the new upload UI was performed. Follow the
[one-point and offline test](gpswox.md#first-test) before fleet use.

## Automated checks

With JDK 17 and Android SDK 35 installed:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

For the Windows checkout, configure a Windows JDK 17 and SDK as described in
[the handoff](handoff.md), then run in PowerShell:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Expected artifacts:

- APK: `app/build/outputs/apk/debug/app-debug.apk`
- Unit test report: `app/build/reports/tests/testDebugUnitTest/index.html`
- Lint report: `app/build/reports/lint-results-debug.html`

The test suite covers the pure Kotlin GPS-first policy plus Android mapping,
SQLite retention/persistence and service lifecycle using Robolectric. Robolectric
runs simulated Android APIs on the JVM; it does not validate satellite reception,
OEM power management or real notification/permission behaviour.

The first run downloads the Gradle dependencies and Robolectric Android runtimes;
these are substantially larger than the app APK. Later runs use the local cache.

## Test interactively on a PC

Use the Android Emulator supplied with [Android Studio](https://developer.android.com/studio).
The agreed development workflow is a native Windows clone with Android Studio
and the emulator on Windows; see [the handoff](handoff.md). A previous APK built
in WSL can also be installed directly on that emulator without opening the project.

1. Install Android Studio for Windows and its Android Emulator component.
2. From the welcome screen, select **More Actions > Virtual Device Manager**.
   If a project is open, use **View > Tool Windows > Device Manager**.
3. Create a Pixel phone with an **Android 15 / API 35, Google APIs, x86_64** image
   for an Intel/AMD PC. Download the image if requested, finish and launch it.
4. Build the APK or use Android Studio's **Run** action. The APK is generated at
   `app/build/outputs/apk/debug/app-debug.apk`; it is not included in a fresh clone.
   You can drag it from File Explorer onto the emulator to install, then open
   **Fleet Track** from the app drawer. If accessing the earlier WSL build,
   `explorer.exe .` from its repository root opens that folder in File Explorer.
5. Press **Start**, grant precise location while using the app, and allow
   notifications. Enable location in the emulated Android settings if needed.
6. Open the emulator's **Extended controls** (three dots) and select **Location**.
   Under **Single points**, choose a location and click **Set location**. This
   should produce a recorded GPS point if it passes the app's freshness/accuracy
   checks. A single injected fix is not repeatedly logged as new data.
7. Use **Routes** to create and save a route, then select **Play route**. Enable
   repeat playback for a longer test. GPX/KML files can also be imported. Leave
   playback running to provide changing fixes for the five-second recording policy.
8. Switch apps, rotate the virtual phone, reopen Fleet Track, and inspect the
   points. To test a screen-off transition, leave the route playing and press the
   emulator's Power button to turn off its screen. After about a minute, turn it
   on again and check whether points were recorded during that interval. Keep the
   emulator itself running throughout the test.
9. Verify **Stop** from both the app and notification, then test **Clear log**.

No physical SIM or GPS receiver is needed. The emulator uses simulated location
and the PC's connectivity. Depending on the emulator image and location input,
speed, bearing or altitude can be absent; N/A is correct for missing measurements.
Network-provider locations are not guaranteed, so use the automated service and
selection tests for deterministic GPS/network fallback testing. Disabling all
Android location services also disables network positioning.

If the emulator reports missing acceleration on Windows, follow the official
[Windows Hypervisor Platform setup](https://developer.android.com/studio/run/emulator-acceleration#vm-windows).
BIOS virtualization and the Windows feature may need enabling, followed by a reboot.

This exercises the app UI and Android lifecycle with simulated locations. It does
not establish real satellite accuracy, cellular coverage, battery endurance or
manufacturer-specific screen-off reliability. See [Windows validation](#windows-validation)
for the emulator checks performed.

Official references: [create virtual devices](https://developer.android.com/studio/run/managing-avds),
[install an APK by dragging it](https://developer.android.com/studio/run/emulator-install-add-files),
and [location and route controls](https://developer.android.com/studio/run/emulator-extended-controls#location).

## Physical-phone test matrix

Record handset model, Android version, app version, permission state, battery
saver/optimization settings, charging state, test start/end and observed point gaps.

| Test | Expected result |
| --- | --- |
| Fresh install; Start; precise permission granted | Foreground notification and active session; outdoor GPS points appear |
| Deny permission / choose approximate only | No tracking; actionable precise-permission status |
| Deny notification permission (Android 13+) | Recording may continue; UI explains missing drawer controls; in-app Stop works |
| Network answers before GPS | Network does not win during GPS grace; qualifying GPS is recorded |
| No usable GPS for 30 seconds | Fresh network points recorded as fallback; missing measurements show N/A |
| GPS returns during fallback | GPS preferred again at the next permitted recording interval |
| GPS disabled, network enabled | Fresh network fallback can start immediately |
| All location disabled, then re-enabled | No invented fixes; active session reports issue and resumes on new fixes |
| Poor GPS accuracy / stale or duplicate fixes | No misleading accepted GPS point or duplicated log entry |
| Drive with screen locked for at least 30 minutes | Recording continues; inspect timestamps and quantify any gaps |
| Switch apps, rotate, dismiss task, reopen | Existing service/log survives normal activity transitions; test OEM task-dismiss behaviour |
| Stop from notification and from app | Subscriptions/notification stop; no later points except writes already accepted before Stop |
| Repeated Start / Stop / Start | No duplicated subscriptions; a new session ID after restart |
| Mobile data disabled | GPS recording continues; maps/network positioning may be unavailable |
| Stationary versus moving | Check speed and course stability; absence is not represented as zero |
| Reopen app after process death | Existing log retained; app reports stopped and requires Start |
| Reboot / force-stop | No automatic restart; saved log remains; explicit Start required |
| Clear while stopped | Confirmation then empty list/map; no current tracking data is cleared |
| More than 1,000 accepted points | Only newest 1,000 retained; newest 100 visible |

Use simulated locations only for deterministic transitions, mark them as mock,
and do not confuse a simulated route with proof of physical accuracy. A GPS cold
start can exceed 30 seconds, and network positioning may be absent on some devices.

## This Device — 2026-12-25

Windows PowerShell with JDK 17 passed 35 tests and built the debug APK.
Lint reported zero errors and the same three version warnings. Robolectric
covered reloading the suggested ID, saving an edited ID, rejecting short
IMEIs, retaining leading zeros, clearing the IMEI and leaving sync empty
after a local fix. The new panel has no emulator or physical phone verification.
On a phone, check masking, reopen after restart and confirm that Clear log
preserves device settings. No registration or upload was attempted.

## Dashboard validation — 2026-12-23

After the UI refresh, the Windows working tree (Gradle 8.13 / AGP 8.13.2)
passed all 34 tests and assembled the debug APK. Lint reported zero errors
and the same three version warnings. The added activity test checks zero
speed, absent heading, fix time and the stopped action. On the API 37 Medium
Phone emulator the empty dashboard rendered in portrait and the map/log
toggle worked in landscape with Start tracking visible. The earlier simulated
drive below predates this UI change. No physical phone was detected.

## Windows validation

On 2026-12-23, Windows 11 PowerShell used OpenJDK 17.0.2 for both Gradle
launcher and daemon, Kotlin plugin 2.1.10 and SDK platform 35. Build tools
34.0.0 were installed. Both builds produced debug APKs.

| Source | Gradle / Android Gradle Plugin | Tests | Lint |
| --- | --- | --- | --- |
| Temporary archive of committed `ec01f42` | 8.9 / 8.7.3 | 33 passed | No findings |
| Working tree with existing version edits | 8.13 / 8.13.2 | 33 passed | 0 errors, 3 warnings |

Neither run skipped tests. The working tree warnings concerned target SDK,
compile SDK and Robolectric versions. The first attempts failed to launch
test workers when Java interpreted part of a quoted PATH entry as a class.
Both passed with the [PowerShell workaround](handoff.md#windows-transition-and-toolchain)
using a fresh JVM. Android Studio sync was not checked.

A WSL relay occupied the default adb port (5037). To use a native Windows
server on a free port without changing the existing listener:

```powershell
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$env:ANDROID_ADB_SERVER_PORT = '5041'
& $adb -P 5041 start-server
& $adb -P 5041 devices
# Replace SERIAL with the intended emulator from the list.
android run --device=SERIAL --apks=app/build/outputs/apk/debug/app-debug.apk
```

The working-tree APK ran on a temporary API 37 x86_64 Google Play emulator
using the installed image. Start, precise location while in use, notifications
and simulated GPS worked. After Home and rotation, Android reported asleep
before and after ten simulated GPS inputs spaced six seconds apart. The count
rose from 10 before the transition to 23 on reopening in landscape. This count
includes transition time and does not establish gap-free recording. In portrait,
in-app Stop held the count at 24. Restart and notification Stop worked.
Clear log required confirmation and reduced 25 simulated points to zero.
The API 35 emulator walkthrough, actual phone behaviour and real provider
loss/recovery remain unverified. Fallback and recovery have automated coverage.

## Historical Linux/WSL validation — 2026-12-23

Verified on Linux/WSL with Temurin JDK 17.0.21.1, SDK platform 35, build tools
34.0.0 and Gradle 8.9:

| Check | Result |
| --- | --- |
| `:app:testDebugUnitTest` | 33 tests passed; 0 failures, errors or skips |
| `:app:lintDebug` | 0 findings on a fresh analysis |
| `:app:assembleDebug` | Debug APK built successfully, approximately 1.4 MiB |
| `git diff --check` | Passed |

Coverage: 13 selection-policy tests, 6 Android measurement-mapping tests
(including API 23 compatibility), 3 SQLite tests, 9 service tests and 2 activity
lifecycle/permission tests. Android simulations otherwise use API 35.

The final combined run used:

```sh
JAVA_HOME=/tmp/fleet-track-tools/jdk \
ANDROID_HOME=/tmp/fleet-track-tools/android-sdk \
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

A subsequent `:app:lintDebug --rerun-tasks` verified a fresh lint report after
Gradle had retained an outdated backup-rule warning. The final report has no
warnings or errors.

The temporary JDK/SDK paths above belong to this workspace validation run and may
need reinstallation after temporary storage is cleared. Use your own installed
JDK/SDK paths for normal development; no machine-specific paths are in the build files.

**Physical-device testing is outstanding.** `adb devices` reported no attached
devices. No real GPS drive, locked-screen endurance test, OEM battery-management
test or GPSWOX transmission has been verified. The device matrix above is the
next acceptance step before operational fleet use.
