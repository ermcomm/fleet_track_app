package com.ermcomm.fleettrack

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import org.robolectric.shadows.ShadowAlertDialog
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
        assertEquals(activity.getString(R.string.sync_history), activity.findViewById<TextView>(R.id.sync_history).text)
        assertTrue(activity.findViewById<Button>(R.id.start_tracking).isShown)
        assertFalse(activity.findViewById<Button>(R.id.stop_tracking).isShown)
        screen.pause().stop().destroy()
    }

    @Test fun `device setup retains the tracker ID and allows removing a manually entered IMEI`() {
        val screen = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = screen.get()
        fun open(): AlertDialog {
            val panel = activity.layoutInflater.inflate(R.layout.dashboard, null)
            DeviceDetails(activity, panel) { it.run() }
            assertTrue(panel.findViewById<Button>(R.id.device_edit).performClick())
            return ShadowAlertDialog.getLatestAlertDialog()
        }
        val first = open()
        val suggested = first.findViewById<EditText>(R.id.tracker_id).text.toString()
        assertTrue(suggested.isNotBlank())
        first.dismiss()
        val editor = open()
        val tracker = editor.findViewById<EditText>(R.id.tracker_id)
        assertEquals(suggested, tracker.text.toString())
        tracker.setText("test-tracker")
        val imei = editor.findViewById<EditText>(R.id.manual_imei)
        imei.setText("123")
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertNotNull(imei.error)
        assertTrue(editor.isShowing)
        val sample = "0".repeat(15)
        imei.setText(sample)
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        val saved = open()
        assertEquals("test-tracker", saved.findViewById<EditText>(R.id.tracker_id).text.toString())
        val savedImei = saved.findViewById<EditText>(R.id.manual_imei)
        assertEquals(sample, savedImei.text.toString())
        savedImei.setText("")
        saved.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        val cleared = open()
        assertTrue(cleared.findViewById<EditText>(R.id.manual_imei).text.isEmpty())
        cleared.dismiss()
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
