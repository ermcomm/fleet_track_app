package com.ermcomm.fleettrack

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.ViewFlipper
import com.ermcomm.fleettrack.data.DeliveryResult
import com.ermcomm.fleettrack.data.TrackLogDatabase
import com.ermcomm.fleettrack.data.TrackingSnapshot
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint
import com.ermcomm.fleettrack.tracking.TrackingService
import org.osmdroid.config.Configuration
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private val repository get() = (application as FleetTrackApplication).repository
    private lateinit var map: MapView
    private lateinit var status: TextView
    private lateinit var dashboard: View
    private lateinit var deviceDetails: DeviceDetails
    private lateinit var details: TextView
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var clearButton: Button
    private lateinit var flipper: ViewFlipper
    private lateinit var toggleButton: Button
    private val logAdapter = LocationLogAdapter()
    private var mappedPoint: RecordedPoint? = null
    private var resumed = false
    private var pendingStart = false
    private var permissionRequestInFlight = false
    private val observer: (TrackingSnapshot) -> Unit = { render(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().userAgentValue = packageName
        Configuration.getInstance().osmdroidTileCache = File(cacheDir, "map-tiles")
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        details = findViewById(R.id.location_details)
        startButton = findViewById(R.id.start_tracking)
        stopButton = findViewById(R.id.stop_tracking)
        val log = findViewById<ListView>(R.id.location_log)
        dashboard = layoutInflater.inflate(R.layout.dashboard, log, false)
        dashboard.findViewById<View>(R.id.fix_card).clipToOutline = true
        deviceDetails = DeviceDetails(this, dashboard, repository)
        log.addHeaderView(dashboard, null, false)
        log.adapter = logAdapter
        clearButton = dashboard.findViewById(R.id.clear_log)
        flipper = findViewById(R.id.content_flipper)
        toggleButton = findViewById(R.id.toggle_view)
        map = findViewById(R.id.map)
        map.setMultiTouchControls(true)
        map.controller.setZoom(2.0)
        map.controller.setCenter(GeoPoint(0.0, 0.0))
        pendingStart = savedInstanceState?.getBoolean("pending_start") ?: false
        permissionRequestInFlight = savedInstanceState?.getBoolean("permission_request") ?: false
        flipper.displayedChild = savedInstanceState?.getInt("displayed_child") ?: 0
        updateToggleLabel()

        startButton.setOnClickListener {
            pendingStart = true
            continueStartFlow()
        }
        stopButton.setOnClickListener {
            pendingStart = false
            startService(Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
        }
        clearButton.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.clear_log_title)
                .setMessage(R.string.clear_log_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear_log) { _, _ -> repository.clear() }
                .show()
        }
        dashboard.findViewById<Button>(R.id.send_test).setOnClickListener {
            val state = repository.snapshot
            val target = state.settings.target ?: return@setOnClickListener
            val point = if (state.queue.pending > 0) null else state.points.firstOrNull() ?: return@setOnClickListener
            AlertDialog.Builder(this)
                .setTitle(if (point == null) R.string.retry_one else R.string.send_test)
                .setMessage(getString(R.string.confirm_once, target.endpoint) +
                    (point?.let { "\n\n" + formatFix(it.fix) } ?: ""))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.send) { _, _ ->
                    if (repository.snapshot.settings.target == target) repository.sendOnce(point)
                }.show()
        }
        dashboard.findViewById<Button>(R.id.discard_uploads).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.discard_uploads)
                .setMessage(R.string.discard_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.discard_uploads) { _, _ -> repository.clearDeliveryData() }
                .show()
        }
        toggleButton.setOnClickListener {
            flipper.displayedChild = 1 - flipper.displayedChild
            updateToggleLabel()
        }
    }

    private fun continueStartFlow() {
        if (!pendingStart || !resumed || permissionRequestInFlight) return
        if (repository.snapshot.isTracking || !repository.snapshot.logReady) {
            pendingStart = false
            return
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionRequestInFlight = true
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_PERMISSION_REQUEST,
            )
            return
        }
        val preferences = getSharedPreferences("permission_prompts", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean("notifications_requested", false)
        ) {
            preferences.edit().putBoolean("notifications_requested", true).apply()
            permissionRequestInFlight = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
            return
        }
        pendingStart = false
        try {
            val intent = Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        } catch (_: SecurityException) {
            repository.setTracking(false, R.string.start_failed)
        } catch (_: IllegalStateException) {
            repository.setTracking(false, R.string.start_failed)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != LOCATION_PERMISSION_REQUEST && requestCode != NOTIFICATION_PERMISSION_REQUEST) return
        permissionRequestInFlight = false
        if (requestCode == LOCATION_PERMISSION_REQUEST &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingStart = false
            repository.setTracking(false, R.string.precise_permission_required)
        }
        updateNotificationNotice()
        continueStartFlow()
    }

    private fun render(snapshot: TrackingSnapshot) {
        val idle = !snapshot.isTracking && snapshot.logReady && !snapshot.sending && !snapshot.configuring
        renderDelivery(snapshot, idle)
        startButton.isEnabled = idle
        startButton.visibility = if (snapshot.isTracking) View.GONE else View.VISIBLE
        stopButton.visibility = if (snapshot.isTracking) View.VISIBLE else View.GONE
        startButton.alpha = if (startButton.isEnabled) 1f else 0.55f
        stopButton.isEnabled = snapshot.isTracking
        clearButton.isEnabled = idle && snapshot.storedCount > 0
        clearButton.visibility = if (clearButton.isEnabled) View.VISIBLE else View.GONE
        status.setText(snapshot.statusResource)
        dashboard.findViewById<TextView>(R.id.log_count).text = getString(
            R.string.log_count, snapshot.storedCount, TrackLogDatabase.RETENTION_LIMIT, snapshot.points.size,
        )
        logAdapter.submit(snapshot.points)
        val latest = snapshot.points.firstOrNull()
        renderDashboard(latest?.fix)
        details.text = if (latest == null) getString(R.string.no_locations) else
            getString(R.string.last_recorded, title(latest.fix))
        if (latest != mappedPoint) {
            mappedPoint = latest
            map.overlays.clear()
            latest?.let {
                val point = GeoPoint(it.fix.latitude, it.fix.longitude)
                map.overlays.add(Marker(map).apply {
                    position = point
                    title = getString(R.string.last_recorded, formatFix(it.fix))
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
                map.controller.setZoom(16.0)
                map.controller.setCenter(point)
            }
            map.invalidate()
        }
    }

    private fun renderDelivery(state: TrackingSnapshot, idle: Boolean) {
        deviceDetails.render(state)
        val queue = state.queue
        val enabled = state.settings.enabled
        findViewById<TextView>(R.id.upload_notice).setText(
            if (enabled) R.string.upload_enabled else R.string.local_test_notice,
        )
        dashboard.findViewById<TextView>(R.id.sync_status).setText(
            if (enabled) R.string.upload_enabled else R.string.sync_status,
        )
        val message = if (state.sending) R.string.sending else when (state.result) {
            DeliveryResult.ACCEPTED -> R.string.accepted
            DeliveryResult.TLS -> R.string.tls_error
            DeliveryResult.NETWORK -> R.string.network_error
            DeliveryResult.TIMEOUT -> R.string.timeout_error
            DeliveryResult.REJECTED -> R.string.reject_error
            DeliveryResult.UNEXPECTED -> R.string.unexpected_error
            DeliveryResult.STORAGE -> R.string.receipt_error
            null -> null
        }
        dashboard.findViewById<TextView>(R.id.sync_history).text = buildString {
            if (message != null) appendLine(getString(message))
            if (state.settings.target != null || queue.otherPending > 0) {
                appendLine(getString(R.string.pending_count, queue.pending, queue.otherPending))
            }
            val last = queue.last
            if (last?.acceptedAt == null) append(getString(R.string.sync_history))
            else append(getString(R.string.receipt,
                DateFormat.getDateTimeInstance().format(Date(last.acceptedAt)), formatFix(last.point.fix)))
        }
        dashboard.findViewById<Button>(R.id.send_test).apply {
            val canSend = state.settings.target != null && (queue.pending > 0 || state.points.isNotEmpty())
            visibility = if (idle && canSend) View.VISIBLE else View.GONE
            setText(if (queue.pending > 0) R.string.retry_one else R.string.send_test)
        }
        dashboard.findViewById<Button>(R.id.discard_uploads).visibility =
            if (idle && (queue.hasReceipts || queue.pending + queue.otherPending > 0)) View.VISIBLE else View.GONE
    }

    private fun renderDashboard(fix: LocationFix?) = with(dashboard) {
        findViewById<TextView>(R.id.fix_source).text = fix?.let { source(it) } ?: getString(R.string.no_fix)
        findViewById<TextView>(R.id.fix_time).text = fix?.let { timestamp(it) }
        findViewById<TextView>(R.id.speed).text = speed(fix)
        findViewById<TextView>(R.id.heading).text = heading(fix)
        findViewById<TextView>(R.id.altitude).text = altitude(fix)
        findViewById<TextView>(R.id.coordinates).apply {
            text = fix?.let { position(it) }
            visibility = if (fix == null) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.empty_log).visibility = if (fix == null) View.VISIBLE else View.GONE
    }

    private fun timestamp(fix: LocationFix): String =
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(fix.timeMillis))

    private fun provider(fix: LocationFix) =
        getString(if (fix.source == LocationSource.GPS) R.string.source_gps else R.string.source_network)

    private fun mock(fix: LocationFix) = if (fix.isMock) getString(R.string.mock_suffix) else ""

    private fun source(fix: LocationFix) = getString(R.string.fix_info, provider(fix), fix.accuracyMeters, mock(fix))
    private fun position(fix: LocationFix) = getString(R.string.position, fix.latitude, fix.longitude)
    private fun title(fix: LocationFix) = getString(R.string.log_title, timestamp(fix), source(fix))

    private fun speed(fix: LocationFix?) =
        fix?.speedMetersPerSecond?.let { getString(R.string.speed_value, it * 3.6) } ?: getString(R.string.not_available)

    private fun heading(fix: LocationFix?) =
        fix?.bearingDegrees?.let { getString(R.string.heading_value, it) } ?: getString(R.string.not_available)

    private fun altitude(fix: LocationFix?) =
        fix?.altitudeMeters?.let { getString(R.string.altitude_value, it) } ?: getString(R.string.not_available)

    private fun formatFix(fix: LocationFix): String = getString(
        R.string.point_summary, timestamp(fix), provider(fix), fix.accuracyMeters,
        fix.latitude, fix.longitude, speed(fix), heading(fix), altitude(fix), mock(fix),
    )

    private fun updateToggleLabel() {
        val icon = if (flipper.displayedChild == 0) R.drawable.ic_map_view else R.drawable.ic_journal
        toggleButton.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        toggleButton.setText(if (flipper.displayedChild == 0) R.string.show_map else R.string.show_log)
    }

    private fun updateNotificationNotice() {
        val denied = Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        dashboard.findViewById<TextView>(R.id.notification_notice).visibility = if (denied) View.VISIBLE else View.GONE
    }

    override fun onStart() {
        super.onStart()
        repository.observe(observer)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        map.onResume()
        updateNotificationNotice()
        continueStartFlow()
    }

    override fun onPause() {
        resumed = false
        map.onPause()
        super.onPause()
    }

    override fun onStop() {
        repository.removeObserver(observer)
        super.onStop()
    }

    override fun onDestroy() {
        deviceDetails.close()
        map.onDetach()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pending_start", pendingStart)
        outState.putBoolean("permission_request", permissionRequestInFlight)
        outState.putInt("displayed_child", flipper.displayedChild)
        super.onSaveInstanceState(outState)
    }

    private inner class LocationLogAdapter : BaseAdapter() {
        private var points: List<RecordedPoint> = emptyList()

        fun submit(value: List<RecordedPoint>) {
            if (value == points) return
            points = value
            notifyDataSetChanged()
        }

        override fun getCount() = points.size
        override fun getItem(position: Int) = points[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.point, parent, false)
            val point = getItem(position)
            val fix = point.fix
            val uncertainty = getString(
                R.string.quality_details,
                fix.speedAccuracyMetersPerSecond?.let { getString(R.string.speed_accuracy_value, it) }
                    ?: getString(R.string.not_available),
                fix.bearingAccuracyDegrees?.let { getString(R.string.bearing_accuracy_value, it) }
                    ?: getString(R.string.not_available),
                fix.verticalAccuracyMeters?.let { getString(R.string.vertical_accuracy_value, it) }
                    ?: getString(R.string.not_available),
            )
            view.findViewById<TextView>(R.id.point_title).text = title(fix)
            view.findViewById<TextView>(R.id.point_body).text =
                getString(R.string.log_body, this@MainActivity.position(fix), speed(fix), heading(fix), altitude(fix))
            view.findViewById<TextView>(R.id.point_quality).text =
                getString(R.string.session_quality, point.sessionId.take(8), uncertainty)
            return view
        }
    }

    companion object {
        private const val LOCATION_PERMISSION_REQUEST = 1
        private const val NOTIFICATION_PERMISSION_REQUEST = 2
    }
}
