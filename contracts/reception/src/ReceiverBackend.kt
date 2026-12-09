package tv.airplay.receiver

import tv.airplay.domain.Settings

interface ReceiverBackend<Input> {
    fun start(settings: Settings, input: Input)
    fun stop()
    fun close()
}
