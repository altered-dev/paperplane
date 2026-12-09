package tv.airplay.receiver

import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.PlaybackTransport
import tv.airplay.domain.media.SessionControl
import tv.airplay.receiver.session.SessionCommands
import tv.airplay.receiver.session.SessionCommand

class ReceiverSessionControl(private val dispatcher: SessionCommands) : SessionControl {
    override fun retry(item: MediaItem) = dispatcher.execute(item, SessionCommand.Retry) {}
    override fun disconnect(item: MediaItem) = dispatcher.execute(item, SessionCommand.Disconnect) {}
}

class ReceiverTransport(private val dispatcher: SessionCommands) : PlaybackTransport {
    override fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit) {
        val request = when (command) {
            TransportCommand.TogglePlayback -> SessionCommand.TogglePlayback
            is TransportCommand.SetPlaying -> SessionCommand.SetPlaying(command.playing)
            is TransportCommand.Seek -> SessionCommand.Seek(command.positionMs)
            is TransportCommand.Step -> SessionCommand.Step(command.forward)
            is TransportCommand.Skip -> SessionCommand.Skip(command.next)
        }
        dispatcher.execute(item, request, completed)
    }
}
