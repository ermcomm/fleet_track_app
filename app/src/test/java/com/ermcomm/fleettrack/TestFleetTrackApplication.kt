package com.ermcomm.fleettrack

import com.ermcomm.fleettrack.data.TrackingRepository
import java.util.concurrent.Executor

/** Deterministic storage scheduling for lifecycle tests; production uses a worker. */
class TestFleetTrackApplication : FleetTrackApplication() {
    override val repository by lazy { TrackingRepository(this, Executor { it.run() }) }
}
