package tv.airplay.receiver.session

import tv.airplay.diagnostics.PlaybackTrace

import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.SurfaceOutput
import tv.airplay.receiver.ReceiverComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReceiverRepository @Inject constructor(
    private val controller: ReceiverComponent,
) : ReceiverSessions, SessionCommands, SurfaceOutput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var receiver: ActivePlayback? = null
    private var currentArtwork: ByteArray? = null
    private var artworkRevision = 0L

    internal fun attach(listening: ActivePlayback) {
        receiver = listening
        listening.source.setVideoWindowActive(controller.videoWindowActive)
    }

    internal fun detach(listening: ActivePlayback) {
        if (receiver === listening) {
            receiver = null
            artworkKey(null)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val state: StateFlow<SessionSnapshot> = callbackFlow {
        val unsubscribe = controller.subscribe { trySend(it) }
        awaitClose { unsubscribe() }
    }.conflate().transformLatest { receiver ->
        emit(snapshot())
        if (receiver is ReceiverState.Active) {
            while (true) {
                delay(if (controller.visible) 100 else 600)
                emit(snapshot())
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(1_000), snapshot())

    private fun snapshot(): SessionSnapshot {
        val value = receiver?.snapshot() ?: SessionSnapshot(controller.state)
        PlaybackTrace.changed("receiver.snapshot") {
            "attached=${receiver != null} receiver=${value.receiver.javaClass.simpleName} mode=${value.mode} session=${value.id} " +
                "item=${value.item} sender='${value.sender}' advertised=${value.advertisedNames}"
        }
        if (value.mode == tv.airplay.domain.Mode.MUSIC) {
            PlaybackTrace.changed("music.snapshot") {
                "session=${value.id} item=${value.item} title='${value.title}' artist='${value.artist}' album=unmodeled " +
                    "artKey=${value.artwork} senderApp='${value.senderApp}' loading=${value.loading} error='${value.musicFailure}' " +
                    "playing=${value.playing} commands=${value.commands}"
            }
            PlaybackTrace.changed("music.timeline") {
                val time = value.timeline
                "item=${value.item} positionSeconds=${time.positionMs?.div(1000)} durationMs=${time.durationMs} " +
                    "interactive=${time.interactive} accumulatesForward=${time.accumulatesForward} accumulatesBack=${time.accumulatesBackward}"
            }
        }
        return value
    }

    override fun start() = controller.start()
    val receiverState get() = controller.state
    override fun disconnect() = controller.disconnect()
    fun screenStarted() {
        controller.screenStarted()
        receiver?.source?.setVideoWindowActive(controller.videoWindowActive)
    }

    fun screenStopped(changingConfigurations: Boolean) {
        controller.screenStopped(changingConfigurations)
        receiver?.source?.setVideoWindowActive(controller.videoWindowActive)
    }
    fun keepMusicInBackground(sessionId: Long) = controller.keepMusicInBackground(sessionId)
    fun forgetDevice(identity: String) { receiver?.source?.forgetDevice(identity) }

    override fun execute(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit) {
        if (receiver == null) PlaybackTrace.event("command.gate") { "$command item=$item rejected=no-listener" }
        receiver?.source?.execute(item, command, completed) ?: completed(null)
    }

    override fun connectSurface(route: SessionRoute, surface: Surface) = receiver?.source?.connectSurface(route, surface)

    internal fun artworkKey(bytes: ByteArray?): Long? {
        if (currentArtwork !== bytes) {
            currentArtwork = bytes
            artworkRevision++
        }
        return artworkRevision.takeIf { bytes != null }
    }

    fun artworkBytes(key: Long) = currentArtwork?.takeIf { key == artworkRevision }
}
