package ru.rovno.finance

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.math.BigDecimal
import java.time.LocalDateTime

/** WGS84. The time of the fix is independent of the editable purchase date. */
data class Geotag(val latitude: Double, val longitude: Double, val accuracyMeters: Float,
                  val capturedAtMillis: Long, val manual: MapPoint? = null) {
    val original get() = MapPoint(latitude, longitude)
    val pin get() = manual ?: original
    init {
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
        require(accuracyMeters.isFinite() && accuracyMeters > 0 && capturedAtMillis > 0)
    }
}

internal fun SQLiteDatabase.createExpenseLocations() {
    execSQL("ALTER TABLE preferences ADD COLUMN expense_locations INTEGER NOT NULL DEFAULT 1")
    execSQL("""CREATE TABLE expense_location (
        movement_id INTEGER PRIMARY KEY REFERENCES movement(id) ON DELETE CASCADE,
        latitude REAL NOT NULL CHECK(latitude BETWEEN -90 AND 90),
        longitude REAL NOT NULL CHECK(longitude BETWEEN -180 AND 180),
        accuracy_m REAL NOT NULL CHECK(accuracy_m > 0),
        captured_ms INTEGER NOT NULL CHECK(captured_ms > 0))""")
}

internal fun SQLiteDatabase.addManualPins() {
    execSQL("ALTER TABLE expense_location ADD COLUMN pin_lat REAL CHECK(pin_lat BETWEEN -90 AND 90)")
    execSQL("ALTER TABLE expense_location ADD COLUMN pin_lon REAL CHECK(pin_lon BETWEEN -180 AND 180)")
}

internal fun Ledger.setPin(id: Long, point: MapPoint?) {
    val changes = android.content.ContentValues().apply {
        put("pin_lat", point?.lat)
        put("pin_lon", point?.lon)
    }
    check(writableDatabase.update("expense_location", changes, "movement_id=?", arrayOf(id.toString())) == 1)
}

internal fun SQLiteDatabase.putGeotag(id: Long, tag: Geotag) {
    replaceOrThrow("expense_location", null, values("movement_id" to id, "captured_ms" to tag.capturedAtMillis).apply {
        put("latitude", tag.latitude)
        put("longitude", tag.longitude)
        put("accuracy_m", tag.accuracyMeters)
        put("pin_lat", tag.manual?.lat)
        put("pin_lon", tag.manual?.lon)
    })
}

internal fun Cursor.geotag(): Geotag? {
    val lat = getColumnIndex("latitude")
    if (lat < 0 || isNull(lat)) return null
    val pin = getColumnIndexOrThrow("pin_lat")
    return Geotag(getDouble(lat), getDouble(getColumnIndexOrThrow("longitude")),
        getFloat(getColumnIndexOrThrow("accuracy_m")), getLong(getColumnIndexOrThrow("captured_ms")),
        if (isNull(pin)) null else MapPoint(getDouble(pin), getDouble(getColumnIndexOrThrow("pin_lon"))))
}

// Read just the fields needed for plotting a period. The money stays in movement
// so price corrections and date changes cannot leave a stale amount on a point.
internal data class ExpensePoint(val entryId: Long, val categoryId: Long, val time: LocalDateTime,
                                 val amount: BigDecimal, val location: Geotag, val sub: String = "")

internal fun Ledger.expensePoints(period: Period): List<ExpensePoint> {
    return readableDatabase.rawQuery("""SELECT m.id, m.category_id, m.occurred, m.amount, m.sub, g.*
        FROM accounted_movement m JOIN expense_location g ON g.movement_id=m.id
        JOIN category c ON c.id=m.category_id
        WHERE c.kind='EXPENSE' AND m.occurred>=? AND m.occurred<?
        ORDER BY m.occurred DESC, m.id DESC""", period.bounds()).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ExpensePoint(cursor.getLong(0), cursor.getLong(1),
                LocalDateTime.parse(cursor.getString(2)), cursor.getString(3).toBigDecimal(),
                requireNotNull(cursor.geotag()), cursor.getString(4)))
        }
    }
}

internal fun Ledger.mappedEntry(id: Long): Entry? =
    readableDatabase.rawQuery("""SELECT m.id, m.amount, m.occurred, m.sub, m.note, m.card_label, c.*, g.*, t.*
        FROM accounted_movement m JOIN category c ON c.id=m.category_id
        LEFT JOIN expense_trip t ON t.movement_id=m.id
        JOIN expense_location g ON g.movement_id=m.id WHERE m.id=?""", arrayOf(id.toString())).use {
        if (it.moveToFirst()) it.entry().copy(products = products(id)) else null
    }
