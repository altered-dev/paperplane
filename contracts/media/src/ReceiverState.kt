package tv.airplay.domain

data class AdvertisedNames(val videoAndMirror: String, val audio: String)

data class Track(val title: String = "", val artist: String = "", val artwork: ByteArray? = null)
enum class MusicCommand { PLAY, PAUSE, TOGGLE, PREVIOUS, NEXT, REWIND, FAST_FORWARD }

const val SEEK_STEP_MS = 10_000
const val SEEK_BURST_WINDOW_MS = 340L

object MirrorProfile {
    const val WIDTH = 1920
    const val HEIGHT = 1080
    const val FPS = 30
    const val HEVC = false
}

data class FrameSize(val width: Int, val height: Int)

data class Playback(
    val position: Int = 0,
    val duration: Int = 0,
    val playing: Boolean = false,
    val ready: Boolean = false,
    val frameSize: FrameSize? = null,
    val buffering: Boolean = false,
    val seekable: Boolean = duration > 0,
    val live: Boolean = false,
    val title: String = "",
    val firstFrame: Boolean = ready,
    val positionKnown: Boolean = ready,
)

sealed interface ReceiverState {
    data object Disabled : ReceiverState
    data object Starting : ReceiverState
    data object Ready : ReceiverState
    data class Connected(val senderName: String = "") : ReceiverState
    data class Pairing(val code: String, val senderName: String = "") : ReceiverState
    data class Active(
        val mode: Mode,
        val track: Track = Track(),
        val frameSize: FrameSize? = null,
        val musicControls: Boolean = false,
        val senderName: String = ""
    ) : ReceiverState
    data class Error(val message: String, val listening: Boolean = false) : ReceiverState
}
