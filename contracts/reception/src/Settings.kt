package tv.airplay.domain

data class Settings(
    val name: String = "Paperplane",
    val pin: Boolean = true,
    val background: Boolean = true,
    val usesDeviceName: Boolean = true,
)

interface SettingsStore {
    fun load(): Settings
    fun save(settings: Settings)
}

interface ReceiverServer : AutoCloseable {
    val hasActiveConnection: Boolean
    fun open()
}

fun interface ReceiverStart {
    fun requestStart()
}
