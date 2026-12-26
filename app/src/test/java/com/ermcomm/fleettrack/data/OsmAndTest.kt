package com.ermcomm.fleettrack.data

import android.app.Application
import android.content.Context
import android.os.Looper
import com.ermcomm.fleettrack.R
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class OsmAndTest {
    private val target = Destination("https://example.invalid:6055/", "sample")
    private val point = RecordedPoint("test", LocationFix(LocationSource.GPS, 0.0, 1.0, 1700000000000, 10, 4f))
    private val app get() = RuntimeEnvironment.getApplication()
    private val main get() = shadowOf(Looper.getMainLooper())
    private val direct = Executor { it.run() }

    @Before fun reset() {
        app.deleteDatabase("track-log.db")
        app.getSharedPreferences("device_details", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun `form uses provider time escapes ID and omits unknowns`() {
        assertEquals("id=a%26b%2B1&timestamp=1700000000000&lat=0.0&lon=1.0&accuracy=4.0",
            OsmAnd.form("a&b+1", point.fix))
        val body = OsmAnd.form("sample", point.fix.copy(
            speedMetersPerSecond = 10f, bearingDegrees = 0f, altitudeMeters = -2.0))
        assertTrue(body.contains("bearing=0.0&altitude=-2.0"))
        assertEquals(19.4384, body.substringAfter("speed=").substringBefore("&").toDouble(), 0.001)
    }

    @Test fun `only a secure tracker address and understood response are accepted`() {
        assertTrue(Destination.validEndpoint("https://example.invalid/osmand/"))
        listOf("http://example.invalid", "https://user@example.invalid", "https://example.invalid:99999",
            "https://example.invalid/?id=a", "https://example.invalid/#test", "https://").forEach {
            assertFalse(Destination.validEndpoint(it))
        }
        assertEquals(DeliveryResult.ACCEPTED, OsmAnd.response(200, ""))
        assertEquals(DeliveryResult.ACCEPTED, OsmAnd.response(200, "OK\n"))
        assertEquals(DeliveryResult.UNEXPECTED, OsmAnd.response(200, "<html>Login</html>"))
        assertEquals(DeliveryResult.REJECTED, OsmAnd.response(302, ""))
        assertEquals(DeliveryResult.REJECTED, OsmAnd.response(400, ""))
    }

    @Test fun `v1 upgrade retains local history without queuing it`() {
        TrackLogDatabase(app).use {
            it.append(point)
            it.writableDatabase.execSQL("DROP TABLE deliveries")
            it.writableDatabase.version = 1
        }
        TrackLogDatabase(app).use {
            assertEquals(listOf(point), it.readRecent())
            assertEquals(QueueState(), it.queue(target))
        }
    }

    @Test fun `pending rows survive pruning and clear and cannot be redirected`() {
        val other = target.copy(tracker = "other")
        TrackLogDatabase(app, 1).use {
            it.append(point, target)
            it.append(point.copy(sessionId = "second"), target)
            it.clear()
        }
        TrackLogDatabase(app).use {
            assertNull(it.next(other))
            assertEquals(2, it.queue(other).otherPending)
            val first = it.next(target)!!
            assertEquals(point, first.point)
            it.acknowledge(other, first, 50)
            assertEquals(2, it.queue(target).pending)
            it.acknowledge(target, first, 51)
            assertEquals(51L, it.queue(target).last?.acceptedAt)
            assertEquals("second", it.next(target)?.point?.sessionId)
            assertNull(it.queue(other).last)
            it.clearDeliveryData()
            assertEquals(QueueState(), it.queue(target))
        }
    }

    private fun settings(enabled: Boolean) {
        app.getSharedPreferences("device_details", Context.MODE_PRIVATE).edit()
            .putString("tracker_id", target.tracker).putString("endpoint", target.endpoint)
            .putBoolean("uploads", enabled).commit()
    }

    @Test fun `failed automatic upload retries in order and stop suspends further attempts`() {
        settings(true)
        var attempts = 0
        val repo = TrackingRepository(app, direct, direct) { _, _ ->
            attempts++
            if (attempts == 1) DeliveryResult.TIMEOUT else DeliveryResult.ACCEPTED
        }
        main.idle()
        repo.setTracking(true, R.string.tracking_gps)
        repo.append(point) { fail() }
        main.idle()
        assertEquals(1, repo.snapshot.queue.pending)
        assertNull(repo.snapshot.queue.last)
        repo.setTracking(false, R.string.tracking_stopped)
        main.idleFor(1, TimeUnit.MINUTES)
        assertEquals(1, attempts)
        repo.setTracking(true, R.string.tracking_gps)
        main.idle()
        assertEquals(2, attempts)
        assertEquals(0, repo.snapshot.queue.pending)
        assertEquals(point, repo.snapshot.queue.last?.point)
    }

    @Test fun `new points cannot bypass backoff and a successful retry drains the queue oldest first`() {
        settings(true)
        val times = mutableListOf<Long>()
        val repo = TrackingRepository(app, direct, direct) { _, fix ->
            times.add(fix.timeMillis)
            if (times.size == 1) DeliveryResult.NETWORK else DeliveryResult.ACCEPTED
        }
        main.idle()
        repo.setTracking(true, R.string.tracking_gps)
        val second = point.copy(fix = point.fix.copy(timeMillis = point.fix.timeMillis + 5000))
        repo.append(point) { fail() }
        main.idle()
        repo.append(second) { fail() }
        main.idleFor(4, TimeUnit.SECONDS)
        assertEquals(1, times.size)
        assertEquals(2, repo.snapshot.queue.pending)
        main.idleFor(1, TimeUnit.SECONDS)
        assertEquals(listOf(point.fix.timeMillis, point.fix.timeMillis, second.fix.timeMillis), times)
        assertEquals(0, repo.snapshot.queue.pending)
        assertEquals(second, repo.snapshot.queue.last?.point)
    }

    @Test fun `disabled uploads require a manual action and never backfill history`() {
        settings(false)
        var attempts = 0
        val repo = TrackingRepository(app, direct, direct) { _, _ ->
            attempts++
            DeliveryResult.ACCEPTED
        }
        main.idle()
        repo.setTracking(true, R.string.tracking_gps)
        repo.append(point) { fail() }
        main.idle()
        assertEquals(0, attempts)
        assertEquals(QueueState(), repo.snapshot.queue)
        repo.setTracking(false, R.string.tracking_stopped)
        repo.sendOnce(point)
        main.idle()
        assertEquals(1, attempts)
        assertEquals(point, repo.snapshot.queue.last?.point)
    }
}
