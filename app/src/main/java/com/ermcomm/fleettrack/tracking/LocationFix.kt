package com.ermcomm.fleettrack.tracking

enum class LocationSource { GPS, NETWORK }

/** Provider measurements. Optional measurements stay null, never invented as zero. */
data class LocationFix(
    val source: LocationSource,
    val latitude: Double,
    val longitude: Double,
    val timeMillis: Long,
    val elapsedRealtimeMillis: Long,
    val accuracyMeters: Float,
    val speedMetersPerSecond: Float? = null,
    val bearingDegrees: Float? = null,
    val altitudeMeters: Double? = null,
    val verticalAccuracyMeters: Float? = null,
    val speedAccuracyMetersPerSecond: Float? = null,
    val bearingAccuracyDegrees: Float? = null,
    val isMock: Boolean = false,
)

data class RecordedPoint(val sessionId: String, val fix: LocationFix)

data class TrackingConfig(
    val updateIntervalMillis: Long = 5_000,
    val gpsFallbackAfterMillis: Long = 30_000,
    val maxFixAgeMillis: Long = 15_000,
    val maxGpsAccuracyMeters: Float = 50f,
) {
    init {
        require(updateIntervalMillis > 0)
        require(gpsFallbackAfterMillis > 0)
        require(maxFixAgeMillis > 0)
        require(maxGpsAccuracyMeters.isFinite() && maxGpsAccuracyMeters > 0)
    }
}
