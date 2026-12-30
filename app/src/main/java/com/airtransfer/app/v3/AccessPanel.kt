package com.airtransfer.app.v3

import android.Manifest.permission.*
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothAdapter
import android.content.*
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*

private val nearbyPermissions get() = buildList {
    if (Build.VERSION.SDK_INT >= 31) addAll(listOf(BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE, BLUETOOTH_CONNECT))
    if (Build.VERSION.SDK_INT >= 33) add(NEARBY_WIFI_DEVICES)
    else addAll(listOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
}
private fun Context.granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
private fun Context.wifi() = applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
@Suppress("MissingPermission")
private fun Context.bluetooth() = runCatching { getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)
private fun Context.location() = Build.VERSION.SDK_INT >= 33 ||
    if (Build.VERSION.SDK_INT >= 28) getSystemService(LocationManager::class.java).isLocationEnabled
    else Settings.Secure.getInt(contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0

internal suspend fun Context.connectionIssue(): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    when {
        !nearbyPermissions.all { granted(it) } -> "Allow nearby discovery"
        !wifi() -> "Turn on Wi-Fi"
        !bluetooth() -> "Turn on Bluetooth"
        !location() -> "Turn on Location for discovery"
        else -> null
    }
}

@Composable
internal fun AccessPanel(close: () -> Unit) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh++
        if (it.values.any { allowed -> !allowed }) message = "You can change denied permissions in App settings."
    }
    DisposableEffect(ctx) {
        val owner = ctx as LifecycleOwner
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun settings(action: String, pkg: Boolean = false) {
        runCatching { ctx.startActivity(Intent(action).apply { if (pkg) data = Uri.parse("package:" + ctx.packageName) }) }
            .onFailure { message = "Open this option in Android Settings." }
    }
    val needed = remember(refresh) {
        (nearbyPermissions + CAMERA + (if (Build.VERSION.SDK_INT >= 33) listOf(POST_NOTIFICATIONS) else emptyList()))
            .filterNot { ctx.granted(it) }
    }
    var issue by remember { mutableStateOf<String?>("Checking nearby access…") }
    LaunchedEffect(refresh) {
        do {
            issue = ctx.connectionIssue()
            kotlinx.coroutines.delay(1500)
        } while (issue != null)
    }
    AlertDialog(onDismissRequest = close, title = { Text("Set up AirXfer") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Nearby access finds phones. Camera enables hand gestures. Notifications show active transfers and let you end a session.")
            if (Build.VERSION.SDK_INT < 33) Text("This Android version also requires location for discovery.")
            if (needed.isNotEmpty()) {
                Button({ ask.launch(needed.toTypedArray()) }) { Text("Allow permissions") }
                TextButton({ settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) { Text("App settings") }
            }
            Text(issue ?: "Nearby access, Wi-Fi and Bluetooth ready")
            if (issue == "Turn on Wi-Fi") OutlinedButton({ settings(if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS) }) { Text("Wi-Fi settings") }
            if (issue == "Turn on Bluetooth")
                OutlinedButton({ settings(BluetoothAdapter.ACTION_REQUEST_ENABLE) }) { Text("Enable Bluetooth") }
            if (issue == "Turn on Location for discovery") OutlinedButton({ settings(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }) { Text("Location settings") }
            Text("Optional access", style = MaterialTheme.typography.titleSmall)
            if (!Settings.canDrawOverlays(ctx)) TextButton({ settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true) }) { Text("Show gestures over apps") }
            if (!ctx.canReadPlayers()) {
                Text("YouTube timing uses media sessions. Android notification access also allows reading notifications.")
                TextButton({ settings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) { Text("Playback access") }
            }
            if (message.isNotEmpty()) Text(message)
        }
    }, confirmButton = { TextButton(close) { Text(if (issue == null) "Continue" else "Later") } })
}
