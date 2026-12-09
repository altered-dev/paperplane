package tv.airplay.airplay.session

import tv.airplay.airplay.data.AirPlayWorker

import tv.airplay.domain.Settings
import tv.airplay.domain.media.MirrorVideoOutput
import tv.airplay.protocol.AirPlayEngine
import tv.airplay.receiver.ReceiverBackend
import tv.airplay.receiver.ReceiverInput

class AirPlayListener(
    private val worker: AirPlayWorker,
    private val engine: AirPlayEngine,
    private val mirror: MirrorVideoOutput,
    private val deviceId: () -> ByteArray,
    private val session: AirPlaySession,
) : ReceiverBackend<ReceiverInput> {
    override fun start(settings: Settings, input: ReceiverInput) {
        val adapter = session.callbacks(input)
        val id = deviceId()
        worker.post {
            engine.stop()
            mirror.stop()
            if (input.dispatch.open) engine.start(id, settings, adapter, input.advertised, input.started)
        }
    }
    override fun stop() = worker.post { engine.stop() }
    override fun close() = worker.post {
        engine.stop()
        mirror.close()
    }
}
