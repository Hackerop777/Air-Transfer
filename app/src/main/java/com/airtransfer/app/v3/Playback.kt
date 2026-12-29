package com.airtransfer.app.v3

import android.app.NotificationManager
import android.content.*
import android.media.MediaMetadata
import android.media.session.*
import android.net.Uri
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.widget.Toast

// Required by MediaSessionManager. Never inspect, store or forward notifications.
class PlaybackAccess : NotificationListenerService()

private fun Context.listener() = ComponentName(this, PlaybackAccess::class.java)
internal fun Context.canReadPlayers() =
    android.os.Build.VERSION.SDK_INT >= 27 &&
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener()) ||
        android.os.Build.VERSION.SDK_INT < 27 &&
        androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

internal data class Playing(val token: MediaSession.Token, val source: String, val title: String,
    val id: String, val seconds: Int, val supplied: Boolean) {
    fun url() = Moment.watch(id, seconds)
}

internal fun Context.playing(sharedId: String? = null): Playing? = runCatching {
    if (!canReadPlayers()) return null
    getSystemService(MediaSessionManager::class.java).getActiveSessions(listener()).mapNotNull { controller ->
        val meta = controller.metadata ?: return@mapNotNull null
        val state = controller.playbackState ?: return@mapNotNull null
        val official = controller.packageName == "com.google.android.youtube"
        val fields = listOfNotNull(meta.getString(MediaMetadata.METADATA_KEY_MEDIA_URI),
            meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
        val ids = fields.mapNotNull { Moment.id(it) ?: if (official) Moment.id("https://youtu.be/" + it) else null }.distinct()
        if (ids.size > 1) return@mapNotNull null
        val title = meta.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString().orEmpty()
        val id = ids.singleOrNull() ?: sharedId?.takeIf { official && title.isNotBlank() } ?: return@mapNotNull null
        if (sharedId != null && id != sharedId) return@mapNotNull null
        if (state.state != PlaybackState.STATE_PAUSED && state.state != PlaybackState.STATE_PLAYING) return@mapNotNull null
        val second = Moment.position(state.position, state.lastPositionUpdateTime, SystemClock.elapsedRealtime(),
            state.playbackSpeed, state.state == PlaybackState.STATE_PLAYING,
            meta.getLong(MediaMetadata.METADATA_KEY_DURATION)) ?: return@mapNotNull null
        Playing(controller.sessionToken, controller.packageName, title, id, second, ids.isEmpty())
    }.singleOrNull()
}.getOrNull()

internal fun Context.refreshMoment(expected: Playing): Playing? =
    playing(expected.id)?.takeIf { it.token == expected.token && it.title == expected.title &&
        it.source == expected.source && it.supplied == expected.supplied }

internal fun Context.openMoment(url: String): Boolean {
    val safe = Moment.destination(url) ?: return false
    return runCatching {
        val destination = Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(Intent(destination).setPackage("com.google.android.youtube"))
        } catch (_: ActivityNotFoundException) {
            startActivity(destination)
        }
        true
    }.getOrElse {
        Toast.makeText(this, "Install YouTube or a browser, or copy the link", Toast.LENGTH_LONG).show()
        false
    }
}
