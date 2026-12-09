package tv.airplay.airplay.session

import tv.airplay.receiver.session.*

import kotlin.test.Test
import tv.airplay.domain.Mode
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.SenderPlayback
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.TransportAction
import tv.airplay.domain.media.SenderStatus as PlayStatus
import tv.airplay.domain.media.SenderSeekResult as SeekResponse
import tv.airplay.protocol.DacpTransport

class MirrorTransportTest {
    private class Fixture : DacpTransport {
        val first = MediaItem(SessionRoute(7, Mode.MIRROR), 1)
        var current: MediaItem? = first
        var time = 100L
        val rejected = mutableSetOf<MusicCommand>()
        val commands = mutableListOf<Pair<MusicCommand, Long>>()
        val seeks = mutableListOf<Int>()
        lateinit var sent: (Boolean) -> Unit
        lateinit var sought: (SeekResponse) -> Unit
        lateinit var read: (PlayStatus?) -> Unit
        val replies = mutableListOf<Feedback?>()
        val transport = MirrorTransport(this, { current }, {
            current = requireNotNull(current).let { it.copy(id = it.id + 1) }
            rejected.clear()
        }, { time }, {})

        override fun supports(command: MusicCommand) = command !in rejected
        override fun send(command: MusicCommand, scanMillis: Long, completed: (Boolean) -> Unit) {
            commands.add(command to scanMillis)
            sent = completed
        }
        override fun readStatus(completed: (PlayStatus?) -> Unit) { read = completed }
        override fun seekTo(positionMs: Int, completed: (SeekResponse) -> Unit) {
            seeks.add(positionMs)
            sought = completed
        }
        fun sample(position: Int = 10_000, state: SenderPlayback = SenderPlayback.PLAYING, key: String = "clip") =
            PlayStatus("", "", 60_000, 60_000 - position, state, key)
        fun execute(command: SessionCommand) = transport.execute(first, command, replies::add)
    }

    @Test fun absentVerifiedEndpointExposesNoCommandsAndCannotControlAnotherSender() {
        val f = Fixture()
        f.current = null
        check(f.transport.snapshot().commands == Commands())
        f.execute(SessionCommand.SetPlaying(false))
        f.transport.step(f.first, 1, f.replies::add)
        check(f.commands.isEmpty() && f.seeks.isEmpty() && f.replies == listOf(null, null))
    }

    @Test fun unknownStateAcceptsDirectedPauseAndPlayButAckDoesNotReportPlayback() {
        val f = Fixture()
        f.execute(SessionCommand.SetPlaying(false))
        check(f.commands.single().first == MusicCommand.PAUSE)
        f.sent(true)
        check(f.replies.isEmpty() && f.transport.snapshot().playback == null)
        f.read(f.sample(state = SenderPlayback.PLAYING))
        check(f.replies.isEmpty() && f.transport.snapshot().playback == SenderPlayback.PLAYING)
        f.time += 500
        f.transport.tick()
        f.read(f.sample(state = SenderPlayback.PAUSED))
        check(f.replies == listOf(Feedback(TransportAction.PAUSE)))
        check(f.transport.snapshot().playback == SenderPlayback.PAUSED)
        f.execute(SessionCommand.SetPlaying(true))
        check(f.commands.last().first == MusicCommand.PLAY)
    }

    @Test fun unknownDurationUsesBoundedScanAndRejectionDisablesOnlyThatDirection() {
        val f = Fixture()
        val unknown = f.transport.snapshot()
        check(unknown.timeline.positionMs == null && unknown.timeline.durationMs == null && !unknown.commands.seek)
        f.transport.step(f.first, -8, f.replies::add)
        check(f.commands.single() == MusicCommand.REWIND to 3_000L && f.seeks.isEmpty())
        f.rejected.add(MusicCommand.REWIND)
        f.sent(false)
        check(f.replies == listOf(null))
        val commands = f.transport.snapshot().commands
        check(!commands.rewind && commands.forward && commands.previous && commands.next)
        f.execute(SessionCommand.Skip(false))
        check(f.commands.last().first == MusicCommand.PREVIOUS)
        f.sent(true)
        check(f.replies == listOf(null, null))
    }

    @Test fun rejectedAbsoluteProbeFallsBackToOneScanWithoutInventingAnOffset() {
        val f = Fixture()
        f.transport.tick()
        f.read(f.sample())
        check(!f.transport.snapshot().timeline.interactive)
        f.transport.step(f.first, 2, f.replies::add)
        check(f.seeks.single() == 30_000)
        f.sought(SeekResponse.UNSUPPORTED)
        check(f.commands.single() == MusicCommand.FAST_FORWARD to 1_500L)
        f.sent(true)
        check(f.replies == listOf(null) && !f.transport.snapshot().commands.seek)
        check(f.transport.snapshot().timeline.positionMs == 10_000)
    }

    @Test fun unchangedPositionAfterSuccessfulProbeSwitchesFutureStepsToScan() {
        val f = Fixture()
        val paused = f.sample(state = SenderPlayback.PAUSED)
        f.transport.tick()
        f.read(paused)
        f.transport.step(f.first, 1, f.replies::add)
        f.sought(SeekResponse.ACCEPTED)
        f.time += 1_100
        f.read(paused)
        f.time += 4_900
        f.transport.tick()
        f.read(paused)
        f.time += 1_100
        f.transport.tick()
        check(f.replies == listOf(null) && !f.transport.snapshot().timeline.accumulatesForward)
        check(f.transport.snapshot().timeline.positionMs == 10_000)
        f.transport.step(f.first, 1, f.replies::add)
        check(f.seeks.size == 1 && f.commands.single() == MusicCommand.FAST_FORWARD to 750L)
    }

    @Test fun senderConfirmedDisplacementEnablesExactSeekForTheObservedItem() {
        val f = Fixture()
        f.transport.tick()
        f.read(f.sample())
        f.transport.step(f.first, 1, f.replies::add)
        f.sought(SeekResponse.ACCEPTED)
        f.read(f.sample(position = 10_100))
        check(f.replies.isEmpty() && !f.transport.snapshot().commands.seek)
        f.time += 500
        f.transport.tick()
        f.read(f.sample(position = 20_200))
        check(f.replies == listOf(Feedback(TransportAction.SEEK_FORWARD, 10_200)))
        check(f.transport.snapshot().timeline.interactive)
        f.execute(SessionCommand.Seek(90_000))
        check(f.seeks.last() == 60_000)
        val late = f.sought
        f.time += 1_000
        f.transport.tick()
        f.read(f.sample(key = "next"))
        late(SeekResponse.ACCEPTED)
        check(!f.transport.snapshot().commands.seek && f.current != f.first)
        check(f.replies.size == 2 && f.replies.last() == null)
    }

    @Test fun lateStatusOrAckCannotUpdateReplacementRouteAndToggleOnlyDoesNotGuessDirection() {
        val f = Fixture()
        f.rejected.addAll(listOf(MusicCommand.PLAY, MusicCommand.PAUSE))
        val controls = f.transport.snapshot()
        check(controls.commands.playPause && !controls.commands.play && !controls.commands.pause)
        f.execute(SessionCommand.SetPlaying(true))
        check(f.commands.isEmpty())
        f.execute(SessionCommand.TogglePlayback)
        check(f.commands.single().first == MusicCommand.TOGGLE)
        f.transport.tick()
        val oldRead = f.read
        val oldReply = f.sent
        f.current = f.first.copy(route = SessionRoute(8, Mode.MIRROR))
        f.transport.tick()
        oldRead(f.sample())
        oldReply(true)
        check(f.replies == listOf(null, null) && f.transport.snapshot().playback == null)
    }
}
