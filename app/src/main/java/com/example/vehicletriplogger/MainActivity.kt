package com.example.vehicletriplogger

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    val notes: String = ""
) {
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
    val overallNotes: String = ""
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
            "Child-seat anchors/latches