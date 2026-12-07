package com.tragem.app

import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.content.ContextCompat

class TragemTileService : TileService() {

    override fun onStartListening() {
        render(OverlayService.running)
    }

    override fun onClick() {
        if (OverlayService.running) {
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
            render(false)
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "افتح تراجم وامنح إذن الظهور فوق التطبيقات أولاً", Toast.LENGTH_LONG).show()
                return
            }
            try {
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
                render(true)
            } catch (e: Exception) {
                Toast.makeText(this, "افتح تطبيق تراجم وشغّل الفقاعة من هناك", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun render(on: Boolean) {
        val t = qsTile ?: return
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "تراجم"
        t.updateTile()
    }
}
