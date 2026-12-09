package tv.airplay.video.data.session

import tv.airplay.receiver.session.*

import tv.airplay.domain.media.*

import android.os.Handler
import android.content.Context
import android.widget.Toast
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.Playback
import tv.airplay.video.domain.playback.videoTimeline
import tv.airplay.video.domain.playback.videoCapabilities
import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.video.data.output.VideoOutput
import tv.airplay.receiver.ReceiverBinding

fun videoPlayback(context: Context, output: VideoOutput): VideoPlaybackFactory =
    VideoPlaybackFactory { main, binding, remote, focus, reportEnded, ended, update ->
        ReceiverVideo(context, main, binding, output, remote, focus, reportEnded, ended, update)
    }

private class ReceiverVideo(
    private val context: Context,
    private val main: Handler,
    private val controller: ReceiverBinding,
    private val output: VideoOutput,
    private val dacp: SenderPlaybackControl,
    private val requestFocus: () -> Boolean,
    private val reportEnded: () -> Unit,
    private val ended: () -> Unit,
    private val updateSession: () -> Unit,
) : VideoPlaybackSession {
    override fun capabilities(playback: Playback) = playback.videoCapabilities()
    override var videoResult: VideoResult? = null
        private set
    private var videoLocation: String? = null
    private var videoPosition = 0
    private var videoFinish: Runnable? = null

    private var lastVideo = Playback()

    override fun snapshot(base: SessionSnapshot): SessionSnapshot {
        val current = output.playback().videoTimeline(lastVideo)
        lastVideo = current
        return base.copy(
            title = current.title,
            size = current.frameSize,
            playing = current.playing,
            loading = !current.firstFrame && videoResult == null,
            buffering = current.buffering && current.firstFrame,
            live = current.live,
            videoResult = videoResult,
            commands = if (videoResult == null) base.commands else Commands(),
            timeline = if (videoResult == null) Timeline(
                current.position.takeIf { current.positionKnown && !current.live },
                current.duration.takeIf { it > 0 && !current.live },
                current.videoCapabilities().exactSeek,
            ) else Timeline(null, null, false),
        )
    }

    override fun switchEpisode(next: Boolean, completed: (Boolean) -> Unit) {
        if ((controller.state as? ReceiverState.Active)?.mode != Mode.VIDEO || !dacp.available) return completed(false)
        val session = controller.sessionId
        val item = controller.itemId
        dacp.submit(if (next) MusicCommand.NEXT else MusicCommand.PREVIOUS) { accepted ->
            if (session != controller.sessionId || item != controller.itemId ||
                (controller.state as? ReceiverState.Active)?.mode != Mode.VIDEO) return@submit completed(false)
            completed(accepted)
            updateSession()
            if (!accepted && (controller.state as? ReceiverState.Active)?.mode == Mode.VIDEO)
                Toast.makeText(context, "Выберите серию на iPhone", Toast.LENGTH_SHORT).show()
        }
    }

    override fun clear() {
        lastVideo = Playback()
        videoFinish?.let(main::removeCallbacks)
        videoFinish = null
        videoLocation = null
        videoResult = null
    }

    override fun retry(replay: Boolean) {
        val location = videoLocation ?: return
        if (videoResult == null || !requestFocus()) return
        play(location, if (replay) 0 else videoPosition)
    }

    override fun play(location: String, position: Int) {
        clear()
        videoLocation = location
        videoPosition = position
        dacp.resetItemCapabilities()
        val item = controller.nextItem()
        val session = controller.sessionId
        output.play(location, position) result@{ error ->
            if (session != controller.sessionId || item != controller.itemId || (controller.state as? ReceiverState.Active)?.mode != Mode.VIDEO) return@result
            videoPosition = output.playback().position.takeIf { it > 0 } ?: position
            output.endVideo()
            reportEnded()
            videoResult = if (error == null) VideoResult.Finished else VideoResult.Failed(error)
            updateSession()
            if (error == null) {
                videoFinish = Runnable {
                    if (session == controller.sessionId && item == controller.itemId && videoResult == VideoResult.Finished) ended()
                }.also { main.postDelayed(it, 5_000) }
            }
        }
    }

}
