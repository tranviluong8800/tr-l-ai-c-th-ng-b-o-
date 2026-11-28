package com.vicanton.assistant.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.vicanton.assistant.ViCantonApp

@RequiresApi(Build.VERSION_CODES.N)
class ReaderQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? ViCantonApp ?: return
        val nextEnabled = !app.prefs.readerEnabled.value
        app.prefs.setReaderEnabled(nextEnabled)
        if (!nextEnabled) {
            app.ttsEngine.stop()
        }
        syncTileState()
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val app = applicationContext as? ViCantonApp
        val enabled = app?.prefs?.readerEnabled?.value ?: false

        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Đọc thông báo"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) "Đang bật" else "Đang tắt"
        }
        tile.updateTile()
    }
}
