package tv.airplay.device

enum class DeviceMethod { AIRPLAY, FILES, KEYBOARD }
enum class DevicePlatform { IOS, MACOS, LINUX, WINDOWS, BROWSER, OTHER }

data class SavedDevice(
    val id: String,
    val name: String,
    val platform: DevicePlatform,
    val lastSeen: Long,
    val active: Set<DeviceMethod>,
    val lastMethod: DeviceMethod,
)

/** Only called for authorized connections. Neither the device ID nor the session ID grants access. */
interface DeviceConnections {
    fun connected(method: DeviceMethod, session: String, device: String, peer: String, name: String, platform: DevicePlatform)
    fun disconnected(method: DeviceMethod, session: String)
}
