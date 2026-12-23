package com.ermcomm.fleettrack.tracking

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.ermcomm.fleettrack.R
import com.ermcomm.fleettrack.TestFleetTrackApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowLocationManager
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestFleetTrackApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class TrackingServiceTest {
    private lateinit var app: TestFleetTrackApplication
    private lateinit var controller: ServiceController<TrackingService>
    private lateinit var locations: ShadowLocationManager
    private val main get() = shadowOf(Looper.getMainLooper())
    private val service get() = controller.get()

    @Before fun setup() {
        app = RuntimeEnvironment.getApplication() as TestFleetTrackApplication
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        main.idle()
        controller = Robolectric.buildService(TrackingService::class.java).create()
    }

    @After fun teardown() {
        controller.destroy()
        main.idle()
    }

    private fun command(action: String): Int {
        val result = service.onStartCommand(Intent(app, TrackingService::class.java).setAction(action), 0, 1)
        main.idle()
        return result
    }

    private fun emit(provider: String = LocationManager.GPS_PROVIDER) {
        locations.simulateLocation(Location(provider).apply {
            latitude = -26.2
            longitude = 28.0
            accuracy = 8f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            speed = 12f
            bearing = 90f
            altitude = 1_600.0
        })
        main.idle()
    }

    @Test fun `service records without an activity and uses a location foreground notification`() {
        assertEquals(Service.START_NOT_STICKY, command(TrackingService.ACTION_START))
        assertTrue(app.repository.snapshot.isTracking)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION, service.foregroundServiceType)
        val notification = shadowOf(service).lastForegroundNotification
        assertNotNull(notification)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(TrackingService.ACTION_STOP, shadowOf(notification.actions.single().actionIntent).savedIntent.action)
        emit()
        main.idleFor(Duration.ofSeconds(5))
        emit()
        assertEquals(2, app.repository.snapshot.storedCount)
        assertEquals(12f, app.repository.snapshot.points.first().fix.speedMetersPerSecond!!, 0f)
    }

    @Test fun `stop removes location requests and prevents subsequent recording`() {
        command(TrackingService.ACTION_START)
        emit()
        command(TrackingService.ACTION_STOP)
        assertFalse(app.repository.snapshot.isTracking)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertTrue(locations.getLegacyLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        assertTrue(locations.getLegacyLocationRequests(LocationManager.NETWORK_PROVIDER).isEmpty())
        main.idleFor(Duration.ofSeconds(10))
        emit()
        assertEquals(1, app.repository.snapshot.storedCount)
    }

    @Test fun `approximate-only permission cannot start vehicle tracking`() {
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        command(TrackingService.ACTION_START)
        assertFalse(app.repository.snapshot.isTracking)
        assertEquals(R.string.precise_permission_required, app.repository.snapshot.statusResource)
        assertNull(shadowOf(service).lastForegroundNotification)
    }

    @Test fun `permission revocation stops an already running session`() {
        command(TrackingService.ACTION_START)
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        main.idleFor(Duration.ofSeconds(1))
        assertFalse(app.repository.snapshot.isTracking)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    @Test fun `duplicate start preserves session and a stop start creates a new session`() {
        command(TrackingService.ACTION_START)
        emit()
        val firstSession = app.repository.snapshot.points.first().sessionId
        command(TrackingService.ACTION_START)
        assertEquals(1, locations.getLegacyLocationRequests(LocationManager.GPS_PROVIDER).size)
        main.idleFor(Duration.ofSeconds(5))
        emit()
        assertEquals(firstSession, app.repository.snapshot.points.first().sessionId)
        command(TrackingService.ACTION_STOP)
        command(TrackingService.ACTION_START)
        main.idleFor(Duration.ofSeconds(5))
        emit()
        assertNotEquals(firstSession, app.repository.snapshot.points.first().sessionId)
    }

    @Test fun `network arriving first waits for grace and GPS is preferred when it returns`() {
        command(TrackingService.ACTION_START)
        emit(LocationManager.NETWORK_PROVIDER)
        assertEquals(0, app.repository.snapshot.storedCount)
        main.idleFor(Duration.ofSeconds(30))
        emit(LocationManager.NETWORK_PROVIDER)
        assertEquals(LocationSource.NETWORK, app.repository.snapshot.points.first().fix.source)
        main.idleFor(Duration.ofSeconds(5))
        emit()
        assertEquals(LocationSource.GPS, app.repository.snapshot.points.first().fix.source)
    }

    @Test fun `disabled providers report status and resume without another Start`() {
        command(TrackingService.ACTION_START)
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        main.idle()
        assertTrue(app.repository.snapshot.isTracking)
        assertEquals(R.string.providers_disabled, app.repository.snapshot.statusResource)
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        main.idle()
        emit(LocationManager.NETWORK_PROVIDER)
        assertEquals(LocationSource.NETWORK, app.repository.snapshot.points.first().fix.source)
        main.idleFor(Duration.ofSeconds(5))
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        main.idle()
        emit()
        assertEquals(LocationSource.GPS, app.repository.snapshot.points.first().fix.source)
    }

    @Test fun `null restart intent never silently starts tracking`() {
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        main.idle()
        assertFalse(app.repository.snapshot.isTracking)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun `log cannot be cleared during an active session`() {
        command(TrackingService.ACTION_START)
        emit()
        app.repository.clear()
        main.idle()
        assertEquals(1, app.repository.snapshot.storedCount)
        command(TrackingService.ACTION_STOP)
        app.repository.clear()
        main.idle()
        assertEquals(0, app.repository.snapshot.storedCount)
    }
}
