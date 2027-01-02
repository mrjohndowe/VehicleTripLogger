package com.example.vehicletriplogger

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.SystemClock
import android.os.Looper
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TripPoint(val lat: Double, val lon: Double, val time: Long, val stop: Boolean = false) {
    fun label(): String = String.format(Locale.US, "%.5f, %.5f", lat, lon)
}

internal object TripRouteDraft {
    private const val key = "points"
    var liveStatus by mutableStateOf<String?>(null)
    var points by mutableStateOf(emptyList<TripPoint>())
        private set
    var trackingVehicle by mutableStateOf<Int?>(null)
    var recording by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var maxSpeedMps by mutableStateOf<Double?>(null)
        private set
    var elapsedMs by mutableStateOf(0L)
        private set
    private var startedAt: Long? = null
    private var latestFix: Location? = null
    var stopFeedback by mutableStateOf<String?>(null)
        private set
    val durationMs: Long
        get() = elapsedMs + (startedAt?.let { SystemClock.elapsedRealtime() - it } ?: 0)

    fun startTiming() {
        latestFix = null
        stopFeedback = null
        startedAt = SystemClock.elapsedRealtime()
        recording = true
    }

    fun stopTiming(context: Context) {
        elapsedMs = durationMs
        startedAt = null
        recording = false
        prefs(context).edit().putLong("duration_ms", elapsedMs).apply()
    }

    fun observeLocation(location: Location) {
        latestFix = location
    }

    fun saveStop(context: Context) {
        if (!recording) return
        val fix = latestFix
        val last = points.lastOrNull()
        val ageMs = fix?.let { SystemClock.elapsedRealtime() - it.elapsedRealtimeNanos / 1_000_000 }
        if (fix == null || ageMs == null || ageMs !in 0L..10_000L || (last != null && fix.time < last.time)) {
            stopFeedback = "Waiting for a fresh GPS fix. Try again in a moment."
            return
        }
        if (last?.time == fix.time && last.stop) {
            stopFeedback = "This GPS fix already has a saved stop."
            return
        }
        if (points.size >= 5000 && last?.time != fix.time) {
            stopFeedback = "The route is full."
            return
        }
        val stop = TripPoint(fix.latitude, fix.longitude, fix.time, stop = true)
        points = if (last?.time == fix.time) points.dropLast(1) + stop else points + stop
        persistPoints(context)
        stopFeedback = "Stop saved. Recording continues."
    }

    fun observeSpeed(context: Context, location: Location) {
        val ageMs = SystemClock.elapsedRealtime() - location.elapsedRealtimeNanos / 1_000_000
        if (ageMs !in 0L..10_000L) return
        if (!location.hasSpeed() || (location.hasSpeedAccuracy() && location.speedAccuracyMetersPerSecond > 3f)) return
        val speed = location.speed.toDouble()
        if (!speed.isFinite() || speed !in 0.0..200.0 || speed <= (maxSpeedMps ?: -1.0)) return
        maxSpeedMps = speed
        prefs(context).edit().putString("max_speed_mps", speed.toString()).apply()
    }

    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences("trip_route_draft", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        points = runCatching { Json.decodeFromString<List<TripPoint>>(prefs(context).getString(key, "[]") ?: "[]") }
            .getOrDefault(emptyList())
        elapsedMs = prefs(context).getLong("duration_ms", routeSampleDuration(points) ?: 0L)
        maxSpeedMps = prefs(context).getString("max_speed_mps", null)?.toDoubleOrNull()
        loaded = true
    }

    fun add(context: Context, point: TripPoint) {
        points = points + point
        persistPoints(context)
    }

    private fun persistPoints(context: Context) {
        prefs(context).edit().putString(key, Json.encodeToString(points)).putLong("duration_ms", durationMs).apply()
    }

    fun clear(context: Context) {
        points = emptyList()
        stopFeedback = null
        maxSpeedMps = null
        elapsedMs = 0
        prefs(context).edit().remove(key).remove("max_speed_mps").remove("duration_ms").apply()
    }
}

class TripLocationService : Service(), LocationListener {
    companion object {
        private const val TRACKING_SETTINGS = "continuous_location"

        fun endBackgroundSharing(context: Context) {
            context.getSharedPreferences(TRACKING_SETTINGS, Context.MODE_PRIVATE).edit().clear().apply()
            context.stopService(Intent(context, TripLocationService::class.java))
        }

        fun armAndroidAuto(context: Context, vehicleId: Int) {
            if (!hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, TripLocationService::class.java)
                    .setAction("arm_auto").putExtra("auto_vehicle_id", vehicleId))
            } catch (_: RuntimeException) {
                TripRouteDraft.error = "Open Trips to enable Android Auto recording."
            }
        }

        fun resumeBackgroundSharing(context: Context) {
            if (TripRouteDraft.trackingVehicle != null ||
                (!hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
                    !hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION))) return
            val settings = context.getSharedPreferences(TRACKING_SETTINGS, Context.MODE_PRIVATE)
            val vehicle = settings.getInt("vehicle", 0)
            if (vehicle <= 0 || settings.getString("site", null) != motorlogSite(Store(context).motorlogAddress)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, TripLocationService::class.java)
                    .setAction("track").putExtra("live_vehicle_id", vehicle))
            } catch (_: RuntimeException) {
                TripRouteDraft.error = "Could not resume background sharing. Turn it on again from Trips."
            }
        }
    }
    private val sharingScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var liveClient: MotorlogClient? = null
    private var liveVehicleId = 0
    private var lastShare = -10_000L
    private var travelMode: String? = null
    private var candidateMode: String? = null
    private var candidateSince = 0L

    private fun observeTravelMode(speed: Double?, sampleTime: Long) {
        val mode = when {
            speed == null -> null
            speed >= 5.0 -> "vehicle"
            speed in 0.6..2.4 -> "walking"
            else -> null
        }
        if (mode != candidateMode || sampleTime < candidateSince) {
            candidateMode = mode
            candidateSince = sampleTime
        } else if (mode != null && sampleTime - candidateSince >= if (mode == "walking") 12_000L else 4_000L) {
            travelMode = mode
        }
    }
    private var liveRequest: Job? = null
    private var lastSharedSample: Long? = null
    private var shuttingDown = false
    private var tripSharingVehicle = 0
    private var trackingVehicle = 0
    private var listening = false
    private var autoArmed = false
    private var autoConnected = false
    private var autoRecording = false
    private var autoStartedThisConnection = false
    private var movingSince: Long? = null
    private val carConnection by lazy { androidx.car.app.connection.CarConnection(this).type }
    private val connectionObserver = androidx.lifecycle.Observer<Int> { connection ->
        val connected = connection == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION
        if (connected != autoConnected) {
            autoConnected = connected
            movingSince = null
            autoStartedThisConnection = false
            if (!connected && autoRecording) {
                autoRecording = false
                if (TripRouteDraft.recording) TripRouteDraft.stopTiming(this)
            }
        }
    }
    private val trackingSettings get() = getSharedPreferences(TRACKING_SETTINGS, MODE_PRIVATE)

    private val manager get() = getSystemService(LocationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            trackingSettings.edit().remove("vehicle").apply()
            stopSharingAndExit()
            return START_NOT_STICKY
        }
        if (shuttingDown) return START_NOT_STICKY
        TripRouteDraft.load(this)
        val continuous = intent == null || intent.action == "track"
        if (intent?.action == "track" && trackingVehicle > 0) return restartMode()
        if (intent?.action == "arm_auto") {
            if (intent.getIntExtra("auto_vehicle_id", 0) <= 0 || autoArmed) return restartMode()
            autoArmed = true
            carConnection.observeForever(connectionObserver)
        } else if (continuous) {
            trackingVehicle = intent?.getIntExtra("live_vehicle_id", 0)
                ?: trackingSettings.getInt("vehicle", 0)
            val currentSite = motorlogSite(Store(this).motorlogAddress)
            if (trackingVehicle <= 0 || (intent == null && trackingSettings.getString("site", null) != currentSite)) {
                stopSelf()
                return START_NOT_STICKY
            }
        } else if (intent?.action == "stop_trip") {
            if (TripRouteDraft.recording) TripRouteDraft.stopTiming(this)
            tripSharingVehicle = 0
            autoRecording = false
            autoStartedThisConnection = autoConnected
            if (trackingVehicle == 0 && !autoArmed) {
                stopSharingAndExit()
                return START_NOT_STICKY
            }
        } else if (!TripRouteDraft.recording) {
            if (TripRouteDraft.points.size >= 5000) {
                TripRouteDraft.error = "Route is full. Save the trip before starting another recording."
                if (trackingVehicle == 0) stopSelf()
                return restartMode()
            }
            tripSharingVehicle = intent?.getIntExtra("live_vehicle_id", 0) ?: 0
        }
        val requestedVehicle = if (trackingVehicle > 0) trackingVehicle else tripSharingVehicle
        if (requestedVehicle != liveVehicleId) {
            liveRequest?.cancel()
            lastShare = -10_000L
            lastSharedSample = null
            liveVehicleId = requestedVehicle
            val store = Store(this)
            liveClient = runCatching { MotorlogClient(store.motorlogAddress, store.motorlogToken()) }.getOrNull()
            TripRouteDraft.liveStatus = if (liveClient == null) "Live location unavailable. Check your Motorlog connection." else "Waiting for GPS to share location."
        }
        val channel = "trip_route"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "Trip recording", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(this, 0, Intent(this, TripLocationService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try {
            startForeground(31, Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(if (trackingVehicle > 0) "Background location sharing" else if (autoArmed) "Android Auto trip recording" else "Recording trip location")
                .setContentText(if (trackingVehicle > 0) "Sharing vehicle location with your Motorlog workspace." else if (autoArmed) "Ready to record when Android Auto is connected and you drive." else "Tap Stop when you reach your destination.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build())
            val fine = hasPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            val provider = when {
                fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> error("Turn on location services and allow precise location for GPS recording.")
            }
            if (!listening) {
                manager.requestLocationUpdates(provider, 1_000L, 0f, this, Looper.getMainLooper())
                listening = true
            }
            TripRouteDraft.trackingVehicle = trackingVehicle.takeIf { it > 0 }
            if (continuous) {
                trackingSettings.edit().putInt("vehicle", trackingVehicle)
                    .putString("site", motorlogSite(Store(this).motorlogAddress)).apply()
            }
            if (intent?.action == "record" && !TripRouteDraft.recording) {
                autoStartedThisConnection = autoConnected
                TripRouteDraft.startTiming()
            }
            TripRouteDraft.error = null
        } catch (failure: RuntimeException) {
            TripRouteDraft.error = failure.message ?: "Could not start location recording."
            stopSelf()
            return START_NOT_STICKY
        }
        return restartMode()
    }

    private fun stopSharingAndExit() {
        if (shuttingDown) return
        shuttingDown = true
        if (TripRouteDraft.recording) TripRouteDraft.stopTiming(this)
        val client = liveClient
        val vehicle = liveVehicleId
        val pending = liveRequest
        sharingScope.launch {
            try {
                pending?.join()
                val sample = lastSharedSample
                if (client != null && sample != null) {
                    runInterruptible(Dispatchers.IO) { client.stopSharing(vehicle, sample) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The server expires the last location if it cannot be cleared immediately.
            } finally {
                stopSelf()
            }
        }
    }

    private fun restartMode() = if (trackingVehicle > 0) START_STICKY else START_NOT_STICKY

    override fun onLocationChanged(location: Location) {
        if (shuttingDown) return
        val ageMs = SystemClock.elapsedRealtime() - location.elapsedRealtimeNanos / 1_000_000
        if (ageMs !in 0L..10_000L) return
        if (TripRouteDraft.recording) {
            TripRouteDraft.observeLocation(location)
            TripRouteDraft.observeSpeed(this, location)
        }
        val client = liveClient
        val now = SystemClock.elapsedRealtime()
        val speed = location.speed.toDouble().takeIf {
            location.hasSpeed() && (!location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond <= 3f) && it in 0.0..200.0
        }
        val reliableSpeed = speed?.takeIf { !location.hasSpeedAccuracy() || location.speedAccuracyMetersPerSecond <= 1f }
        observeTravelMode(reliableSpeed, now)
        if (autoArmed && autoConnected && !autoStartedThisConnection && !TripRouteDraft.recording &&
            TripRouteDraft.points.isEmpty() && TripRouteDraft.elapsedMs == 0L) {
            if (reliableSpeed != null && reliableSpeed >= 4.0) {
                val since = movingSince ?: now.also { movingSince = it }
                if (now - since >= 4_000L) {
                    autoStartedThisConnection = true
                    autoRecording = true
                    TripRouteDraft.startTiming()
                    TripRouteDraft.observeLocation(location)
                    TripRouteDraft.observeSpeed(this, location)
                }
            } else {
                movingSince = null
            }
        }
        if (client != null && now - lastShare >= 10_000L && liveRequest?.isActive != true) {
            lastShare = now
            val point = TripPoint(location.latitude, location.longitude, location.time)
            val mode = travelMode
            val bearing = location.bearing.toDouble().takeIf {
                location.hasBearing() && (speed ?: 0.0) >= 1.5 &&
                    (!location.hasBearingAccuracy() || location.bearingAccuracyDegrees <= 35f)
            }
            val declination = GeomagneticField(
                location.latitude.toFloat(), location.longitude.toFloat(),
                if (location.hasAltitude()) location.altitude.toFloat() else 0f, location.time
            ).declination.toDouble()
            val vehicle = liveVehicleId
            liveRequest = sharingScope.launch {
                try {
                    val accepted = runInterruptible(Dispatchers.IO) {
                        client.shareLocation(vehicle, point, speed, bearing, declination, mode)
                    }
                    if (accepted) lastSharedSample = point.time
                    try {
                        val zones = runInterruptible(Dispatchers.IO) { client.liveZones() }
                        publishZoneAlerts(this@TripLocationService, client.mapBaseUrl.removeSuffix("/"), zones)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Live sharing also works with servers that predate zones.
                    }
                    TripRouteDraft.liveStatus = speed?.let { "Sharing live · ${formatTripSpeed(it)}" } ?: "Sharing live · Speed unavailable"
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    TripRouteDraft.liveStatus = "Live location could not be sent. Retrying while recording."
                }
            }
        }
        if (!TripRouteDraft.recording) return
        val last = TripRouteDraft.points.lastOrNull()
        if (TripRouteDraft.points.size >= 5000) {
            finishFullRoute()
            return
        }
        if (last != null && location.time - last.time < 14_000L) return
        TripRouteDraft.add(this, TripPoint(location.latitude, location.longitude, location.time))
        if (TripRouteDraft.points.size >= 5000) finishFullRoute()
    }

    private fun finishFullRoute() {
        TripRouteDraft.error = "Route limit reached. Save the trip to keep these points."
        if (trackingVehicle > 0) TripRouteDraft.stopTiming(this) else stopSharingAndExit()
    }

    @Deprecated("Compatibility with Android 8 and 9 location callbacks")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) {
        TripRouteDraft.error = null
    }

    override fun onProviderDisabled(provider: String) {
        TripRouteDraft.error = "Location was turned off. Turn it back on to resume recording."
        if (trackingVehicle == 0) stopSharingAndExit()
    }

    override fun onDestroy() {
        if (autoArmed) carConnection.removeObserver(connectionObserver)
        sharingScope.cancel()
        TripRouteDraft.trackingVehicle = null
        TripRouteDraft.liveStatus = null
        manager.removeUpdates(this)
        if (TripRouteDraft.recording) TripRouteDraft.stopTiming(this)
        super.onDestroy()
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun TripRecordingControls(vehicleId: Int?, onViewPreviousTrips: () -> Unit) {
    val context = LocalContext.current
    val service = Intent(context, TripLocationService::class.java)
    var shareLive by remember(vehicleId) { mutableStateOf(false) }
    var requestedAction by rememberSaveable { mutableStateOf("record") }
    fun start(action: String) {
        try {
            ContextCompat.startForegroundService(context, Intent(service).setAction(action)
                .putExtra("live_vehicle_id", if (shareLive || action == "track") vehicleId ?: 0 else 0))
        } catch (_: RuntimeException) {
            TripRouteDraft.error = "Could not start recording. Open the trip screen and try again."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { granted -> granted }) {
            if (requestedAction != "arm_auto") start(requestedAction)
            if (vehicleId != null) TripLocationService.armAndroidAuto(context, vehicleId)
        }
        else TripRouteDraft.error = "Allow location access to record a route."
    }
    fun startWithPermission(action: String) {
        requestedAction = action
        if (hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
            hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)) start(action)
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    TextButton(enabled = vehicleId != null, onClick = {
        if (hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            vehicleId?.let { TripLocationService.armAndroidAuto(context, it) }
        } else {
            requestedAction = "arm_auto"
            permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }) { Text("Enable Android Auto recording") }
    var displayDuration by remember { mutableStateOf(TripRouteDraft.durationMs) }
    LaunchedEffect(TripRouteDraft.recording, TripRouteDraft.elapsedMs) {
        displayDuration = TripRouteDraft.durationMs
        while (TripRouteDraft.recording) {
            delay(1_000)
            displayDuration = TripRouteDraft.durationMs
        }
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    if (confirmDiscard) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard unsaved route?") },
            confirmButton = { TextButton(onClick = {
                TripRouteDraft.clear(context)
                confirmDiscard = false
            }) { Text("Discard route") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancel") } }
        )
    }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(
            checked = shareLive,
            onCheckedChange = { shareLive = it },
            enabled = vehicleId != null && !TripRouteDraft.recording && TripRouteDraft.trackingVehicle == null
        )
        Text("Share live location with Motorlog users")
    }
    Button(onClick = {
        if (TripRouteDraft.recording) context.startService(Intent(service).setAction("stop_trip"))
        else startWithPermission("record")
    }) {
        Text(when {
            TripRouteDraft.recording -> "Stop recording"
            TripRouteDraft.points.isNotEmpty() || TripRouteDraft.elapsedMs > 0 -> "Resume recording"
            else -> "Start recording"
        })
    }
    val trackingVehicle = TripRouteDraft.trackingVehicle
    if (trackingVehicle != null || vehicleId != null) {
        Text("Background sharing sends this vehicle's location to Motorlog while the app is in the background or the screen is locked.")
        if (trackingVehicle != null) Text("Background sharing is on for vehicle #$trackingVehicle")
        TextButton(
            enabled = !TripRouteDraft.recording,
            onClick = {
                if (trackingVehicle != null) context.startService(Intent(service).setAction("stop"))
                else startWithPermission("track")
            }
        ) { Text(if (trackingVehicle != null) "Turn off background sharing" else "Turn on background sharing") }
    }
    if (TripRouteDraft.recording) {
        Button(onClick = { TripRouteDraft.saveStop(context) }) { Text("Save stop") }
        TripRouteDraft.stopFeedback?.let { Text(it) }
    }
    val stopCount = TripRouteDraft.points.count { it.stop }
    if (stopCount > 0) Text("Saved stops: $stopCount")
    TextButton(onClick = onViewPreviousTrips) { Text("View previous trips") }
    if (!TripRouteDraft.recording && (TripRouteDraft.points.isNotEmpty() || TripRouteDraft.elapsedMs > 0)) {
        TextButton(onClick = { confirmDiscard = true }) { Text("Discard route") }
    }
    if (TripRouteDraft.recording || (TripRouteDraft.points.isNotEmpty() || TripRouteDraft.elapsedMs > 0)) {
        Text("${TripRouteDraft.points.size} GPS points · ${if (TripRouteDraft.recording) "Recording" else "Ready to save"}")
    }
    if (displayDuration > 0 || TripRouteDraft.recording) {
        Text("Duration: ${formatTripDuration(displayDuration)}")
    }
    TripRouteDraft.maxSpeedMps?.let { Text("Max speed: ${formatTripSpeed(it)}") }
    TripRouteDraft.liveStatus?.let { Text(it) }
    TripRouteDraft.error?.let { Text(it) }
}

internal fun routeSampleDuration(points: List<TripPoint>): Long? =
    if (points.size < 2) null else (points.last().time - points.first().time).coerceAtLeast(0L)

internal fun formatTripDuration(ms: Long): String {
    val seconds = ms / 1_000
    return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

internal fun formatTripSpeed(metersPerSecond: Double): String =
    String.format(Locale.US, "%.1f mph", metersPerSecond / 0.44704)
