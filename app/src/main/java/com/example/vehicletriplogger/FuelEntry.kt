package com.example.vehicletriplogger

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class FuelEntry(
    val id: String,
    val date: String,
    val odometer: Double,
    val gallons: Double,
    val pricePerGallon: Double,
    val fullTank: Boolean,
    val vehicleId: Int? = null,
    val vehicleName: String = "",
    val site: String = "",
    val driverId: Int? = null,
    val driverName: String = "",
    val receiptPaths: List<String> = emptyList()
) {
    val total: Double
        get() = BigDecimal.valueOf(gallons).multiply(BigDecimal.valueOf(pricePerGallon))
            .setScale(2, RoundingMode.HALF_UP).toDouble()
}

internal fun fuelEconomy(entries: List<FuelEntry>): Map<String, Double> = buildMap {
    for (vehicleEntries in entries.groupBy { it.site to it.vehicleId }.values) {
        var previousFull: FuelEntry? = null
        var gallons = 0.0
        for (entry in vehicleEntries.sortedWith(compareBy(FuelEntry::date, FuelEntry::odometer))) {
            gallons += entry.gallons
            if (entry.fullTank) {
                val previous = previousFull
                if (previous != null && entry.odometer > previous.odometer && gallons > 0) {
                    put(entry.id, (entry.odometer - previous.odometer) / gallons)
                }
                previousFull = entry
                gallons = 0.0
            }
        }
    }
}

internal fun displayNumber(value: Double, decimals: Int = 1) =
    String.format(Locale.US, "%,.${decimals}f", value)

internal fun fuelMoney(value: Double) = "$" + displayNumber(value, 2)
