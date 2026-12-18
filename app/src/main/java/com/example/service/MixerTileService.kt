package com.example.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.shizuku.ShizukuAudioManager
import com.example.shizuku.ShizukuStatus
import com.example.ui.mixer.MixerPanelActivity

class MixerTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val manager = ShizukuAudioManager.getInstance(applicationContext)
        manager.initialize()
        val tile = qsTile ?: return
        val status = manager.status.value
        val activeCount = manager.activeApps.value.size

        tile.state = if (status == ShizukuStatus.CONNECTED) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            status == ShizukuStatus.CONNECTED && activeCount > 0 -> "$activeCount active"
            status == ShizukuStatus.CONNECTED -> "Ready"
            else -> "Open Mixer"
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MixerPanelActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                QS_LAUNCH_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        private const val QS_LAUNCH_REQUEST_CODE = 3001
    }
}
