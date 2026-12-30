package com.airtransfer.app.v3

import android.app.*
import android.content.Intent
import android.os.PowerManager
import com.airtransfer.app.*
import kotlinx.coroutines.*

class LinkService : Service() {
    private val session get() = (application as AirTransferApp).nearby
    private val scope = MainScope()
    private val cpu by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AirXfer:transfer")
            .apply { setReferenceCounted(false) }
    }
    private val manager by lazy { getSystemService(NotificationManager::class.java) }
    private val channel = "active-links"
    private fun notice(detail: String): Notification {
        val open = PendingIntent.getActivity(this, 81, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 82, Intent(this, LinkService::class.java).setAction("end"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel).setSmallIcon(com.airtransfer.app.R.drawable.ic_air)
            .setContentTitle("AirXfer").setContentText(detail).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "End session", stop).build()).build()
    }

    override fun onCreate() {
        super.onCreate()
        manager.createNotificationChannel(NotificationChannel(channel, "Device connection", NotificationManager.IMPORTANCE_LOW))
        startForeground(808, notice(session.status))
        scope.launch {
            var previous = ""
            while (isActive) {
                delay(500)
                if (!session.busy) { stopSelf(); break }
                val live = session.live
                if (live == null && cpu.isHeld) cpu.release()
                if (live != null && !cpu.isHeld) cpu.acquire(600000L)
                val line = if (live != null) "${(session.progress * 100).toInt()}% • ${live.live()}"
                    else if (session.exchange?.phase == Phase.WAITING) "Incoming offer • Tap to review"
                    else session.status
                if (previous != line) { manager.notify(808, notice(line)); previous = line }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "end") { session.end(); stopSelf() }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        scope.cancel()
        if (cpu.isHeld) cpu.release()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?) = null
}
