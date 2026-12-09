package tv.airplay.receiver.presentation

import tv.airplay.receiver.session.*

import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import tv.airplay.domain.Mode
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.Playback
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.MirrorPlayback
import tv.airplay.domain.media.MusicPosition
import tv.airplay.domain.media.VideoCapabilities
import tv.airplay.domain.media.PlaybackCommandAvailability
import tv.airplay.receiver.session.SessionCommand

class ReceiverSystemMedia(
    context: Context,
    main: Handler,
    screenIntent: () -> Intent,
) : PlaybackCommandAvailability, AutoCloseable {
    private val notifications = ReceiverNotification(context, screenIntent)
    private val session = MediaSession(context, "Paperplane")
    private var notificationState: MediaNotice? = null
    private var currentItem: () -> MediaItem? = { null }
    private var dispatch: (MediaItem, SessionCommand) -> Unit = { _, _ -> }
    private val transport = SessionTransport(session) { command -> currentItem()?.let { dispatch(it, command) } }

    init {
        notifications.createChannel()
        @Suppress("DEPRECATION")
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        session.setSessionActivity(notifications.openPlayer())
        session.setCallback(transport, main)
    }

    fun foregroundNotification() = notifications.build("Приёмник включён", notificationState, session.sessionToken)
    override fun supports(action: Long) = transport.supports(action)
    override fun commands() = transport.commands()

    fun connectCommands(currentItem: () -> MediaItem?, dispatch: (MediaItem, SessionCommand) -> Unit) {
        this.currentItem = currentItem
        this.dispatch = dispatch
    }

    fun notificationCommand(intent: Intent) {
        val item = currentItem() ?: return
        if (item.route.mode.name != intent.getStringExtra("mode") ||
            item.route.id != intent.getLongExtra("sessionId", -1L) || item.id != intent.getLongExtra("contentId", -1L)) return
        when (intent.getLongExtra("action", 0L)) {
            PlaybackState.ACTION_PLAY -> transport.onPlay()
            PlaybackState.ACTION_PAUSE -> transport.onPause()
            PlaybackState.ACTION_PLAY_PAUSE -> transport.toggle()
            PlaybackState.ACTION_SKIP_TO_NEXT -> transport.onSkipToNext()
            PlaybackState.ACTION_SKIP_TO_PREVIOUS -> transport.onSkipToPrevious()
            PlaybackState.ACTION_STOP -> transport.onStop()
        }
    }

    fun update(
        active: ReceiverState.Active?,
        video: Playback?,
        videoCapabilities: VideoCapabilities?,
        position: MusicPosition?,
        playing: Boolean,
        wantsPlayback: Boolean,
        remote: (MusicCommand) -> Boolean,
        running: Boolean,
        mirror: MirrorPlayback?,
    ) {
        transport.update(active, video, videoCapabilities, position, playing, remote, mirror)
        val notice = active?.let {
            val title = when (it.mode) {
                Mode.MUSIC -> it.track.title.ifBlank { "Музыка по AirPlay" }
                Mode.VIDEO -> video?.title.orEmpty().ifBlank { "Видео по AirPlay" }
                Mode.MIRROR -> "Повтор экрана"
            }
            MediaNotice(
                item = requireNotNull(currentItem()),
                title = title,
                detail = if (it.mode == Mode.MUSIC) it.track.artist.ifBlank { it.senderName } else it.senderName,
                playing = when (it.mode) {
                    Mode.MIRROR -> mirror?.playback?.let { state -> state == tv.airplay.domain.SenderPlayback.PLAYING }
                    Mode.VIDEO -> wantsPlayback
                    Mode.MUSIC -> playing
                },
                commands = transport.commands(),
            )
        }
        if (notice != notificationState) {
            notificationState = notice
            if (running) updateNotification("Приёмник включён")
        }
    }

    fun updateNotification(detail: String) {
        notifications.update(detail, notificationState, session.sessionToken)
    }

    override fun close() = transport.close()
}
