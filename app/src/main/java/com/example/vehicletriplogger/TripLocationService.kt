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
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class TripPoint(val lat: Double, val lon: Double, val time: Long) {
    fun label(): String = String.format(Locale.US, "%.5f, %.5f", lat, lon)
}

internal object TripRouteDraft {
    private const val key = "points"
    var points by mutableStateOf(emptyList<TripPoint>())
        private set
    var recording by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var loaded = false

    private fun prefs(context: Context) = context.getSharedPreferences("trip_route_draft", Context.MODE_PRIVATE)

    fun load(context: Context) {
        if (loaded) return
        points = runCatching { Json.decodeFromString<List<TripPoint>>(prefs(context).getString(key, "[]") ?: "[]") }
            .getOrDefault(emptyList())
        loaded = true
    }

    fun add(context: Context, point: TripPoint) {
        points = points + point
        prefs(context).edit().putString(key, Json.encodeToString(points)).apply()
    }

    fun clear(context: Context) {
        points = emptyList()
        prefs(context).edit().remove(key).apply()
    }
}

class TripLocationService : Service(), LocationListener {
    private val manager get() = getSystemService(LocationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (TripRouteDraft.recording) return START_NOT_STICKY
        TripRouteDraft.load(this)
        if (TripRouteDraft.points.size >= 5000) {
            TripRouteDraft.error = "Route is full. Save the trip before starting another recording."
            stopSelf()
            return START_NOT_STICKY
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
                .setContentTitle("Recording trip location")
                .setContentText("Tap Stop when you reach your destination.")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build())
            val fine = hasPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            val provider = when {
                fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> error("Turn on location services and allow precise location for GPS recording.")
            }
            manager.requestLocationUpdates(provider, 15_000L, 0f, this, Looper.getMainLooper())
            TripRouteDraft.recording = true
            TripRouteDraft.error = null
        } catch (failure: RuntimeException) {
            TripRouteDraft.error = failure.message ?: "Could not start location recording."
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onLocationChanged(location: Location) {
        if (!TripRouteDraft.recording) return
        val last = TripRouteDraft.points.lastOrNull()
        if (last != null && location.time - last.time < 14_000L) return
        TripRouteDraft.add(this, TripPoint(location.latitude, location.longitude, location.time))
        if (TripRouteDraft.points.size >= 5000) {
            TripRouteDraft.error = "Route limit reached. Save the trip to keep these points."
            stopSelf()
        }
    }

    @Deprecated("Compatibility with Android 8 and 9 location callbacks")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) {
        TripRouteDraft.error = "Location was turned off. Turn it back on to resume recording."
        stopSelf()
    }

    override fun onDestroy() {
        manager.removeUpdates(this)
        TripRouteDraft.recording = false
        super.onDestroy()
    }
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Composable
internal fun TripRecordingControls() {
    val context = LocalContext.current
    val service = Intent(context, TripLocationService::class.java)
    fun start() {
        try {
            ContextCompat.startForegroundService(context, service)
        } catch (_: RuntimeException) {
            TripRouteDraft.error = "Could not start recording. Open the trip screen and try again."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { granted -> granted }) start()
        else TripRouteDraft.error = "Allow location access to record a route."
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
    Row {
        Button(onClick = {
            if (TripRouteDraft.recording) context.stopService(service)
            else if (hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
                hasPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)) start()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }) { Text(if (TripRouteDraft.recording) "Stop recording" else if (TripRouteDraft.points.isEmpty()) "Start recording location" else "Resume recording") }
        if (!TripRouteDraft.recording && TripRouteDraft.points.isNotEmpty()) {
            TextButton(onClick = { confirmDiscard = true }) { Text("Discard route") }
        }
    }
    if (TripRouteDraft.recording || TripRouteDraft.points.isNotEmpty()) {
        Text("${TripRouteDraft.points.size} GPS points · ${if (TripRouteDraft.recording) "Recording" else "Ready to save"}")
    }
    TripRouteDraft.error?.let { Text(it) }
}
