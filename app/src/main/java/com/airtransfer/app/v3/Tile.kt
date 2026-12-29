package com.airtransfer.app.v3

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import com.airtransfer.app.MainActivity

class Tile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (GrabService.active) android.service.quicksettings.Tile.STATE_ACTIVE
                else android.service.quicksettings.Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = if (GrabService.active) "Stop gestures" else "Start gestures"
            updateTile()
        }
    }

    // PendingIntent overload only exists on API 34+. Keep the legacy call isolated.
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchLegacy(open: Intent) {
        check(Build.VERSION.SDK_INT < 34)
        startActivityAndCollapse(open)
    }

    override fun onClick() {
        if (GrabService.active) {
            stopService(Intent(this, GrabService::class.java))
            qsTile?.apply { state = android.service.quicksettings.Tile.STATE_INACTIVE; updateTile() }
            return
        }
        val open = Intent(this, MainActivity::class.java).setAction(GrabService.SETUP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
            PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ) else launchLegacy(open)
    }
}
