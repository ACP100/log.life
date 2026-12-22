package com.example.loglife.ui.widgets

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.loglife.notifications.MoneyDirection

/**
 * Android Quick Settings tile ("Log Money"): swipe down from anywhere
 * (e.g. right after paying via QR) to open the floating QuickMoneyPromptActivity.
 * Uses only BIND_QUICK_SETTINGS_TILE (Play-Protect-safe).
 */
class MoneyQuickSettingsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Log Money"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = QuickMoneyPromptActivity.intent(this, MoneyDirection.OUTGOING)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                42_001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
