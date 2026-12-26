package com.ermcomm.fleettrack

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import com.ermcomm.fleettrack.data.Destination
import com.ermcomm.fleettrack.data.TrackingSnapshot
import android.widget.EditText
import android.widget.TextView
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors

// Independent of the rolling log. Only the driver can supply an IMEI.
internal class DeviceDetails(
    private val activity: Activity,
    root: View,
    private val repository: com.ermcomm.fleettrack.data.TrackingRepository? = null,
    private val executor: Executor = storage,
) {
    private var loading = true
    private val edit = root.findViewById<Button>(R.id.device_edit)
    private val summary = root.findViewById<TextView>(R.id.device_ids)
    private var dialog: AlertDialog? = null

    init {
        root.findViewById<TextView>(R.id.device_model).text =
            activity.getString(R.string.device_summary, Build.MODEL, Build.VERSION.RELEASE)
        loadOrSave()
    }

    // One writer across activity recreation. Never infer server state from local points.
    private fun loadOrSave(
        newId: String? = null,
        newImei: String? = null,
        endpoint: String = "",
        enabled: Boolean = false,
    ) {
        if (newId != null && repository?.beginSettingsChange() == false) return
        loading = true
        edit.isEnabled = false
        val context = activity.applicationContext
        executor.execute {
            val prefs = context.getSharedPreferences("device_details", Context.MODE_PRIVATE)
            val stored = prefs.getString("tracker_id", null)
            val id = newId ?: stored ?: UUID.randomUUID().toString()
            val imei = if (newId == null) prefs.getString("imei", null) else newImei
            val url = if (newId == null) prefs.getString("endpoint", "").orEmpty() else endpoint
            val uploads = if (newId == null) prefs.getBoolean("uploads", false) else enabled
            val saved = (stored != null && newId == null) ||
                prefs.edit().putString("tracker_id", id).putString("imei", imei)
                    .putString("endpoint", url).putBoolean("uploads", uploads).commit()
            activity.runOnUiThread {
                if (newId != null) repository?.settingsSaved()
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                loading = false
                edit.isEnabled = true
                repository?.let { render(it.snapshot) }
                if (!saved) {
                    summary.setText(R.string.device_error)
                    edit.setOnClickListener { loadOrSave(id, imei, url, uploads) }
                    return@runOnUiThread
                }
                summary.text = activity.getString(R.string.device_ids, masked(id),
                    imei?.let { masked(it) } ?: activity.getString(R.string.device_missing))
                edit.setOnClickListener { showEditor(id, imei, url, uploads) }
            }
        }
    }

    private fun masked(value: String): String = if (value.length <= 4) {
        activity.getString(R.string.device_hidden)
    } else {
        activity.getString(R.string.device_masked, value.takeLast(4))
    }

    fun render(state: TrackingSnapshot) {
        edit.isEnabled = !loading && !state.isTracking && !state.sending && !state.configuring
    }

    private fun showEditor(id: String, imei: String?, url: String, uploads: Boolean) {
        val form = activity.layoutInflater.inflate(R.layout.device_editor, null)
        val tracker = form.findViewById<EditText>(R.id.tracker_id)
        val number = form.findViewById<EditText>(R.id.manual_imei)
        val endpoint = form.findViewById<EditText>(R.id.endpoint)
        val enabled = form.findViewById<CheckBox>(R.id.enable_uploads)
        endpoint.setText(url)
        enabled.isChecked = uploads
        tracker.setText(id)
        number.setText(imei)
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.this_device)
            .setView(form)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.device_save, null)
            .show().apply {
                getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val enteredId = tracker.text.toString().trim()
                    val enteredImei = number.text.toString().ifBlank { null }
                    val address = endpoint.text.toString().trim()
                    when {
                        (enabled.isChecked || address.isNotEmpty()) && !Destination.validEndpoint(address) ->
                            endpoint.error = activity.getString(R.string.invalid_url)
                        enteredId.isEmpty() -> tracker.error = activity.getString(R.string.device_invalid_id)
                        enteredImei != null && !enteredImei.matches(Regex("[0-9]{15}")) ->
                            number.error = activity.getString(R.string.device_invalid_imei)
                        else -> {
                            loadOrSave(enteredId, enteredImei, address, enabled.isChecked)
                            dismiss()
                        }
                    }
                }
            }
    }

    fun close() {
        dialog?.dismiss()
    }

    private companion object {
        val storage: Executor = Executors.newSingleThreadExecutor()
    }
}
