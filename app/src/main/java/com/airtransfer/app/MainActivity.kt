package com.airtransfer.app

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.airtransfer.app.v3.*

class MainActivity : ComponentActivity() {
    private val store by viewModels<ContentStore>()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { allowed -> allowed }) store.nearby.scan()
        else store.nearby.status = "Nearby access is needed to find a phone"
    }
    private var moments = false
    private val setup = androidx.compose.runtime.mutableStateOf(false)

    private fun findDevices() {
        val required = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
            else {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        if (required.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) store.nearby.scan()
        else permissions.launch(required.toTypedArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) store.share(intent)
        setup.value = intent.action == GrabService.SETUP
        setContent {
            Studio(store, ::findDevices, setup.value) { moments = it; setup.value = true }
            if (setup.value) androidx.compose.material3.MaterialTheme(colorScheme = airPalette(
                getSharedPreferences("appearance", MODE_PRIVATE).getBoolean("dark", androidx.compose.foundation.isSystemInDarkTheme())
            )) {
                OverlaySetup(store, moments) { setup.value = false }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == GrabService.SETUP) { moments = false; setup.value = true }
        else store.share(intent)
    }
}