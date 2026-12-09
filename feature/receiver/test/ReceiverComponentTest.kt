import kotlin.test.Test
import tv.airplay.domain.*
import tv.airplay.receiver.*

class ReceiverComponentTest {
    private class Fixture : ReceiverBackend<ReceiverInput>, ReceiverMedia, ReceiverPlayback, ReceiverDisplay {
        var now = 10L
        private var nextId = 40L
        var startRequests = 0
        var overlayGranted = true
        val events = mutableListOf<String>()
        val inputs = mutableListOf<ReceiverInput>()
        private val queued = mutableListOf<Pair<Long, () -> Unit>>()
        val component = ReceiverComponent(object : SettingsStore {
            private var stored = Settings(background = false)
            override fun load() = stored
            override fun save(settings: Settings) { stored = settings }
        }, { now }, { ++nextId }, { startRequests++ }, { overlayGranted })

        lateinit var currentBinding: ReceiverBinding
        fun bind() = component.bind(this, this, this, this) { delay, action -> queued.add(now + delay to action) }
        override fun open(binding: ReceiverBinding) {
            currentBinding = binding
            events.add("open")
        }
        fun advance(ms: Long) {
            now += ms
            while (true) {
                val index = queued.indexOfFirst { it.first <= now }
                if (index < 0) return
                queued.removeAt(index).second()
            }
        }

        override fun start(settings: Settings, input: ReceiverInput) {
            inputs.add(input)
            events.add("listen")
        }
        override fun stop() { events.add("stop") }
        override fun close() { events.add("close") }
        override fun reset() { events.add("reset") }
        override fun trackChanged(track: Track) { events.add("track") }
        override fun resetRemotePlayback(resetMirror: Boolean) { events.add("remote reset mirror=$resetMirror") }
        override fun leavePlayback(mode: Mode) { events.add("leave $mode") }
        override fun clearVideoPlayback() { events.add("clear video") }
        override fun ended(previous: Mode?, retainPeer: Boolean) { events.add("ended $previous $retainPeer") }
        override fun senderChanged(replacing: Boolean) { events.add("sender $replacing") }
        override fun peerLost(active: Boolean) { events.add("lost $active") }
        override fun transportLost(mode: Mode) { events.add("transport $mode") }
        override fun tick(mode: Mode?, verified: Boolean, connections: Int) = true
        override fun beginMirror() { events.add("mirror") }
        override fun configureAudio(format: Int, samples: Int, screen: Boolean, newItem: Boolean) {
            if (newItem) currentBinding.nextItem()
            events.add("audio format")
        }
        override fun startAudio(screen: Boolean) { events.add("audio start") }
        override fun stopAudio() { events.add("audio stop") }
        override fun beginVideo() { events.add("video begin") }
        override fun playVideo(location: String, position: Int): Boolean {
            currentBinding.nextItem()
            events.add("video $position")
            return true
        }
        override fun listening() { events.add("ready notice") }
        override fun present(background: Boolean) { events.add("present") }
        override fun backgroundMusic() { events.add("background") }
        override fun failed(message: String) { events.add("failed") }
    }

    @Test fun serviceBindingSelectsRoutesRetainsMusicAndReleasesPortsOnce() {
        val f = Fixture()
        val receiver = f.component
        receiver.start()
        check(f.startRequests == 1)
        val binding = f.bind()
        binding.ensureStarted()
        binding.ensureStarted()
        val feed = f.inputs.single()
        feed.started(null)
        f.advance(0)
        check(receiver.state == ReceiverState.Ready)
        receiver.screenStarted()
        feed.links.verifiedSocket()
        feed.streams.audio(1, 352, false, false)
        val first = receiver.sessionId
        val track = receiver.itemId
        check((receiver.state as ReceiverState.Active).mode == Mode.MUSIC && first != 0L)
        check(receiver.keepMusicInBackground(first))
        receiver.screenStopped(false)
        check(receiver.running)
        feed.streams.video("movie", 270)
        check(receiver.sessionId == first && receiver.itemId > track)
        check(!receiver.keepMusicInBackground(first))
        check("leave MUSIC" in f.events && f.events.indexOf("leave MUSIC") < f.events.indexOf("video 270"))
        binding.ended(Mode.VIDEO)
        check(receiver.sessionId == first && "ended VIDEO true" in f.events)
        feed.streams.audio(1, 352, false, false)
        binding.ended(Mode.MUSIC)
        check(receiver.running)
        binding.close()
        binding.close()
        check(receiver.state == ReceiverState.Disabled && receiver.sessionId == 0L)
        check(f.events.count { it == "close" } == 2) // One release per media and engine port.
    }

    @Test fun idleShutdownRequiresBackgroundWithoutOverlayPermissionOrBrowserConnections() {
        val f = Fixture()
        val receiver = f.component
        f.overlayGranted = false
        receiver.screenStarted()
        check(!receiver.shouldStopWhenIdle { false })
        receiver.screenStopped(true)
        check(!receiver.shouldStopWhenIdle { false })
        receiver.screenStarted()
        receiver.screenStopped(false)
        check(!receiver.shouldStopWhenIdle { true })
        check(receiver.shouldStopWhenIdle { false })
        f.overlayGranted = true
        check(!receiver.shouldStopWhenIdle { false })
    }

    @Test fun idleShutdownWaitsForPairingAndVerifiedAirPlaySessionToEnd() {
        val f = Fixture()
        val receiver = f.component
        f.overlayGranted = false
        val binding = f.bind()
        binding.ensureStarted()
        val feed = f.inputs.single()
        feed.started(null)
        f.advance(0)
        receiver.screenStarted()
        check(feed.links.pairing("1234"))
        receiver.screenStopped(false)
        check(!receiver.shouldStopWhenIdle { false })
        feed.links.verifiedSocket()
        check(!receiver.shouldStopWhenIdle { false })
        receiver.screenStarted()
        feed.streams.mirror(true)
        val session = receiver.sessionId
        f.overlayGranted = true
        receiver.screenStopped(false)
        check(receiver.state is ReceiverState.Active && receiver.sessionId == session && f.inputs.size == 1)
        check(!receiver.videoWindowActive)
        f.overlayGranted = false
        check(!receiver.shouldStopWhenIdle { false })
        feed.streams.mirror(false)
        feed.links.lostVerifiedSocket()
        check(!receiver.shouldStopWhenIdle { false })
        f.advance(4_000)
        check(receiver.shouldStopWhenIdle { false })
        binding.close()
    }

    @Test fun restartAndCloseRejectOldNativeCallbacksEvenWhenInvokedDirectly() {
        val f = Fixture()
        val binding = f.bind()
        binding.ensureStarted()
        val old = f.inputs.single()
        old.started(null)
        old.links.pairing("1234")
        old.streams.audio(1, 352, false, true)
        f.component.disconnect()
        val next = f.inputs.last()
        next.started(null)
        f.advance(0)
        fun deliverStale(input: ReceiverInput) {
            input.streams.audio(2, 352, false, false)
            input.streams.video("old", 100)
            input.links.verifiedSocket()
            input.links.pairing("9999")
            input.senderChanged(true)
            input.senderName("stale")
            input.metadata.metadata("stale", "")
            input.advertised(AdvertisedNames("stale", "stale"))
            input.started("stale")
        }
        val before = f.events.toList()
        deliverStale(old)
        f.advance(90_000)
        check(f.events == before && f.component.state == ReceiverState.Ready && f.component.advertisedNames == null)
        binding.close()
        val closed = f.events.toList()
        deliverStale(next)
        f.advance(90_000)
        check(f.events == closed && f.component.state == ReceiverState.Disabled)
    }

    @Test fun startingObserverMayCloseOrReplaceTheBinding() {
        val f = Fixture()
        val first = f.bind()
        val unsubscribe = f.component.subscribe { if (it == ReceiverState.Starting) first.close() }
        first.ensureStarted()
        check(f.inputs.isEmpty() && f.component.state == ReceiverState.Disabled)
        unsubscribe()
        val second = f.bind()
        second.ensureStarted()
        val third = f.bind()
        third.ensureStarted()
        second.close()
        f.inputs.last().started(null)
        f.advance(0)
        check(f.component.state == ReceiverState.Ready)
        third.close()
    }

    @Test fun disabledObserverStartsPreparedReplacementWithoutOldTeardownStoppingIt() {
        val f = Fixture()
        val old = f.bind()
        old.ensureStarted()
        f.inputs.single().started(null)
        f.advance(0)
        val unsubscribe = f.component.subscribe {
            if (it == ReceiverState.Disabled) f.component.start()
        }
        val next = f.bind()
        check(f.inputs.size == 2 && f.component.state == ReceiverState.Starting)
        old.close()
        next.ensureStarted()
        check(f.inputs.size == 2 && f.inputs.last().dispatch.open)
        unsubscribe()
        next.close()
    }
}
