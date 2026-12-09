package tv.airplay.setup.domain.controller

import kotlinx.coroutines.flow.Flow
import tv.airplay.domain.AdvertisedNames
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Settings

data class SetupStatus(val receiver: ReceiverState, val advertisedNames: AdvertisedNames?)

interface SetupController {
    fun current(): SetupStatus
    val changes: Flow<SetupStatus>
    fun start()
    fun disconnect()
}

interface ReceiverSettings {
    fun current(): Settings
    fun update(settings: Settings)
    fun overlayGranted(): Boolean
}

