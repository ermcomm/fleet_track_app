package com.ermcomm.fleettrack.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.ermcomm.fleettrack.FleetTrackApplication
import com.ermcomm.fleettrack.MainActivity
import com.ermcomm.fleettrack.R
import java.util.UUID

/** Owns a driver-started session independently of every activity instance. */
class TrackingService : Service() {
    private val repository get() = (application as FleetTrackApplication).repository
    private val config = TrackingConfig()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager
    private var selector: FixSelector? = null
    private var sessionId: String? = null
    private var running = false
    private var gpsEnabled = false
    private var networkEnabled = false
    private val subscribedProviders = mutableSetOf<String>()
    private var notificationStatus = 0

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!running) return
            val fix = location.toLocationFix() ?: return
            selector?.offer(fix, SystemClock.elapsedRealtime())
            evaluate()
        }

        override fun onProviderEnabled(provider: String) { refreshProviders() }

        override fun onProviderDisabled(provider: String) {
            when (provider) {
                LocationManager.GPS_PROVIDER -> selector?.discard(LocationSource.GPS)
                LocationManager.NETWORK_PROVIDER -> selector?.discard(LocationSource.NETWORK)
            }
            refreshProviders()
        }

        @Deprecated("Required for devices before Android 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            // Also detects permission/provider changes when no location callback is arriving.
            refreshProviders()
            if (running) handler.postDelayed(this, 1_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.tracking_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startTracking()
            ACTION_STOP -> stopTracking(R.string.tracking_stopped)
            else -> if (!running) stopSelf()
        }
        // No unattended restart/boot tracking in this driver-controlled prototype.
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // Checked here and on each provider refresh.
    private fun startTracking() {
        if (running) return
        if (!hasPreciseLocation()) {
            stopTracking(R.string.precise_permission_required)
            return
        }
        if (!repository.snapshot.logReady || repository.snapshot.configuring || repository.snapshot.sending) {
            stopTracking(R.string.log_not_ready)
            return
        }
        try {
            val notification = buildNotification(R.string.waiting_for_gps)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            stopTracking(R.string.start_failed)
            return
        } catch (_: IllegalStateException) {
            stopTracking(R.string.start_failed)
            return
        }
        running = true
        sessionId = UUID.randomUUID().toString()
        selector = FixSelector(SystemClock.elapsedRealtime(), config)
        notificationStatus = R.string.waiting_for_gps
        repository.setTracking(true, R.string.waiting_for_gps)
        handler.post(tick)
    }

    @SuppressLint("MissingPermission")
    private fun refreshProviders() {
        if (!running) return
        if (!hasPreciseLocation()) {
            stopTracking(R.string.precise_permission_required)
            return
        }
        try {
            // Subscribe even when a provider is disabled so enabling it resumes the session.
            val providers = locationManager.allProviders
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (provider in providers && provider !in subscribedProviders) {
                    locationManager.requestLocationUpdates(
                        provider, config.updateIntervalMillis, 0f, listener, Looper.getMainLooper(),
                    )
                    subscribedProviders += provider
                }
            }
            gpsEnabled = LocationManager.GPS_PROVIDER in subscribedProviders &&
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            networkEnabled = LocationManager.NETWORK_PROVIDER in subscribedProviders &&
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            if (!gpsEnabled) selector?.discard(LocationSource.GPS)
            if (!networkEnabled) selector?.discard(LocationSource.NETWORK)
            evaluate()
        } catch (_: SecurityException) {
            stopTracking(R.string.precise_permission_required)
        } catch (_: IllegalArgumentException) {
            stopTracking(R.string.provider_error)
        }
    }

    private fun evaluate() {
        if (!running) return
        val selection = selector?.select(SystemClock.elapsedRealtime(), gpsEnabled, networkEnabled) ?: return
        val status = when {
            !gpsEnabled && !networkEnabled -> R.string.providers_disabled
            selection.mode == TrackingMode.GPS -> R.string.tracking_gps
            selection.mode == TrackingMode.NETWORK -> R.string.tracking_network
            selection.mode == TrackingMode.WAITING_FOR_GPS -> R.string.waiting_for_gps
            else -> R.string.waiting_for_location
        }
        repository.setTracking(true, status)
        if (status != notificationStatus) {
            notificationStatus = status
            if (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) {
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(status))
            }
        }
        selection.fixToRecord?.let { fix ->
            val recordingSession = sessionId ?: return
            repository.append(RecordedPoint(recordingSession, fix)) {
                if (running && sessionId == recordingSession) stopTracking(R.string.log_error)
            }
        }
    }

    private fun hasPreciseLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun stopTracking(statusResource: Int) {
        releaseTracking()
        repository.setTracking(false, statusResource)
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun releaseTracking() {
        running = false
        handler.removeCallbacks(tick)
        try {
            locationManager.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Permission may have been revoked since registration.
        }
        subscribedProviders.clear()
        selector = null
        sessionId = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
    }

    @Suppress("DEPRECATION")
    private fun buildNotification(statusResource: Int): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder
            .setSmallIcon(R.drawable.ic_tracking)
            .setContentTitle(getString(R.string.tracking_notification_title))
            .setContentText(if (repository.snapshot.settings.enabled) {
                getString(R.string.upload_notification, getString(statusResource))
            } else getString(statusResource))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(Notification.PRIORITY_LOW)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_tracking), stop).build())
            .build()
    }

    override fun onDestroy() {
        val wasRunning = running
        releaseTracking()
        if (wasRunning) repository.setTracking(false, R.string.tracking_interrupted)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.ermcomm.fleettrack.START_TRACKING"
        const val ACTION_STOP = "com.ermcomm.fleettrack.STOP_TRACKING"
        private const val CHANNEL_ID = "vehicle_tracking"
        private const val NOTIFICATION_ID = 1
    }
}
