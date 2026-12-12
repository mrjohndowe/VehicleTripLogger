package com.example.vehicletriplogger

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class AppTheme { System, Light, Dark }

private data class UploadDecision(val message: String, val result: CompletableDeferred<Boolean>)

private data class MotorlogRecord(
    val id: String,
    val label: String,
    val trip: Trip? = null,
    val inspection: Inspection? = null,
    val fuel: FuelEntry? = null
) {
    val vehicleId get() = trip?.motorlogVehicleId ?: fuel?.vehicleId ?: inspection?.motorlogVehicleId
    val site get() = trip?.motorlogSite ?: fuel?.site ?: inspection?.motorlogSite
    val date get() = trip?.date ?: inspection?.date ?: checkNotNull(fuel).date
    val odometer get() = trip?.startOdometer ?: inspection?.odometer ?: checkNotNull(fuel).odometer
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
    skippedLogs: Set<String>,
    onSent: (String) -> Unit,
    onSkipped: (String) -> Unit,
    onFailed: (String) -> Unit,
    onRetrySkipped: () -> Unit,
    modifier: Modifier = Modifier
) {
    var address by remember { mutableStateOf(store.motorlogAddress) }
    var token by remember { mutableStateOf(store.motorlogToken()) }
    var workspace by remember { mutableStateOf<JSONObject?>(null) }
    var selectedVehicles by remember { mutableStateOf(emptySet<Int>()) }
    var unassignedVehicleId by remember { mutableStateOf<Int?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var decision by remember { mutableStateOf<UploadDecision?>(null) }
    val scope = rememberCoroutineScope()
    decision?.let { prompt ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Review Motorlog upload") },
            text = { Text(prompt.message + "\n\nMotorlog can still reject an upload that breaks its validation rules.") },
            confirmButton = { TextButton(onClick = { prompt.result.complete(true) }) { Text("Force upload") } },
            dismissButton = { TextButton(onClick = { prompt.result.complete(false) }) { Text("Skip log") } }
        )
    }
    val pendingRecords = remember(trips, inspections, fuel, sentLogs, skippedLogs) {
        val records = trips.map { MotorlogRecord(it.id, "Trip · ${it.date} · ${it.route.ifBlank { it.purpose }}", trip = it) } +
            inspections.map { MotorlogRecord(it.id, "Inspection · ${it.date} · ${it.vehicle}", inspection = it) } +
            fuel.map { MotorlogRecord(it.id, "Fuel · ${it.date} · ${fuelMoney(it.total)}", fuel = it) }
        records.filterNot { it.id in sentLogs || it.id in skippedLogs }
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
        AndroidAppUpdateSettings(store)
        HorizontalDivider()
        Text("Send to Motorlog2", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = address,
            onValueChange = {
                if (address == store.motorlogAddress && it != address) token = ""
                address = it
                workspace = null
                selectedVehicles = emptySet()
                unassignedVehicleId = null
            },
            label = { Text("Motorlog site address") },
            enabled = !busy,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = token,
            onValueChange = {
                token = it
                workspace = null
                selectedVehicles = emptySet()
                unassignedVehicleId = null
            },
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
                onDirectoryChange(directory)
                selectedVehicles = emptySet()
                unassignedVehicleId = null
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
            selectedVehicles = emptySet()
            unassignedVehicleId = null
            status = "Saved API key removed."
        }) { Text("Forget saved API key") }

        if (skippedLogs.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = onRetrySkipped) {
                Text("Retry skipped logs (${skippedLogs.size})")
            }
        }

        val connected = workspace
        val mayUploadFuel = connected?.optJSONObject("actor")?.optString("role", "admin") != "user"
        val uploadableRecords = if (mayUploadFuel) pendingRecords else pendingRecords.filter { it.fuel == null }
        if (!mayUploadFuel) Text("Connected as a User. This account can upload trips and inspections.")
        if (connected != null && uploadableRecords.isEmpty()) {
            Text("No logs waiting to upload.")
        }
        if (connected != null && uploadableRecords.isNotEmpty()) {
            val vehicles = connected.getJSONArray("vehicles")
            val choices = (0 until vehicles.length()).map(vehicles::getJSONObject)
            val byId = choices.associateBy { it.getInt("id") }
            val site = motorlogSite(address)
            fun assignedVehicle(record: MotorlogRecord): Int? {
                if (record.vehicleId != null) {
                    return record.vehicleId?.takeIf { record.site == site && it in byId }
                }
                val name = record.inspection?.vehicle?.trim().orEmpty()
                if (name.isEmpty()) return null
                return choices.singleOrNull { vehicle ->
                    listOf(
                        motorlogVehicleName(vehicle),
                        vehicle.optString("plate"),
                        listOf("model_year", "make", "model").joinToString(" ") { vehicle.optString(it) }.trim()
                    ).any { it.equals(name, ignoreCase = true) }
                }?.getInt("id")
            }
            val assignments = uploadableRecords.associateWith(::assignedVehicle)
            val unassignedCount = assignments.values.count { it == null }
            val selectedChoices = choices.filter { it.getInt("id") in selectedVehicles }
            Text("Select vehicles to upload their pending logs.")
            for ((id, choice) in byId) {
                val count = assignments.values.count { it == id }
                Row {
                    Checkbox(checked = id in selectedVehicles, enabled = !busy, onCheckedChange = {
                        selectedVehicles = if (it) selectedVehicles + id else selectedVehicles - id
                        if (!it && unassignedVehicleId == id) unassignedVehicleId = null
                    })
                    Text("${motorlogVehicleName(choice)} · $count pending", modifier = Modifier.padding(top = 12.dp))
                }
            }
            if (unassignedCount > 0) {
                Text("$unassignedCount pending logs need a vehicle. Leave them pending or choose one vehicle for all of them.")
                if (selectedChoices.isNotEmpty()) {
                    MotorlogPicker("Assign these logs to a vehicle", unassignedVehicleId?.let(byId::get), selectedChoices,
                        ::motorlogVehicleName, !busy) { unassignedVehicleId = it.getInt("id") }
                    if (unassignedVehicleId != null) {
                        TextButton(enabled = !busy, onClick = { unassignedVehicleId = null }) {
                            Text("Leave unassigned logs pending")
                        }
                    }
                }
            }
            val batch = uploadableRecords
                .sortedWith(compareBy<MotorlogRecord> { it.date.take(10) }
                    .thenBy { it.odometer }.thenBy { it.date }.thenBy { it.id })
                .mapNotNull { log ->
                    val id = assignments[log] ?: unassignedVehicleId
                    if (id != null && id in selectedVehicles) byId[id]?.let { log to it } else null
                }

            Button(enabled = !busy && batch.isNotEmpty(), onClick = {
                runRequest {
                    val client = MotorlogClient(address, token.trim())
                    var uploaded = 0
                    var skipped = 0
                    for ((log, targetVehicle) in batch) {
                        try {
                            val currentWorkspace = withContext(Dispatchers.IO) { client.workspace() }
                            val warning = motorlogUploadWarning(currentWorkspace, targetVehicle, log.trip, log.fuel, log.inspection)
                            if (warning != null) {
                                val result = CompletableDeferred<Boolean>()
                                decision = UploadDecision("${log.label}\n$warning", result)
                                val force = try { result.await() } finally { decision = null }
                                if (!force) {
                                    onSkipped(log.id)
                                    skipped++
                                    status = "Uploaded $uploaded, skipped $skipped of ${batch.size} logs."
                                    continue
                                }
                            }
                            withContext(Dispatchers.IO) {
                                log.trip?.let { client.sendTrip(it, targetVehicle, currentWorkspace) }
                                log.fuel?.let { client.sendFuel(it, targetVehicle, currentWorkspace) }
                                log.inspection?.let { client.sendInspection(it, targetVehicle, currentWorkspace) }
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            onFailed(log.id)
                            throw IllegalStateException("Uploaded $uploaded, skipped $skipped. Stopped at ${log.label}: ${error.message.orEmpty()}", error)
                        }
                        onSent(log.id)
                        uploaded++
                        status = "Uploaded $uploaded, skipped $skipped of ${batch.size} logs."
                    }
                }
            }) { Text("Upload ${batch.size} pending logs") }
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

@Composable
internal fun LiveLocations(address: String, token: String, directory: MotorlogDirectory, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {}
    var zones by remember(address, token) { mutableStateOf<JSONObject?>(null) }
    var zoneStatus by remember(address, token) { mutableStateOf<String?>(null) }
    var zoneName by remember(address, token) { mutableStateOf("") }
    var radius by remember(address, token) { mutableStateOf("150") }
    var creating by remember(address, token) { mutableStateOf(false) }
    var locations by remember(address, token) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var status by remember(address, token) { mutableStateOf("Loading live locations...") }
    var selectedId by remember(address, token) { mutableStateOf<Int?>(null) }
    var orientation by remember { mutableStateOf("true") }
    var rotation by remember { mutableStateOf(0) }
    val clientResult = remember(address, token) { runCatching { MotorlogClient(address, token) } }
    val client = clientResult.getOrNull()
    LaunchedEffect(client) {
        if (client == null) return@LaunchedEffect
        while (true) {
            try {
                val result = withContext(Dispatchers.IO) { client.liveLocations() }
                locations = (0 until result.length()).map(result::getJSONObject)
                status = if (locations.isEmpty()) "No recent shared locations." else ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                locations = emptyList()
                status = failure.message ?: "Could not load live locations."
            }
            try {
                zones = withContext(Dispatchers.IO) { client.liveZones() }
                zones?.let { publishZoneAlerts(context, client.mapBaseUrl.removeSuffix("/"), it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Older workspaces can still provide live locations.
            }
            delay(5_000)
        }
    }
    val location = locations.firstOrNull { it.optInt("vehicle_id") == selectedId } ?: locations.firstOrNull()
    val vehicleId = location?.optInt("vehicle_id")
    val sample = location?.optLong("sampled_ms")
    var html by remember(client, vehicleId) { mutableStateOf<String?>(null) }
    var mapError by remember(client, vehicleId, sample, orientation, rotation) { mutableStateOf<String?>(null) }
    LaunchedEffect(client, vehicleId, sample, orientation, rotation) {
        if (client != null && vehicleId != null) {
            try {
                html = withContext(Dispatchers.IO) { client.liveMap(vehicleId, orientation, rotation) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mapError = failure.message ?: "Could not load the live map."
            }
        }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Live view", style = MaterialTheme.typography.headlineSmall)
        if (client == null) Text("Connect to Motorlog in Settings to view live locations.")
        else if (status.isNotEmpty()) Text(status)

        zones?.let { state ->
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                TextButton(onClick = { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Enable zone notifications")
                }
            }
            val entries = state.optJSONArray("entries")
            if (entries != null && entries.length() > 0) {
                Text("Zone alerts", style = MaterialTheme.typography.titleMedium)
                repeat(minOf(entries.length(), 5)) { index -> Text(zoneEntryMessage(entries.getJSONObject(index))) }
            }
            val saved = state.optJSONArray("zones")
            if (saved != null && saved.length() > 0) {
                Text("Zones", style = MaterialTheme.typography.titleMedium)
                repeat(saved.length()) { index ->
                    val zone = saved.getJSONObject(index)
                    Text("${zone.optString("name")} · ${zone.optInt("radius_m")} m")
                }
            }
        }

        if (location != null && client != null) {
            fun label(id: Int) = directory.vehicles.firstOrNull { it.id == id }?.label ?: "Vehicle #$id"
            MotorlogPicker("Select vehicle", vehicleId, locations.map { it.optInt("vehicle_id") }, ::label, true) {
                selectedId = it
            }
            fun orientationLabel(value: String) = when (value) {
                "heading" -> "Heading up"
                "magnetic" -> "Magnetic north up"
                "manual" -> "Manual rotation"
                else -> "True north up"
            }
            MotorlogPicker("Map orientation", orientation, listOf("true", "heading", "magnetic", "manual"), ::orientationLabel, true) {
                orientation = it
            }
            if (orientation == "manual") {
                var angle by remember { mutableStateOf(rotation.toFloat()) }
                Text("Rotation: ${angle.toInt()}°")
                Slider(value = angle, onValueChange = { angle = it },
                    onValueChangeFinished = { rotation = angle.toInt() }, valueRange = 0f..359f)
            }
            val mapDocument = html
            val mapFailure = mapError
            if (mapFailure != null) Text(mapFailure)
            else if (mapDocument == null) Text("Loading map…")
            else {
                androidx.compose.ui.viewinterop.AndroidView(
                    modifier = Modifier.fillMaxWidth().height(340.dp),
                    factory = { context ->
                        android.webkit.WebView(context).apply {
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: android.webkit.WebView, request: android.webkit.WebResourceRequest
                                ): Boolean = true
                            }
                        }
                    },
                    update = { view ->
                        if (view.tag != mapDocument) {
                            view.tag = mapDocument
                            view.loadDataWithBaseURL(client.mapBaseUrl, mapDocument, "text/html", "UTF-8", null)
                        }
                    },
                    onRelease = { it.destroy() }
                )
            }
            val lat = location.getDouble("latitude")
            val lon = location.getDouble("longitude")
            if (zones?.optBoolean("can_create") == true) {
                Text("Create a zone around this location", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(zoneName, { zoneName = it }, label = { Text("Zone name") }, singleLine = true)
                OutlinedTextField(radius, { radius = it }, label = { Text("Radius (50–5,000 m)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                val zoneRadius = radius.toIntOrNull()
                Button(enabled = !creating && zoneName.isNotBlank() && zoneRadius != null && zoneRadius in 50..5000,
                    onClick = {
                        val name = zoneName.trim()
                        val meters = zoneRadius ?: return@Button
                        creating = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { client.createZone(name, lat, lon, meters) }
                                zoneName = ""
                                zoneStatus = "Zone created."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                zoneStatus = failure.message ?: "Could not create the zone."
                            } finally {
                                creating = false
                            }
                        }
                    }) { Text("Create zone") }
                zoneStatus?.let { Text(it) }
            }
            TextButton(onClick = { browser.openUri("https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=16/$lat/$lon") }) {
                Text("Open in OpenStreetMap")
            }
        }
    }
}

internal fun zoneEntryMessage(entry: JSONObject): String =
    "${entry.optString("driver_name")} entered ${entry.optString("zone_name")} (${entry.optString("vehicle_name")})."

internal fun publishZoneAlerts(context: android.content.Context, site: String, state: JSONObject) {
    val entries = state.optJSONArray("entries") ?: return
    val prefs = context.getSharedPreferences("zone_alerts", android.content.Context.MODE_PRIVATE)
    val newest = entries.optJSONObject(0)?.optInt("id") ?: 0
    val previous = prefs.getInt(site, newest)
    if (newest <= previous) {
        if (!prefs.contains(site)) prefs.edit().putInt(site, newest).apply()
        return
    }
    prefs.edit().putInt(site, newest).apply()
    if (android.os.Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    val channel = "zone_entries"
    manager.createNotificationChannel(android.app.NotificationChannel(channel, "Zone entries", android.app.NotificationManager.IMPORTANCE_DEFAULT))
    for (index in entries.length() - 1 downTo 0) {
        val entry = entries.getJSONObject(index)
        val id = entry.optInt("id")
        if (id <= previous) continue
        manager.notify(site, id, android.app.Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Zone entry")
            .setContentText(zoneEntryMessage(entry))
            .setAutoCancel(true)
            .build())
    }
}
