package tv.airplay.airplay.session

import tv.airplay.receiver.session.*

import tv.airplay.diagnostics.PlaybackTrace
import tv.airplay.diagnostics.traceDacp

import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.net.nsd.NsdManager
import android.os.Handler
import android.view.Surface
import tv.airplay.device.DeviceConnections
import tv.airplay.airplay.data.AirPlayDevice
import tv.airplay.airplay.data.AirPlayPeer
import tv.airplay.airplay.data.AirPlayWorker
import tv.airplay.airplay.data.ReceiverAudio
import tv.airplay.domain.*
import tv.airplay.protocol.AirPlayEngine
import tv.airplay.protocol.DacpController
import tv.airplay.protocol.SenderDiscovery
import tv.airplay.domain.media.*
import tv.airplay.receiver.*

/** Connects one AirPlay sender's streams and transport to the receiver's playback outputs. */
class AirPlaySession(
    private val context: Context,
    private val controller: ReceiverSessionStatus,
    private val main: Handler,
    private val worker: AirPlayWorker,
    private val engine: AirPlayEngine,
    private val output: DirectVideoOutput,
    private val mirror: MirrorVideoOutput,
    private val deviceConnections: DeviceConnections,
    private val surfacesForSession: ((SessionRoute) -> Boolean) -> SurfaceConnections,
    private val musicPlayback: MusicPlaybackFactory,
    private val videoPlayback: VideoPlaybackFactory,
    private val commandAvailability: PlaybackCommandAvailability,
) : ReceiverPlaybackSession {
    private lateinit var dispatcher: ReceiverCommandDispatcher
    private lateinit var binding: ReceiverBinding
    private lateinit var music: MusicPlaybackSession
    private lateinit var mirrorRemote: MirrorTransport
    private lateinit var video: VideoPlaybackSession
    private lateinit var audio: ReceiverAudio
    private lateinit var artwork: ReceiverArtwork
    private lateinit var dacp: DacpController
    private lateinit var volume: ReceiverVolume
    private lateinit var peer: AirPlayPeer
    private var device: AirPlayDevice? = null
    private var links: ReceiverLinkInput? = null
    private var lastMirrorGate: String? = null
    private lateinit var videoCallbacks: VideoCallbacks
    private val discovery = SenderDiscovery(context)
    private lateinit var surfaces: SurfaceConnections
    private var mirrorStartFrame = 0L
    private var videoSourceApp: SenderApplication? = null
    private var resumedMusic = false
    private var unsubscribe: (() -> Unit)? = null
    private var playbackChanged: () -> Unit = {}
    private val activeMode get() = (binding.state as? ReceiverState.Active)?.mode
    override fun open(binding: ReceiverBinding) {
        this.binding = binding
        surfaces = surfacesForSession { route ->
            route.id == binding.sessionId && route.mode == activeMode
        }
        // Android 11 permits one outstanding resolve per NSD client. A slow sender lookup
        // blocks DACP discovery on a shared client. Recheck concurrent resolves when dropping API 30.
        val playbackDiscovery = context.createConfigurationContext(Configuration()).getSystemService(NsdManager::class.java)
        dacp = DacpController(playbackDiscovery, if (PlaybackTrace.enabled) ::traceDacp else null) { available ->
            if (controller.running) {
                if (activeMode == Mode.MIRROR) {
                    mirrorRemote.reset()
                    binding.nextItem()
                }
                if (!available) volume.remoteUnavailable()
                music.remoteChanged(available)
                updateSession()
                if (available) {
                    artwork.request()
                    music.checkMusicStatus()
                } else artwork.reset()
            }
        }
        val manager = context.getSystemService(AudioManager::class.java)
        audio = ReceiverAudio(manager, main, worker, engine, output::allowPlaybackForFocus, controller::disconnect) {
            music.audioChanged()
            updateSession()
        }
        music = musicPlayback.create(binding, dacp, audio,
            { worker.post { engine.reprimeMusic() } }, { worker.post { engine.reportMusicBuffer() } }, ::updateSession)
        video = videoPlayback.create(main, binding, dacp, audio::requestFocus, ::reportVideoEnded,
            { binding.ended(Mode.VIDEO) }, ::updateSession)
        mirrorRemote = MirrorTransport(dacp, ::currentMirrorItem, {
            binding.nextItem()
            dacp.resetItemCapabilities()
            dacp.cancelSeek()
        }, android.os.SystemClock::elapsedRealtime, ::updateSession)
        val seek = ReceiverSeek(main, binding, commandAvailability, output, music, mirrorRemote, dacp)
        dispatcher = ReceiverCommandDispatcher(binding, commandAvailability, output, music, mirrorRemote, video, audio,
            seek, controller::disconnect)
        artwork = ReceiverArtwork(main, binding, dacp)
        volume = ReceiverVolume(manager, dacp) { gain ->
            output.setGain(gain)
            worker.post { engine.gain(gain) }
        }
        unsubscribe = controller.subscribe { state ->
            if ((state as? ReceiverState.Active)?.mode != Mode.VIDEO && output.hasDirectVideo) {
                output.endVideo()
                reportVideoEnded()
            }
            updateSession()
            if ((state as? ReceiverState.Active)?.mode == Mode.MUSIC) {
                artwork.request()
                music.checkMusicStatus()
            }
        }
    }

    private fun reportVideoEnded() = worker.post { engine.playback(Playback(duration = -1000)) }

    override fun setVideoWindowActive(active: Boolean) {
        output.setWindowActive(active)
        mirror.setWindowActive(active)
        worker.post { engine.setVideoWindowActive(active) }
        updateSession()
    }

    override fun forgetDevice(identity: String) {
        if (device?.forget(identity) == true) controller.disconnect()
    }

    internal fun callbacks(input: ReceiverInput): AirPlayCallbacks {
        val gate = CallbackTrace(input.dispatch)
        links = input.links
        val sender = AirPlayDevice(deviceConnections)
        device = sender
        peer = AirPlayPeer(discovery, dacp, input.metadata::sender, gate::open, input.senderChanged, input.senderName, sender)
        videoCallbacks = VideoCallbacks(gate, input.streams, mirror, output,
            sourceChanged = { if (activeMode == Mode.VIDEO) videoSourceApp = SenderApplications.identify(it) },
            stopped = { binding.ended(Mode.VIDEO) })
        return AirPlayCallbacks(
            PeerCallbacks(gate, input.links, peer, sender, { activeMode == Mode.MIRROR }, music::flushed),
            AudioCallbacks(gate, input.streams, music, volume, input.metadata, output) { activeMode },
            videoCallbacks,
        )
    }

    private fun currentMirrorItem(): MediaItem? {
        if (activeMode != Mode.MIRROR || !controller.running) return null
        val route = peer.remoteRoute ?: return null
        val gate = "socket=${links?.verified == true} resolved=${dacp.available} peer=${route.authenticated}" +
            " offer=${route.hasOffer} identity=${route.identityMatches} address=${route.addressMatches} allowed=${route.allowed}"
        if (lastMirrorGate != gate) {
            android.util.Log.i("AirPlayDACP", "Mirror gate $gate")
            lastMirrorGate = gate
        }
        if (!route.allowed) return null
        return MediaItem(SessionRoute(binding.sessionId, Mode.MIRROR), binding.itemId)
    }

    override fun listenForPlaybackChanges(onChange: () -> Unit) {
        playbackChanged = onChange
    }

    override fun musicSnapshot(base: SessionSnapshot, track: Track) =
        music.snapshot(base.copy(senderApp = music.senderApp), track)

    override fun videoSnapshot(base: SessionSnapshot) =
        video.snapshot(base.copy(senderApp = videoSourceApp?.displayName))

    override fun directVideoState(): DirectVideoState? {
        if (video.videoResult != null) return null
        val playback = output.playback()
        return DirectVideoState(playback, video.capabilities(playback), output.wantsPlayback)
    }

    override fun mirrorState() =
        MirrorOutputState(mirrorRemote.snapshot(), mirror.frameSize, mirror.frameCount == mirrorStartFrame)

    override fun musicPosition() = music.musicPosition()
    override val musicPlaying get() = music.musicPlaying
    override fun supportsRemoteCommand(command: MusicCommand) = dacp.supports(command)

    override fun execute(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit) =
        dispatcher.execute(item, command, completed)

    override fun connectSurface(route: SessionRoute, surface: Surface) = surfaces.connectSurface(route, surface)

    override fun trackChanged(track: Track) {
        music.trackChanged(track)
    }

    override fun reset() {
        device?.end()
        mirrorRemote.reset()
        discovery.cancel()
        video.clear()
        audio.reset()
        music.clearSender()
        videoSourceApp = null
        music.reset()
        artwork.reset()
        volume.end()
        dacp.reset()
        output.endVideo()
        audio.abandonFocus()
    }

    override fun resetRemotePlayback(resetMirror: Boolean) {
        if (resetMirror) {
            lastMirrorGate = null
            mirrorRemote.reset()
        }
        dacp.resetItemCapabilities()
        dacp.cancelSeek()
    }

    override fun leavePlayback(mode: Mode) {
        when (mode) {
            Mode.VIDEO -> output.endVideo()
            Mode.MIRROR -> {
                videoCallbacks.leaveMirror()
                if (audio.mirrorAudio) audio.reset() else audio.endStandby()
            }
            Mode.MUSIC -> if (!audio.mirrorAudio) {
                audio.reset()
            }
        }
    }

    override fun clearVideoPlayback() = video.clear()

    override fun ended(previous: Mode?, retainPeer: Boolean) {
        if (previous == Mode.MIRROR) mirrorRemote.reset()
        when (previous) {
            Mode.MUSIC -> { music.clearSender(); music.reset() }
            Mode.VIDEO -> { video.clear(); videoSourceApp = null }
            else -> Unit
        }
        audio.reset()
        dacp.resetItemCapabilities()
        dacp.cancelSeek()
        if (!retainPeer) peer.forget()
        artwork.reset()
        volume.end()
        audio.abandonFocus()
        updateSession()
    }

    override fun senderChanged(replacing: Boolean) {
        music.clearSender()
        videoSourceApp = null
        if (replacing) {
            output.endVideo()
            mirror.stop()
            audio.reset()
        }
    }

    override fun peerLost(active: Boolean) {
        discovery.cancel()
        if (!active) {
            music.clearSender()
            videoSourceApp = null
            artwork.reset()
            peer.forget()
        }
    }

    override fun transportLost(mode: Mode) {
        mirror.stop()
        if (mode == Mode.MUSIC) worker.post { engine.stopAudio() } else audio.reset()
        if (mode == Mode.MUSIC) music.musicStreamStopped()
    }

    override fun tick(mode: Mode?, verified: Boolean, connections: Int): Boolean {
        volume.poll()
        if (mode == Mode.MIRROR) {
            if (!controller.visible) audio.endStandby()
            audio.sampleMirrorPlayback()
            dacp.refreshDiscovery()
            mirrorRemote.tick()
        }
        updateSession()
        if (mode == Mode.MUSIC) return music.tick(verified, connections)
        if (mode == Mode.VIDEO && video.videoResult == null) {
            val playback = output.playback()
            output.knownVideoTitle.takeIf(String::isNotEmpty)?.let { binding.metadata?.videoMetadata(it) }
            worker.post { engine.playback(playback) }
        }
        return true
    }

    private fun updateSession() = playbackChanged()

    override fun beginMirror() {
        if (activeMode != Mode.MIRROR) binding.nextItem()
        music.reset()
        artwork.reset()
        volume.begin()
        mirrorStartFrame = mirror.frameCount
    }

    override fun configureAudio(format: Int, samples: Int, screen: Boolean, newItem: Boolean) {
        volume.begin()
        audio.configure(format, samples, screen)
        if (!screen) resumedMusic = music.streamStarting(newItem)
    }

    override fun startAudio(screen: Boolean) {
        if (!screen) {
            binding.musicControls(dacp.available)
            music.checkMusicStatus(force = resumedMusic)
            updateSession()
        }
        audio.start()
    }

    override fun stopAudio() {
        audio.teardown(activeMode == Mode.MIRROR && controller.visible)
        music.musicStreamStopped()
    }

    override fun beginVideo() {
        videoSourceApp = null
        music.reset()
        dacp.cancelSeek()
        volume.begin()
        artwork.reset()
    }

    override fun playVideo(location: String, position: Int): Boolean {
        if (!audio.requestFocus()) return false
        video.play(location, position)
        return true
    }

    override fun close() {
        device?.end()
        mirrorRemote.reset()
        unsubscribe?.invoke()
        main.removeCallbacksAndMessages(null)
        discovery.cancel()
        video.clear()
        audio.reset()
        artwork.reset()
        music.reset()
        volume.end()
        dacp.close()
        surfaces.close()
        audio.abandonFocus()
        output.endVideo()
    }
}
