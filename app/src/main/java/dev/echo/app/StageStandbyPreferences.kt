package dev.echo.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Each Echo build stores Standby preferences in its own app-private storage. */
internal class StageStandbyPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("stage-standby", Context.MODE_PRIVATE)

    fun read(): StageStandbySettings = readStandbySettings(preferences.all)

    fun update(settings: StageStandbySettings) {
        preferences.edit()
            .putBoolean(KEY_AUTOMATIC, settings.automaticEnabled)
            .putBoolean(KEY_CHARGING_ONLY, settings.chargingOnly)
            .putBoolean(KEY_CINEMA, settings.cinema)
            .putLong(KEY_IDLE_TIMEOUT, settings.idleTimeoutMs)
            .putString(KEY_PORTRAIT, settings.portrait.name)
            .putString(KEY_LANDSCAPE, settings.landscape.name)
            .putString(KEY_SOURCE, settings.source.name)
            .putInt(KEY_ROTATION, settings.rotationSeconds)
            .putBoolean(KEY_NIGHT_MODE, settings.nightMode)
            .apply()
    }
}

private const val KEY_AUTOMATIC = "automatic_enabled"
private const val KEY_CHARGING_ONLY = "charging_only"
private const val KEY_CINEMA = "cinema"
private const val KEY_IDLE_TIMEOUT = "idle_timeout_ms"
private const val KEY_PORTRAIT = "portrait"
private const val KEY_LANDSCAPE = "landscape"
private const val KEY_SOURCE = "source"
private const val KEY_ROTATION = "rotation_seconds"
private const val KEY_NIGHT_MODE = "night_mode"

internal fun readStandbySettings(saved: Map<String, *>): StageStandbySettings {
    val defaults = StageStandbySettings()
    return defaults.copy(
        automaticEnabled = saved[KEY_AUTOMATIC] as? Boolean ?: defaults.automaticEnabled,
        chargingOnly = saved[KEY_CHARGING_ONLY] as? Boolean ?: defaults.chargingOnly,
        cinema = saved[KEY_CINEMA] as? Boolean ?: defaults.cinema,
        idleTimeoutMs = (saved[KEY_IDLE_TIMEOUT] as? Long)?.takeIf { it > 0 } ?: defaults.idleTimeoutMs,
        portrait = IdleStyle.entries.find { it.name == saved[KEY_PORTRAIT] } ?: defaults.portrait,
        landscape = IdleStyle.entries.find { it.name == saved[KEY_LANDSCAPE] } ?: defaults.landscape,
        source = IdleSource.entries.find { it.name == saved[KEY_SOURCE] } ?: defaults.source,
        rotationSeconds = StageStandbySettings.rotationOptions.find { it == saved[KEY_ROTATION] } ?: defaults.rotationSeconds,
        nightMode = saved[KEY_NIGHT_MODE] as? Boolean ?: defaults.nightMode,
    )
}

/** Returns null if Android has no battery snapshot; charging-only policy then stays inactive. */
internal fun readStageChargingState(context: Context): Boolean? {
    val intent = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    return when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
        BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
        else -> null
    }
}
