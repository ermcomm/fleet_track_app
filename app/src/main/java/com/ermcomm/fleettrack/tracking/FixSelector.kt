package com.ermcomm.fleettrack.tracking

enum class TrackingMode { WAITING_FOR_GPS, GPS, NETWORK, UNAVAILABLE }

data class Selection(val mode: TrackingMode, val fixToRecord: LocationFix? = null)

/** Pure Kotlin policy. All times used for age/intervals are monotonic, never wall clock. */
class FixSelector(
    private val startedAtMillis: Long,
    private val config: TrackingConfig = TrackingConfig(),
) {
    private var gps: LocationFix? = null
    private var network: LocationFix? = null
    private var lastGoodGpsAt: Long? = null
    private var lastRecordedAt: Long? = null
    private var lastRecordedFixAt = Long.MIN_VALUE

    fun offer(fix: LocationFix, nowMillis: Long) {
        if (!isFresh(fix, nowMillis) || !fix.latitude.isFinite() ||
            !fix.longitude.isFinite() || fix.latitude !in -90.0..90.0 ||
            fix.longitude !in -180.0..180.0 || fix.timeMillis <= 0 ||
            !fix.accuracyMeters.isFinite() || fix.accuracyMeters < 0
        ) return

        when (fix.source) {
            LocationSource.GPS -> {
                if (fix.accuracyMeters > config.maxGpsAccuracyMeters) return
                if (fix.elapsedRealtimeMillis <= (gps?.elapsedRealtimeMillis ?: Long.MIN_VALUE)) return
                gps = fix
                lastGoodGpsAt = fix.elapsedRealtimeMillis
            }
            LocationSource.NETWORK -> {
                if (fix.elapsedRealtimeMillis <= (network?.elapsedRealtimeMillis ?: Long.MIN_VALUE)) return
                network = fix
            }
        }
    }

    fun discard(source: LocationSource) {
        when (source) {
            LocationSource.GPS -> gps = null
            LocationSource.NETWORK -> network = null
        }
    }

    fun select(nowMillis: Long, gpsEnabled: Boolean, networkEnabled: Boolean): Selection {
        val goodGps = gps?.takeIf { gpsEnabled && isFresh(it, nowMillis) }
        val waitingForGps = gpsEnabled &&
            nowMillis - (lastGoodGpsAt ?: startedAtMillis) < config.gpsFallbackAfterMillis
        val candidate: LocationFix?
        val mode: TrackingMode
        when {
            goodGps != null -> {
                candidate = goodGps
                mode = TrackingMode.GPS
            }
            waitingForGps -> return Selection(TrackingMode.WAITING_FOR_GPS)
            else -> {
                candidate = network?.takeIf { networkEnabled && isFresh(it, nowMillis) }
                mode = if (candidate == null) TrackingMode.UNAVAILABLE else TrackingMode.NETWORK
            }
        }
        if (candidate == null || candidate.elapsedRealtimeMillis <= lastRecordedFixAt ||
            lastRecordedAt?.let { nowMillis - it < config.updateIntervalMillis } == true
        ) return Selection(mode)

        lastRecordedAt = nowMillis
        lastRecordedFixAt = candidate.elapsedRealtimeMillis
        return Selection(mode, candidate)
    }

    private fun isFresh(fix: LocationFix, nowMillis: Long): Boolean =
        fix.elapsedRealtimeMillis >= 0 &&
            nowMillis - fix.elapsedRealtimeMillis in 0..config.maxFixAgeMillis
}
