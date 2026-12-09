package tv.airplay.airplay.data

/** Main-thread owner of the grace period. Native pause, resume and close share the receiver's FIFO worker. */
internal class MirrorAudioStandby(
    private val enqueue: (() -> Unit) -> Unit,
    private val schedule: (Long, () -> Unit) -> (() -> Unit),
    private val pauseOutput: () -> Boolean,
    private val closeOutput: () -> Unit,
    private val releaseFocus: () -> Unit,
) {
    private var revision = 0L
    private var cancelExpiry: (() -> Unit)? = null
    val retained get() = cancelExpiry != null

    fun teardown(mirrorStream: Boolean, mirrorVisible: Boolean, hasFocus: Boolean) {
        val mirror = mirrorStream || retained
        if (!mirror || !mirrorVisible || !hasFocus) {
            hardClose()
            if (mirror) releaseFocus()
            return
        }
        if (retained) return
        val attempt = ++revision
        cancelExpiry = schedule(30_000) {
            if (revision == attempt) {
                hardClose()
                releaseFocus()
            }
        }
        enqueue {
            if (!pauseOutput()) {
                closeOutput()
                schedule(0) {
                    if (revision == attempt) {
                        resume()
                        releaseFocus()
                    }
                }
            }
        }
    }

    fun resume() {
        ++revision
        cancelExpiry?.invoke()
        cancelExpiry = null
    }

    fun hardClose() {
        resume()
        enqueue(closeOutput)
    }
}
