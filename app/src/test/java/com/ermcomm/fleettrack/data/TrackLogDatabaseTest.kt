package com.ermcomm.fleettrack.data

import android.app.Application
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TrackLogDatabaseTest {
    private lateinit var database: TrackLogDatabase

    @Before fun setup() {
        RuntimeEnvironment.getApplication().deleteDatabase("track-log.db")
        database = TrackLogDatabase(RuntimeEnvironment.getApplication(), retentionLimit = 3)
    }

    @After fun teardown() { database.close() }

    private fun point(at: Long) = RecordedPoint("session-$at", LocationFix(
        source = LocationSource.GPS,
        latitude = -26.2,
        longitude = 28.0,
        timeMillis = 1_700_000_000_000 + at,
        elapsedRealtimeMillis = at,
        accuracyMeters = 10f,
    ))

    @Test fun `nullable measurements and units survive closing and reopening storage`() {
        val empty = point(1)
        val full = point(2).let { it.copy(fix = it.fix.copy(
            speedMetersPerSecond = 0f,
            bearingDegrees = 0f,
            altitudeMeters = -3.5,
            verticalAccuracyMeters = 7f,
            speedAccuracyMetersPerSecond = 0.25f,
            bearingAccuracyDegrees = 3f,
            isMock = true,
        )) }
        database.append(empty)
        database.append(full)
        database.close()
        database = TrackLogDatabase(RuntimeEnvironment.getApplication(), retentionLimit = 3)
        assertEquals(listOf(full, empty), database.readRecent())
    }

    @Test fun `retention removes oldest inserted points across sessions and limits displayed history`() {
        // Wall-clock timestamps can go backwards; insertion order still defines retention.
        listOf(50L, 40L, 30L, 20L, 10L).forEach { database.append(point(it)) }
        assertEquals(3, database.count())
        assertEquals(listOf(point(10), point(20), point(30)), database.readRecent())
        assertEquals(listOf(point(10), point(20)), database.readRecent(limit = 2))
    }

    @Test fun `clear removes history and permits another session`() {
        database.append(point(1))
        database.clear()
        assertEquals(0, database.count())
        assertTrue(database.readRecent().isEmpty())
        database.append(point(2))
        assertEquals(listOf(point(2)), database.readRecent())
    }
}
