package com.ermcomm.fleettrack.tracking

import android.app.Application
import android.location.Location
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidLocationMapperTest {
    private fun location(provider: String = "gps") = Location(provider).apply {
        latitude = -26.2
        longitude = 28.0
        time = 1_700_000_000_000
        elapsedRealtimeNanos = 5_000_000_000
        accuracy = 8f
    }

    @Test fun `absent measurements stay null including on network fallback`() {
        val fix = location("network").toLocationFix()!!
        assertEquals(LocationSource.NETWORK, fix.source)
        assertNull(fix.speedMetersPerSecond)
        assertNull(fix.bearingDegrees)
        assertNull(fix.altitudeMeters)
        assertNull(fix.verticalAccuracyMeters)
        assertNull(fix.speedAccuracyMetersPerSecond)
        assertNull(fix.bearingAccuracyDegrees)
    }

    @Test fun `reported motion altitude uncertainty and mock flag survive conversion`() {
        val original = location().apply {
            speed = 12.5f
            bearing = 270f
            altitude = -10.0
            verticalAccuracyMeters = 14f
            speedAccuracyMetersPerSecond = 0.5f
            bearingAccuracyDegrees = 4f
            isMock = true
        }
        val fix = original.toLocationFix()!!
        assertEquals(12.5f, fix.speedMetersPerSecond!!, 0f)
        assertEquals(270f, fix.bearingDegrees!!, 0f)
        assertEquals(-10.0, fix.altitudeMeters!!, 0.0)
        assertEquals(14f, fix.verticalAccuracyMeters!!, 0f)
        assertEquals(0.5f, fix.speedAccuracyMetersPerSecond!!, 0f)
        assertEquals(4f, fix.bearingAccuracyDegrees!!, 0f)
        assertEquals(5_000L, fix.elapsedRealtimeMillis)
        assertEquals(original.time, fix.timeMillis)
        assertTrue(fix.isMock)
    }

    @Test fun `valid zero measurements are preserved`() {
        val fix = location().apply { speed = 0f; bearing = 0f; altitude = 0.0 }.toLocationFix()!!
        assertEquals(0f, fix.speedMetersPerSecond!!, 0f)
        assertEquals(0f, fix.bearingDegrees!!, 0f)
        assertEquals(0.0, fix.altitudeMeters!!, 0.0)
    }

    @Test fun `unknown providers and missing accuracy are rejected`() {
        assertNull(location("passive").toLocationFix())
        assertNull(location().apply { removeAccuracy() }.toLocationFix())
    }

    @Test fun `invalid optional measurements become absent`() {
        val fix = location().apply { speed = Float.NaN; altitude = Double.NaN }.toLocationFix()!!
        assertNull(fix.speedMetersPerSecond)
        assertNull(fix.altitudeMeters)
    }

    @Test @Config(sdk = [23])
    fun `Android 6 mapping does not call newer uncertainty APIs`() {
        val fix = location().apply { speed = 5f; bearing = 90f; altitude = 100.0 }.toLocationFix()!!
        assertEquals(5f, fix.speedMetersPerSecond!!, 0f)
        assertNull(fix.speedAccuracyMetersPerSecond)
        assertNull(fix.verticalAccuracyMeters)
        assertFalse(fix.isMock)
    }
}
