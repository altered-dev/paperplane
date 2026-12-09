package tv.airplay.app

import tv.airplay.receiver.session.*
import tv.airplay.receiver.ReceiverSessionControl
import tv.airplay.receiver.ReceiverTransport
import tv.airplay.music.data.MusicSessionController
import tv.airplay.video.data.VideoSessionController

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Timeline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ScreenControllersTest {
    private val snapshots = MutableStateFlow(SessionSnapshot(ReceiverState.Disabled))
    private val reader = object : SessionReader { override val state = snapshots }
    private val dispatcher = SessionCommands { _, _, _ -> error("Unexpected action") }
    private val control = ReceiverSessionControl(dispatcher)
    private val transport = ReceiverTransport(dispatcher)
    private val music = MusicSessionController(reader, control, transport)
    private val video = VideoSessionController(reader, control, transport, dispatcher)

    @Test
    fun mirrorExposesOnlyReportedStatusAndTransportCapabilities() = runBlocking {
        val session = SessionSnapshot(ReceiverState.Active(Mode.MIRROR), id = 12, item = 5, mode = Mode.MIRROR, playing = null)
        snapshots.value = session
        val passive = checkNotNull(video.playback.first())
        assertEquals(Mode.MIRROR, passive.mode)
        assertNull(passive.transport.playing)
        assertNull(passive.transport.timeline.positionMs)
        assertEquals(Commands(), passive.transport.commands)
        val confirmed = session.copy(loading = false, playing = false,
            commands = Commands(playPause = true, next = true, rewind = true), timeline = Timeline(5_000, 36_000, false))
        snapshots.value = confirmed
        val active = checkNotNull(video.playback.first())
        assertEquals(false, active.transport.playing)
        assertEquals(confirmed.commands, active.transport.commands)
        assertEquals(confirmed.timeline, active.transport.timeline)
        assertEquals(5L, active.transport.item)
        snapshots.value = session.copy(mode = Mode.MUSIC)
        assertNull(video.playback.first())
    }

    @Test
    fun videoAndMirrorExposeTheSameControlsForEveryCommandMask() = runBlocking {
        for (mask in 0 until 256) {
            fun bit(index: Int) = mask and (1 shl index) != 0
            val sample = SessionSnapshot(ReceiverState.Active(Mode.VIDEO), mode = Mode.VIDEO, title = "Clip",
                playing = true, commands = Commands(bit(0), bit(1), bit(2), bit(3), bit(4), bit(5), bit(6), bit(7)),
                timeline = Timeline(1_000, 30_000, bit(5)))
            snapshots.value = sample
            val clip = checkNotNull(video.playback.first())
            snapshots.value = sample.copy(receiver = ReceiverState.Active(Mode.MIRROR), mode = Mode.MIRROR)
            val screen = checkNotNull(video.playback.first())
            assertEquals(clip.transport, screen.transport, "command mask $mask")
            assertEquals(clip.title, screen.title)
        }
    }

    @Test
    fun senderDeviceAndApplicationReachThePlayerIndependently() = runBlocking {
        snapshots.value = SessionSnapshot(ReceiverState.Active(Mode.VIDEO), mode = Mode.VIDEO, sender = "iPhone", senderApp = "VLC")
        val session = checkNotNull(video.playback.first())
        assertEquals("iPhone", session.sender)
        assertEquals("VLC", session.senderApp)
        snapshots.value = snapshots.value.copy(senderApp = null)
        assertNull(checkNotNull(video.playback.first()).senderApp)
    }

    @Test
    fun sourceReportsModeAndSenderGenerationIndependently() = runBlocking {
        snapshots.value = SessionSnapshot(ReceiverState.Active(Mode.VIDEO), id = 12, mode = Mode.VIDEO)
        assertEquals(12L, checkNotNull(video.playback.first()).sessionId)
        snapshots.value = snapshots.value.copy(receiver = ReceiverState.Active(Mode.MUSIC), mode = Mode.MUSIC)
        assertNull(video.playback.first())
        assertEquals(12L, checkNotNull(music.playback.first()).sessionId)
        snapshots.value = snapshots.value.copy(id = 13)
        assertEquals(13L, checkNotNull(music.playback.first()).sessionId)
    }

    @Test
    fun musicPropertiesRemainIndependentInAll256Combinations() = runBlocking {
        for (mask in 0 until 256) {
            fun enabled(bit: Int) = mask and (1 shl bit) != 0
            val sample = SessionSnapshot(
                receiver = ReceiverState.Active(Mode.MUSIC),
                mode = Mode.MUSIC, title = if (enabled(0)) "Песня" else "",
                artist = if (enabled(1)) "Исполнитель" else "",
                artwork = 42L.takeIf { enabled(2) },
                playing = false, loading = false,
                timeline = Timeline(0.takeIf { enabled(7) }, 90_000.takeIf { enabled(6) },
                    enabled(5) && enabled(6) && enabled(7)),
                commands = Commands(playPause = enabled(3), next = enabled(4), previous = enabled(4),
                    rewind = enabled(5), forward = enabled(5), seek = enabled(5) && enabled(6) && enabled(7)),
            )
            snapshots.value = sample
            val mapped = checkNotNull(music.playback.first())
            snapshots.value = sample.copy(playing = true)
            val resumed = checkNotNull(music.playback.first())
            assertEquals(sample.title, mapped.title, "title at $mask")
            assertEquals(sample.artist, mapped.artist, "artist at $mask")
            assertEquals(sample.artwork, mapped.artwork, "artwork at $mask")
            assertEquals(sample.commands, mapped.transport.commands, "commands at $mask")
            assertEquals(sample.timeline, mapped.transport.timeline, "timeline at $mask")
            assertEquals(mapped.copy(transport = mapped.transport.copy(playing = true)), resumed)
        }
    }

    @Test
    fun videoPropertiesRemainIndependentInAll32Combinations() = runBlocking {
        for (mask in 0 until 32) {
            fun enabled(bit: Int) = mask and (1 shl bit) != 0
            val sample = SessionSnapshot(
                receiver = ReceiverState.Active(Mode.VIDEO),
                mode = Mode.VIDEO, title = if (enabled(0)) "Эпизод" else "",
                commands = Commands(playPause = enabled(1), previous = false, next = enabled(2),
                    rewind = enabled(3), forward = enabled(3), seek = enabled(3)),
                timeline = Timeline(0, 90_000.takeIf { enabled(4) }, enabled(3) && enabled(4)),
            )
            snapshots.value = sample
            val mapped = checkNotNull(video.playback.first())
            assertEquals(sample.title, mapped.title)
            assertEquals(sample.commands, mapped.transport.commands)
            assertEquals(sample.timeline, mapped.transport.timeline)
            assertFalse(mapped.transport.commands.previous)
        }
    }
}
