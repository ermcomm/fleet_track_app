# Fleet Track

A native **Kotlin Android app** for driver-controlled vehicle tracking. It records
GPS-first locations in a foreground service that can continue with the screen
off, falls back to network locations, and shows an on-device test log and map.

**GPSWOX uploads are off by default.** Test a single saved point before
enabling automatic delivery. See [OsmAnd setup](docs/gpswox.md).

## Build and run

Requirements: JDK 17, Android SDK platform 35, and Android SDK build tools 34.0.0.
The checked-in wrapper uses Gradle 8.9 with Android Gradle Plugin 8.7.3 and
Kotlin 2.1.10. Android Studio can install the required SDK components.

For a Windows clone and Android Studio agent setup, start with the
[agent handoff and toolchain checklist](docs/handoff.md). Select **JDK 17 for
Gradle**, even if the IDE itself runs on a newer bundled JBR.

Set `JAVA_HOME` to JDK 17 and `ANDROID_HOME` to your SDK directory, or configure
the SDK in Android Studio / an untracked `local.properties` file (`sdk.dir=...`).

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

In Windows PowerShell, use:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Requires Android 6.0 (API 23) or newer. Real location and screen-off testing
requires a physical phone; a successful build is not a road test.

For interactive testing on a PC, follow the [Android Emulator walkthrough](docs/testing.md#test-interactively-on-a-pc).
It covers installing the APK, simulating a drive and checking screen-off transitions.

## Driver operation

1. Enable the phone's location services and open Fleet Track.
2. Press **Start tracking**, grant **Precise location / While using the app**, and allow
   notifications for the ongoing tracking notification and its **Stop** action.
3. Take the phone outdoors for the first GPS fix. Locking the screen, switching
   apps or rotating the phone does not intentionally stop the tracking service.
4. Inspect the log or press **Show map** for the last recorded position. Network
   fallback points are labelled. The original fix time is always displayed.
5. Press **Stop tracking** in the app or **Stop** in the notification. Existing points remain available.
6. While stopped, **Clear log** deletes the test history after confirmation.

Precise permission is required to start this vehicle tracker. Denying notification
permission does not prevent recording, but Android may hide its drawer
notification; the in-app Stop control remains available. Enable notifications in
Android settings to restore the notification controls.

The bottom button changes with the session. The dashboard shows the last saved
point with its original timestamp, even when stopped. Scroll down for session
and uncertainty details. **Show map** and **Show log** switch views.

## Install a test build on a phone

Build the debug APK as above. Connect the unlocked phone by USB, choose **File
transfer** and copy `app/build/outputs/apk/debug/app-debug.apk` into **Download**.
Open it in the phone's Files app and choose **Install**. If prompted, allow
installs from that file manager for this install and turn the permission off
afterwards. An update requires the same signing key. Uninstalling erases history.

## This Device

On the log screen, tap **This Device → View / edit** to see the full suggested
Tracker ID. Long-press to select and copy it, or enter an ID already assigned
by your GPSWOX administrator. Confirm the server accepts that format before
registering. Clearing app data or reinstalling generates a new suggestion.

Fleet Track does not read hardware identifiers. If required, enter the 15-digit
IMEI from **Settings → About phone** and tap **Save**. Erase the field and save
to remove it. **Clear log** leaves these settings intact. The dashboard masks
both identifiers. The separate IMEI field stays on the phone.

While stopped, enter the registered Tracker ID and complete HTTPS OsmAnd URL
under **View / edit**. Keep automatic uploads off and save. Record a fix and
stop. Choose **Send last point once**, review the location and confirm. Check
the GPSWOX object and fix time before enabling automatic uploads. **Start**
then sends new fixes and drains matching pending points. **Stop** pauses retries.
A request in progress can finish. Mobile data or Wi-Fi may be used.

**Clear log** does not remove the independent delivery queue or receipts.
**Clear upload data** deletes all pending uploads and local receipts after
confirmation. Neither deletes server records.

## What gets recorded

- Latitude, longitude, provider fix timestamp, source and horizontal accuracy.
- Speed (stored in m/s, displayed in km/h).
- Heading as direction of travel in degrees, **not phone compass orientation**.
- Altitude in metres above the WGS84 ellipsoid, **not mean sea level**.
- Reported speed, bearing and vertical uncertainty when available; mock-fix flag.
- A session identifier for each press of Start that begins a new session.

Optional measurements display **N/A** when absent. Zero speed, zero bearing and
zero altitude remain valid values. Heading may be absent or unreliable when
stationary. Provider accuracy is an estimate, not a guarantee.

Initial configurable policy: request updates every **5 seconds**, accept fixes
up to **15 seconds old**, prefer GPS with reported accuracy **50 m or better**,
and allow network fallback after **30 seconds** without usable GPS. A disabled
or missing GPS provider allows immediate network fallback. GPS keeps running
during fallback. See [architecture and behaviour](docs/architecture.md).

The app retains the newest **1,000 points** in private SQLite storage and displays
the newest **100**. At a continuous five-second recording rate, retained history
covers approximately 83 minutes. This bounded test history is not a production
upload queue. Uninstalling/clearing app data also deletes it.

## Current limits

- This is a driver-started prototype: no boot start, automatic process restart,
  remote control, guaranteed delivery, or production fleet identity.
- A force-stop, reboot, OS process kill or device-specific power restriction can
  interrupt tracking. Open the app and press Start again. Test the actual fleet
  phones with the screen off before relying on this operationally.
- No sensor-based motion detection or adaptive update rate yet. Continuous GPS
  uses battery; test vehicle power and mounting/satellite visibility.
- Logging does not require internet. Network positioning depends on the device's
  provider and connectivity; map tiles require internet and may be cached.
- The existing osmdroid map is retained for this iteration. Its upstream is
  archived; replacement is tracked in [decisions and remaining work](docs/decisions.md).

## Repository documentation

- [Agent instructions](AGENTS.md)
- [Android Studio agent handoff and Windows setup](docs/handoff.md)
- [Architecture, functioning and data model](docs/architecture.md)
- [Development methodology](docs/methodology.md)
- [Automated checks and device test procedure](docs/testing.md)
- [GPSWOX setup and delivery](docs/gpswox.md)
- [Decisions and remaining work](docs/decisions.md)

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
