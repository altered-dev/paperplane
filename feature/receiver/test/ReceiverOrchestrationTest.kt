import kotlin.test.Test
import tv.airplay.domain.*
import tv.airplay.receiver.*

class ReceiverOrchestrationTest {
    @Test fun videoWindowRemainsActiveUntilLastScreenStopsWithoutReplacement() {
        val screens = ReceiverVisibility()
        check(screens.background)
        screens.started()
        screens.stopped(rotating = true)
        check(!screens.visible && !screens.background)
        screens.started()
        screens.started()
        screens.stopped(rotating = false)
        check(screens.visible && !screens.background)
        screens.stopped(rotating = false)
        check(!screens.visible && screens.background)
        screens.started()
        check(screens.visible && !screens.background)
    }

    @Test fun stoppedGenerationRejectsPostedAndNativeWork() {
        val queued = mutableListOf<() -> Unit>()
        val effects = mutableListOf<Int>()
        val old = CallbackGate { _, work -> queued.add(work) }
        old.post { effects.add(1) }
        old.post(500) { effects.add(2) }
        val dropped = mutableListOf<Boolean>()
        old.postChecked(onClosed = { dropped += it }) { error("Stale work ran") }
        old.close()
        old.postChecked(onClosed = { dropped += it }) { error("Stale work queued") }
        val next = CallbackGate { _, work -> queued.add(work) }
        old.whileOpen { effects.add(3) }
        old.post { effects.add(4) }
        next.whileOpen { effects.add(5) }
        next.post { effects.add(6) }
        queued.forEach { it() }
        check(effects == listOf(5, 6))
        check(dropped == listOf(false, true))
    }

    @Test fun replacementSocketInvalidatesDelayedDisconnectAndPairingExpiry() {
        val controller = ReceiverController(object : SettingsStore {
            override fun load() = Settings()
            override fun save(settings: Settings) = Unit
        })
        controller.starting()
        controller.ready()
        val work = mutableListOf<Pair<Long, () -> Unit>>()
        val lost = mutableListOf<Mode>()
        var peersLost = 0
        var expired = 0
        val sockets = ReceiverConnections(controller, ReceptionLifecycle { 7L },
            { delay, action -> work.add(delay to action) }, lost::add, { peersLost++ }, { expired++ })
        check(sockets.pairing("1234"))
        sockets.verifiedSocket()
        sockets.lostVerifiedSocket()
        sockets.verifiedSocket()
        controller.active(Mode.MUSIC)
        sockets.opened()
        sockets.closed()
        sockets.opened()
        work.forEach { it.second() }
        check(sockets.verified && expired == 0 && peersLost == 0 && lost.isEmpty())
        work.clear()
        sockets.closed()
        sockets.lostVerifiedSocket()
        work.forEach { it.second() }
        check(!sockets.verified && peersLost == 1 && lost == listOf(Mode.MUSIC))
        check((controller.state as ReceiverState.Active).mode == Mode.MUSIC)
    }

    @Test fun transientAudioCannotReplaceVideoAfterTeardownOrNewVideo() {
        val queued = mutableListOf<() -> Unit>()
        val starts = mutableListOf<Int>()
        var stops = 0
        var videoPosition = -1
        val streams = StreamHandoff({ _, action -> queued.add(action) }, object : StreamHandoff.Output {
            override fun audioStarted(format: Int, samples: Int, screen: Boolean) { starts.add(format) }
            override fun audioStopped() { stops++ }
            override fun videoStarted(location: String, position: Int) { videoPosition = position }
            override fun mirrorStarted(size: FrameSize?) = error("Unexpected mirror")
            override fun mirrorResized(size: FrameSize) = error("Unexpected resize")
            override fun mirrorStopped() = error("Unexpected stop")
        })
        streams.audio(1, 352, false, true)
        streams.stopAudio()
        streams.audio(2, 352, false, true)
        streams.video("movie", 5_000)
        streams.audio(3, 352, false, true)
        queued.forEach { it() }
        check(starts == listOf(3) && stops == 1 && videoPosition == 5_000)
    }
}
