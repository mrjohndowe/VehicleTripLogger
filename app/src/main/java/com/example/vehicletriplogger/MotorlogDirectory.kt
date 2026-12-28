package com.example.vehicletriplogger

import kotlinx.serialization.Serializable

@Serializable
data class MotorlogChoice(val id: Int, val label: String, val odometerMiles: Double? = null)

@Serializable
data class MotorlogDirectory(
    val site: String = "",
    val drivers: List<MotorlogChoice> = emptyList(),
    val vehicles: List<MotorlogChoice> = emptyList(),
    val role: String? = null,
    val assignedVehicleId: Int? = null,
    val assignedDriver: MotorlogChoice? = null
) {
    val assignedVehicle get() = vehicles.firstOrNull { it.id == assignedVehicleId }
    val canRecord get() = assignedDriver != null && assignedVehicle != null
    val isRestricted get() = role == "user"
}

internal fun cleanMotorlogAddress(address: String): String = address
    .filterNot { Character.getType(it) == Character.FORMAT.toInt() }
    .trim()

internal fun motorlogSite(address: String): String =
    cleanMotorlogAddress(address).trimEnd('/').removeSuffix("/index.php")

internal fun motorlogDirectory(address: String, connected: org.json.JSONObject): MotorlogDirectory {
    val vehicles = connected.getJSONArray("vehicles")
    val drivers = connected.getJSONArray("drivers")
    val assignment = connected.optJSONObject("mobile_assignment")
    return MotorlogDirectory(
        assignedVehicleId = assignment?.getInt("vehicle_id"),
        assignedDriver = assignment?.let { MotorlogChoice(it.getInt("driver_id"), it.getString("driver_name")) },
        site = motorlogSite(address),
        role = connected.optJSONObject("actor")?.optString("role"),
        drivers = (0 until drivers.length()).map(drivers::getJSONObject)
            .filter { it.optInt("active") == 1 }
            .map { MotorlogChoice(it.getInt("id"), it.getString("name")) },
        vehicles = (0 until vehicles.length()).map(vehicles::getJSONObject)
            .map {
                val reading = it.optDouble("current_odometer").takeIf { value -> value.isFinite() && value >= 0 }
                val miles = if (connected.optJSONObject("settings")?.optString("unit") == "km") {
                    reading?.div(1.609344)
                } else reading
                MotorlogChoice(it.getInt("id"), motorlogVehicleName(it), miles)
            }
    )
}
