package com.airtransfer.app

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.content.*
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.airtransfer.app.v3.*

class MainActivity : ComponentActivity() {
    private val store by viewModels<ContentStore>()
    private val access = androidx.compose.runtime.mutableStateOf(false)
    private var moments = false
    private val setup = androidx.compose.runtime.mutableStateOf(false)

    private fun findDevices(key: String?) {
        lifecycleScope.launch {
            if (connectionIssue() != null) { access.value = true; return@launch }
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
            if (key == null) store.nearby.scan() else store.nearby.reconnect(key)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!access.value && !setup.value && !store.nearby.busy) lifecycleScope.launch {
            if (connectionIssue() != null && !store.nearby.busy) access.value = true
            else if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) store.nearby.autoStart()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) store.share(intent)
        setup.value = intent.action == GrabService.SETUP
        val prefs = getSharedPreferences("startup", MODE_PRIVATE)
        access.value = !prefs.getBoolean("shown08", false)
        setContent {
            Studio(store, ::findDevices, setup.value) { moments = it; setup.value = true }
            if (access.value) AccessPanel {
                prefs.edit().putBoolean("shown08", true).apply()
                access.value = false
                lifecycleScope.launch { if (connectionIssue() == null) store.nearby.autoStart() }
            } else if (setup.value) androidx.compose.material3.MaterialTheme(colorScheme = airPalette(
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
