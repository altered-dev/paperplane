package tv.airplay.devices.data

class ForgetDevice(
    private val devices: SavedDeviceRepository,
    private val revokeAirPlay: (String) -> Unit,
    private val revokeBrowser: List<(String) -> Unit>,
) {
    operator fun invoke(id: String) {
        for (identity in devices.identities(id)) {
            if (identity.startsWith("air:")) revokeAirPlay(identity)
            else revokeBrowser.forEach { revoke -> revoke(identity) }
        }
        devices.forgetIfIdle(id)
    }
}
