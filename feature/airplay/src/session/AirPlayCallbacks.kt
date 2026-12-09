package tv.airplay.airplay.session

import tv.airplay.diagnostics.PlaybackTrace

import tv.airplay.airplay.data.AirPlayDevice
import tv.airplay.airplay.data.AirPlayPeer

import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import io.github.jqssun.airplay.bridge.RaopAudioEvents
import io.github.jqssun.airplay.bridge.RaopCallbackHandler
import io.github.jqssun.airplay.bridge.RaopPeerEvents
import io.github.jqssun.airplay.bridge.RaopVideoEvents
import tv.airplay.domain.Mode
import tv.airplay.domain.media.MirrorVideoOutput
import tv.airplay.domain.media.DirectVideoOutput
import tv.airplay.domain.media.MirrorFrames
import tv.airplay.domain.media.MusicPlaybackSession
import tv.airplay.protocol.DmapMetadata
import tv.airplay.receiver.ReceiverMetadataInput
import tv.airplay.receiver.ReceiverLinkInput
import tv.airplay.receiver.ReceiverStreamInput

internal class AirPlayCallbacks(peer: RaopPeerEvents, audio: RaopAudioEvents, video: RaopVideoEvents) :
    RaopCallbackHandler, RaopPeerEvents by peer, RaopAudioEvents by audio, RaopVideoEvents by video

internal class PeerCallbacks(
    private val gate: CallbackTrace,
    private val connections: ReceiverLinkInput,
    private val peer: AirPlayPeer,
    private val device: AirPlayDevice,
    private val mirroring: () -> Boolean,
    private val flushed: () -> Unit,
) : RaopPeerEvents {
    private val nativeLogs = AtomicLong()
    override fun onLog(message: String) {
        if (!PlaybackTrace.enabled) return
        val seen = nativeLogs.incrementAndGet()
        if (seen == 1L || seen % 256 == 0L) gate.received("native messages") { "count=$seen (contents omitted)" }
    }
    override fun onConnectionInit() {
        Log.d("AirPlayTV", "Receiver connection opened")
        gate.post("connection open") { connections.opened() }
    }
    override fun onConnectionDestroy() = gate.post("connection close") { connections.closed() }
    override fun onConnectionReset(reason: Int) = gate.post(
        when (reason) {
            0x5050 -> "socket verified"
            0x5051 -> "socket lost"
            0x5052 -> "flush"
            else -> "connection reset"
        }, { "reason=$reason" },
    ) {
        // Private events from connection-state.patch.
        when (reason) {
            0x5050 -> {
                Log.d("AirPlayTV", "Receiver socket verified")
                connections.verifiedSocket()
            }
            0x5051 -> connections.lostVerifiedSocket()
            0x5052 -> flushed()
        }
    }
    override fun onDisplayPin(pin: String) {
        val requested = SystemClock.elapsedRealtime()
        gate.post("pairing", { "pinPresent=${pin.isNotBlank()}" }) {
            Log.d("AirPlayTV", "Receiver PIN dispatched queuedMs=${SystemClock.elapsedRealtime() - requested}")
            connections.pairing(pin)
        }
    }
    override fun onSenderName(name: String) = gate.post("sender name", { "name=$name" }) { peer.name(name, 3) }
    override fun onSenderModel(model: String) = gate.post("sender model", { "model=$model" }) { peer.name(model, 1) }
    override fun onSenderAddress(address: String) = gate.post("sender address", { "addressPresent=${address.isNotBlank()}" }) { peer.select(address) }
    override fun onVerifiedDevice(message: String) = gate.post("verified sender") { device.verified(message) }
    override fun onDevicePaired(key: String) { if (gate.open) device.paired(key) }
    override fun canResumeDevice(key: String) = gate.open && device.allows(key)
    override fun onDacpPeer(address: String, id: String, token: String) =
        gate.post("DACP peer", { "addressPresent=${address.isNotBlank()} idPresent=${id.isNotBlank()} tokenPresent=${token.isNotBlank()}" }) {
            peer.remote(address, id, token)
        }
    override fun onDacpId(dacpId: String, activeRemote: String) = gate.post(
        "DACP ID", { "idPresent=${dacpId.isNotBlank()} tokenPresent=${activeRemote.isNotBlank()}" },
    ) {
        peer.unscopedRemote(dacpId, activeRemote, mirroring())
    }
}

internal class AudioCallbacks(
    private val gate: CallbackTrace,
    private val streams: ReceiverStreamInput,
    private val music: MusicPlaybackSession,
    private val volume: ReceiverVolume,
    private val metadata: ReceiverMetadataInput,
    private val output: DirectVideoOutput,
    private val mode: () -> Mode?,
) : RaopAudioEvents {
    override fun audioSetupReceived(codec: Int, samples: Int, screen: Boolean) =
        gate.received("audio setup") { "codec=$codec samples=$samples screen=$screen" }

    override fun audioSetupResult(observation: Long, outcome: String) {
        if (PlaybackTrace.enabled) gate.engine("audio setup", "cb=$observation announce=$outcome")
    }

    override fun audioBufferSample(screen: Boolean, summary: String) =
        gate.engine(if (screen) "screen buffer" else "music buffer", summary)

    override fun onAudioSourceApp(bundleId: String) = gate.post("audio source", { "bundle=$bundleId" }) {
        music.sourceChanged(SenderApplications.identify(bundleId))
    }
    override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) {
        val received = SystemClock.elapsedRealtime()
        gate.post("audio format accepted", { "codec=$ct samples=$spf screen=$usingScreen" }) {
            val entered = SystemClock.elapsedRealtime()
            Log.i("AirPlayTV", "Audio SETUP main elapsedMs=$entered queuedMs=${entered - received}")
            streams.audio(ct, spf, usingScreen, output.hasDirectVideo)
        }
    }
    override fun onAudioTeardown() = gate.post("audio teardown") { streams.stopAudio() }
    override fun onClientVolume(db: Float) = gate.post("sender volume", { "dB=$db" }) { volume.senderChanged(db) }
    private val volumeQueries = AtomicLong()
    override fun onClientVolumeQuery() = volume.queryDb().also { db ->
        if (PlaybackTrace.enabled) {
            val count = volumeQueries.incrementAndGet()
            if (count == 1L || count % 32 == 0L) gate.received("volume query") { "count=$count responseDb=$db" }
        }
    }
    override fun onMetadata(data: ByteArray) {
        val id = gate.received("metadata") { "bytes=${data.size}" }
        val tags = if (id != 0L) mutableListOf<String>() else null
        val inspect = tags?.let { list ->
            { tag: String, size: Int, valid: Boolean ->
                list += "$tag=$size${if (valid) "" else "(invalid)"}"
            }
        }
        val fields = DmapMetadata.parse(data, inspect)
        if (fields == null) {
            gate.dispatch("metadata", id, "dropped: packet exceeds parser limit")
            return
        }
        if (tags != null) {
            // Keep each line within the panel/log limit, including packets with many unknown fields.
            if (tags.isEmpty()) gate.engine("DMAP tags", "cb=$id no complete headers")
            tags.chunked(24).forEachIndexed { index, chunk ->
                gate.engine("DMAP tags", "cb=$id part=${index + 1} ${chunk.joinToString(" ")}")
            }
            fun field(name: String, value: String?) {
                gate.engine("DMAP $name", "cb=$id ${value ?: "<absent>"}")
            }
            field("title", fields.title)
            field("artist", fields.artist)
            field("album", fields.album)
            field("video title", fields.videoTitle)
        }
        gate.postReceived("metadata", id) {
            val film = fields.videoTitle
            if (film != null) {
                metadata.videoMetadata(film)
                if (mode() == Mode.VIDEO) output.setSenderTitle(film)
            } else {
                metadata.metadata(fields.title, fields.artist)
                if (mode() == Mode.VIDEO && fields.artist.isNullOrBlank()) fields.title?.let(output::offerFallbackTitle)
            }
        }
    }
    override fun onCoverArt(data: ByteArray) {
        val id = gate.received("artwork") { "bytes=${data.size}" }
        gate.postReceived("artwork", id) {
            when {
                data.size > 2_000_000 -> gate.dispatch("artwork", id, "dropped: exceeds artwork limit")
                mode() == Mode.MUSIC && data.isEmpty() && !music.musicPlaying ->
                    gate.dispatch("artwork", id, "dropped: empty artwork while music paused")
                else -> metadata.artwork(data)
            }
        }
    }
    override fun onProgress(start: Long, curr: Long, end: Long) =
        gate.post("progress", { "RTP ticks start=$start current=$curr end=$end" }) { music.progress(start, curr, end) }
}

internal class VideoCallbacks(
    private val gate: CallbackTrace,
    private val streams: ReceiverStreamInput,
    private val mirror: MirrorVideoOutput,
    private val output: DirectVideoOutput,
    private val sourceChanged: (String) -> Unit,
    private val stopped: () -> Unit,
) : RaopVideoEvents {
    @Volatile private var frames: MirrorFrames? = null

    private val frameCount = AtomicLong()
    private val frameBytes = AtomicLong()
    private val unboundFrames = AtomicLong()
    private val polls = AtomicLong()

    fun leaveMirror() = gate.whileOpen {
        frames = null
        mirror.stop()
    }

    override fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean) {
        // The RTP reader may wait for decoder capacity. A closing receiver never waits on that reader's gate.
        val sink = frames
        if (PlaybackTrace.enabled) {
            val count = frameCount.incrementAndGet()
            val bytes = frameBytes.addAndGet(data.size.toLong())
            if (sink == null) unboundFrames.incrementAndGet()
            if (count == 1L || count % 120 == 0L) gate.received("video frames") {
                "count=$count bytes=$bytes noInput=${unboundFrames.get()} lastBytes=${data.size} ntpNs=$ntpTimeNs h265=$isH265"
            }
        }
        sink?.frame(data, ntpTimeNs, isH265)
    }
    override fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float) = gate.whileOpen(
        "video size", { "source=${srcW}x$srcH output=${w}x$h" },
    ) { id ->
        val width = w.toInt()
        val height = h.toInt()
        if (width in 1..4096 && height in 1..4096) {
            mirror.size(width, height)
            gate.postReceived("video size", id) { streams.size(width, height) }
        } else gate.dispatch("video size", id, "dropped: unsupported dimensions")
    }
    override fun onMirrorRunning(running: Boolean) {
        val received = SystemClock.elapsedRealtime()
        gate.whileOpen("mirror", { "running=$running" }) { id ->
            Log.i("AirPlayTV", "Mirror transport running=$running elapsedMs=$received")
            frames = if (running) mirror.input(gate::open) else null
            if (!running) mirror.stop()
            gate.postReceived("mirror", id) { streams.mirror(running) }
        }
    }
    override fun onVideoSourceApp(bundleId: String) = gate.post("video source", { "bundle=$bundleId" }) { sourceChanged(bundleId) }
    override fun onVideoPlay(location: String, startPositionSeconds: Float) =
        gate.post("video play", { "locationPresent=${location.isNotBlank()} startSec=$startPositionSeconds" }) {
            streams.video(location, (startPositionSeconds * 1_000).toInt())
        }
    override fun onVideoScrub(positionSeconds: Float) = gate.post("video seek", { "positionSec=$positionSeconds" }) {
        Log.i("AirPlayTV", "Sender seek: ${positionSeconds.toInt()}s")
        output.seek((positionSeconds * 1_000).toInt())
    }
    override fun onVideoRate(rate: Float) = gate.post("video rate", { "rate=$rate" }) {
        Log.i("AirPlayTV", "Sender playback: ${if (rate > 0f) "play" else "pause"}")
        output.rate(rate > 0f)
    }
    override fun onVideoStop() = gate.post("video stop") {
        output.endVideo()
        stopped()
    }
    override fun onVideoSessionPoll() {
        if (!PlaybackTrace.enabled) return
        val count = polls.incrementAndGet()
        if (count == 1L || count % 32 == 0L) gate.received("video poll") { "count=$count" }
    }
}
