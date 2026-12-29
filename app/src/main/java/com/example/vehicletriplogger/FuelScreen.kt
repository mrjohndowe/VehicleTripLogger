package com.example.vehicletriplogger

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import java.io.File
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.UUID

@Composable
internal fun FuelScreen(
    entries: List<FuelEntry>,
    directory: MotorlogDirectory,
    sentLogs: Set<String>,
    skippedLogs: Set<String>,
    failedLogs: Set<String>,
    onSave: (FuelEntry) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val mpg = remember(entries) { fuelEconomy(entries) }

    editingId?.let { id ->
        key(id) {
            FuelEditor(entries.firstOrNull { it.id == id }, directory,
                onDismiss = { editingId = null },
                onSave = { onSave(it); editingId = null })
        }
    }
    deletingId?.let { id ->
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text("Delete fill-up?") },
            text = { Text("This removes the fuel entry from this phone.") },
            confirmButton = {
                TextButton(onClick = { onDelete(id); deletingId = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text("Cancel") } }
        )
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Fuel log", style = MaterialTheme.typography.headlineMedium)
            Text("Record purchases and track fuel economy between full tanks.")
            Button(onClick = { editingId = "new" }, modifier = Modifier.padding(top = 12.dp)) {
                Text("Add fill-up")
            }
        }
        if (entries.isEmpty()) item { Text("No fill-ups recorded yet.") }
        items(entries.sortedWith(compareByDescending<FuelEntry> { it.date }.thenByDescending { it.odometer }),
            key = { it.id }) { entry ->
            OutlinedCard(Modifier.fillMaxWidth(), border = uploadLogBorder(entry.id in sentLogs, entry.id in skippedLogs, entry.id in failedLogs)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    UploadLogLabel(entry.id in sentLogs, entry.id in skippedLogs, entry.id in failedLogs)
                    Text(fuelMoney(entry.total), style = MaterialTheme.typography.titleLarge)
                    Text(entry.date + if (entry.vehicleName.isBlank()) "" else " · ${entry.vehicleName}")
                    Text("${displayNumber(entry.gallons, 3)} gal · ${fuelMoney(entry.pricePerGallon)}/gal")
                    Text("${displayNumber(entry.odometer)} mi · ${if (entry.fullTank) "Full tank" else "Partial fill"}")
                    mpg[entry.id]?.let { Text("${displayNumber(it)} MPG", color = MaterialTheme.colorScheme.primary) }
                    Row {
                        TextButton(onClick = { editingId = entry.id }) { Text("Edit") }
                        TextButton(onClick = { deletingId = entry.id }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FuelEditor(
    entry: FuelEntry?,
    directory: MotorlogDirectory,
    onDismiss: () -> Unit,
    onSave: (FuelEntry) -> Unit
) {
    var date by rememberSaveable { mutableStateOf(entry?.date ?: LocalDate.now().toString()) }
    var odometer by rememberSaveable { mutableStateOf(entry?.odometer?.toString().orEmpty()) }
    var gallons by rememberSaveable { mutableStateOf(entry?.gallons?.toString().orEmpty()) }
    var price by rememberSaveable { mutableStateOf(entry?.pricePerGallon?.toString().orEmpty()) }
    var full by rememberSaveable { mutableStateOf(entry?.fullTank ?: true) }
    val context = LocalContext.current
    var receiptPaths by rememberSaveable { mutableStateOf(ArrayList(entry?.receiptPaths.orEmpty())) }
    var receiptError by rememberSaveable { mutableStateOf("") }
    val receiptPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val file = File(context.filesDir, "fuel-receipt-${UUID.randomUUID()}")
            try {
                val input = checkNotNull(context.contentResolver.openInputStream(uri))
                input.use { source ->
                    file.outputStream().use { target ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= 5 * 1024 * 1024)
                            target.write(buffer, 0, count)
                        }
                        require(total > 0)
                    }
                }
                receiptPaths = ArrayList(receiptPaths + file.absolutePath)
                receiptError = ""
            } catch (_: Exception) {
                file.delete()
                receiptError = "Choose a readable receipt image up to 5 MB."
            }
        }
    }
    val choice = if (entry == null) directory.assignedVehicle else null
    val miles = odometer.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it < 10_000_000 }
    val quantity = gallons.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 10_000 }
    val rate = price.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 10_000 }
    val validDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
    val draft = if (miles != null && quantity != null && rate != null && validDate != null) FuelEntry(
        id = entry?.id.orEmpty(),
        date = validDate.toString(),
        odometer = miles,
        gallons = quantity,
        pricePerGallon = rate,
        fullTank = full,
        vehicleId = choice?.id ?: entry?.vehicleId,
        vehicleName = choice?.label ?: entry?.vehicleName.orEmpty(),
        site = if (choice != null) directory.site else entry?.site.orEmpty(),
        driverId = if (entry == null) directory.assignedDriver?.id else entry.driverId,
        driverName = if (entry == null) directory.assignedDriver?.label.orEmpty() else entry.driverName,
        receiptPaths = receiptPaths.toList()
    ) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (entry == null) "Add fill-up" else "Edit fill-up") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Driver: ${if (entry == null) directory.assignedDriver?.label.orEmpty() else entry.driverName}")
                Text("Vehicle: ${choice?.label ?: entry?.vehicleName.orEmpty()}")
                OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true, isError = validDate == null)
                FuelNumberField("Odometer (mi)", odometer, { odometer = it }, odometer.isNotBlank() && miles == null)
                FuelNumberField("Gallons (US)", gallons, { gallons = it }, gallons.isNotBlank() && quantity == null)
                FuelNumberField("Price per gallon", price, { price = it }, price.isNotBlank() && rate == null)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = full, onCheckedChange = { full = it })
                    Text("Filled to full")
                }
                TextButton(onClick = { receiptPicker.launch("image/*") }) { Text("Add receipt image") }
                receiptPaths.forEachIndexed { index, path ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Receipt ${index + 1}")
                        TextButton(onClick = { receiptPaths = ArrayList(receiptPaths - path) }) { Text("Remove") }
                    }
                }
                if (receiptError.isNotEmpty()) Text(receiptError)
                Text(draft?.let { "Total: ${fuelMoney(it.total)}" } ?: "Total appears when the fields are valid.")
            }
        },
        confirmButton = {
            TextButton(enabled = draft != null && (entry != null || choice != null || directory.vehicles.isEmpty()),
                onClick = { draft?.let { onSave(it.copy(id = entry?.id ?: UUID.randomUUID().toString())) } }) {
                Text("Save fill-up")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun FuelNumberField(label: String, value: String, onChange: (String) -> Unit, error: Boolean) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, isError = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}
