package com.ermcomm.fleettrack

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint
import com.ermcomm.fleettrack.tracking.TrackingService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = TestFleetTrackApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class MainActivityTest {
    @Test fun `dashboard distinguishes zero speed from absent heading and keeps the fix when stopped`() {
        val app = RuntimeEnvironment.getApplication() as TestFleetTrackApplication
        shadowOf(Looper.getMainLooper()).idle()
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = screen.get()
        val fix = LocationFix(LocationSource.GPS, 0.0, 0.0, 1000L, 1000L, 4f, speedMetersPerSecond = 0f)
        app.repository.append(RecordedPoint("test", fix)) { fail("Storage error") }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(activity.getString(R.string.speed_value, 0.0), activity.findViewById<TextView>(R.id.speed).text)
        assertEquals(activity.getString(R.string.not_available), activity.findViewById<TextView>(R.id.heading).text)
        assertTrue(activity.findViewById<TextView>(R.id.fix_time).text.isNotBlank())
        assertTrue(activity.findViewById<Button>(R.id.start_tracking).isShown)
        assertFalse(activity.findViewById<Button>(R.id.stop_tracking).isShown)
        screen.pause().stop().destroy()
    }

    @Test fun `closing and recreating the screen preserves an active service`() {
        val app = RuntimeEnvironment.getApplication() as TestFleetTrackApplication
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(Looper.getMainLooper()).idle()
        val service = Robolectric.buildService(TrackingService::class.java).create()
        service.get().onStartCommand(Intent(app, TrackingService::class.java).setAction(TrackingService.ACTION_START), 0, 1)
        shadowOf(Looper.getMainLooper()).idle()
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertTrue(screen.get().findViewById<Button>(R.id.stop_tracking).isEnabled)
        assertFalse(screen.get().findViewById<Button>(R.id.start_tracking).isEnabled)
        screen.pause().stop().destroy()
        assertTrue(app.repository.snapshot.isTracking)
        val reopened = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertTrue(reopened.get().findViewById<Button>(R.id.stop_tracking).isEnabled)
        reopened.pause().stop().destroy()
        service.destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(app.repository.snapshot.isTracking)
    }

    @Test fun `approximate permission result shows instructions without starting service`() {
        val app = RuntimeEnvironment.getApplication() as TestFleetTrackApplication
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(Looper.getMainLooper()).idle()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<Button>(R.id.start_tracking).performClick()
        activity.onRequestPermissionsResult(
            1,
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            intArrayOf(PackageManager.PERMISSION_DENIED, PackageManager.PERMISSION_GRANTED),
        )
        assertFalse(app.repository.snapshot.isTracking)
        assertNull(shadowOf(activity).nextStartedService)
        assertEquals(activity.getString(R.string.precise_permission_required), activity.findViewById<TextView>(R.id.status).text.toString())
        controller.pause().stop().destroy()
    }
}
