package com.example.vehicletriplogger

import kotlinx.serialization.Serializable

@Serializable
data class MotorlogChoice(val id: Int, val label: String)

@Serializable
data class MotorlogDirectory(
    val site: String = "",
    val drivers: List<MotorlogChoice> = emptyList(),
    val vehicles: List<MotorlogChoice> = emptyList()
)

internal fun motorlogSite(address: String): String = address.trim().trimEnd('/').removeSuffix("/index.php")
