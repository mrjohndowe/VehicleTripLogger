package com.example.vehicletriplogger

import org.json.JSONObject

private data class MotorlogReading(
    val kind: String,
    val day: String,
    val start: Long,
    val end: Long,
    val source: JSONObject
) {
    val description get() = "$kind #${source.optInt("id")} ($day)"
}

internal fun motorlogUploadWarning(
    workspace: JSONObject,
    vehicle: JSONObject,
    trip: Trip?,
    fuel: FuelEntry?,
    inspection: Inspection?
): String? {
    val vehicleId = vehicle.getInt("id")
    val kind = when {
        trip != null -> "Trip"
        fuel != null -> "Fuel entry"
        else -> "Inspection"
    }
    val date = trip?.date ?: fuel?.date ?: checkNotNull(inspection).date
    val day = date.take(10)
    val miles = trip?.startOdometer ?: fuel?.odometer ?: checkNotNull(inspection).odometer
    val unit = workspace.getJSONObject("settings").getString("unit")
    val multiplier = if (unit == "km") 1.609344 else 1.0
    fun localTicks(value: Double) = String.format(java.util.Locale.US, "%.3f", value * multiplier).toBigDecimal()
        .movePointRight(3).toLong()
    fun remoteTicks(value: Double) = kotlin.math.round(value * 1_000).toLong()
    val start = localTicks(miles)
    val end = localTicks(trip?.endOdometer ?: miles)
    val readings = buildList {
        for ((key, type) in listOf("trips" to "Trip", "expenses" to "Fuel entry", "inspections" to "Inspection")) {
            val entries = workspace.optJSONArray(key) ?: continue
            for (index in 0 until entries.length()) {
                val row = entries.getJSONObject(index)
                if (row.optInt("vehicle_id") != vehicleId) continue
                if (type == "Fuel entry" && row.optString("category") != "Fuel") continue
                val reading = when (type) {
                    "Trip" -> row.optDouble("start_odometer")
                    "Fuel entry" -> row.optDouble("odometer")
                    else -> row.optJSONObject("data")?.optDouble("odometer") ?: Double.NaN
                }
                val ending = if (type == "Trip") row.optDouble("end_odometer") else reading
                if (!reading.isFinite() || !ending.isFinite()) continue
                val readingDay = when (type) {
                    "Trip" -> row.optString("trip_date")
                    "Fuel entry" -> row.optString("expense_date")
                    else -> row.optString("document_day")
                }.take(10)
                if (readingDay.isBlank()) continue
                add(MotorlogReading(type, readingDay, remoteTicks(reading), remoteTicks(ending), row))
            }
        }
    }
    val sameReading = readings.firstOrNull {
        it.kind == kind && it.day == day && it.start == start && it.end == end
    }
    if (sameReading != null) {
        val sameDetails = when {
            trip != null -> sameReading.source.optString("purpose") == trip.route.ifBlank { trip.purpose.ifBlank { "Unspecified" } }
            fuel != null -> kotlin.math.abs(sameReading.source.optDouble("gallons") - fuel.gallons) < 0.0005 &&
                kotlin.math.abs(sameReading.source.optDouble("price_per_gallon") - fuel.pricePerGallon) < 0.00005
            else -> false
        }
        val message = if (sameDetails) "Motorlog has a possible matching record"
            else "Motorlog has a record with the same date and odometer"
        return "$message: ${sameReading.description}. Uploading anyway may create a duplicate."
    }
    val baseline = vehicle.optDouble("initial_odometer")
    if (baseline.isFinite() && start < remoteTicks(baseline)) {
        return "The starting odometer is below Motorlog’s vehicle baseline of $baseline $unit."
    }
    val conflict = readings.firstOrNull {
        if (it.kind == "Inspection" && it.source.optString("status") != "submitted") return@firstOrNull false
        val order = day.compareTo(it.day)
        (order > 0 && start < it.end) || (order < 0 && end > it.start) ||
            (order == 0 && kind == "Trip" && it.kind == "Trip" && maxOf(start, it.start) < minOf(end, it.end)) ||
            (order == 0 && kind == "Fuel entry" && it.kind == kind && start == it.start)
    }
    return conflict?.let { "The odometer conflicts with ${it.description} on Motorlog." }
}
