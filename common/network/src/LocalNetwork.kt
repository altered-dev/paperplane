package tv.airplay.network

data class LocalNetwork(
    val connected: Boolean,
    val name: String,
    val ethernet: Boolean,
    val wifiPermissionMissing: Boolean = false,
)

fun interface NetworkStatus {
    fun current(): LocalNetwork
}
