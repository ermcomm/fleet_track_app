package com.ermcomm.fleettrack.tracking

import org.junit.Assert.*
import org.junit.Test

class FixSelectorTest {
    private fun fix(source: LocationSource, at: Long, accuracy: Float = 10f) = LocationFix(
        source = source,
        latitude = -26.2041,
        longitude = 28.0473,
        timeMillis = 1_700_000_000_000 + at,
        elapsedRealtimeMillis = at,
        accuracyMeters = accuracy,
    )

    @Test fun `network arriving first cannot beat qualifying GPS during acquisition`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.NETWORK, 1_000), 1_000)
        assertEquals(Selection(TrackingMode.WAITING_FOR_GPS), selector.select(1_000, true, true))
        val gps = fix(LocationSource.GPS, 2_000)
        selector.offer(gps, 2_000)
        assertEquals(Selection(TrackingMode.GPS, gps), selector.select(2_000, true, true))
    }

    @Test fun `fallback begins at grace boundary and uses a fresh cached network fix`() {
        val selector = FixSelector(0)
        val network = fix(LocationSource.NETWORK, 29_000, 800f)
        selector.offer(network, 29_000)
        assertNull(selector.select(29_999, true, true).fixToRecord)
        assertEquals(Selection(TrackingMode.NETWORK, network), selector.select(30_000, true, true))
    }

    @Test fun `poor GPS never extends the fallback timer`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.GPS, 29_000, 51f), 29_000)
        val network = fix(LocationSource.NETWORK, 30_000)
        selector.offer(network, 30_000)
        assertEquals(network, selector.select(30_000, true, true).fixToRecord)
    }

    @Test fun `GPS accuracy threshold is inclusive`() {
        val selector = FixSelector(0)
        val gps = fix(LocationSource.GPS, 1_000, 50f)
        selector.offer(gps, 1_000)
        assertEquals(gps, selector.select(1_000, true, true).fixToRecord)
    }

    @Test fun `GPS loss falls back based on fix time then GPS takes over again`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.GPS, 5_000), 5_000)
        assertEquals(TrackingMode.GPS, selector.select(5_000, true, true).mode)
        selector.offer(fix(LocationSource.NETWORK, 34_000), 34_000)
        assertEquals(TrackingMode.WAITING_FOR_GPS, selector.select(34_999, true, true).mode)
        assertEquals(TrackingMode.NETWORK, selector.select(35_000, true, true).mode)
        val restoredGps = fix(LocationSource.GPS, 40_000)
        selector.offer(restoredGps, 40_000)
        selector.offer(fix(LocationSource.NETWORK, 40_001), 40_001)
        assertEquals(Selection(TrackingMode.GPS, restoredGps), selector.select(40_001, true, true))
    }

    @Test fun `disabled GPS allows immediate network and disabled providers cannot emit`() {
        val selector = FixSelector(0)
        val network = fix(LocationSource.NETWORK, 1_000)
        selector.offer(network, 1_000)
        assertEquals(TrackingMode.UNAVAILABLE, selector.select(1_000, false, false).mode)
        assertEquals(network, selector.select(1_000, false, true).fixToRecord)
    }

    @Test fun `one fix is not recorded repeatedly and cadence retains the newest candidate`() {
        val selector = FixSelector(0)
        val first = fix(LocationSource.GPS, 1_000)
        selector.offer(first, 1_000)
        assertEquals(first, selector.select(1_000, true, true).fixToRecord)
        assertNull(selector.select(6_000, true, true).fixToRecord)
        val second = fix(LocationSource.GPS, 6_001)
        selector.offer(second, 6_001)
        assertEquals(second, selector.select(6_001, true, true).fixToRecord)
        selector.offer(fix(LocationSource.GPS, 7_000), 7_000)
        assertNull(selector.select(7_000, true, true).fixToRecord)
        val latest = fix(LocationSource.GPS, 8_000)
        selector.offer(latest, 8_000)
        assertNull(selector.select(11_000, true, true).fixToRecord)
        assertEquals(latest, selector.select(11_001, true, true).fixToRecord)
    }

    @Test fun `stale future and malformed locations cannot be recorded`() {
        val invalid = listOf(
            fix(LocationSource.NETWORK, 14_999),
            fix(LocationSource.NETWORK, 30_001),
            fix(LocationSource.NETWORK, -1),
            fix(LocationSource.NETWORK, 30_000).copy(latitude = Double.NaN),
            fix(LocationSource.NETWORK, 30_000).copy(latitude = 91.0),
            fix(LocationSource.NETWORK, 30_000).copy(longitude = -181.0),
            fix(LocationSource.NETWORK, 30_000).copy(longitude = Double.POSITIVE_INFINITY),
            fix(LocationSource.NETWORK, 30_000).copy(accuracyMeters = Float.NaN),
            fix(LocationSource.NETWORK, 30_000).copy(accuracyMeters = -1f),
            fix(LocationSource.NETWORK, 30_000).copy(timeMillis = 0),
        )
        invalid.forEach { candidate ->
            val selector = FixSelector(0)
            selector.offer(candidate, 30_000)
            assertNull(candidate.toString(), selector.select(30_000, true, true).fixToRecord)
        }
    }

    @Test fun `cached fixes expire even if no new provider callback arrives`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.NETWORK, 1_000), 1_000)
        assertEquals(Selection(TrackingMode.UNAVAILABLE), selector.select(30_000, true, true))
    }

    @Test fun `out of order fixes never move the recorded timeline backwards`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.NETWORK, 30_000), 30_000)
        assertNotNull(selector.select(30_000, true, true).fixToRecord)
        selector.offer(fix(LocationSource.GPS, 29_000), 35_000)
        assertNull(selector.select(35_000, true, true).fixToRecord)
        val newer = fix(LocationSource.GPS, 36_000)
        selector.offer(newer, 36_000)
        assertEquals(newer, selector.select(36_000, true, true).fixToRecord)
    }

    @Test fun `wall clock changes do not affect freshness or grace`() {
        val selector = FixSelector(0)
        val gps = fix(LocationSource.GPS, 1_000).copy(timeMillis = 42)
        selector.offer(gps, 1_000)
        assertEquals(gps, selector.select(1_000, true, true).fixToRecord)
        val later = fix(LocationSource.GPS, 6_000).copy(timeMillis = 1)
        selector.offer(later, 6_000)
        assertEquals(later, selector.select(6_000, true, true).fixToRecord)
    }

    @Test fun `GPS source preference still respects minimum recording interval`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.NETWORK, 30_000), 30_000)
        assertNotNull(selector.select(30_000, true, true).fixToRecord)
        val gps = fix(LocationSource.GPS, 31_000)
        selector.offer(gps, 31_000)
        assertEquals(Selection(TrackingMode.GPS), selector.select(31_000, true, true))
        assertEquals(gps, selector.select(35_000, true, true).fixToRecord)
    }

    @Test fun `discarding a disabled provider prevents its cached fix returning`() {
        val selector = FixSelector(0)
        selector.offer(fix(LocationSource.GPS, 1_000), 1_000)
        selector.discard(LocationSource.GPS)
        assertNull(selector.select(2_000, true, true).fixToRecord)
    }
}
