# Architecture and functioning

## Components

```text
Driver Start / Stop
        |
MainActivity (Kotlin, XML views) <---- observes ---- TrackingRepository
        |                                               ^
TrackingService (location foreground service)            |
        |                                               |
Android LocationManager: GPS + network                   |
        |                                               |
AndroidLocationMapper -> FixSelector -> RecordedPoint ---+
                                                        |
                                             serial storage executor
                                                        |
                                                TrackLogDatabase
```

- `MainActivity` owns permissions and screen rendering. It never owns location
  subscriptions. Recreating or hiding it does not stop tracking. The log is the
  default view; the map shows the **last recorded** point, including its fix time.
- `TrackingService` promotes itself to a foreground service before requesting
  updates. It owns the session UUID, listeners, one-second housekeeping callback,
  selection policy and ongoing notification. Commands are idempotent while running.
- `AndroidLocationMapper` turns Android locations into plain Kotlin values,
  retaining optional values only when the relevant `has...()` flag is true and
  the value is finite/valid. Unknown providers and missing horizontal accuracy
  are not accepted.
- `FixSelector` is Android-independent. It chooses the source, checks quality,
  prevents duplicate/out-of-order recording and limits recording frequency.
- `TrackingRepository` is application-scoped. State and observers live on the
  main thread; its single storage executor serializes SQLite work. An insert
  failure stops the active session instead of claiming locations are saved.
- `TrackLogDatabase` keeps a rolling private history. Each append and retention
  prune shares a transaction with any opted-in delivery. Schema v2 adds
  deliveries and an index without modifying or copying v1 history.

## GPS-first selection

Defaults live in `tracking/LocationFix.kt` (`TrackingConfig`), not in the UI.

| Setting | Initial value | Meaning |
| --- | --- | --- |
| Update request / minimum record interval | 5,000 ms | Requested provider cadence and minimum elapsed time between recorded points |
| Maximum accepted fix age | 15,000 ms | Reject stale and future monotonic timestamps |
| GPS fallback grace | 30,000 ms | From session start, or the fix time of the last usable GPS sample |
| Maximum GPS horizontal error estimate | 50 m | A GPS sample with a larger reported radius is not usable for this policy |

1. Subscribe to both named providers when present, including while disabled so
   re-enabling location can resume the same session. Network fixes are cached,
   not immediately recorded when GPS has priority.
2. Validate finite/ranged coordinates, positive wall-clock fix timestamp,
   monotonic freshness and nonnegative finite horizontal accuracy.
3. Prefer a fresh GPS sample meeting the accuracy threshold, regardless of which
   provider answered first. A poor GPS sample does not refresh the grace period.
4. If no usable GPS is available, wait until the grace period expires. If GPS is
   disabled/missing, allow network fallback immediately. This is still precise
   *permission* with a network *source*, not an approximate-only permission mode.
5. Accept a fresh network fix during fallback. No street-level accuracy is
   assumed; keep and display its reported error estimate. Keep listening for GPS.
6. Prefer GPS again as soon as it is usable; recording still respects the
   five-second interval. If neither source is fresh, record nothing.
7. Never record the same or an older monotonic fix timestamp within a session.
   Repeated housekeeping callbacks cannot turn one fix into multiple points.

The age/fallback/throttle decisions use elapsed realtime since boot, not phone
wall-clock time. Persisted UTC epoch milliseconds are the provider's fix time,
not the time an upload or UI render occurred. Display uses the phone's locale and
timezone. New sessions reset the selector; persisted elapsed timestamps are never
used to compare fixes across boots or sessions.

The one-second callback reevaluates cached fixes and provider/permission state;
it is not a guarantee of a one-second Android wakeup. Requested location cadence
is also not a delivery guarantee. The app does not hold a permanent wake lock.

## Lifecycle and permissions

The activity starts the service only following Start and while resumed. Runtime
permission dialogs finish before the service starts. Required manifest permissions
are fine/coarse location, foreground service, foreground location service and
notifications (runtime on Android 13+). `ACCESS_BACKGROUND_LOCATION` is not
requested: the driver starts a location foreground service while the app is visible.

The ongoing notification opens the app and supplies a Stop action. Stop removes
callbacks/subscriptions and the notification, then stops the service. Already
accepted writes finish on the storage executor; later locations are ignored.
Clear is disabled while tracking, and clearing is serialized after pending writes.

`START_NOT_STICKY` deliberately requires another driver Start after process death.
No boot receiver or persisted "tracking active" flag exists, so the UI does not
claim to be tracking after a new process launches. `stopWithTask=false` allows
an existing session to continue when the task is dismissed, subject to the OS and
manufacturer. A force-stop is not an ordinary screen-off event.

Revoking precise permission stops tracking (Android may instead kill the process).
Disabling location providers keeps the session active and reports the issue; it
can resume when providers return. Both provider state and notification text are
updated without inventing points.

## Data semantics and retention

`RecordedPoint` contains a session UUID and `LocationFix`:

| Field | Unit / semantics |
| --- | --- |
| `latitude`, `longitude` | WGS84 degrees |
| `timeMillis` | Provider fix time, Unix epoch milliseconds |
| `elapsedRealtimeMillis` | Monotonic fix time within this boot |
| `source` | `GPS` or `NETWORK` |
| `accuracyMeters` | Android's estimated horizontal accuracy radius |
| `speedMetersPerSecond` | Nullable speed; UI converts to km/h |
| `bearingDegrees` | Nullable course over ground, degrees clockwise from north |
| `altitudeMeters` | Nullable height above WGS84 reference ellipsoid |
| `verticalAccuracyMeters` | Nullable reported vertical uncertainty (Android 8+) |
| `speedAccuracyMetersPerSecond` | Nullable reported speed uncertainty (Android 8+) |
| `bearingAccuracyDegrees` | Nullable reported bearing uncertainty (Android 8+) |
| `isMock` | Provider marks the fix as mock; displayed, not silently removed |

Heading is direction of travel, not phone orientation. Stationary bearing is not
guaranteed useful. Altitude is not silently converted to mean sea level. Network
fixes often omit motion/altitude values. Absence remains null in the database and
N/A in the UI; real zero values and negative altitude are preserved.

Storage is `track-log.db` in the app-private database directory. Retain 1,000
points across sessions; show the newest 100 ordered by insertion ID descending.
SQLite uses nullable measurement columns and an auto-increment row ID. Android
backup is disabled; Android 12+ extraction rules also exclude app storage from
cloud backup and device transfer. Coordinates are not written to Logcat or console logs.

## Device details

The dashboard's `DeviceDetails` stores an editable tracker UUID suggestion and
optional manually supplied IMEI in app-private `device_details` preferences.
One background executor serializes reads and writes across screen recreation.
The IMEI field checks for 15 digits only. Identifiers are masked in the summary
and readable in the editor. They are independent of session IDs and log
retention. No sync timestamp or sent payload is inferred from a local fix.

## Map and optional transport

The original osmdroid 6.1.20 / OpenStreetMap view remains separate from tracking.
The library is [archived](https://github.com/osmdroid/osmdroid/blob/master/README.md).
Keep it isolated and replace it before production. Map tile requests can disclose
the viewed map area to the tile provider. Switching views never initiates a send.

The service drives automatic uploads through repository session state. The
repository owns a single in-flight request and schedules retries on the main
handler. Storage and HTTPS run on separate serial executors. The device editor
persists the endpoint and opt-in alongside the Tracker ID. Pending and accepted
rows in deliveries include the original point, destination, stable insertion ID
and nullable acknowledgement time. See [delivery details](gpswox.md).

## Platform references

- [Android location permissions and screen-off foreground services](https://developer.android.com/develop/sensors-and-location/location/permissions)
- [Location foreground service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#location)
- [Location measurement semantics](https://developer.android.com/reference/android/location/Location)
- [Named location providers](https://developer.android.com/reference/android/location/LocationManager)
