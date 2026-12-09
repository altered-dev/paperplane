package tv.airplay.receiver.data

import android.content.Context
import android.os.Build
import android.provider.Settings.Global
import tv.airplay.receiver.airPlayDeviceName
import tv.airplay.domain.SettingsStore
import tv.airplay.domain.Settings

class AndroidSettings(private val context: Context) : SettingsStore {
    private val preferences = context.getSharedPreferences("receiver", Context.MODE_PRIVATE)

    override fun load(): Settings {
        val custom = preferences.getString("airplay_name_override", null)?.takeIf { it.isNotBlank() }
        val name = custom ?: airPlayDeviceName(Global.getString(context.contentResolver, Global.DEVICE_NAME), Build.MODEL)
        return Settings(name, preferences.getBoolean("pin", true), preferences.getBoolean("background", true),
            usesDeviceName = custom == null)
    }

    override fun save(settings: Settings) {
        preferences.edit().putString("airplay_name_override", settings.name.takeUnless { settings.usesDeviceName }).putBoolean("pin", settings.pin)
            .putBoolean("background", settings.background).apply()
    }

}
