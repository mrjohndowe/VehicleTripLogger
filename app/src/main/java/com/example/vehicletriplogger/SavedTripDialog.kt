package com.example.vehicletriplogger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val tripDateFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
    .withResolverStyle(ResolverStyle.STRICT)

@Composable
internal fun SavedTripDialog(
    trip: Trip,
    directory: MotorlogDirectory,
    onDismiss: () -> Unit,
    onSave: (Trip) -> Unit
) {
    var wantsEdit by rememberSaveable(trip.id) { mutableStateOf(false) }
    val editing = wantsEdit && !directory.isRestricted
    var date by rememberSaveable(trip.id) { mutableStateOf(trip.date) }
    var driver by rememberSaveable(trip.id) { mutableStateOf(trip.driver) }
    var driverId by rememberSaveable(trip.id) { mutableStateOf(trip.motorlogDriverId) }
    var vehicleId by rememberSaveable(trip.id) { mutableStateOf(trip.motorlogVehicleId) }
    var vehicleName by rememberSaveable(trip.id) { mutableStateOf(trip.vehicleName) }
    var site by rememberSaveable(trip.id) { mutableStateOf(trip.motorlogSite) }
    var purpose by rememberSaveable(trip.id) { mutableStateOf(trip.purpose) }
    var origin by rememberSaveable(trip.id) { mutableStateOf(trip.startLocation) }
    var destination by rememberSaveable(trip.id) { mutableStateOf(trip.endLocation) }
    var start by rememberSaveable(trip.id) { mutableStateOf(trip.startOdometer.toString()) }
    var end by rememberSaveable(trip.id) { mutableStateOf(trip.endOdometer.toString()) }
    var notes by rememberSaveable(trip.id) { mutableStateOf(trip.notes) }
    val startValue = start.trim().toDoubleOrNull()
    val endValue = end.trim().toDoubleOrNull()
    val validMileage = startValue != null && startValue.isFinite() && startValue >= 0 &&
        endValue != null && endValue.isFinite() && endValue >= startValue
    val validDate = runCatching { LocalDateTime.parse(date.trim(), tripDateFormat) }.isSuccess

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing) "Edit trip" else "Saved trip") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing) {
                    TripEditField("Date and time (YYYY-MM-DD HH:MM)", date, { date = it })
                    if (!validDate) Text("Enter a valid date and time.")
                    if (directory.vehicles.isNotEmpty()) {
                        val selected = directory.vehicles.firstOrNull { site == directory.site && it.id == vehicleId }
                        MotorlogPicker(vehicleName.ifBlank { "Choose vehicle" }, selected, directory.vehicles, { it.label }, true) {
                            if (site != directory.site) driverId = null
                            site = directory.site
                            vehicleId = it.id
                            vehicleName = it.label
                        }
                    }
                    if (directory.drivers.isNotEmpty() && (site.isBlank() || site == directory.site)) {
                        val selected = directory.drivers.firstOrNull { site == directory.site && it.id == driverId }
                        MotorlogPicker("Choose driver", selected, directory.drivers, { it.label }, true) {
                            site = directory.site
                            driver = it.label
                            driverId = it.id
                        }
                    }
                    TripEditField("Driver", driver, { driver = it; driverId = null })
                    TripEditField("Trip purpose", purpose, { purpose = it })
                    TripEditField("Starting location", origin, { origin = it.take(98) })
                    TripEditField("Ending location", destination, { destination = it.take(98) })
                    TripEditField("Start odometer (mi)", start, { start = it }, KeyboardType.Decimal)
                    TripEditField("End odometer (mi)", end, { end = it }, KeyboardType.Decimal)
                    if (!validMileage) Text("Enter valid mileage. The end must be at or above the start.")
                    TripEditField("Notes", notes, { notes = it }, singleLine = false)
                } else {
                    Text(trip.date)
                    if (trip.vehicleName.isNotBlank()) Text(trip.vehicleName)
                    if (trip.startLocation.isNotBlank() || trip.endLocation.isNotBlank()) {
                        Text("${trip.startLocation.ifBlank { "Unknown start" }} > ${trip.endLocation.ifBlank { "Unknown end" }}")
                    }
                    Text("Driver: ${trip.driver.ifBlank { "Unspecified" }}")
                    if (trip.purpose.isNotBlank()) Text(trip.purpose)
                    Text("Odometer: ${trip.startOdometer} > ${trip.endOdometer} mi")
                    Text("Distance: ${"%.3f".format(trip.miles).trimEnd('0').trimEnd('.', ',')} mi")
                    trip.durationMs?.let { Text("Duration: ${formatTripDuration(it)}") }
                    trip.maxSpeedMps?.let { Text("Max speed: ${formatTripSpeed(it)}") }
                    if (trip.notes.isNotBlank()) Text(trip.notes)
                }
            }
        },
        confirmButton = {
            if (editing) {
                TextButton(enabled = validMileage && validDate, onClick = {
                    onSave(trip.copy(
                        date = date.trim(),
                        driver = driver.trim(),
                        purpose = purpose.trim(),
                        startLocation = origin.trim(),
                        endLocation = destination.trim(),
                        startOdometer = checkNotNull(startValue),
                        endOdometer = checkNotNull(endValue),
                        notes = notes,
                        motorlogDriverId = driverId,
                        motorlogVehicleId = vehicleId,
                        motorlogSite = site,
                        vehicleName = vehicleName
                    ))
                }) { Text("Save changes") }
            } else if (!directory.isRestricted) {
                TextButton(onClick = { wantsEdit = true }) { Text("Edit trip") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (editing) "Cancel" else "Close") }
        }
    )
}

@Composable
private fun TripEditField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        singleLine = singleLine,
        modifier = Modifier.fillMaxWidth()
    )
}
