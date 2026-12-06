package com.example.vehicletriplogger

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AndroidUpdate(val version: String, val url: String?, val message: String, val available: Boolean)

private suspend fun lookupAndroidUpdate(context: Context, store: Store): AndroidUpdate = withContext(Dispatchers.IO) {
    val token = store.motorlogToken()
    require(token.isNotBlank()) { "Connect to Motorlog to check for updates." }
    @Suppress("DEPRECATION")
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    val result = MotorlogClient(store.motorlogAddress, token).mobileUpdate(version)
    val url = result.optString("url").takeIf { value ->
        val parsed = runCatching { URI(value) }.getOrNull()
        parsed?.scheme == "https" && parsed.host == "github.com" && parsed.port == -1 &&
            parsed.userInfo == null && parsed.path.startsWith("/mrjohndowe/VehicleTripLogger/releases")
    }
    AndroidUpdate(result.optString("version"), url, result.getString("message"), result.optBoolean("available"))
}

@Composable
internal fun AndroidAppUpdatePrompt(store: Store) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    var update by remember { mutableStateOf<AndroidUpdate?>(null) }
    LaunchedEffect(store) {
        try {
            update = lookupAndroidUpdate(context, store).takeIf { it.available && it.url != null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Manual checks in Settings report connectivity and install-link details.
        }
    }
    update?.let { release ->
        AlertDialog(
            onDismissRequest = { update = null },
            title = { Text("Update to ${release.version}") },
            text = { Text("Download the APK, then open it to install the update.") },
            confirmButton = { TextButton(onClick = {
                release.url?.let(browser::openUri)
                update = null
            }) { Text("Download update") } },
            dismissButton = { TextButton(onClick = { update = null }) { Text("Later") } },
        )
    }
}

@Composable
internal fun AndroidAppUpdateSettings(store: Store) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var url by remember { mutableStateOf<String?>(null) }
    OutlinedButton(enabled = !busy, onClick = {
        busy = true
        status = ""
        url = null
        scope.launch {
            try {
                val update = lookupAndroidUpdate(context, store)
                status = update.message
                url = update.url
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                status = failure.message ?: "Could not check for app updates."
            } finally { busy = false }
        }
    }) { Text("Check for app updates") }
    if (status.isNotEmpty()) Text(status)
    url?.let { address ->
        TextButton(onClick = { browser.openUri(address) }) { Text("Open Android installer download") }
    }
}
