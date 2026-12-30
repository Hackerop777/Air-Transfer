package com.airtransfer.app.v3

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.service.quicksettings.Tile as SystemTile

class Tile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            val session = (application as com.airtransfer.app.AirTransferApp).nearby
            state = if (GrabService.active || session.busy) SystemTile.STATE_ACTIVE else SystemTile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) subtitle = "Devices and gestures"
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
        if (isLocked) { unlockAndRun { if (!isLocked) openPanel() }; return }
        openPanel()
    }

    private fun openPanel() {
        val open = Intent(this, QuickPanel::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
            PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ) else launchLegacy(open)
    }
}
