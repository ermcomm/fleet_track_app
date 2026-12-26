package com.ermcomm.fleettrack.data

import android.content.Context
import android.database.SQLException
import android.os.Handler
import android.os.Looper
import com.ermcomm.fleettrack.R
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.RecordedPoint
import java.util.concurrent.Executor
import java.util.concurrent.Executors

data class UploadSettings(val target: Destination? = null, val enabled: Boolean = false) {
    companion object {
        fun read(context: Context): UploadSettings {
            val prefs = context.getSharedPreferences("device_details", Context.MODE_PRIVATE)
            val url = prefs.getString("endpoint", null) ?: return UploadSettings()
            val id = prefs.getString("tracker_id", null) ?: return UploadSettings()
            if (!Destination.validEndpoint(url) || id.isBlank()) return UploadSettings()
            return UploadSettings(Destination(url, id), prefs.getBoolean("uploads", false))
        }
    }
}

data class TrackingSnapshot(
    val isTracking: Boolean = false,
    val statusResource: Int = R.string.tracking_stopped,
    val logReady: Boolean = false,
    val storedCount: Int = 0,
    val points: List<RecordedPoint> = emptyList(),
    val settings: UploadSettings = UploadSettings(),
    val queue: QueueState = QueueState(),
    val sending: Boolean = false,
    val result: DeliveryResult? = null,
    val configuring: Boolean = false,
)

/** Application-scoped state. Observers and state updates are confined to the main thread. */
class TrackingRepository(
    context: Context,
    private val storageExecutor: Executor = Executors.newSingleThreadExecutor(),
    private val network: Executor = Executors.newSingleThreadExecutor(),
    private val send: (Destination, LocationFix) -> DeliveryResult = OsmAnd::send,
) {
    private val app = context.applicationContext
    private val database = TrackLogDatabase(context.applicationContext)
    private val main = Handler(Looper.getMainLooper())
    private val observers = mutableSetOf<(TrackingSnapshot) -> Unit>()
    var snapshot = TrackingSnapshot()
        private set

    private var delayMs = 5_000L
    private var retryPending = false
    private val retry = Runnable {
        retryPending = false
        pump()
    }

    init { loadLog() }

    fun observe(observer: (TrackingSnapshot) -> Unit) {
        observers += observer
        observer(snapshot)
    }

    fun removeObserver(observer: (TrackingSnapshot) -> Unit) { observers -= observer }

    fun setTracking(active: Boolean, statusResource: Int) {
        val changed = snapshot.isTracking != active
        publish(snapshot.copy(isTracking = active, statusResource = statusResource))
        if (!changed) return
        if (active) pump() else {
            main.removeCallbacks(retry)
            retryPending = false
            delayMs = 5_000L
        }
    }

    fun append(point: RecordedPoint, onError: () -> Unit) {
        val target = snapshot.settings.target.takeIf { snapshot.isTracking && snapshot.settings.enabled }
        storageExecutor.execute {
            try {
                database.append(point, target)
                deliverLog()
            } catch (_: SQLException) {
                main.post {
                    publish(snapshot.copy(logReady = false, statusResource = R.string.log_error))
                    onError()
                }
            }
        }
    }

    fun clear() {
        if (snapshot.isTracking || snapshot.configuring || snapshot.sending) return
        publish(snapshot.copy(logReady = false))
        storageExecutor.execute {
            try {
                database.clear()
                deliverLog()
            } catch (_: SQLException) {
                main.post { publish(snapshot.copy(logReady = false, statusResource = R.string.log_error)) }
            }
        }
    }

    fun beginSettingsChange(): Boolean {
        if (snapshot.isTracking || snapshot.sending || snapshot.configuring) return false
        publish(snapshot.copy(configuring = true))
        return true
    }

    fun settingsSaved() = loadLog()

    fun clearDeliveryData() {
        if (!beginSettingsChange()) return
        storageExecutor.execute {
            try {
                database.clearDeliveryData()
                main.post { publish(snapshot.copy(queue = QueueState(), result = null, configuring = false)) }
            } catch (_: SQLException) {
                main.post { publish(snapshot.copy(result = DeliveryResult.STORAGE, configuring = false)) }
            }
        }
    }

    private fun loadLog() {
        storageExecutor.execute {
            try {
                val settings = UploadSettings.read(app)
                val queue = database.queue(settings.target)
                main.post {
                    publish(snapshot.copy(settings = settings, queue = queue, configuring = false, result = null))
                }
                deliverLog()
            } catch (_: SQLException) {
                main.post { publish(snapshot.copy(logReady = false, configuring = false, statusResource = R.string.log_error)) }
            }
        }
    }

    private fun deliverLog() {
        val points = database.readRecent()
        val count = database.count()
        val queue = database.queue(UploadSettings.read(app).target)
        main.post {
            publish(snapshot.copy(points = points, storedCount = count, logReady = true, queue = queue))
            pump()
        }
    }

    /** Explicit one-shot action while stopped. Never substitute a newer point after confirmation. */
    fun sendOnce(point: RecordedPoint?) {
        if (snapshot.isTracking || !snapshot.logReady) return
        pump(manual = true, point = point)
    }

    // Main thread owns scheduling. SQLite and HTTPS use independent serial executors.
    private fun pump(manual: Boolean = false, point: RecordedPoint? = null) {
        val target = snapshot.settings.target ?: return
        if (snapshot.sending || snapshot.configuring || retryPending || !snapshot.logReady) return
        if (!manual && (!snapshot.isTracking || !snapshot.settings.enabled || snapshot.queue.pending == 0)) return
        publish(snapshot.copy(sending = true, result = null))
        storageExecutor.execute {
            try {
                val item = if (point != null) Delivery(0, point) else database.next(target)
                main.post {
                    if (item == null || (!manual && !snapshot.isTracking)) {
                        publish(snapshot.copy(sending = false))
                    } else {
                        network.execute {
                            val result = send(target, item.point.fix)
                            finish(target, item, result, manual)
                        }
                    }
                }
            } catch (_: SQLException) {
                main.post { completed(DeliveryResult.STORAGE, snapshot.queue, manual) }
            }
        }
    }

    private fun finish(target: Destination, item: Delivery, result: DeliveryResult, manual: Boolean) {
        val received = System.currentTimeMillis()
        storageExecutor.execute {
            try {
                if (result == DeliveryResult.ACCEPTED) database.acknowledge(target, item, received)
                val queue = database.queue(target)
                main.post { completed(result, queue, manual) }
            } catch (_: SQLException) {
                main.post { completed(DeliveryResult.STORAGE, snapshot.queue, manual) }
            }
        }
    }

    private fun completed(result: DeliveryResult, queue: QueueState, manual: Boolean) {
        publish(snapshot.copy(sending = false, result = result, queue = queue))
        if (result == DeliveryResult.ACCEPTED) {
            delayMs = 5_000L
            pump()
        } else if (!manual && snapshot.isTracking) {
            retryPending = true
            main.postDelayed(retry, delayMs)
            delayMs = (delayMs * 2).coerceAtMost(300_000L)
        }
    }

    private fun publish(value: TrackingSnapshot) {
        if (snapshot == value) return
        snapshot = value
        observers.toList().forEach { it(value) }
    }
}
