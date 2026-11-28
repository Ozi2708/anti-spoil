package fr.ozi.antispoil

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Tuile des réglages rapides : couper / remettre le bouclier en un geste. */
class ShieldTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        Store.init(applicationContext)
        update()
    }

    override fun onClick() {
        super.onClick()
        Store.init(applicationContext)
        Store.setEnabled(!Store.enabled.value)
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val on = Store.enabled.value
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Anti-Spoil"
        tile.subtitle = if (on) "Actif" else "En pause"
        tile.updateTile()
    }
}
