# Decisions and remaining work

## 2026-12-23 — Kotlin tracking prototype

- Rewrite Java application code and Groovy Gradle scripts in Kotlin. Keep the
  existing Android API 23 minimum, SDK 35 target and Gradle/AGP baseline.
- Use a driver-started location foreground service with explicit Stop. Tracking
  does not depend on the activity/map remaining visible.
- Use explicit GPS-first selection with network fallback. Initial thresholds are
  tuning values for device testing, not guarantees of road-level accuracy.
- Record provider speed, course and ellipsoid altitude when present; retain
  uncertainty, original fix time, source, session ID and mock status.
- Use a private bounded SQLite test history; show the newest 100 of 1,000 points.
  No location upload or GPSWOX payload is invented for this iteration.
- Disable backup of test history, with explicit Android 12+ cloud and device
  transfer exclusions. Keep location measurements out of diagnostic console logs.
- Keep the existing map during the rewrite; plan replacement because osmdroid is
  archived. Map rendering is separate from recording.
- Use `START_NOT_STICKY` for this first manual-start prototype. A screen-off
  foreground session is supported by design; process-death/reboot recovery is
  not yet implemented. Evaluate supervised recovery before fleet deployment.

## 2026-12-23 — Driver dashboard

Keep the existing native views and service. Pin the relevant Start or Stop
action below both views. Separate current service status from the last saved
measurement and keep the point history scrollable. Preserve local-only logging.

## 2026-12-25 — Local device setup

Use an editable installation UUID and optional manual IMEI. Ordinary apps
have [restricted IMEI access on Android 10+](https://developer.android.com/about/versions/10/privacy/changes#non-resettable-device-ids).
No phone permission is requested. Confirm the instance's tracker protocol,
accepted identifier and acknowledgement semantics before building sync.

## 2026-12-26 — Opt-in OsmAnd delivery

The owner confirmed a self-hosted server, active OsmAnd listener and test
object. Use editable HTTPS form POST and explicit opt-in. Keep a separate
transactional SQLite queue and the last receipt per destination. Preserve
the existing recording cadence. Test a single approved point first, then
verify retries over mobile data. No live server acceptance is claimed.

## Remaining milestones

1. Complete the physical-phone test matrix, including an extended locked-screen
   drive, provider loss/recovery, stationary drift and battery consumption.
2. Tune cadence, GPS quality threshold and fallback timing from those results;
   consider motion-aware sampling and jump/plausibility filtering.
3. Verify HTTPS access, units, identity, response and storage on the test object.
4. Set offline capacity, rejection handling and duplicate policies before rollout.
5. Add appropriate recovery for OS process termination and operational visibility
   of tracking gaps, while retaining driver control.
6. Replace archived map dependency; review target SDK/store requirements and
   deployment/signing needs before distribution.

Validation results belong in [testing.md](testing.md); update this list as work lands.

## 2026-12-23 — Windows Android Studio handoff

- The owner will clone the committed repository into Windows and continue with an
  agent in Android Studio. No Windows copy or WSL directory move was performed.
- Preserve the pinned build baseline and select JDK 17 for Gradle independently
  of Studio's bundled runtime. Validate the Windows environment before upgrading
  build tools or changing application architecture.
- Capture onboarding context and the first-session checklist in [handoff.md](handoff.md).
  See [Windows validation](testing.md#windows-validation) for the follow-up.

## 2026-12-23 — Native Windows validation

- Keep the committed baseline. Validate the existing local Gradle and Android
  plugin edits separately without adopting or reverting them.
- Use the Windows SDK's adb on a separate port if the default port is occupied.
  This avoids disturbing the existing listener. No WSL tooling is required.
- Repeat the emulator checks on API 35 and run the physical-phone matrix before
  tuning tracking. GPSWOX still requires a confirmed protocol and configuration.
