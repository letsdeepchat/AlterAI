package com.altercall.telecom

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.altercall.R
import com.altercall.data.prefs.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings › "AI screening": the global call-screening switch, one swipe away.
 *
 * On: contacts ring at once and unknown callers talk to the AI first. Off: every call rings straight through (numbers
 * the user blocked are still declined). Same setting as Shield and Settings › AI call screening. The tile reads the
 * setting each time the panel opens, so it never shows a stale state.
 */
@AndroidEntryPoint
class ScreeningTileService : TileService() {

    @Inject lateinit var settings: SettingsRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { show(settings.current().screeningOn) }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val on = !settings.current().screeningOn
            settings.setScreeningOn(on)
            show(on)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun show(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_screening)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_shield)
        tile.subtitle = getString(if (on) R.string.tile_screening_on else R.string.tile_screening_off)
        tile.contentDescription = getString(R.string.tile_screening) + ", " + tile.subtitle
        tile.updateTile()
    }
}
