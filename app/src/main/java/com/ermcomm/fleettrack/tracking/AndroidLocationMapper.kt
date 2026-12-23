package com.ermcomm.fleettrack.tracking

import android.location.Location
import android.location.LocationManager
import android.os.Build

/** Heading is course over ground; altitude is above the WGS84 ellipsoid, not sea level. */
@Suppress("DEPRECATION")
fun Location.toLocationFix(): LocationFix? {
    val source = when (provider) {
        LocationManager.GPS_PROVIDER -> LocationSource.GPS
        LocationManager.NETWORK_PROVIDER -> LocationSource.NETWORK
        else -> return null
    }
    if (!hasAccuracy()) return null
    return LocationFix(
        source = source,
        latitude = latitude,
        longitude = longitude,
        timeMillis = time,
        elapsedRealtimeMillis = elapsedRealtimeNanos / 1_000_000,
        accuracyMeters = accuracy,
        speedMetersPerSecond = if (hasSpeed()) speed.nonNegativeOrNull() else null,
        bearingDegrees = if (hasBearing()) bearing.takeIf { it.isFinite() && it >= 0 && it < 360 } else null,
        altitudeMeters = if (hasAltitude()) altitude.takeIf { it.isFinite() } else null,
        verticalAccuracyMeters = if (Build.VERSION.SDK_INT >= 26 && hasVerticalAccuracy()) {
            verticalAccuracyMeters.nonNegativeOrNull()
        } else null,
        speedAccuracyMetersPerSecond = if (Build.VERSION.SDK_INT >= 26 && hasSpeedAccuracy()) {
            speedAccuracyMetersPerSecond.nonNegativeOrNull()
        } else null,
        bearingAccuracyDegrees = if (Build.VERSION.SDK_INT >= 26 && hasBearingAccuracy()) {
            bearingAccuracyDegrees.nonNegativeOrNull()
        } else null,
        isMock = if (Build.VERSION.SDK_INT >= 31) isMock else isFromMockProvider,
    )
}

private fun Float.nonNegativeOrNull(): Float? = takeIf { it.isFinite() && it >= 0 }
