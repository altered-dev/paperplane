package tv.airplay.devices.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform
import tv.airplay.device.SavedDevice
import tv.airplay.devices.domain.DeviceHistory
import tv.airplay.devices.domain.DeviceRecord

class SavedDeviceRepository(context: Context) : DeviceConnections {
    private val prefs = context.getSharedPreferences("paperplane.devices", Context.MODE_PRIVATE)
    private val history = DeviceHistory(load(), System::currentTimeMillis)
    private val devices = MutableStateFlow(history.snapshot())
    val state = devices.asStateFlow()

    @Synchronized override fun connected(method: DeviceMethod, session: String, device: String, peer: String, name: String, platform: DevicePlatform) {
        history.connect(method, session, device, peer, name, platform)
        publish()
    }

    @Synchronized override fun disconnected(method: DeviceMethod, session: String) {
        history.disconnect(method, session)
        publish()
    }

    @Synchronized fun identities(id: String) = history.identities(id)

    @Synchronized fun forgetIfIdle(id: String) {
        history.forgetIfIdle(id)
        publish()
    }

    private fun publish() {
        val array = JSONArray()
        history.records().forEach { (d, identities) ->
            array.put(JSONObject().put("id", d.id).put("name", d.name).put("platform", d.platform.name)
                .put("seen", d.lastSeen).put("method", d.lastMethod.name).put("identities", JSONArray(identities)))
        }
        prefs.edit().putString("history", array.toString()).apply()
        devices.value = history.snapshot()
    }

    private fun load(): List<DeviceRecord> {
        val entries = runCatching { JSONArray(prefs.getString("history", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until entries.length()).mapNotNull { index -> runCatching {
            val row = entries.getJSONObject(index)
            val identities = row.getJSONArray("identities")
            DeviceRecord(SavedDevice(row.getString("id"), row.getString("name"), DevicePlatform.valueOf(row.getString("platform")),
                row.getLong("seen"), emptySet(), DeviceMethod.valueOf(row.getString("method"))),
                (0 until identities.length()).mapTo(mutableSetOf()) { identities.getString(it) })
        }.getOrNull() }
    }
}
