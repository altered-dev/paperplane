package tv.airplay.receiver

import tv.airplay.domain.FrameSize

/** Resolves overlapping native announcements before changing the active media route. */
internal class StreamHandoff(
    private val schedule: (Long, () -> Unit) -> Unit,
    private val output: Output,
    private val current: () -> Boolean = { true },
) : ReceiverStreamInput {
    interface Output {
        fun mirrorStarted(size: FrameSize?)
        fun mirrorResized(size: FrameSize)
        fun mirrorStopped()
        fun audioStarted(format: Int, samples: Int, screen: Boolean)
        fun audioStopped()
        fun videoStarted(location: String, position: Int)
    }

    private var audioRequest = 0L
    private var mirrorSize: FrameSize? = null
    private var mirroring = false

    override fun size(width: Int, height: Int) {
        if (!current()) return
        val size = FrameSize(width, height)
        mirrorSize = size
        if (mirroring) output.mirrorResized(size)
    }

    override fun mirror(running: Boolean) {
        if (!current()) return
        mirroring = running
        if (running) {
            ++audioRequest
            output.mirrorStarted(mirrorSize)
        } else {
            mirrorSize = null
            output.mirrorStopped()
        }
    }

    override fun audio(format: Int, samples: Int, screen: Boolean, directVideo: Boolean) {
        if (!current()) return
        val request = ++audioRequest
        if (!screen && directVideo) {
            // iOS can create and tear down a transient audio stream during direct video.
            schedule(500) {
                if (request == audioRequest) output.audioStarted(format, samples, screen)
            }
        } else output.audioStarted(format, samples, screen)
    }

    override fun stopAudio() {
        if (!current()) return
        ++audioRequest
        output.audioStopped()
    }

    override fun video(location: String, position: Int) {
        if (!current()) return
        ++audioRequest
        mirroring = false
        output.videoStarted(location, position)
    }
}
