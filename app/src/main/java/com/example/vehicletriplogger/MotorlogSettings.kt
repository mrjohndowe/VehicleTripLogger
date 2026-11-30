package com.example.vehicletriplogger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class AppTheme { System, Light, Dark }

private data class MotorlogRecord(
    val id: String,
    val label: String,
    val trip: Trip? = null,
    val inspection: Inspection? = null,
    val fuel: FuelEntry? = null
) {
    val vehicleId get() = trip?.motorlogVehicleId ?: fuel?.vehicleId
    val site get() = trip?.motorlogSite ?: fuel?.site
}

@Composable
fun MotorlogSettings(
    theme: AppTheme,
    onThemeChange: (AppTheme) -> Unit,
    store: Store,
    onDirectoryChange: (MotorlogDirectory) -> Unit,
    trips: List<Trip>,
    inspections: List<Inspection>,
    fuel: List<FuelEntry>,
    sentLogs: Set<String>,
    onSent: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var address by remember { mutableStateOf(store.motorlogAddress) }
    var token by remember { mutableStateOf(store.motorlogToken()) }
    var workspace by remember { mutableStateOf<JSONObject?>(null) }
    var vehicle by remember { mutableStateOf<JSONObject?>(null) }
    var selectedRecordId by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pendingRecords = remember(trips, inspections, fuel, sentLogs) {
        val records = trips.map { MotorlogRecord(it.id, "Trip · ${it.date} · ${it.route.ifBlank { it.purpose }}", trip = it) } +
            inspections.map { MotorlogRecord(it.id, "Inspection · ${it.date} · ${it.vehicle}", inspection = it) } +
            fuel.map { MotorlogRecord(it.id, "Fuel · ${it.date} · ${fuelMoney(it.total)}", fuel = it) }
        records.filterNot { it.id in sentLogs }
    }

    fun runRequest(block: suspend () -> Unit) {
        busy = true
        status = ""
        scope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status = error.message ?: "Motorlog request failed. Check the connection and try again."
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Appearance", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in AppTheme.entries) {
                FilterChip(selected = theme == option, onClick = { onThemeChange(option) }, label = { Text(option.name) })
            }
        }

        HorizontalDivider()
        Text("Send to Motorlog2", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = address,
            onValueChange = {
                if (address == store.motorlogAddress && it != address) token = ""
                address = it
                workspace = null
                vehicle = null
            },
            label = { Text("Motorlog site address") },
            enabled = !busy,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; workspace = null; vehicle = null },
            label = { Text("Motorlog API key") },
            enabled = !busy,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        Text("For wireless uploads, enter the HTTPS address of your Motorlog site. Open that address on your phone to verify it is reachable over Wi-Fi or mobile data.")
        Text("In Motorlog Settings, choose Generate API token and paste the key here.")
        OutlinedButton(enabled = !busy && token.isNotBlank(), onClick = {
            runRequest {
                val client = MotorlogClient(address, token.trim())
                workspace = withContext(Dispatchers.IO) {
                    val connected = client.workspace()
                    store.saveMotorlogConnection(cleanMotorlogAddress(address), token.trim())
                    connected
                }
                val connected = checkNotNull(workspace)
                val vehicles = connected.getJSONArray("vehicles")
                val drivers = connected.getJSONArray("drivers")
                val directory = MotorlogDirectory(
                    site = motorlogSite(address),
                    drivers = (0 until drivers.length()).map(drivers::getJSONObject)
                        .filter { it.optInt("active") == 1 }
                        .map { MotorlogChoice(it.getInt("id"), it.getString("name")) },
                    vehicles = (0 until vehicles.length()).map(vehicles::getJSONObject)
                        .map { MotorlogChoice(it.getInt("id"), motorlogVehicleName(it)) }
                )
                onDirectoryChange(directory)
                vehicle = null
                status = if (directory.vehicles.isEmpty()) {
                    "Synced ${directory.drivers.size} drivers. Add a vehicle in Motorlog before sending a record."
                } else {
                    "Synced ${directory.drivers.size} drivers and ${directory.vehicles.size} vehicles."
                }
            }
        }) { Text("Sync drivers and vehicles") }
        TextButton(enabled = !busy, onClick = {
            store.forgetMotorlogToken()
            onDirectoryChange(MotorlogDirectory())
            token = ""
            workspace = null
            vehicle = null
            status = "Saved API key removed."
        }) { Text("Forget saved API key") }

        val connected = workspace
        if (connected != null && pendingRecords.isEmpty()) {
            Text("No logs waiting to upload.")
        }
        if (connected != null && pendingRecords.isNotEmpty()) {
            val vehicles = connected.getJSONArray("vehicles")
            val choices = (0 until vehicles.length()).map(vehicles::getJSONObject)
            val selectedRecord = pendingRecords.firstOrNull { it.id == selectedRecordId }
            MotorlogPicker("Choose a log to upload", selectedRecord, pendingRecords, { it.label }, !busy) {
                selectedRecordId = it.id
                vehicle = null
            }

            val savedVehicleId = selectedRecord?.vehicleId
            val matchedVehicle = choices.firstOrNull {
                selectedRecord?.site == motorlogSite(address) && it.getInt("id") == savedVehicleId
            }
            val selectedVehicle = if (matchedVehicle == null) {
                if (savedVehicleId != null) {
                    Text("Confirm the vehicle for this log on the current Motorlog connection.")
                }
                if (choices.isNotEmpty()) {
                    MotorlogPicker("Choose vehicle", vehicle, choices, ::motorlogVehicleName, !busy) { vehicle = it }
                }
                vehicle
            } else {
                Text(motorlogVehicleName(matchedVehicle))
                matchedVehicle
            }
            Button(enabled = !busy && selectedVehicle != null && selectedRecord != null && selectedRecord.id !in sentLogs, onClick = {
                if (selectedVehicle != null && selectedRecord != null) {
                    runRequest {
                        val client = MotorlogClient(address, token.trim())
                        withContext(Dispatchers.IO) {
                            selectedRecord.trip?.let { client.sendTrip(it, selectedVehicle, connected) }
                            selectedRecord.fuel?.let { client.sendFuel(it, selectedVehicle, connected) }
                            selectedRecord.inspection?.let { client.sendInspection(it, selectedVehicle, connected) }
                        }
                        onSent(selectedRecord.id)
                        selectedRecordId = null
                        vehicle = null
                        status = if (selectedRecord.inspection == null) "Log sent to Motorlog."
                            else "Inspection draft and attached photos sent to Motorlog."
                    }
                }
            }) { Text("Send selected record") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotBlank()) Text(status)
    }
}

private fun motorlogVehicleName(vehicle: JSONObject): String {
    val name = listOf("model_year", "make", "model", "plate")
        .mapNotNull { vehicle.optString(it).takeUnless { value -> value.isBlank() || value == "null" } }
        .joinToString(" ")
    return "#${vehicle.getInt("id")} · $name"
}

@Composable
internal fun <T> MotorlogPicker(
    placeholder: String,
    selected: T?,
    options: List<T>,
    label: (T) -> String,
    enabled: Boolean,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(enabled = enabled, onClick = { expanded = true }) {
            Text(selected?.let(label) ?: placeholder)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    expanded = false
                    onSelect(option)
                })
            }
        }
    }
}
