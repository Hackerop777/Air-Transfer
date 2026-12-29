package com.airtransfer.app.v3

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*

@Composable
internal fun MomentPanel(store: ContentStore, allowed: Boolean, arm: (Playing) -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var access by remember { mutableStateOf(context.canReadPlayers()) }
    val selection = store.selection
    var sample by remember(selection) { mutableStateOf<Playing?>(null) }
    var loading by remember(selection) { mutableStateOf(selection?.kind == Kind.LINK) }
    var message by remember { mutableStateOf("") }
    val sharedId by produceState<String?>(null, selection) {
        value = if (selection?.kind == Kind.LINK) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { Moment.id(selection.items.single().file.readText()) }.getOrNull()
        } else null
        loading = false
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                access = context.canReadPlayers()
                sample = null
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Text("Share the current second of a YouTube video. No screenshot is sent.")
    if (!access) Text("Android notification access is optional and broad. AirXfer uses it to check active players on request. It never reads notification messages.",
        style = MaterialTheme.typography.bodySmall)
    if (access) {
        sharedId?.let { Text("Selected video • $it") }
        Button({
            sample = context.playing(sharedId)
            message = if (sample == null) "No single matching player. Pause the video, share its YouTube link to AirXfer and retry, or set the time manually." else ""
        }, Modifier.fillMaxWidth(), enabled = !loading && !store.preparing) { Text("Check playback") }
        sample?.let { clip ->
            Text(clip.title.ifBlank { clip.id }, fontWeight = FontWeight.Bold)
            Text(clip.source + " • " + clip.id, style = MaterialTheme.typography.bodySmall)
            if (clip.supplied) Text("The player omitted its video ID. Confirm the selected link matches this title before continuing.")
            Text("At last check • " + Moment.format(clip.seconds))
            var confirmed by remember(clip) { mutableStateOf(!clip.supplied) }
            if (!confirmed) TextButton({ confirmed = true }) { Text("This is the same video") }
            Button({
                val now = context.refreshMoment(clip)
                if (now == null) message = "Playback changed. Check again."
                else if (store.preparing || store.nearby.exchange != null) message = "Finish the current transfer first."
                else { store.load(emptyList(), now.url()); dismiss() }
            }, Modifier.fillMaxWidth(), enabled = confirmed) { Text("Capture current time") }
            if (store.nearby.connected && allowed) {
                OutlinedButton({ arm(clip) }, Modifier.fillMaxWidth(), enabled = confirmed) { Text("Grab with my hand") }
                Text("Return to the video. Show a palm, then close your fist within 60 seconds to send the position at that instant.")
            } else Text("Pair and allow overlays for a hands-free grab. Capture current time works without either.")
        }
    }
    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
    TextButton({
        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .onFailure { message = "Open Notification access in Android settings." }
    }) { Text(if (access) "Manage playback access" else "Open notification access") }
    if (!access) Text("Without access, use Share → AirXfer from YouTube. A timestamp already in the link is preserved.")
}
