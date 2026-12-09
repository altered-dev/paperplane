package tv.airplay.airplay.session

import android.media.session.PlaybackState
import android.os.Handler
import tv.airplay.domain.*
import tv.airplay.domain.media.MusicSeekResult
import tv.airplay.domain.media.PlaybackCommandAvailability
import tv.airplay.domain.media.MusicPlaybackSession
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.TransportAction
import tv.airplay.receiver.ReceiverIdentity
import tv.airplay.domain.media.DirectVideoOutput
import tv.airplay.protocol.DacpController

internal class ReceiverSeek(
    private val main: Handler,
    private val controller: ReceiverIdentity,
    private val transport: PlaybackCommandAvailability,
    private val output: DirectVideoOutput,
    private val music: MusicPlaybackSession,
    private val mirror: MirrorTransport,
    private val dacp: DacpController,
) {
    private data class SeekScope(val session: Long, val item: Long, val mode: Mode)
    private val seekBurst = SeekBurst<SeekScope, Feedback>(
        reschedule = { dispatch ->
            main.removeCallbacks(dispatch)
            main.postDelayed(dispatch, SEEK_BURST_WINDOW_MS)
        },
        commit = ::commitSeekSteps,
    )
    fun stepTransport(forward: Boolean, feedback: ((Feedback?) -> Unit)? = null) {
        val active = controller.state as? ReceiverState.Active
        if (active == null || !canStep(forward)) {
            feedback?.invoke(null)
        } else {
            seekBurst.add(SeekScope(controller.sessionId, controller.itemId, active.mode), forward, feedback)
        }
    }

    private fun canStep(forward: Boolean) =
        transport.supports(if (forward) PlaybackState.ACTION_FAST_FORWARD else PlaybackState.ACTION_REWIND)

    private fun commitSeekSteps(scope: SeekScope, steps: Int, feedback: (Feedback?) -> Unit) {
        val active = controller.state as? ReceiverState.Active
        val forward = steps > 0
        if (active == null || !matchesSeekScope(scope) || !canStep(forward)) {
            return feedback(null)
        }
        val action = seekAction(forward)
        if (active.mode == Mode.MIRROR) {
            return mirror.step(MediaItem(SessionRoute(scope.session, scope.mode), scope.item), steps, feedback)
        }
        if (active.mode == Mode.VIDEO) {
            return feedback(output.seekBy(steps.toLong() * SEEK_STEP_MS)?.let { Feedback(action, it) })
        }
        val position = music.musicPosition()
        val trackStep = if (forward) position.trackStepForward else position.trackStepBackward
        if (trackStep) {
            val command = if (forward) MusicCommand.NEXT else MusicCommand.PREVIOUS
            return sendTrackSteps(scope, command, kotlin.math.abs(steps)) { accepted ->
                feedback(Feedback(action).takeIf { accepted })
            }
        }
        music.step(steps) { result ->
            feedback(when (result) {
                MusicSeekResult.Acknowledged -> Feedback(action)
                MusicSeekResult.Failed -> null
                is MusicSeekResult.Confirmed -> Feedback(action, result.deltaMs)
            })
        }
    }

    private fun matchesSeekScope(scope: SeekScope): Boolean = controller.sessionId == scope.session && controller.itemId == scope.item &&
        (controller.state as? ReceiverState.Active)?.mode == scope.mode

    private fun sendTrackSteps(scope: SeekScope, command: MusicCommand, remaining: Int, completed: (Boolean) -> Unit) {
        if (!matchesSeekScope(scope)) return completed(false)
        dacp.submit(command) { accepted ->
            if (!accepted || remaining == 1) completed(accepted)
            else sendTrackSteps(scope, command, remaining - 1, completed)
        }
    }

}
