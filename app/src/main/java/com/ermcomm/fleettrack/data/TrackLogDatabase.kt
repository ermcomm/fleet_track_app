package com.ermcomm.fleettrack.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint

/** Bounded private test log. This is not yet a delivery queue for GPSWOX. */
class TrackLogDatabase(context: Context, private val retentionLimit: Int = RETENTION_LIMIT) :
    SQLiteOpenHelper(context, "track-log.db", null, 1) {

    init { require(retentionLimit > 0) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE points (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                session_id TEXT NOT NULL,
                source TEXT NOT NULL,
                latitude REAL NOT NULL,
                longitude REAL NOT NULL,
                time_ms INTEGER NOT NULL,
                elapsed_ms INTEGER NOT NULL,
                accuracy_m REAL NOT NULL,
                speed_mps REAL,
                bearing_deg REAL,
                altitude_m REAL,
                vertical_accuracy_m REAL,
                speed_accuracy_mps REAL,
                bearing_accuracy_deg REAL,
                is_mock INTEGER NOT NULL
            )""".trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Add an explicit migration before changing the test log schema")
    }

    fun append(point: RecordedPoint) {
        val fix = point.fix
        val values = ContentValues().apply {
            put("session_id", point.sessionId)
            put("source", fix.source.name)
            put("latitude", fix.latitude)
            put("longitude", fix.longitude)
            put("time_ms", fix.timeMillis)
            put("elapsed_ms", fix.elapsedRealtimeMillis)
            put("accuracy_m", fix.accuracyMeters)
            put("speed_mps", fix.speedMetersPerSecond)
            put("bearing_deg", fix.bearingDegrees)
            put("altitude_m", fix.altitudeMeters)
            put("vertical_accuracy_m", fix.verticalAccuracyMeters)
            put("speed_accuracy_mps", fix.speedAccuracyMetersPerSecond)
            put("bearing_accuracy_deg", fix.bearingAccuracyDegrees)
            put("is_mock", if (fix.isMock) 1 else 0)
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertOrThrow("points", null, values)
            db.execSQL(
                "DELETE FROM points WHERE id NOT IN (SELECT id FROM points ORDER BY id DESC LIMIT ?)",
                arrayOf(retentionLimit),
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun readRecent(limit: Int = DISPLAY_LIMIT): List<RecordedPoint> =
        readableDatabase.query("points", null, null, null, null, null, "id DESC", limit.toString())
            .use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toPoint()) } }

    fun count(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM points", null).use {
        it.moveToFirst()
        it.getInt(0)
    }

    fun clear() { writableDatabase.delete("points", null, null) }

    private fun Cursor.toPoint() = RecordedPoint(
        sessionId = getString(getColumnIndexOrThrow("session_id")),
        fix = LocationFix(
            source = LocationSource.valueOf(getString(getColumnIndexOrThrow("source"))),
            latitude = getDouble(getColumnIndexOrThrow("latitude")),
            longitude = getDouble(getColumnIndexOrThrow("longitude")),
            timeMillis = getLong(getColumnIndexOrThrow("time_ms")),
            elapsedRealtimeMillis = getLong(getColumnIndexOrThrow("elapsed_ms")),
            accuracyMeters = getFloat(getColumnIndexOrThrow("accuracy_m")),
            speedMetersPerSecond = nullableFloat("speed_mps"),
            bearingDegrees = nullableFloat("bearing_deg"),
            altitudeMeters = getColumnIndexOrThrow("altitude_m").let { if (isNull(it)) null else getDouble(it) },
            verticalAccuracyMeters = nullableFloat("vertical_accuracy_m"),
            speedAccuracyMetersPerSecond = nullableFloat("speed_accuracy_mps"),
            bearingAccuracyDegrees = nullableFloat("bearing_accuracy_deg"),
            isMock = getInt(getColumnIndexOrThrow("is_mock")) != 0,
        ),
    )

    private fun Cursor.nullableFloat(column: String): Float? =
        getColumnIndexOrThrow(column).let { if (isNull(it)) null else getFloat(it) }

    companion object {
        const val RETENTION_LIMIT = 1_000
        const val DISPLAY_LIMIT = 100
    }
}
