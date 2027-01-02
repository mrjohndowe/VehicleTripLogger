package com.example.vehicletriplogger

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal class MotorlogClient(address: String, private val token: String? = null) {
    private val base = try {
        URI(cleanMotorlogAddress(address))
    } catch (_: URISyntaxException) {
        throw IllegalArgumentException("Enter the Motorlog URL without spaces or extra characters. Retype the address if it was pasted.")
    }

    init {
        require(base.host != null && base.userInfo == null && base.query == null && base.fragment == null &&
            (base.scheme == "https" || (base.scheme == "http" && base.host in listOf("127.0.0.1", "10.0.2.2")))) {
            "Use an HTTPS Motorlog address or local HTTP over USB or the Android emulator."
        }
        require(token == null || token.matches(Regex("ml_[0-9a-fA-F]{64}"))) { "Paste the Motorlog API key that starts with ml_." }
    }

    fun signIn(username: String, password: String): String =
        request("mobile-login", JSONObject().put("username", username).put("password", password).toString()).getString("token")

    fun workspace(): JSONObject = request("state")

    fun mobileUpdate(version: String): JSONObject {
        require(version.matches(Regex("[0-9]+\\.[0-9]+(\\.[0-9]+)?")))
        val installed = if (version.count { it == '.' } == 1) "$version.0" else version
        return request("mobile-update", query = "&platform=android&installed=$installed")
    }

    fun liveLocations(): JSONArray = request("live").getJSONArray("locations")

    fun liveZones(): JSONObject = request("live-zones")

    fun createZone(name: String, latitude: Double, longitude: Double, radius: Int, cooldown: Int) {
        val data = JSONObject().put("name", name).put("latitude", latitude)
            .put("longitude", longitude).put("radius_m", radius).put("cooldown_minutes", cooldown)
        request("live-zones", data.toString())
    }

    val mapBaseUrl: String get() = base.toString().trimEnd('/').removeSuffix("/index.php") + "/"

    fun liveMap(vehicleId: Int, orientation: String, rotation: Int): String {
        val response = requestResponse(
            "live-map",
            query = "&format=json&vehicle_id=$vehicleId&orientation=$orientation&rotation=$rotation",
            accept = "application/json, text/html;q=0.9"
        )
        if (response.status in 200..299 && response.contentType.equals("text/html", ignoreCase = true) &&
            response.body.trimStart().startsWith("<!doctype html>", ignoreCase = true) &&
            """<body class="live-map-document">""" in response.body) {
            return response.body
        }
        return response.json("live-map").getString("html")
    }

    fun shareLocation(vehicleId: Int, point: TripPoint, speed: Double?, bearing: Double?, declination: Double, travelMode: String?): Boolean {
        val data = JSONObject().put("vehicle_id", vehicleId).put("latitude", point.lat)
            .put("longitude", point.lon).put("sampled_ms", point.time).put("speed", speed ?: JSONObject.NULL)
            .put("bearing", bearing ?: JSONObject.NULL).put("declination", declination)
        if (travelMode != null) data.put("travel_mode", travelMode)
        return request("live", data.toString()).optBoolean("published", true)
    }

    fun stopSharing(vehicleId: Int, sampledMs: Long) {
        val data = JSONObject().put("vehicle_id", vehicleId).put("sampled_ms", sampledMs)
        request("live-stop", data.toString())
    }

    fun sendTrip(trip: Trip, vehicle: JSONObject, workspace: JSONObject) {
        val driverId = workspace.optJSONArray("drivers")?.let { drivers ->
            (0 until drivers.length()).map(drivers::getJSONObject).singleOrNull {
                it.optInt("active") == 1 && if (trip.motorlogDriverId != null && trip.motorlogSite == motorlogSite(base.toString())) {
                    it.optInt("id") == trip.motorlogDriverId
                } else {
                    it.optString("name").equals(trip.driver.trim(), ignoreCase = true)
                }
            }?.getInt("id")
        }
        val notes = listOf(
            if (driverId == null && trip.driver.isNotBlank()) "Driver: ${trip.driver}" else "",
            if (trip.route.isNotBlank() && trip.purpose.isNotBlank()) "Trip purpose: ${trip.purpose}" else "",
            trip.notes
        ).filter(String::isNotBlank).joinToString("\n")
        val data = JSONObject()
            .put("vehicle_id", vehicle.getInt("id"))
            .put("driver_id", driverId ?: JSONObject.NULL)
            .put("trip_date", trip.date.take(10))
            .put("start_odometer", odometer(trip.startOdometer, workspace))
            .put("end_odometer", odometer(trip.endOdometer, workspace))
            .put("purpose", trip.route.ifBlank { trip.purpose.ifBlank { "Unspecified" } })
            .put("notes", notes)
        if (trip.routePoints.isNotEmpty() || trip.recordingDurationMs != null || trip.maxSpeedMps != null) {
            require(workspace.optBoolean("trip_routes")) { "Install the Motorlog2 trip route update before uploading GPS trips." }
            val points = JSONArray().apply {
                for (point in trip.routePoints) {
                    put(JSONObject().put("lat", point.lat).put("lon", point.lon).put("time", point.time).apply {
                        if (point.stop) put("stop", true)
                    })
                }
            }
            if (trip.recordingDurationMs != null || trip.maxSpeedMps != null) {
                require(workspace.optBoolean("trip_metrics")) { "Update Motorlog2 to upload trip duration and max speed." }
                data.put("route_points", JSONObject().put("points", points)
                    .put("duration_ms", trip.recordingDurationMs ?: JSONObject.NULL)
                    .put("max_speed_mps", trip.maxSpeedMps ?: JSONObject.NULL))
            } else {
                data.put("route_points", points)
            }
        }
        save("trip", "create", trip.id, data)
    }

    fun sendFuel(entry: FuelEntry, vehicle: JSONObject, workspace: JSONObject) {
        require(workspace.getJSONObject("settings").getString("currency") == "USD") {
            "The fuel log uses USD. Select a Motorlog workspace that uses USD."
        }
        val gallons = String.format(Locale.US, "%.3f", entry.gallons)
        require(gallons.toDouble() > 0) { "Motorlog requires at least 0.001 gallons." }
        val saved = save("expense", "create", entry.id, JSONObject()
            .put("vehicle_id", vehicle.getInt("id"))
            .put("expense_date", entry.date)
            .put("category", "Fuel")
            .put("description", entry.driverName.takeIf { it.isNotBlank() }?.let { "Driver: $it" }.orEmpty())
            .put("odometer", odometer(entry.odometer, workspace))
            .put("gallons", gallons)
            .put("price_per_gallon", String.format(Locale.US, "%.4f", entry.pricePerGallon))
            .put("full_tank", entry.fullTank))
        for (path in entry.receiptPaths) {
            val file = File(path)
            save("photo", "upload", "${entry.id}:${file.name}", JSONObject()
                .put("owner_kind", "fuel")
                .put("owner_id", saved.getInt("id"))
                .put("image", photo(file)))
        }
    }

    fun sendInspection(inspection: Inspection, vehicle: JSONObject, workspace: JSONObject) {
        val siteChecklist = workspace.getJSONObject("options").getJSONObject("checklist")
        val keysByTitle = siteChecklist.keys().asSequence().associateBy { key ->
            siteChecklist.getJSONArray(key).getString(1)
        }
        require(inspection.items.all { it.title in keysByTitle }) {
            "Install the shared inspection checklist on Motorlog2 before sending this inspection."
        }
        val comments = inspection.overallNotes

        val fields = JSONObject()
        for (field in listOf("model_year", "make", "model", "vin", "plate", "color")) {
            fields.put(field, vehicle.opt(field) ?: JSONObject.NULL)
        }
        val checklist = JSONObject()
        for (item in inspection.items) {
            val key = keysByTitle.getValue(item.title)
            val result = when (item.status) {
                "PASS" -> "pass"
                "FAIL" -> "fail"
                "NA" -> "na"
                else -> ""
            }
            checklist.put(key, JSONObject().put("result", result).put("notes", item.notes))
        }
        val saved = save("inspection", "draft", inspection.id, fields
            .put("vehicle_id", vehicle.getInt("id"))
            .put("driver_id", inspection.motorlogDriverId ?: JSONObject.NULL)
            .put("inspector_name", inspection.driverName)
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
                        .put("item_key", keysByTitle.getValue(item.title))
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

    private fun request(route: String, body: String? = null, key: String? = null, query: String = ""): JSONObject {
        return requestResponse(route, body, key, query).json(route)
    }

    private data class MotorlogResponse(val status: Int, val contentType: String?, val body: String) {
        fun json(route: String): JSONObject {
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: error("Motorlog returned an unexpected response for $route (HTTP $status). Check that the site URL points to the Motorlog installation and allows app API requests.")
            check(status in 200..299 && json.optBoolean("ok")) {
                json.optString("message", "Motorlog returned HTTP $status.")
            }
            return json
        }
    }

    private fun requestResponse(
        route: String,
        body: String? = null,
        key: String? = null,
        query: String = "",
        accept: String = "application/json"
    ): MotorlogResponse {
        val path = base.path.trimEnd('/').let { if (it.endsWith("/index.php")) it else "$it/index.php" }
        val endpoint = URI(base.scheme, null, base.host, base.port, path, "r=$route$query", null)
        val connection = endpoint.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.setRequestProperty("Accept", accept)
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                if (key != null) connection.setRequestProperty("Idempotency-Key", key)
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return MotorlogResponse(status, connection.contentType?.substringBefore(';')?.trim(), response)
        } finally {
            connection.disconnect()
        }
    }
}
