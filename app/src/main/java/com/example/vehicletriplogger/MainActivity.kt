package com.example.vehicletriplogger

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

@Serializable
data class Trip(
    val id: String = UUID.randomUUID().toString(),
    val date: String = now(),
    val driver: String = "",
    val purpose: String = "",
    val startOdometer: Double = 0.0,
    val endOdometer: Double = 0.0,
    val notes: String = "",
    val startLocation: String = "",
    val endLocation: String = "",
    val motorlogVehicleId: Int? = null,
    val motorlogDriverId: Int? = null,
    val motorlogSite: String = "",
    val vehicleName: String = "",
    val routePoints: List<TripPoint> = emptyList(),
    val maxSpeedMps: Double? = null,
    val recordingDurationMs: Long? = null
) {
    val durationMs: Long? get() = recordingDurationMs ?: routeSampleDuration(routePoints)
    val route: String
        get() = if (startLocation.isNotBlank() && endLocation.isNotBlank()) "$startLocation > $endLocation" else ""

    val miles: Double
        get() = (endOdometer - startOdometer).coerceAtLeast(0.0)
}

@Serializable
data class InspectionItem(
    val id: String,
    val section: String,
    val title: String,
    val detail: String,
    val status: String = "UNSET",
    val notes: String = "",
    val photos: List<String> = emptyList()
)

@Serializable
data class Inspection(
    val id: String = UUID.randomUUID().toString(),
    val date: String = now(),
    val vehicle: String = "",
    val odometer: Double = 0.0,
    val items: List<InspectionItem> = defaultInspection(),
    val overallNotes: String = "",
    val motorlogVehicleId: Int? = null,
    val motorlogSite: String = "",
    val motorlogDriverId: Int? = null,
    val driverName: String = ""
)

fun now(): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

fun defaultInspection(): List<InspectionItem> {
    val groups = listOf(
        "IDENTIFICATION & DOCUMENTS" to listOf(
            "VIN / vehicle identification",
            "License plate and registration",
            "Insurance card / proof of insurance",
            "Odometer reading recorded"
        ),
        "EXTERIOR & BODY" to listOf(
            "Body panels free of unsafe damage",
            "Bumpers and guards secure",
            "Doors open, close and latch",
            "Hood and trunk/hatch latch securely",
            "Windows free of dangerous cracks",
            "Windshield free of critical damage",
            "Mirrors present, secure and properly positioned"
        ),
        "TIRES & WHEELS" to listOf(
            "Left front tire condition and tread",
            "Right front tire condition and tread",
            "Left rear tire condition and tread",
            "Right rear tire condition and tread",
            "Spare tire / inflator / repair kit present",
            "Wheels/rims free of dangerous damage",
            "Lug nuts/studs appear secure",
            "Tire pressures checked"
        ),
        "LIGHTS & ELECTRICAL" to listOf(
            "Low-beam headlights",
            "High-beam headlights",
            "Front turn signals",
            "Rear turn signals",
            "Brake lights",
            "Tail/marker lights",
            "Hazard flashers",
            "Reverse lights",
            "License plate light",
            "Interior lights",
            "Battery / terminals appear secure",
            "No critical warning lights illuminated"
        ),
        "CONTROLS & VISIBILITY" to listOf(
            "Horn",
            "Windshield wipers",
            "Windshield washer fluid/spray",
            "Defroster / defogger",
            "Parking brake",
            "Steering wheel/control response",
            "Seat adjustment controls lock securely"
        ),
        "BRAKES, STEERING & SUSPENSION" to listOf(
            "Brake pedal feels firm and normal",
            "Parking brake holds vehicle",
            "No abnormal brake noise/vibration",
            "Steering response is normal",
            "No excessive steering play",
            "No unusual suspension noise",
            "Vehicle sits level with no obvious suspension issue"
        ),
        "ENGINE & UNDER-HOOD" to listOf(
            "Engine oil level/condition checked",
            "Coolant level checked when safe",
            "Brake fluid level checked",
            "Power steering fluid checked if equipped",
            "Washer fluid level checked",
            "Belts/hoses appear serviceable",
            "No visible fluid leaks",
            "Engine starts and idles normally"
        ),
        "EXHAUST & EMISSIONS" to listOf(
            "Exhaust system appears secure",
            "No unusual exhaust noise",
            "No visible exhaust leak",
            "No unusual smoke/odor"
        ),
        "INTERIOR & PASSENGER SAFETY" to listOf(
            "Driver seat secure",
            "Passenger seats secure",
            "All accessible seat belts latch and retract",
            "Seat belt webbing undamaged",
            "Airbag/SRS warning status checked",
            "Child-seat anchors/latches accessible if equipped",
            "Floor areas clear of loose hazards",
            "Emergency exit/access paths clear"
        ),
        "SAFETY EQUIPMENT" to listOf(
            "First-aid kit present if required",
            "Fire extinguisher present if required",
            "Warning triangles/reflectors present if required",
            "Flashlight/emergency supplies present",
            "Jack/tools present if applicable"
        ),
        "ROAD TEST / FINAL CHECK" to listOf(
            "Vehicle accelerates normally",
            "Vehicle tracks straight",
            "Brakes operate normally during controlled test",
            "No abnormal vibration",
            "No abnormal warning lights after test",
            "No unusual noises during operation"
        )
    )

    return groups.flatMap { group ->
        val section = group.first
        val titles = group.second

        titles.map { title ->
            InspectionItem(
                id = UUID.randomUUID().toString(),
                section = section,
                title = title,
                detail = "Inspect and mark Pass, Fail, or N/A. Add a note/photo when useful."
            )
        }
    }
}

class Store(private val context: Context) {

    private val prefs =
        context.getSharedPreferences("vehicle_logger", Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
    }

    var theme: AppTheme
        get() = AppTheme.entries.firstOrNull { it.name == prefs.getString("theme", null) }
            ?: AppTheme.System
        set(value) { prefs.edit().putString("theme", value.name).apply() }

    val motorlogAddress: String
        get() = prefs.getString("motorlog_address", null) ?: "http://127.0.0.1/motorlog2/"

    fun motorlogToken(): String = prefs.getString("motorlog_encrypted_key", null)?.let {
        runCatching { MotorlogCredential.decrypt(it) }.getOrDefault("")
    }.orEmpty()

    fun saveMotorlogConnection(address: String, token: String) {
        val encrypted = MotorlogCredential.encrypt(token)
        check(prefs.edit().putString("motorlog_address", address)
            .putString("motorlog_encrypted_key", encrypted).commit()) { "Could not save the Motorlog API key." }
    }

    fun resetMotorlogLogin() {
        prefs.edit().remove("motorlog_encrypted_key").remove("motorlog_address").apply()
    }

    fun motorlogDirectory(): MotorlogDirectory = runCatching {
        json.decodeFromString<MotorlogDirectory>(prefs.getString("motorlog_directory", null).orEmpty())
    }.getOrDefault(MotorlogDirectory())

    fun saveMotorlogDirectory(directory: MotorlogDirectory) {
        prefs.edit().putString("motorlog_directory", json.encodeToString(directory)).apply()
    }

    fun failedLogs(): Set<String> = prefs.getStringSet("failed_logs", emptySet()).orEmpty().toSet()

    fun saveFailedLogs(ids: Set<String>) {
        prefs.edit().putStringSet("failed_logs", ids).apply()
    }

    fun skippedLogs(): Set<String> = prefs.getStringSet("skipped_logs", emptySet()).orEmpty().toSet()

    fun saveSkippedLogs(ids: Set<String>) {
        prefs.edit().putStringSet("skipped_logs", ids).apply()
    }

    fun sentLogs(): Set<String> = prefs.getStringSet("sent_logs", emptySet()).orEmpty().toSet()

    fun saveSentLogs(ids: Set<String>) {
        prefs.edit().putStringSet("sent_logs", ids).apply()
    }

    fun fuelEntries(): List<FuelEntry> = runCatching {
        json.decodeFromString<List<FuelEntry>>(prefs.getString("fuel_entries", "[]") ?: "[]")
    }.getOrDefault(emptyList())

    fun saveFuelEntries(entries: List<FuelEntry>) {
        prefs.edit().putString("fuel_entries", json.encodeToString(entries)).apply()
    }

    fun trips(): List<Trip> =
        runCatching {
            json.decodeFromString<List<Trip>>(
                prefs.getString("trips", "[]") ?: "[]"
            )
        }.getOrDefault(emptyList())

    fun saveTrips(value: List<Trip>) {
        prefs.edit()
            .putString("trips", json.encodeToString(value))
            .apply()
    }

    fun inspections(): List<Inspection> =
        runCatching {
            json.decodeFromString<List<Inspection>>(
                prefs.getString("inspections", "[]") ?: "[]"
            )
        }.getOrDefault(emptyList())

    fun saveInspections(value: List<Inspection>) {
        prefs.edit()
            .putString("inspections", json.encodeToString(value))
            .apply()
    }
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            var ready by rememberSaveable { mutableStateOf(false) }
            if (ready) VehicleTripLoggerApp()
            else MotorlogSplash { ready = true }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleTripLoggerApp() {

    val context = LocalContext.current
    val store = remember { Store(context) }
    AndroidAppUpdatePrompt(store)
    var directory by remember { mutableStateOf(MotorlogDirectory()) }
    LaunchedEffect(store) {
        val address = store.motorlogAddress
        val token = store.motorlogToken()
        if (token.isNotBlank()) {
            try {
                val state = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    MotorlogClient(address, token).workspace()
                }
                if (state.optJSONObject("actor")?.optBoolean("mobile_session") == true) {
                    directory = motorlogDirectory(address, state)
                }
                store.saveMotorlogDirectory(directory)
                if (directory.canRecord) TripLocationService.resumeBackgroundSharing(context)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                context.stopService(android.content.Intent(context, TripLocationService::class.java))
            }
        }
    }

    LaunchedEffect(directory.assignedVehicleId) {
        if (directory.canRecord) directory.assignedVehicleId?.let { TripLocationService.armAndroidAuto(context, it) }
    }
    var tab by rememberSaveable { mutableStateOf(0) }
    var uploadingLogs by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = uploadingLogs) {}
    LaunchedEffect(tab, store.motorlogAddress, store.motorlogToken()) {
        if (tab == 5) return@LaunchedEffect
        val address = store.motorlogAddress
        val client = runCatching { MotorlogClient(address, store.motorlogToken()) }.getOrNull()
            ?: return@LaunchedEffect
        while (true) {
            try {
                val zones = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { client.liveZones() }
                publishZoneAlerts(context, client.mapBaseUrl.removeSuffix("/"), zones)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Retry when the workspace is reachable.
            }
            kotlinx.coroutines.delay(5_000)
        }
    }
    var sentLogs by remember { mutableStateOf(store.sentLogs()) }
    var skippedLogs by remember { mutableStateOf(store.skippedLogs()) }
    var failedLogs by remember { mutableStateOf(store.failedLogs()) }
    fun updateFailed(ids: Set<String>) {
        failedLogs = ids
        store.saveFailedLogs(ids)
    }
    fun updateSkipped(ids: Set<String>) {
        skippedLogs = ids
        store.saveSkippedLogs(ids)
    }
    fun markSent(id: String, sent: Boolean) {
        if (id in skippedLogs) updateSkipped(skippedLogs - id)
        if (id in failedLogs) updateFailed(failedLogs - id)
        sentLogs = if (sent) sentLogs + id else sentLogs - id
        store.saveSentLogs(sentLogs)
    }
    var fuel by remember { mutableStateOf(store.fuelEntries()) }
    var trips by remember { mutableStateOf(store.trips()) }
    var inspections by remember { mutableStateOf(store.inspections()) }
    var editingInspection by rememberSaveable(
        stateSaver = Saver<Inspection?, String>(
            save = { inspection -> inspection?.let { Json.encodeToString(it) } },
            restore = { Json.decodeFromString<Inspection>(it) }
        )
    ) {
        mutableStateOf<Inspection?>(null)
    }

    var theme by remember { mutableStateOf(store.theme) }
    val dark = when (theme) {
        AppTheme.System -> isSystemInDarkTheme()
        AppTheme.Light -> false
        AppTheme.Dark -> true
    }
    LaunchedEffect(dark, context) {
        val clear = android.graphics.Color.TRANSPARENT
        val barStyle = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        (context as? ComponentActivity)?.enableEdgeToEdge(barStyle, barStyle)
    }

    MaterialTheme(colorScheme = if (dark) MotorlogDarkColors else lightColorScheme()) {

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text("Vehicle Trip Logger")
                    },
                    actions = {
                        IconButton(enabled = !uploadingLogs, onClick = { tab = 3 }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                )
            },

            bottomBar = {
                NavigationBar {

                    NavigationBarItem(
                        selected = tab == 0,
                        enabled = !uploadingLogs,
                        onClick = { tab = 0 },
                        icon = {
                            Icon(Icons.Default.Home, null)
                        },
                        label = {
                            Text("Home")
                        }
                    )

                    NavigationBarItem(
                        selected = tab == 1,
                        enabled = !uploadingLogs,
                        onClick = { tab = 1 },
                        icon = {
                            Icon(Icons.Default.DirectionsCar, null)
                        },
                        label = {
                            Text("Trips")
                        }
                    )

                    NavigationBarItem(
                        selected = tab == 4,
                        enabled = !uploadingLogs,
                        onClick = { tab = 4 },
                        icon = { Icon(Icons.Default.LocalGasStation, null) },
                        label = { Text("Fuel") }
                    )

                    NavigationBarItem(
                        selected = tab == 5,
                        enabled = !uploadingLogs,
                        onClick = { tab = 5 },
                        icon = { Icon(Icons.Default.LocationOn, null) },
                        label = { Text("Live") }
                    )

                    NavigationBarItem(
                        selected = tab == 6,
                        enabled = directory.canRecord && !uploadingLogs,
                        onClick = { tab = 6 },
                        icon = { Icon(Icons.Default.CloudUpload, null) },
                        label = { Text("Upload Logs", textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                    )

                    NavigationBarItem(
                        selected = tab == 2,
                        enabled = !uploadingLogs,
                        onClick = { tab = 2 },
                        icon = {
                            Icon(Icons.Default.FactCheck, null)
                        },
                        label = {
                            Text("Inspect")
                        }
                    )
                }
            }

        ) { pad ->

            if (directory.canRecord && editingInspection != null && tab == 2) {

                InspectionScreen(
                    inspection = editingInspection!!,
                    directory = directory,
                    onChange = { updated ->
                        editingInspection = updated
                    },
                    onSave = {
                        if (inspections.firstOrNull { saved -> saved.id == it.id } != it) {
                            markSent(it.id, false)
                        }

                        inspections =
                            listOf(it) +
                                    inspections.filterNot { existing ->
                                        existing.id == it.id
                                    }

                        store.saveInspections(inspections)
                        editingInspection = null
                    },
                    modifier = Modifier.padding(pad)
                )

            } else {

                when (if (directory.canRecord) tab else 3) {

                    0 -> VehicleDashboard(
                        trips = trips,
                        inspections = inspections,
                        fuel = fuel,
                        onTrips = { tab = 1 },
                        onFuel = { tab = 4 },
                        modifier = Modifier.padding(pad)
                    )

                    1 -> TripScreen(
                        trips = trips,
                        directory = directory,
                        sentLogs = sentLogs,
                        skippedLogs = skippedLogs,
                        failedLogs = failedLogs,
                        onDelete = { id ->
                            if (!directory.isRestricted) {
                                markSent(id, false)
                                trips = trips.filterNot { it.id == id }
                                store.saveTrips(trips)
                            }
                        },
                        onSave = { trip ->
                            if (directory.isRestricted && trips.any { it.id == trip.id }) return@TripScreen
                            if (trips.firstOrNull { it.id == trip.id } != trip) markSent(trip.id, false)
                            trips = if (trips.any { it.id == trip.id }) {
                                trips.map { if (it.id == trip.id) trip else it }
                            } else {
                                listOf(trip) + trips
                            }
                            store.saveTrips(trips)
                        },
                        modifier = Modifier.padding(pad)
                    )

                    2 -> InspectionListScreen(
                        inspections = inspections,
                        sentLogs = sentLogs,
                        skippedLogs = skippedLogs,
                        failedLogs = failedLogs,
                        onNew = {
                            editingInspection = Inspection(
                                vehicle = directory.assignedVehicle?.label.orEmpty(),
                                motorlogVehicleId = directory.assignedVehicleId,
                                motorlogSite = directory.site,
                                motorlogDriverId = directory.assignedDriver?.id,
                                driverName = directory.assignedDriver?.label.orEmpty()
                            )
                        },
                        onOpen = { inspection ->
                            editingInspection = inspection
                        },
                        modifier = Modifier.padding(pad)
                    )

                    4 -> FuelScreen(
                        entries = fuel,
                        directory = directory,
                        sentLogs = sentLogs,
                        skippedLogs = skippedLogs,
                        failedLogs = failedLogs,
                        onSave = { entry ->
                            if (fuel.firstOrNull { it.id == entry.id } != entry) markSent(entry.id, false)
                            fuel = listOf(entry) + fuel.filterNot { it.id == entry.id }
                            store.saveFuelEntries(fuel)
                        },
                        onDelete = { id ->
                            markSent(id, false)
                            fuel = fuel.filterNot { it.id == id }
                            store.saveFuelEntries(fuel)
                        },
                        modifier = Modifier.padding(pad)
                    )

                    5 -> LiveLocations(store.motorlogAddress, store.motorlogToken(), directory, Modifier.padding(pad))

                    3, 6 -> MotorlogSettings(
                        theme = theme,
                        onThemeChange = { theme = it; store.theme = it },
                        store = store,
                        onDirectoryChange = { updated ->
                            store.saveMotorlogDirectory(updated)
                            directory = updated
                        },
                        trips = trips,
                        fuel = fuel,
                        sentLogs = sentLogs,
                        skippedLogs = skippedLogs,
                        onSent = { markSent(it, true) },
                        onSkipped = {
                            updateSkipped(skippedLogs + it)
                            updateFailed(failedLogs - it)
                        },
                        onFailed = { updateFailed(failedLogs + it) },
                        onRetrySkipped = { updateSkipped(emptySet()) },
                        uploadOnly = tab == 6 && directory.canRecord,
                        onUploadActivityChange = { uploadingLogs = it },
                        inspections = inspections,
                        modifier = Modifier.padding(pad)
                    )
                }
            }
        }
    }
}

@Composable
fun TripScreen(
    trips: List<Trip>,
    directory: MotorlogDirectory,
    sentLogs: Set<String>,
    skippedLogs: Set<String>,
    failedLogs: Set<String>,
    onDelete: (String) -> Unit,
    onSave: (Trip) -> Unit,
    modifier: Modifier
) {

    val context = LocalContext.current
    LaunchedEffect(context) { TripRouteDraft.load(context) }
    val routePoints = TripRouteDraft.points
    val originLabel = { entered: String ->
        entered.trim().ifBlank { routePoints.firstOrNull()?.label().orEmpty() }
    }
    val destinationLabel = { entered: String ->
        entered.trim().ifBlank { routePoints.lastOrNull()?.label().orEmpty() }
    }
    val vehicleId = directory.assignedVehicleId
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var openTripId by rememberSaveable { mutableStateOf<String?>(null) }
    trips.firstOrNull { it.id == openTripId }?.let { trip ->
        SavedTripDialog(
            trip = trip,
            directory = directory,
            onDismiss = { openTripId = null },
            onSave = {
                onSave(it)
                openTripId = null
            }
        )
    }
    var deletingTrip by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDriver = directory.assignedDriver
    val selectedVehicle = directory.assignedVehicle
    var purpose by remember { mutableStateOf("") }
    val previous = trips.firstOrNull {
        if (selectedVehicle == null) it.motorlogVehicleId == null
        else it.motorlogVehicleId == selectedVehicle.id && it.motorlogSite == directory.site
    }
    var origin by rememberSaveable(vehicleId, previous?.id, previous?.endLocation) { mutableStateOf(previous?.endLocation.orEmpty()) }
    var destination by rememberSaveable(vehicleId, previous?.id) { mutableStateOf("") }
    val suggestedStart = previous?.endOdometer ?: selectedVehicle?.odometerMiles
    var start by rememberSaveable(vehicleId, previous?.id, suggestedStart) {
        mutableStateOf(suggestedStart?.let { String.format(java.util.Locale.US, "%.3f", it) }.orEmpty())
    }
    var endOverride by rememberSaveable(vehicleId, previous?.id) { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf("") }

    val startValue = start.trim().toDoubleOrNull()
    val estimatedMiles = remember(routePoints) {
        if (routePoints.size < 2) null else {
            val segment = FloatArray(1)
            routePoints.zipWithNext().sumOf { (from, to) ->
                android.location.Location.distanceBetween(from.lat, from.lon, to.lat, to.lon, segment)
                segment[0].toDouble()
            } / 1609.344
        }
    }
    val estimatedEnd = estimatedMiles?.let { miles ->
        startValue?.takeIf { it.isFinite() && it >= 0 }?.let {
            val rounded = kotlin.math.floor(it + miles + 0.5)
            val reading = maxOf(rounded, kotlin.math.ceil(it))
            String.format(java.util.Locale.US, "%.0f", reading)
        }
    }
    val end = endOverride ?: estimatedEnd.orEmpty()
    val endValue = end.trim().toDoubleOrNull()
    val validStart = startValue != null && startValue.isFinite() && startValue >= 0
    val validEnd = endValue != null && endValue.isFinite() && endValue >= 0 &&
        (startValue == null || endValue >= startValue)

    deletingTrip?.let { id ->
        AlertDialog(
            onDismissRequest = { deletingTrip = null },
            title = { Text("Delete trip?") },
            text = { Text("This removes the trip from this phone. Copies already sent to Motorlog stay there.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(id)
                    deletingTrip = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingTrip = null }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        state = listState
    ) {

        item {
            Column {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {

                    Text(
                        "Trip Logger",
                        style = MaterialTheme.typography.headlineMedium
                    )

                    Icon(
                        Icons.Default.DirectionsCar,
                        null
                    )
                }

                Text("Driver: ${selectedDriver?.label.orEmpty()}")
                Text("Vehicle: ${selectedVehicle?.label.orEmpty()}")
                TripRecordingControls(selectedVehicle?.id) {
                    scope.launch { listState.animateScrollToItem(1) }
                }

                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Trip purpose") }
                )

                OutlinedTextField(
                    value = origin,
                    onValueChange = { origin = it.take(98) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Where did the trip start?") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = destination,
                    onValueChange = { destination = it.take(98) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Where did the trip end?") },
                    singleLine = true
                )

                OutlinedTextField(
                    value = start,
                    onValueChange = { start = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Start odometer (mi)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = start.isNotBlank() && !validStart
                )

                OutlinedTextField(
                    value = end,
                    onValueChange = { endOverride = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("End odometer (mi)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = end.isNotBlank() && !validEnd,
                    supportingText = {
                        if (end.isNotBlank() && !validEnd) Text("Enter a reading at or above the starting mileage.")
                        else if (estimatedEnd != null) Text("GPS estimate: $estimatedEnd mi")
                    }
                )

                if (estimatedEnd != null) {
                    TextButton(onClick = { endOverride = null }) { Text("Use GPS estimate") }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Notes") }
                )

                Spacer(Modifier.height(8.dp))

                Button(
                    enabled = !TripRouteDraft.recording && validStart && validEnd &&
                        originLabel(origin).isNotBlank() && destinationLabel(destination).isNotBlank() &&
                        directory.canRecord,
                    onClick = {
                        onSave(
                            Trip(
                                date = routePoints.firstOrNull()?.let {
                                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(it.time))
                                } ?: now(),
                                driver = selectedDriver?.label.orEmpty(),
                                purpose = purpose,
                                startOdometer = checkNotNull(startValue),
                                endOdometer = checkNotNull(endValue),
                                notes = notes,
                                startLocation = originLabel(origin),
                                endLocation = destinationLabel(destination),
                                motorlogVehicleId = selectedVehicle?.id,
                                motorlogDriverId = selectedDriver?.id,
                                motorlogSite = directory.site,
                                vehicleName = selectedVehicle?.label.orEmpty(),
                                routePoints = routePoints,
                                maxSpeedMps = TripRouteDraft.maxSpeedMps,
                                recordingDurationMs = TripRouteDraft.durationMs.takeIf { it > 0 }
                            )
                        )

                        TripRouteDraft.clear(context)
                        purpose = ""
                        endOverride = null
                        notes = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {

                    Icon(
                        Icons.Default.Save,
                        null
                    )

                    Spacer(Modifier.width(8.dp))

                    Text("Save Trip")
                }

                Spacer(Modifier.height(16.dp))

            }
        }
        item {
            Text("Trip history", style = MaterialTheme.typography.headlineSmall)
            if (trips.isEmpty()) Text("No saved trips yet.")
        }
        items(
            items = trips,
            key = { trip: Trip -> trip.id }
        ) { trip: Trip ->

            Card(
                border = uploadLogBorder(trip.id in sentLogs, trip.id in skippedLogs, trip.id in failedLogs),
                onClick = { openTripId = trip.id },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {

                Column(
                    Modifier.padding(14.dp)
                ) {

                    Text(
                        "${trip.date} â€¢ ${"%.1f".format(trip.miles)} mi",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        "${trip.driver.ifBlank { "No driver" }} â€¢ " +
                                trip.purpose.ifBlank { "No purpose" }
                    )

                    UploadLogLabel(trip.id in sentLogs, trip.id in skippedLogs, trip.id in failedLogs)
                    if (trip.vehicleName.isNotBlank()) Text(trip.vehicleName)
                    Row {
                        TextButton(onClick = { openTripId = trip.id }) { Text("View or edit") }
                        if (!directory.isRestricted) TextButton(onClick = { deletingTrip = trip.id }) { Text("Delete trip") }
                    }

                    if (trip.route.isNotBlank()) {
                        Text(trip.route, style = MaterialTheme.typography.titleMedium)
                    }

                    if (trip.notes.isNotBlank()) {
                        Text(trip.notes)
                    }
                }
            }
        }
    }
}

@Composable
fun InspectionListScreen(
    inspections: List<Inspection>,
    sentLogs: Set<String>,
    skippedLogs: Set<String>,
    failedLogs: Set<String>,
    onNew: () -> Unit,
    onOpen: (Inspection) -> Unit,
    modifier: Modifier
) {

    Column(
        modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {

            Text(
                "Inspections",
                style = MaterialTheme.typography.headlineMedium
            )

            FilledTonalButton(
                onClick = onNew
            ) {

                Icon(
                    Icons.Default.Add,
                    null
                )

                Spacer(Modifier.width(5.dp))

                Text("New")
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            Modifier.weight(1f)
        ) {

            items(
                items = inspections,
                key = { inspection: Inspection -> inspection.id }
            ) { inspection: Inspection ->

                val fails = inspection.items.count { item ->
                    item.status == "FAIL"
                }

                val unset = inspection.items.count { item ->
                    item.status == "UNSET"
                }

                Card(
                    border = uploadLogBorder(inspection.id in sentLogs, inspection.id in skippedLogs, inspection.id in failedLogs),
                    onClick = {
                        onOpen(inspection)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp)
                ) {

                    Column(
                        Modifier.padding(16.dp)
                    ) {

                        Text(
                            inspection.vehicle.ifBlank {
                                "Vehicle inspection"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            "${inspection.date} â€¢ Odometer ${inspection.odometer}"
                        )

                        Text(
                            "Failures: $fails â€¢ Unchecked: $unset"
                        )
                        UploadLogLabel(inspection.id in sentLogs, inspection.id in skippedLogs, inspection.id in failedLogs)
                    }
                }
            }
        }
    }
}

@Composable
fun InspectionScreen(
    inspection: Inspection,
    directory: MotorlogDirectory,
    onChange: (Inspection) -> Unit,
    onSave: (Inspection) -> Unit,
    modifier: Modifier
) {

    var expanded by rememberSaveable(inspection.id) {
        mutableStateOf<String?>(null)
    }

    val context = LocalContext.current

    val groupedSections =
        remember(inspection.items) {
            inspection.items.groupBy { item ->
                item.section
            }.toList()
        }

    Column(
        modifier.fillMaxSize()
    ) {

        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {

            Column {

                Text(
                    "Vehicle Inspection",
                    style = MaterialTheme.typography.headlineSmall
                )

                Text(
                    "${inspection.items.count { it.status == "PASS" }} pass â€¢ " +
                            "${inspection.items.count { it.status == "FAIL" }} fail â€¢ " +
                            "${inspection.items.count { it.status == "UNSET" }} unchecked"
                )
            }

            Button(
                onClick = {
                    onSave(inspection)
                }
            ) {
                Text("Save")
            }
        }

        LazyColumn(
            Modifier.weight(1f)
        ) {

            item {

                Text("Driver: ${inspection.driverName}")
                Text("Vehicle: ${inspection.vehicle}")

                OutlinedTextField(
                    value =
                        if (inspection.odometer == 0.0) {
                            ""
                        } else {
                            inspection.odometer.toString()
                        },
                    onValueChange = {
                        onChange(
                            inspection.copy(
                                odometer =
                                    it.toDoubleOrNull() ?: 0.0
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    label = {
                        Text("Inspection odometer")
                    }
                )

                Spacer(Modifier.height(8.dp))
            }

            groupedSections.forEach { sectionEntry ->

                val section = sectionEntry.first
                val sectionItems = sectionEntry.second

                item {

                    Text(
                        section,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(
                            horizontal = 12.dp,
                            vertical = 10.dp
                        )
                    )
                }

                items(
                    items = sectionItems,
                    key = { inspectionItem: InspectionItem ->
                        inspectionItem.id
                    }
                ) { inspectionItem: InspectionItem ->

                    InspectionRow(
                        item = inspectionItem,
                        expanded = expanded == inspectionItem.id,

                        onExpand = {
                            expanded =
                                if (expanded == inspectionItem.id) {
                                    null
                                } else {
                                    inspectionItem.id
                                }
                        },

                        onChange = { updated: InspectionItem ->

                            onChange(
                                inspection.copy(
                                    items = inspection.items.map { current ->
                                        if (current.id == updated.id) {
                                            updated
                                        } else {
                                            current
                                        }
                                    }
                                )
                            )
                        },

                        context = context
                    )
                }
            }

            item {

                OutlinedTextField(
                    value = inspection.overallNotes,
                    onValueChange = {
                        onChange(
                            inspection.copy(
                                overallNotes = it
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    label = {
                        Text("Overall inspection notes")
                    },
                    minLines = 4
                )

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun InspectionRow(
    item: InspectionItem,
    expanded: Boolean,
    onExpand: () -> Unit,
    onChange: (InspectionItem) -> Unit,
    context: Context
) {

    var cameraPath by rememberSaveable(item.id) { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = cameraPath?.let { File(it) }
        cameraPath = null
        if (success && file != null && file.length() > 0) {
            onChange(item.copy(photos = item.photos + file.absolutePath))
        } else {
            file?.delete()
            if (success) cameraError = "The camera returned no photo. Try again or use Gallery."
        }
    }

    val galleryLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri: Uri? ->

            if (uri != null) {

                val file = File(
                    context.filesDir,
                    "photo_${UUID.randomUUID()}.jpg"
                )

                runCatching {

                    context.contentResolver
                        .openInputStream(uri)
                        ?.use { input ->

                            file.outputStream()
                                .use { output ->

                                    input.copyTo(output)
                                }
                        }

                    onChange(
                        item.copy(
                            photos = item.photos + file.absolutePath
                        )
                    )
                }
            }
        }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 8.dp,
                vertical = 4.dp
            )
    ) {

        Column(
            Modifier.padding(12.dp)
        ) {

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {

                Icon(
                    imageVector =
                        if (item.status == "FAIL") {
                            Icons.Default.Warning
                        } else {
                            Icons.Default.CheckCircle
                        },
                    contentDescription = null
                )

                Spacer(Modifier.width(8.dp))

                Column(
                    Modifier.weight(1f)
                ) {

                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        item.detail,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                TextButton(
                    onClick = onExpand
                ) {

                    Text(
                        if (expanded) {
                            "Hide"
                        } else {
                            "Details"
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {

                FilterChip(
                    selected = item.status == "PASS",
                    onClick = {
                        onChange(
                            item.copy(status = "PASS")
                        )
                    },
                    label = {
                        Text("PASS")
                    }
                )

                FilterChip(
                    selected = item.status == "FAIL",
                    onClick = {
                        onChange(
                            item.copy(status = "FAIL")
                        )
                    },
                    label = {
                        Text("FAIL")
                    }
                )

                FilterChip(
                    selected = item.status == "NA",
                    onClick = {
                        onChange(
                            item.copy(status = "NA")
                        )
                    },
                    label = {
                        Text("N/A")
                    }
                )
            }

            if (expanded) {

                OutlinedTextField(
                    value = item.notes,
                    onValueChange = {
                        onChange(
                            item.copy(
                                notes = it
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    label = {
                        Text("Inspection notes")
                    },
                    minLines = 2
                )

                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {

                    Button(
                        enabled = cameraPath == null,
                        onClick = {
                            val file = File(context.filesDir, "photo_${UUID.randomUUID()}.jpg")
                            cameraError = null
                            try {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
                                cameraPath = file.absolutePath
                                cameraLauncher.launch(uri)
                            } catch (_: RuntimeException) {
                                cameraPath = null
                                file.delete()
                                cameraError = "Could not open the camera. Try again or use Gallery."
                            }
                        }
                    ) {

                        Icon(
                            Icons.Default.CameraAlt,
                            null
                        )

                        Spacer(Modifier.width(5.dp))

                        Text("Camera")
                    }

                    OutlinedButton(
                        onClick = {
                            galleryLauncher.launch("image/*")
                        }
                    ) {

                        Icon(
                            Icons.Default.PhotoLibrary,
                            null
                        )

                        Spacer(Modifier.width(5.dp))

                        Text("Gallery")
                    }
                }

                cameraError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                if (item.photos.isNotEmpty()) {

                    Text(
                        "Attached photos: ${item.photos.size}",
                        modifier = Modifier.padding(top = 8.dp)
                    )

                    item.photos.forEach { path ->

                        AsyncImage(
                            model = File(path),
                            contentDescription = "Inspection photo",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .padding(vertical = 4.dp),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        }
    }
}


private enum class UploadStatus(val label: String, val color: Color, val text: Color) {
    Sent("Sent to Motorlog", Color(0xFF28783E), Color.White),
    Pending("Upload pending", Color.White, Color.Black),
    Failed("Upload failed", Color(0xFFB32032), Color.White),
    Skipped("Upload skipped", Color(0xFFF2A043), Color.Black)
}

private fun uploadStatus(sent: Boolean, skipped: Boolean, failed: Boolean) = when {
    sent -> UploadStatus.Sent
    skipped -> UploadStatus.Skipped
    failed -> UploadStatus.Failed
    else -> UploadStatus.Pending
}

@Composable
internal fun uploadLogBorder(sent: Boolean, skipped: Boolean, failed: Boolean): BorderStroke {
    val status = uploadStatus(sent, skipped, failed)
    val borderColor = if (status == UploadStatus.Pending && MaterialTheme.colorScheme.background != Color.Black) {
        MaterialTheme.colorScheme.outline
    } else {
        status.color
    }
    return BorderStroke(2.dp, borderColor)
}

@Composable
internal fun UploadLogLabel(sent: Boolean, skipped: Boolean, failed: Boolean) {
    val status = uploadStatus(sent, skipped, failed)
    Surface(color = status.color, contentColor = status.text, shape = MaterialTheme.shapes.small) {
        Text(status.label, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}
