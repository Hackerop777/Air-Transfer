package com.airtransfer.app.v3

import android.Manifest
import androidx.compose.material.icons.outlined.PlayArrow
import android.app.Activity
import android.app.StatusBarManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionManager
import android.net.Uri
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.*

enum class Mode(val usesScreen: Boolean = false, val needsPeer: Boolean = false) {
    SEND(usesScreen = true, needsPeer = true), RECEIVE(needsPeer = true), YOUTUBE(needsPeer = true), PRACTICE, PREVIEW, LOCAL(usesScreen = true)
}

@Composable
fun OverlaySetup(store: ContentStore, initialMoment: Boolean, dismiss: () -> Unit) {
    val session = store.nearby
    var moments by remember { mutableStateOf(initialMoment) }
    var player by remember { mutableStateOf<Playing?>(null) }
    var openVideo by remember { mutableStateOf(false) }
    val activity = LocalContext.current as Activity
    var allowed by remember { mutableStateOf(Settings.canDrawOverlays(activity)) }
    var error by remember { mutableStateOf("") }
    var choice by remember { mutableStateOf(Mode.PRACTICE) }
    var target by remember { mutableStateOf("") }
    var launching by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = Settings.canDrawOverlays(activity)
        }
        val owner = activity as LifecycleOwner
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(GrabService.active, launching) {
        if (launching && GrabService.active) {
            dismiss()
            activity.moveTaskToBack(true)
        }
    }
    fun launch(token: Intent? = null) {
        if (choice.needsPeer) {
            if (!session.connected || session.peer != target) {
                error = "Pair again before starting."
                return
            }
        }
        val service = Intent(activity, GrabService::class.java).setAction(choice.name)
            .putExtra("permission", token).putExtra("target", target)
            .putExtra("openVideo", openVideo)
        player?.let {
            service.putExtra("player", it.token).putExtra("title", it.title)
                .putExtra("video", it.id).putExtra("supplied", it.supplied)
        }
        launching = true
        runCatching {
            if (choice == Mode.PREVIEW) activity.startService(service)
            else ContextCompat.startForegroundService(activity, service)
        }.onFailure { error = "Unable to start gestures. Reopen AirXfer."; launching = false }
    }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK && it.data != null) launch(it.data)
        else error = "Screen capture cancelled."
    }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            error = "Camera permission is needed for hand gestures."
        else if (choice.usesScreen)
            projection.launch(activity.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
        else launch()
    }
    fun begin(mode: Mode) {
        choice = mode
        target = session.peer
        error = ""
        if (mode == Mode.PREVIEW) launch()
        else access.launch(if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.CAMERA))
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (moments) "YouTube moment" else "Over other apps") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (GrabService.active) {
                Text("AirXfer is running. Use Stop gestures here or the notification.")
                Button({ activity.stopService(Intent(activity, GrabService::class.java)); dismiss() }) { Text("Stop gestures") }
            } else if (moments) {
                MomentPanel(store, allowed, { player = it; begin(Mode.YOUTUBE) }, dismiss)
            } else if (!allowed) {
                Text("Allow AirXfer to draw the ring and ripple over other apps. Select AirXfer in Settings, enable it, then return here.")
                Button({
                    runCatching { activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + activity.packageName))) }.onFailure { error = "Open Display over other apps in Settings." }
                }) { Text("Open overlay settings") }
            } else {
                OutlinedButton({ moments = true }, Modifier.fillMaxWidth()) { Text("YouTube moment") }
                Text("One handoff • 60 seconds • Stop with the tile or notification. Locking stops the camera.")
                if (session.connected) {
                    Text("Paired with " + session.name)
                    Button({ begin(Mode.SEND) }, Modifier.fillMaxWidth(), enabled = session.exchange == null) { Text("Grab screen") }
                    Text("After capture consent, show a palm then a fist. Visible notifications may be included.")
                    Preference(androidx.compose.material.icons.Icons.Outlined.PlayArrow, "Open timed YouTube links after this catch", openVideo) { openVideo = it }
                    Button({ begin(Mode.RECEIVE) }, Modifier.fillMaxWidth()) { Text("Receive over apps") }
                    Text("Wait for an offer, then show a fist and open your hand.")
                } else Text("Pair in Devices for real transfers. Practice works on this phone alone.")
                OutlinedButton({ begin(Mode.PRACTICE) }, Modifier.fillMaxWidth()) { Text("Practice with camera") }
                Text("Show a fist, then open your palm. No screen recording or sending.")
                OutlinedButton({ begin(Mode.LOCAL) }, Modifier.fillMaxWidth()) { Text("Try a screen grab here") }
                Text("Palm → fist → palm. Previews the screen on this phone only. Nothing is saved or sent.")
                TextButton({ begin(Mode.PREVIEW) }) { Text("Preview effect without camera") }
            }
            if (!moments && !GrabService.active && Build.VERSION.SDK_INT >= 33) {
                TextButton({
                    activity.getSystemService(StatusBarManager::class.java).requestAddTileService(
                        ComponentName(activity, Tile::class.java), "AirXfer",
                        Icon.createWithResource(activity, com.airtransfer.app.R.drawable.ic_air),
                        activity.mainExecutor) { result ->
                            error = if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                                result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                                "AirXfer is in Quick Settings." else "Use Edit in Quick Settings to add AirXfer."
                        }
                }) { Text("Add Quick Settings tile") }
            }
            if (error.isNotBlank()) Text(error)
        }
    }, confirmButton = { TextButton(dismiss) { Text("Close") } })
}
