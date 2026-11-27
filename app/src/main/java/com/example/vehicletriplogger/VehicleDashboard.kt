package com.example.vehicletriplogger

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun VehicleDashboard(
    trips: List<Trip>,
    inspections: List<Inspection>,
    fuel: List<FuelEntry>,
    onTrips: () -> Unit,
    onFuel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = LocalDate.now()
    val days = (6L downTo 0L).map { today.minusDays(it) }
    val dailyMiles = trips.groupBy { it.date.take(10) }.mapValues { (_, trips) -> trips.sumOf { it.miles } }
    val dailyFuel = fuel.groupBy { it.date }.mapValues { (_, fills) -> fills.sumOf { it.total } }
    val economy = remember(fuel) { fuelEconomy(fuel) }
    val latestEconomy = fuel.sortedWith(compareByDescending<FuelEntry> { it.date }.thenByDescending { it.odometer })
        .firstOrNull { it.id in economy }
    val lastTrip = trips.maxByOrNull { it.date }
    val lastInspection = inspections.maxByOrNull { it.date }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Vehicle overview", style = MaterialTheme.typography.headlineMedium)
                Text("Last 7 days", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DashboardMetric("${displayNumber(days.sumOf { dailyMiles[it.toString()] ?: 0.0 })} mi",
                        "Distance logged", Modifier.weight(1f))
                    DashboardMetric(fuelMoney(days.sumOf { dailyFuel[it.toString()] ?: 0.0 }),
                        "Fuel spend", Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onTrips, modifier = Modifier.weight(1f)) { Text("Trips") }
            Button(onClick = onFuel, modifier = Modifier.weight(1f)) { Text("Fuel log") }
        }
        DashboardChart("Daily mileage", days, days.map { dailyMiles[it.toString()] ?: 0.0 }) {
            "${displayNumber(it)} mi"
        }
        DashboardChart("Daily fuel spend", days, days.map { dailyFuel[it.toString()] ?: 0.0 }, ::fuelMoney)

        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recent activity", style = MaterialTheme.typography.titleMedium)
                Text(lastTrip?.let { "Last trip: ${it.route.ifBlank { it.purpose.ifBlank { it.date } }} · ${displayNumber(it.miles)} mi" }
                    ?: "No trips saved")
                Text(lastInspection?.let { "Last inspection: ${it.date}" } ?: "No inspections saved")
                Text(latestEconomy?.let {
                    "Latest fuel economy: ${displayNumber(economy.getValue(it.id))} MPG" +
                        if (it.vehicleName.isNotBlank()) " · ${it.vehicleName}" else ""
                } ?: "Fuel economy appears after two full tanks for the same vehicle.")
            }
        }
    }
}

@Composable
private fun DashboardMetric(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun DashboardChart(
    title: String,
    days: List<LocalDate>,
    values: List<Double>,
    format: (Double) -> String
) {
    val peak = values.maxOrNull() ?: 0.0
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(if (peak > 0) "Daily high: ${format(peak)}" else "No activity this week",
                style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                days.zip(values).forEach { (day, value) ->
                    Column(
                        Modifier.weight(1f).semantics(mergeDescendants = true) {
                            contentDescription = "$day, ${format(value)}"
                        },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.height(88.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            val fraction = if (peak > 0) (value / peak).coerceIn(0.0, 1.0) else 0.0
                            Box(Modifier.fillMaxWidth().height((88 * fraction).dp.coerceAtLeast(2.dp))
                                .background(
                                    if (value > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
                                ))
                        }
                        Text(day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
