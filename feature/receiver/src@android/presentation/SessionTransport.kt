package tv.airplay.receiver.presentation

import tv.airplay.receiver.session.SessionCommand

import tv.airplay.diagnostics.PlaybackTrace

import android.media.AudioAttributes
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.session.PlaybackState.*
import android.content.Intent
import android.view.KeyEvent
import android.os.SystemClock
import android.util.Log
import tv.airplay.domain.*
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.MirrorPlayback
import tv.airplay.domain.media.MusicPosition
import tv.airplay.domain.media.VideoCapabilities
import kotlin.math.abs

/** The session advertises and dispatches from the same action mask on the service's main thread. */
internal class SessionTransport(
    private val session: MediaSession,
    private val dispatch: (SessionCommand) -> Unit,
) : MediaSession.Callback() {
    private val metadata = SessionMetadata(session)
    private var mode: Mode? = null
    private var last: PlaybackState? = null

    fun update(active: ReceiverState.Active?, video: Playback?, videoCapabilities: VideoCapabilities?, music: MusicPosition?, playing: Boolean,
               remote: (MusicCommand) -> Boolean, mirror: MirrorPlayback?) {
        metadata.update(active, video, music, mirror?.timeline?.durationMs)
        if (active == null) {
            PlaybackTrace.changed("session.actions") { "inactive" }
            if (session.isActive) {
                session.isActive = false
                session.setPlaybackState(null)
            }
            mode = null
            last = null
            return
        }
        var actions = ACTION_STOP
        if (mode != active.mode) {
            val content = when (active.mode) {
                Mode.VIDEO -> AudioAttributes.CONTENT_TYPE_MOVIE
                Mode.MUSIC -> AudioAttributes.CONTENT_TYPE_MUSIC
                Mode.MIRROR -> AudioAttributes.CONTENT_TYPE_UNKNOWN
            }
            session.setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(content).build())
        }
        val transport = ACTION_PLAY or ACTION_PAUSE or ACTION_PLAY_PAUSE
        val scan = ACTION_REWIND or ACTION_FAST_FORWARD
        var position = PLAYBACK_POSITION_UNKNOWN
        val state = when (active.mode) {
            Mode.MIRROR -> {
                val controls = requireNotNull(mirror)
                if (controls.commands.play) actions = actions or ACTION_PLAY
                if (controls.commands.pause) actions = actions or ACTION_PAUSE
                if (controls.commands.playPause) actions = actions or ACTION_PLAY_PAUSE
                if (controls.commands.previous) actions = actions or ACTION_SKIP_TO_PREVIOUS
                if (controls.commands.next) actions = actions or ACTION_SKIP_TO_NEXT
                if (controls.commands.rewind) actions = actions or ACTION_REWIND
                if (controls.commands.forward) actions = actions or ACTION_FAST_FORWARD
                if (controls.commands.seek) actions = actions or ACTION_SEEK_TO
                position = controls.timeline.positionMs?.toLong() ?: PLAYBACK_POSITION_UNKNOWN
                when (controls.playback) {
                    SenderPlayback.PLAYING -> STATE_PLAYING
                    SenderPlayback.PAUSED -> STATE_PAUSED
                    SenderPlayback.STOPPED -> STATE_STOPPED
                    null -> STATE_NONE
                }
            }
            Mode.MUSIC -> {
                val toggle = remote(MusicCommand.TOGGLE)
                if (toggle || remote(MusicCommand.PLAY)) actions = actions or ACTION_PLAY
                if (toggle || remote(MusicCommand.PAUSE)) actions = actions or ACTION_PAUSE
                if (toggle ||
                    remote(MusicCommand.PLAY) && remote(MusicCommand.PAUSE)) actions = actions or ACTION_PLAY_PAUSE
                val previous = remote(MusicCommand.PREVIOUS)
                val next = remote(MusicCommand.NEXT)
                val backStep = previous && music?.trackStepBackward == true
                val forwardStep = next && music?.trackStepForward == true
                val unknownTime = music == null || music.duration <= 0
                if (previous && !backStep) actions = actions or ACTION_SKIP_TO_PREVIOUS
                if (next && !forwardStep) actions = actions or ACTION_SKIP_TO_NEXT
                if (backStep || music?.seekable == true || unknownTime && remote(MusicCommand.REWIND))
                    actions = actions or ACTION_REWIND
                if (forwardStep || music?.seekable == true || unknownTime && remote(MusicCommand.FAST_FORWARD))
                    actions = actions or ACTION_FAST_FORWARD
                if (music?.seekable == true && !music.relative) actions = actions or ACTION_SEEK_TO
                if (music?.positionKnown == true) position = music.position.toLong()
                if (playing) STATE_PLAYING else STATE_PAUSED
            }
            Mode.VIDEO -> {
                val playback = requireNotNull(video)
                val capabilities = requireNotNull(videoCapabilities)
                if (!playback.live) {
                    if (remote(MusicCommand.PREVIOUS)) actions = actions or ACTION_SKIP_TO_PREVIOUS
                    if (remote(MusicCommand.NEXT)) actions = actions or ACTION_SKIP_TO_NEXT
                }
                if (capabilities.scan) actions = actions or scan
                if (capabilities.exactSeek) actions = actions or ACTION_SEEK_TO
                if (capabilities.playPause) actions = actions or transport
                if (playback.positionKnown && !playback.live) position = playback.position.toLong()
                when {
                    playback.buffering || !playback.ready -> STATE_BUFFERING
                    playback.playing -> STATE_PLAYING
                    else -> STATE_PAUSED
                }
            }
        }
        val speed = if (state == STATE_PLAYING) 1f else 0f
        val now = SystemClock.elapsedRealtime()
        val previous = last
        val drift = previous?.let {
            if (position == PLAYBACK_POSITION_UNKNOWN || it.position == PLAYBACK_POSITION_UNKNOWN) position != it.position
            else abs(position - it.position - ((now - it.lastPositionUpdateTime) * it.playbackSpeed).toLong()) > 750
        }
        if (mode != active.mode || previous?.state != state || previous.actions != actions || drift == true) {
            last = PlaybackState.Builder().setActions(actions).setState(state, position, speed, now).build()
            session.setPlaybackState(last)
        }
        mode = active.mode
        PlaybackTrace.changed("session.actions") {
            val available = if (active.mode == Mode.MUSIC) MusicCommand.entries.filter(remote) else null
            "mode=${active.mode} state=$state publishedMask=${last?.actions} play=${supports(ACTION_PLAY)} pause=${supports(ACTION_PAUSE)} " +
                "stop=${supports(ACTION_STOP)} commands=${commands()} senderCandidates=$available trackStepBack=${music?.trackStepBackward} trackStepForward=${music?.trackStepForward}"
        }
        if (!session.isActive) session.isActive = true
    }

    fun commands() = Commands(
        playPause = supports(ACTION_PLAY_PAUSE),
        previous = supports(ACTION_SKIP_TO_PREVIOUS),
        next = supports(ACTION_SKIP_TO_NEXT),
        rewind = supports(ACTION_REWIND),
        forward = supports(ACTION_FAST_FORWARD),
        seek = supports(ACTION_SEEK_TO),
        play = supports(ACTION_PLAY),
        pause = supports(ACTION_PAUSE),
    )

    fun supports(action: Long) = ((last?.actions ?: 0L) and action) != 0L
    private fun allow(action: Long, command: String): Boolean = supports(action).also {
        PlaybackTrace.event("session.command") { "mode=$mode action=$command allowed=$it mask=${last?.actions}" }
    }
    fun toggle() { if (allow(ACTION_PLAY_PAUSE, "toggle")) dispatch(SessionCommand.TogglePlayback) }
    private fun rate(play: Boolean) {
        if (!allow(if (play) ACTION_PLAY else ACTION_PAUSE, if (play) "play" else "pause")) return
        dispatch(SessionCommand.SetPlaying(play))
    }
    override fun onPlay() = rate(true)
    override fun onPause() = rate(false)
    override fun onStop() { if (allow(ACTION_STOP, "stop")) dispatch(SessionCommand.Disconnect) }
    override fun onSkipToNext() = skip(true)
    override fun onSkipToPrevious() = skip(false)
    private fun skip(next: Boolean) {
        if (!allow(if (next) ACTION_SKIP_TO_NEXT else ACTION_SKIP_TO_PREVIOUS, if (next) "next" else "previous")) return
        dispatch(SessionCommand.Skip(next))
    }
    override fun onFastForward() = scan(true)
    override fun onRewind() = scan(false)
    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
        @Suppress("DEPRECATION")
        val key = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
        if ((mode == Mode.MIRROR || mode == Mode.VIDEO) && key != null) {
            val pressed = key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0
            when (key.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (pressed) toggle(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { if (pressed) onPlay(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (pressed) onPause(); return true }
            }
        }
        if (key != null && (key.keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ||
                key.keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD)) {
            if (key.action == KeyEvent.ACTION_DOWN) scan(key.keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD)
            return true
        }
        return super.onMediaButtonEvent(mediaButtonIntent)
    }
    private fun scan(forward: Boolean) {
        if (!allow(if (forward) ACTION_FAST_FORWARD else ACTION_REWIND, if (forward) "forward" else "rewind")) return
        dispatch(SessionCommand.Step(forward))
    }
    override fun onSeekTo(pos: Long) {
        if (!allow(ACTION_SEEK_TO, "seek")) return
        Log.d("AirPlayTV", "MediaSession seekTo ${pos}ms ($mode)")
        dispatch(SessionCommand.Seek(pos.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()))
    }
    fun close() { metadata.close(); session.release() }
}
