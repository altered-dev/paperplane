package tv.airplay.receiver.session

import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.SenderPlayback
import tv.airplay.domain.Track
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.receiver.ReceiverBinding
import tv.airplay.receiver.ReceiverSessionStatus
import tv.airplay.receiver.presentation.ReceiverSystemMedia

/** Publishes a listening attempt to the app screens and Android MediaSession. */
internal class ActivePlayback(
    private val status: ReceiverSessionStatus,
    private val binding: ReceiverBinding,
    val source: ReceiverPlaybackSession,
    private val system: ReceiverSystemMedia,
    private val artworkKey: (ByteArray?) -> Long?,
) {
    init {
        system.connectCommands(currentItem = ::currentItem) { item, command -> source.execute(item, command) {} }
        source.listenForPlaybackChanges(::publishSystemMedia)
    }

    private fun currentItem(): MediaItem? {
        val active = binding.state as? ReceiverState.Active ?: return null
        if (binding.sessionId == 0L) return null
        return MediaItem(SessionRoute(binding.sessionId, active.mode), binding.itemId)
    }

    fun snapshot(): SessionSnapshot {
        val state = status.state
        val active = state as? ReceiverState.Active
        val artwork = artworkKey(active?.track?.artwork)
        if (active == null || currentItem() == null) return SessionSnapshot(state, advertisedNames = status.advertisedNames)
        val base = SessionSnapshot(
            receiver = active.copy(track = Track()),
            id = binding.sessionId,
            item = binding.itemId,
            mode = active.mode,
            sender = active.senderName,
            artwork = artwork,
            commands = system.commands(),
            advertisedNames = status.advertisedNames,
        )
        return when (active.mode) {
            Mode.MUSIC -> source.musicSnapshot(base, active.track)
            Mode.VIDEO -> source.videoSnapshot(base)
            Mode.MIRROR -> {
                val mirror = source.mirrorState()
                base.copy(
                    size = mirror.frameSize ?: active.frameSize,
                    loading = mirror.waitingForFrame,
                    playing = mirror.playback.playback?.let { it == SenderPlayback.PLAYING },
                    timeline = mirror.playback.timeline,
                    commands = mirror.playback.commands,
                    title = mirror.playback.title,
                )
            }
        }
    }

    private fun publishSystemMedia() {
        val active = (binding.state as? ReceiverState.Active)?.takeIf { binding.sessionId != 0L }
        val video = if (active?.mode == Mode.VIDEO) source.directVideoState() else null
        val music = active?.mode == Mode.MUSIC
        system.update(
            active = active?.takeUnless { it.mode == Mode.VIDEO && video == null },
            video = video?.playback,
            videoCapabilities = video?.capabilities,
            position = if (music) source.musicPosition() else null,
            playing = music && source.musicPlaying,
            wantsPlayback = video?.wantsPlayback == true,
            remote = source::supportsRemoteCommand,
            running = status.running,
            mirror = if (active?.mode == Mode.MIRROR) source.mirrorState().playback else null,
        )
    }

    fun close() {
        source.listenForPlaybackChanges {}
        system.close()
    }
}
