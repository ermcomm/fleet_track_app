package com.ermcomm.fleettrack.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ermcomm.fleettrack.tracking.LocationFix
import com.ermcomm.fleettrack.tracking.LocationSource
import com.ermcomm.fleettrack.tracking.RecordedPoint

data class Delivery(val id: Long, val point: RecordedPoint, val acceptedAt: Long? = null)

data class QueueState(
    val pending: Int = 0,
    val otherPending: Int = 0,
    val hasReceipts: Boolean = false,
    val last: Delivery? = null,
)

/** The test history and the independent delivery queue share a transaction. */
class TrackLogDatabase(context: Context, private val retentionLimit: Int = RETENTION_LIMIT) :
    SQLiteOpenHelper(context, "track-log.db", null, 2) {

    init { require(retentionLimit > 0) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE points ($columns)")
        createQueue(db)
    }

    private val columns = """id INTEGER PRIMARY KEY AUTOINCREMENT,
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
            """.trimIndent()

    private fun createQueue(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE deliveries ($columns,
            endpoint TEXT NOT NULL, tracker TEXT NOT NULL, accepted_ms INTEGER)""")
        db.execSQL("CREATE INDEX delivery_order ON deliveries(endpoint, tracker, accepted_ms, id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2)
        createQueue(db) // Existing local history was never opted into transmission.
    }

    private fun values(point: RecordedPoint) = ContentValues().apply {
        val fix = point.fix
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

    private fun enqueue(db: SQLiteDatabase, point: RecordedPoint, target: Destination): Long =
        db.insertOrThrow("deliveries", null, values(point).apply {
            put("endpoint", target.endpoint)
            put("tracker", target.tracker)
        })

    fun append(point: RecordedPoint, target: Destination? = null) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertOrThrow("points", null, values(point))
            if (target != null) enqueue(db, point, target)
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

    private val scope = "endpoint = ? AND tracker = ?"
    private fun Destination.args() = arrayOf(endpoint, tracker)

    fun next(target: Destination): Delivery? = delivery(target, "accepted_ms IS NULL")

    private fun delivery(target: Destination, condition: String): Delivery? =
        readableDatabase.query("deliveries", null, "$scope AND $condition", target.args(),
            null, null, "id ASC", "1").use { cursor ->
            if (!cursor.moveToFirst()) return null
            val accepted = cursor.getColumnIndexOrThrow("accepted_ms")
            Delivery(cursor.getLong(cursor.getColumnIndexOrThrow("id")), cursor.toPoint(),
                if (cursor.isNull(accepted)) null else cursor.getLong(accepted))
        }

    fun queue(target: Destination?): QueueState {
        fun pending(filter: String, args: Array<String>?) = readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM deliveries WHERE accepted_ms IS NULL$filter", args,
        ).use { it.moveToFirst(); it.getInt(0) }
        val count = if (target == null) 0 else pending(" AND $scope", target.args())
        val receipts = readableDatabase.rawQuery(
            "SELECT 1 FROM deliveries WHERE accepted_ms IS NOT NULL LIMIT 1", null,
        ).use { it.moveToFirst() }
        return QueueState(count, pending("", null) - count, receipts,
            target?.let { delivery(it, "accepted_ms IS NOT NULL") })
    }

    // A one-shot manual test has no pending row. Save its receipt only on success.
    fun acknowledge(target: Destination, sent: Delivery, now: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = if (sent.id == 0L) enqueue(db, sent.point, target) else sent.id
            db.delete("deliveries", "$scope AND accepted_ms IS NOT NULL", target.args())
            val receipt = ContentValues().apply { put("accepted_ms", now) }
            if (db.update("deliveries", receipt, "$scope AND id = ? AND accepted_ms IS NULL",
                    target.args() + id.toString()) == 1) {
                db.setTransactionSuccessful()
            }
        } finally {
            db.endTransaction()
        }
    }

    fun clear() { writableDatabase.delete("points", null, null) }

    fun clearDeliveryData() { writableDatabase.delete("deliveries", null, null) }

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
