package com.ermcomm.fleettrack

import android.app.Application
import com.ermcomm.fleettrack.data.TrackingRepository

open class FleetTrackApplication : Application() {
    open val repository: TrackingRepository by lazy { TrackingRepository(this) }

    override fun onCreate() {
        super.onCreate()
        repository
    }
}
