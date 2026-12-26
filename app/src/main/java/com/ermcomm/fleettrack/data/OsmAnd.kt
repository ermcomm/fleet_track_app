package com.ermcomm.fleettrack.data

import com.ermcomm.fleettrack.tracking.LocationFix
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

data class Destination(val endpoint: String, val tracker: String) {
    init {
        require(validEndpoint(endpoint) && tracker.isNotBlank())
    }

    override fun toString() = "GPSWOX destination"

    companion object {
        fun validEndpoint(value: String): Boolean = runCatching {
            val uri = URI(value)
            uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                !uri.rawAuthority.endsWith(":") && (uri.port == -1 || uri.port in 1..65535)
        }.getOrDefault(false)
    }
}

enum class DeliveryResult { ACCEPTED, TLS, NETWORK, TIMEOUT, REJECTED, UNEXPECTED, STORAGE }

object OsmAnd {
    fun form(id: String, fix: LocationFix): String = buildMap<String, Any> {
        put("id", id)
        put("timestamp", fix.timeMillis)
        put("lat", fix.latitude)
        put("lon", fix.longitude)
        put("accuracy", fix.accuracyMeters)
        fix.speedMetersPerSecond?.let { put("speed", it * 3600.0 / 1852.0) }
        fix.bearingDegrees?.let { put("bearing", it) }
        fix.altitudeMeters?.let { put("altitude", it) }
    }.entries.joinToString("&") { (key, value) ->
        key + "=" + URLEncoder.encode(value.toString(), "UTF-8")
    }

    // A web login page, redirect or an unknown command is not a position acknowledgement.
    fun response(code: Int, body: String): DeliveryResult = when {
        code != 200 -> DeliveryResult.REJECTED
        body.isEmpty() || body.trim().equals("OK", ignoreCase = true) -> DeliveryResult.ACCEPTED
        else -> DeliveryResult.UNEXPECTED
    }

    fun send(target: Destination, fix: LocationFix): DeliveryResult = try {
        val connection = URI(target.endpoint).toURL().openConnection() as HttpsURLConnection
        try {
            connection.apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = false
                useCaches = false
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            val bytes = form(target.tracker, fix).toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val code = connection.responseCode
            when {
                code != 200 -> DeliveryResult.REJECTED
                connection.contentType?.startsWith("text/html", true) == true -> DeliveryResult.UNEXPECTED
                else -> connection.inputStream.use { input ->
                    val body = StringBuilder()
                    while (body.length <= 64) {
                        val byte = input.read()
                        if (byte < 0) break
                        body.append(byte.toChar())
                    }
                    if (body.length > 64) DeliveryResult.UNEXPECTED else response(code, body.toString())
                }
            }
        } finally {
            connection.disconnect()
        }
    } catch (_: SSLException) {
        DeliveryResult.TLS
    } catch (_: SocketTimeoutException) {
        DeliveryResult.TIMEOUT
    } catch (_: IOException) {
        DeliveryResult.NETWORK
    } catch (_: RuntimeException) {
        DeliveryResult.NETWORK
    }
}
