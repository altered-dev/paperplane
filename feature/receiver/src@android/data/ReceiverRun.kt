package tv.airplay.receiver.session

import android.content.Intent
import android.os.Handler
import android.os.Looper
import tv.airplay.domain.ReceiverServer
import tv.airplay.receiver.ReceiverBackend
import tv.airplay.receiver.ReceiverComponent
import tv.airplay.receiver.ReceiverDisplay
import tv.airplay.receiver.ReceiverInput
import tv.airplay.receiver.presentation.ReceiverSystemMedia
import javax.inject.Inject

fun interface ReceptionFactory {
    fun create(): ReceptionOutputs
}

data class ReceptionOutputs(
    val backend: ReceiverBackend<ReceiverInput>,
    val playback: ReceiverPlaybackSession,
    val display: ReceiverDisplay,
    val systemMedia: ReceiverSystemMedia,
)

/** Owns the association between the service, local servers and the current listening attempt. */
class ReceiverRun @Inject constructor(
    private val receiver: ReceiverComponent,
    private val sessions: ReceiverRepository,
    private val factory: ReceptionFactory,
    private val servers: Set<@JvmSuppressWildcards ReceiverServer>,
) {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var playback: ActivePlayback
    private lateinit var systemMedia: ReceiverSystemMedia
    private lateinit var binding: ReceiverComponent.Binding
    private lateinit var requestStop: () -> Boolean

    private val stopWhenIdle = object : Runnable {
        override fun run() {
            if (receiver.shouldStopWhenIdle { servers.any { it.hasActiveConnection } } && requestStop()) return
            main.postDelayed(this, 1_000)
        }
    }

    fun open(requestStop: () -> Boolean) {
        this.requestStop = requestStop
        val outputs = factory.create()
        systemMedia = outputs.systemMedia
        binding = receiver.bind(outputs.backend, outputs.playback, outputs.playback, outputs.display) { delay, work ->
            main.postDelayed(work, delay)
        }
        playback = ActivePlayback(receiver, binding, outputs.playback, systemMedia, sessions::artworkKey)
        sessions.attach(playback)
    }

    fun foregroundNotification() = systemMedia.foregroundNotification()

    fun start() {
        servers.forEach(ReceiverServer::open)
        binding.ensureStarted()
        main.removeCallbacks(stopWhenIdle)
        main.postDelayed(stopWhenIdle, 1_000)
    }

    fun notificationCommand(intent: Intent) = systemMedia.notificationCommand(intent)

    fun close() {
        main.removeCallbacksAndMessages(null)
        try {
            servers.forEach(ReceiverServer::close)
        } finally {
            sessions.detach(playback)
            try {
                binding.close()
            } finally {
                playback.close()
            }
        }
    }
}
