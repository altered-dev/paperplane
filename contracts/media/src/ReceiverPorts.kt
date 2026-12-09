package tv.airplay.receiver

import tv.airplay.domain.AdvertisedNames
import tv.airplay.domain.FrameSize
import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Track

interface ReceiverMetadataInput {
    val senderGeneration: Long
    fun sender(id: String?)
    fun metadata(title: String?, artist: String?)
    fun videoMetadata(title: String)
    fun artwork(bytes: ByteArray, confirmedFor: String? = null, confirmedArtist: String? = null)
    fun confirmSong(title: String, artist: String)
}

/** Native callbacks are bound to this single listening attempt. */
interface ReceiverDispatch {
    val open: Boolean
    fun post(delay: Long = 0, action: () -> Unit) = postChecked(delay, {}, action)
    fun postChecked(delay: Long = 0, onClosed: (queued: Boolean) -> Unit, action: () -> Unit)
    fun whileOpen(action: () -> Unit)
}

interface ReceiverLinkInput {
    val verified: Boolean
    fun opened()
    fun closed()
    fun verifiedSocket()
    fun lostVerifiedSocket()
    fun pairing(pin: String): Boolean
}

interface ReceiverStreamInput {
    fun size(width: Int, height: Int)
    fun mirror(running: Boolean)
    fun audio(format: Int, samples: Int, screen: Boolean, directVideo: Boolean)
    fun stopAudio()
    fun video(location: String, position: Int)
}

class ReceiverInput(
    val dispatch: ReceiverDispatch,
    val links: ReceiverLinkInput,
    val streams: ReceiverStreamInput,
    val metadata: ReceiverMetadataInput,
    val advertised: (AdvertisedNames) -> Unit,
    val started: (String?) -> Unit,
    val senderChanged: (Boolean) -> Unit,
    val senderName: (String) -> Unit,
)

/** Operations on session-scoped outputs. Implementations own their actual resource teardown. */
interface ReceiverMedia {
    fun open(binding: ReceiverBinding)
    fun trackChanged(track: Track)
    fun reset()
    fun resetRemotePlayback(resetMirror: Boolean)
    fun leavePlayback(mode: Mode)
    fun clearVideoPlayback()
    fun ended(previous: Mode?, retainPeer: Boolean)
    fun senderChanged(replacing: Boolean)
    fun peerLost(active: Boolean)
    fun transportLost(mode: Mode)
    fun tick(mode: Mode?, verified: Boolean, connections: Int): Boolean
    fun close()
}

interface ReceiverPlayback {
    fun beginMirror()
    fun configureAudio(format: Int, samples: Int, screen: Boolean, newItem: Boolean)
    fun startAudio(screen: Boolean)
    fun stopAudio()
    fun beginVideo()
    fun playVideo(location: String, position: Int): Boolean
}

interface ReceiverIdentity {
    val state: ReceiverState
    val sessionId: Long
    val itemId: Long
}

interface ReceiverBinding : ReceiverIdentity {
    val metadata: ReceiverMetadataInput?
    fun nextItem(): Long
    fun musicControls(available: Boolean)
    fun ended(mode: Mode)
}

interface ReceiverSessionStatus : ReceiverIdentity {
    val visible: Boolean
    val running: Boolean
    val advertisedNames: AdvertisedNames?
    fun subscribe(observer: (ReceiverState) -> Unit): () -> Unit
    fun disconnect()
}
