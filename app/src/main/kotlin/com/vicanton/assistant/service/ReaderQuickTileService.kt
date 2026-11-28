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
        val app = ViCantonApp.instance
        val next = !app.prefs.readerEnabled.value
        app.prefs.setReaderEnabled(next)
        if (!next) {
            app.ttsEngine.stopSpeaking()
        }
        syncTileState()
    }

    private fun syncTileState() {
        val enabled = ViCantonApp.instance.prefs.readerEnabled.value
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (enabled) "Đọc TB: Bật" else "Đọc TB: Tắt"
            updateTile()
        }
    }
}
