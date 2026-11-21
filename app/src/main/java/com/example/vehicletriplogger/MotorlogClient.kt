package com.example.vehicletriplogger

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONObject

internal class MotorlogClient(address: String, private val token: String) {
    private val base = URI(address.trim())

    init {
        require(base.host != null && base.userInfo == null && base.query == null && base.fragment == null &&
            (base.scheme == "https" || (base.scheme == "http" && base.host in listOf("127.0.0.1", "10.0.2.2")))) {
            "Use an HTTPS Motorlog address or local HTTP over USB or the Android emulator."
        }
        require(token.matches(Regex("ml_[0-9a-fA-F]{64}"))) { "Enter the API token from Motorlog Settings." }
    }

    fun workspace(): JSONObject = request("state")

    fun sendTrip(trip: Trip, vehicle: JSONObject, workspace: JSONObject) {
        val driverId = workspace.optJSONArray("drivers")?.let { drivers ->
            (0 until drivers.length()).map(drivers::getJSONObject).singleOrNull {
                it.optInt("active") == 1 && it.optString("name").equals(trip.driver.trim(), ignoreCase = true)
            }?.getInt("id")
        }
        val notes = listOf(if (driverId == null && trip.driver.isNotBlank()) "Driver: ${trip.driver}" else "", trip.notes)
            .filter(String::isNotBlank).joinToString("\n")
        save("trip", "create", trip.id, JSONObject()
            .put("vehicle_id", vehicle.getInt("id"))
            .put("driver_id", driverId ?: JSONObject.NULL)
            .put("trip_date", trip.date.take(10))
            .put("start_odometer", odometer(trip.startOdometer, workspace))
            .put("end_odometer", odometer(trip.endOdometer, workspace))
            .put("purpose", trip.purpose.ifBlank { "Unspecified" })
            .put("notes", notes))
    }

    fun sendInspection(inspection: Inspection, vehicle: JSONObject, workspace: JSONObject) {
        val rows = inspection.items.filter { it.status != "UNSET" || it.notes.isNotBlank() }
        val comments = (listOf(inspection.overallNotes, "Android vehicle: ${inspection.vehicle}".takeIf {
            inspection.vehicle.isNotBlank()
        }.orEmpty()) + rows.map {
            "${it.title}: ${it.status}" + if (it.notes.isBlank()) "" else " — ${it.notes}"
        }).filter(String::isNotBlank).joinToString("\n")

        val fields = JSONObject()
        for (field in listOf("model_year", "make", "model", "vin", "plate", "color")) {
            fields.put(field, vehicle.opt(field) ?: JSONObject.NULL)
        }
        val checklist = JSONObject()
        for ((key, title) in motorlogChecklist) {
            val item = rows.firstOrNull { it.title == title } ?: continue
            val result = when (item.status) {
                "PASS" -> "pass"
                "FAIL" -> "fail"
                "NA" -> "na"
                else -> ""
            }
            checklist.put(key, JSONObject().put("result", result))
        }
        val saved = save("inspection", "draft", inspection.id, fields
            .put("vehicle_id", vehicle.getInt("id"))
            .put("inspection_date", inspection.date.take(10))
            .put("inspection_time", inspection.date.substringAfter(' ', ""))
            .put("odometer", odometer(inspection.odometer, workspace))
            .put("unit", workspace.getJSONObject("settings").getString("unit"))
            .put("comments", comments)
            .put("items", checklist))

        try {
            for (item in inspection.items) {
                for (path in item.photos) {
                    save("photo", "upload", item.id, JSONObject()
                        .put("owner_kind", "inspection")
                        .put("owner_id", saved.getInt("id"))
                        .put("caption", item.title.take(220))
                        .put("image", photo(File(path))))
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException("Draft ${saved.getString("reference")} saved. Photo upload stopped: ${error.message}. Retry with the same record to resume.", error)
        }
    }

    private fun odometer(miles: Double, workspace: JSONObject): String {
        val reading = if (workspace.getJSONObject("settings").getString("unit") == "km") miles * 1.609344 else miles
        return String.format(Locale.US, "%.3f", reading)
    }

    private fun photo(file: File): String {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "An inspection photo could not be opened" }
        if (options.outMimeType in listOf("image/jpeg", "image/png") &&
            file.length() <= 5L * 1024 * 1024 && options.outWidth.toLong() * options.outHeight <= 20_000_000) {
            return Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) {
            options.inSampleSize *= 2
        }
        options.inJustDecodeBounds = false
        val bitmap = checkNotNull(BitmapFactory.decodeFile(file.path, options)) { "An inspection photo could not be decoded" }
        try {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) { "An inspection photo could not be encoded" }
            return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }

    private fun save(entity: String, action: String, id: String, data: JSONObject): JSONObject {
        val body = JSONObject().put("entity", entity).put("action", action).put("data", data).toString()
        val key = MessageDigest.getInstance("SHA-256").digest("$id\n$body".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return request("save", body, key)
    }

    private fun request(route: String, body: String? = null, key: String? = null): JSONObject {
        val path = base.path.trimEnd('/').let { if (it.endsWith("/index.php")) it else "$it/index.php" }
        val endpoint = URI(base.scheme, null, base.host, base.port, path, "r=$route", null)
        val connection = endpoint.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Idempotency-Key", key)
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(response) }.getOrNull()
                ?: error("Motorlog did not return JSON (HTTP $status). Check the site address.")
            check(status in 200..299 && json.optBoolean("ok")) {
                json.optString("message", "Motorlog returned HTTP $status.")
            }
            return json
        } finally {
            connection.disconnect()
        }
    }
}

// Only copy results directly when the checks cover the same component.
private val motorlogChecklist = mapOf(
    "parking_brake" to "Parking brake holds vehicle",
    "brake_lights" to "Brake lights",
    "oil" to "Engine oil level/condition checked",
    "leaks" to "No visible fluid leaks",
    "battery" to "Battery / terminals appear secure",
    "horn" to "Horn"
)
