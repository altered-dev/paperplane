package tv.airplay.receiver

import tv.airplay.domain.*

/** Owns exactly one service binding and replaces its callback scope on each listening attempt. */
internal class ListeningSession(
    private val controller: ReceiverController,
    private val route: ReceptionLifecycle,
    private val visibility: ReceiverVisibility,
    private val backend: ReceiverBackend<ReceiverInput>,
    private val media: ReceiverMedia,
    private val playback: ReceiverPlayback,
    private val display: ReceiverDisplay,
    private val now: () -> Long,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val metadataDecision: ((String, () -> String) -> Unit)?,
) : StreamHandoff.Output {
    private var ingress: CallbackGate? = null
    var metadata: MediaHandoff? = null
        private set
    private val activeMode get() = (controller.state as? ReceiverState.Active)?.mode
    private lateinit var connections: ReceiverConnections
    var running = false
        private set
    var advertisedNames: AdvertisedNames? = null
        private set

    fun restart() {
        ingress?.close()
        metadata = null
        advertisedNames = null
        val settings = controller.settings
        route.restarted(settings)
        running = true
        val gate = CallbackGate(schedule)
        ingress = gate
        controller.starting()
        if (!gate.open) return
        media.reset()
        if (!gate.open) return
        connections = ReceiverConnections(controller, route, gate::post,
            streamLost = { mode ->
                media.transportLost(mode)
                if (mode != Mode.MUSIC) ended(mode)
            },
            peerLost = { media.peerLost(activeMode != null) },
            pairingExpired = { ended(null) },
            pairingRequested = ::present,
            current = gate::open,
        )
        val streams = StreamHandoff(gate::post, this, gate::open)
        val tracks = MediaHandoff({ track ->
            if (gate.open) {
                media.trackChanged(track)
                if (gate.open) controller.track { track }
            }
        }, gate::post, now, metadataDecision)
        metadata = tracks
        backend.start(settings, ReceiverInput(gate, connections, streams, tracks,
            advertised = { names -> gate.post { advertisedNames = names } },
            started = { error -> gate.post { started(gate, error) } },
            senderChanged = { replacing -> if (gate.open) senderChanged(replacing) },
            senderName = { name -> if (gate.open) controller.senderName(name) },
        ))
        gate.post(500) { tick(gate) }
    }

    private fun started(gate: CallbackGate, error: String?) {
        if (error == null) {
            controller.ready()
        } else {
            gate.close()
            running = false
            backend.stop()
            controller.fail(error)
            if (ingress === gate) display.failed(error)
            schedule(5000L) { if (ingress === gate && !running) restart() }
        }
    }

    private fun senderChanged(replacing: Boolean) {
        val gate = ingress ?: return
        media.senderChanged(replacing)
        if (replacing && gate.open) {
            ended(null)
            if (!gate.open) return
            controller.connection(false)
            if (!gate.open) return
            route.leaveSender()
            controller.clearSender()
            media.peerLost(active = false)
        }
    }

    private fun tick(gate: CallbackGate) {
        if (route.needsRestart(controller.state, controller.settings, now())) {
            restart()
            return
        }
        val mode = activeMode
        if (!media.tick(mode, connections.verified, route.connections) && mode == Mode.MUSIC) ended(mode)
        gate.post(500) { tick(gate) }
    }

    private fun activate(mode: Mode, size: FrameSize? = null): Boolean {
        val gate = ingress ?: return false
        val previous = activeMode
        if (previous != mode) {
            media.resetRemotePlayback(resetMirror = previous == Mode.MIRROR || mode == Mode.MIRROR)
            previous?.let(media::leavePlayback)
            if (mode != Mode.VIDEO) media.clearVideoPlayback()
        }
        if (!gate.open) return false
        route.activate()
        controller.active(mode, size)
        return gate.open && activeMode == mode
    }

    private fun present() {
        if (route.presentIfHidden(visibility.visible)) display.present(controller.settings.background)
    }

    fun keepMusicInBackground(sessionId: Long): Boolean {
        if (!running || activeMode != Mode.MUSIC || sessionId != route.sessionId) return false
        route.keepInBackground()
        display.backgroundMusic()
        return true
    }

    fun ended(mode: Mode?) {
        val gate = ingress ?: return
        val previous = activeMode
        controller.ended(mode)
        if (!gate.open) return
        if (controller.state != ReceiverState.Ready && controller.state !is ReceiverState.Connected) return
        route.ended(connections.verified)
        if (previous != null) metadata?.ended(previous)
        media.ended(previous, connections.verified)
        display.listening()
    }

    override fun mirrorStarted(size: FrameSize?) {
        playback.beginMirror()
        if (activate(Mode.MIRROR, size)) present()
    }
    override fun mirrorResized(size: FrameSize) { activate(Mode.MIRROR, size) }
    override fun mirrorStopped() = ended(Mode.MIRROR)
    override fun audioStarted(format: Int, samples: Int, screen: Boolean) {
        playback.configureAudio(format, samples, screen, newItem = !screen && activeMode != Mode.MUSIC)
        if (!screen && !activate(Mode.MUSIC)) return
        if (!screen) metadata?.music()
        playback.startAudio(screen)
        if (!screen) present()
    }
    override fun audioStopped() = playback.stopAudio()
    override fun videoStarted(location: String, position: Int) {
        playback.beginVideo()
        metadata?.video()
        if (!activate(Mode.VIDEO)) return
        present()
        if (!playback.playVideo(location, position)) ended(Mode.VIDEO)
    }

    fun close() {
        ingress?.close()
        ingress = null
        running = false
        route.leaveSender()
        metadata = null
        media.close()
        backend.close()
        controller.disabled()
    }
}
