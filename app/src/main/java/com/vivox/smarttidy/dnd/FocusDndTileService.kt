package com.vivox.smarttidy.dnd

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * OriginOS Control Center Quick Settings Tile ("专属勿扰"):
 * Pull down from top-right on vivo X200 Ultra and tap once to toggle Clone-Aware Focus DND!
 */
class FocusDndTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        FocusDndManager.ensureInitialized(this)
        syncTileVisual()
    }

    override fun onClick() {
        super.onClick()
        FocusDndManager.ensureInitialized(this)
        val next = !FocusDndManager.state.value.isActive
        FocusDndManager.setFocusDndActive(this, next)
        syncTileVisual()
    }

    private fun syncTileVisual() {
        val tile = qsTile ?: return
        val isActive = FocusDndManager.state.value.isActive
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (isActive) "专属勿扰: 开启" else "专属勿扰"
        tile.updateTile()
    }
}
