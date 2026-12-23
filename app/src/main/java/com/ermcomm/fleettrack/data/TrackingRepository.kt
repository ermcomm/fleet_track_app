package com.ermcomm.fleettrack.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ermcomm.fleettrack.R
import com.ermcomm.fleettrack.tracking.RecordedPoint
import java.util.concurrent.Executor
import java.util.concurrent.Executors

data class TrackingSnapshot(
    val isTracking: Boolean = false,
    val statusResource: Int = R.string.tracking_stopped,
    val logReady: Boolean = false,
    val storedCount: Int = 0,
    val points: List<RecordedPoint> = emptyList(),
)

/** Application-scoped state. Observers and state updates are confined to the main thread. */
class TrackingRepository(
    context: Context,
    private val storageExecutor: Executor = Executors.newSingleThreadExecutor(),
) {
    private val database = TrackLogDatabase(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val observers = mutableSetOf<(TrackingSnapshot) -> Unit>()
    var snapshot = TrackingSnapshot()
        private set

    init { loadLog() }

    fun observe(observer: (TrackingSnapshot) -> Unit) {
        observers += observer
        observer(snapshot)
    }

    fun removeObserver(observer: (TrackingSnapshot) -> Unit) { observers -= observer }

    fun setTracking(active: Boolean, statusResource: Int) {
        publish(snapshot.copy(isTracking = active, statusResource = statusResource))
    }

    fun append(point: RecordedPoint, onError: () -> Unit) {
        storageExecutor.execute {
            try {
                database.append(point)
                deliverLog()
            } catch (_: android.database.SQLException) {
                main.post {
                    publish(snapshot.copy(logReady = false, statusResource = R.string.log_error))
                    onError()
                }
            }
        }
    }

    fun clear() {
        if (snapshot.isTracking) return
        publish(snapshot.copy(logReady = false))
        storageExecutor.execute {
            try {
                database.clear()
                deliverLog()
            } catch (_: android.database.SQLException) {
                main.post { publish(snapshot.copy(logReady = false, statusResource = R.string.log_error)) }
            }
        }
    }

    private fun loadLog() {
        storageExecutor.execute {
            try {
                deliverLog()
            } catch (_: android.database.SQLException) {
                main.post { publish(snapshot.copy(statusResource = R.string.log_error)) }
            }
        }
    }

    private fun deliverLog() {
        val points = database.readRecent()
        val count = database.count()
        main.post { publish(snapshot.copy(points = points, storedCount = count, logReady = true)) }
    }

    private fun publish(value: TrackingSnapshot) {
        if (snapshot == value) return
        snapshot = value
        observers.toList().forEach { it(value) }
    }
}
