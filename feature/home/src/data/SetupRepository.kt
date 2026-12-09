package tv.airplay.setup.data

import javax.inject.Inject

import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Settings
import tv.airplay.network.LocalNetwork
import tv.airplay.network.NetworkStatus
import tv.airplay.setup.domain.controller.ReceiverSettings
import tv.airplay.setup.domain.controller.SetupController
import tv.airplay.setup.domain.controller.SetupStatus

internal data class SetupEnvironment(
    val status: SetupStatus, val settings: Settings, val network: LocalNetwork, val overlay: Boolean,
)

internal class SetupRepository @Inject constructor(
    private val controller: SetupController, private val settings: ReceiverSettings, private val network: NetworkStatus,
) {
    val changes = controller.changes

    fun read(status: SetupStatus? = null, cached: SetupEnvironment? = null): SetupEnvironment =
        SetupEnvironment(status ?: controller.current(), settings.current(), cached?.network ?: network.current(), cached?.overlay ?: settings.overlayGranted())

    fun startIfReady(environment: SetupEnvironment): Boolean {
        if (environment.status.receiver != ReceiverState.Disabled || !environment.network.connected) return false
        controller.start()
        return true
    }

    fun applyBackgroundPermission(): Boolean {
        if (!settings.overlayGranted()) return false
        settings.update(settings.current().copy(background = true))
        return true
    }

    fun togglePin() {
        val current = settings.current()
        settings.update(current.copy(pin = !current.pin))
    }

    fun disconnect() = controller.disconnect()

    fun startIfConnected() {
        if (network.current().connected) controller.start()
    }
}
