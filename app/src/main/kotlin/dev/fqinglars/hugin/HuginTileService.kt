package dev.fqinglars.hugin

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.fqinglars.hugin.settings.HuginSettingsStore
import dev.fqinglars.hugin.settings.SharedPreferencesSettingsStorage
import dev.fqinglars.hugin.settings.TriggerType

class HuginTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val prefs = getSharedPreferences(HuginSettingsStore.PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = HuginSettingsStore(SharedPreferencesSettingsStorage(prefs))
            .triggerSettings()
            .isEnabled(TriggerType.QUICK_SETTINGS_TILE)
        val tile = qsTile ?: return
        tile.label = getString(R.string.app_name)
        tile.icon = Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now)
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_START_VOICE_SESSION, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        startActivityAndCollapse(pendingIntent)
    }

    companion object {
        const val EXTRA_START_VOICE_SESSION = "start_voice_session"
    }
}
