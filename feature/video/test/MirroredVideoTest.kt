package tv.airplay.video

import androidx.lifecycle.viewModelScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import tv.airplay.video.data.VideoRepository
import tv.airplay.video.domain.VideoStatus
import tv.airplay.video.domain.controller.VideoController
import tv.airplay.video.domain.controller.VideoPlayback
import tv.airplay.video.presentation.VideoEvent
import tv.airplay.video.presentation.VideoViewModel
import kotlinx.coroutines.launch
import tv.airplay.domain.Mode
import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.Timeline
import tv.airplay.domain.media.TransportAction
import tv.airplay.domain.media.TransportState
import tv.airplay.presentation.TransportEffect
import tv.airplay.player.PlayerAction
import tv.airplay.player.PlayerCommand
import tv.airplay.player.PlayerFeedback

@OptIn(ExperimentalCoroutinesApi::class)
class MirroredVideoTest {
    private val route = SessionRoute(81, Mode.MIRROR)

    @Test
    fun controlsRequireACapabilityAndOnlyReportAcknowledgementsForTheDisplayedItem() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val tracked = TransportState(9, false, Timeline(null, null, false), Commands())
        val input = MutableStateFlow<VideoPlayback?>(VideoPlayback(route.id, tracked, "", "Phone", null, null,
            loading = false, result = null, mode = route.mode))
        val requests = mutableListOf<Pair<MediaItem, TransportCommand>>()
        val replies = mutableListOf<(Feedback?) -> Unit>()
        val controller = object : VideoController {
            override val playback = input
            override fun replay(item: MediaItem) = error("Unexpected replay")
            override fun retry(item: MediaItem) = error("Unexpected retry")
            override fun disconnect(item: MediaItem) = error("Unexpected disconnect")
            override fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit) {
                requests += item to command
                replies += completed
            }
        }
        val model = VideoViewModel(VideoRepository(route, controller))
        try {
            val pulses = mutableListOf<TransportEffect>()
            backgroundScope.launch { model.effects.collect { pulses += it } }
            runCurrent()
            model.handleEvent(VideoEvent.Transport(PlayerCommand.TogglePlayback))
            runCurrent()
            assertTrue(requests.isEmpty())

            val available = tracked.copy(commands = Commands(playPause = true, forward = true, next = true))
            input.value = checkNotNull(input.value).copy(transport = available)
            runCurrent()
            val toggle = TransportCommand.TogglePlayback
            val step = TransportCommand.Step(true)
            val skip = TransportCommand.Skip(true)
            listOf(PlayerCommand.Seek(50), PlayerCommand.Skip(false), PlayerCommand.Step(false),
                PlayerCommand.TogglePlayback, PlayerCommand.Step(true), PlayerCommand.Skip(true))
                .forEach { model.handleEvent(VideoEvent.Transport(it)) }
            runCurrent()
            val item = MediaItem(SessionRoute(81, Mode.MIRROR), 9)
            assertEquals(listOf(toggle, step, skip).map { item to it }, requests)
            assertTrue(pulses.isEmpty())
            replies[0](null)
            replies[1](Feedback(TransportAction.SEEK_FORWARD))
            runCurrent()
            val acknowledged: TransportEffect = TransportEffect.Transport(9, PlayerFeedback(PlayerAction.SEEK_FORWARD))
            assertEquals(listOf(acknowledged), pulses)
            input.value = checkNotNull(input.value).copy(transport = available.copy(item = 10,
                commands = Commands(seek = true), timeline = Timeline(70, 100, true)))
            runCurrent()
            replies[2](Feedback(TransportAction.NEXT))
            model.handleEvent(VideoEvent.Transport(PlayerCommand.Seek(20)))
            runCurrent()
            assertEquals(MediaItem(item.route, 10) to TransportCommand.Seek(20), requests.last())
            replies.last()(Feedback(TransportAction.SEEK_BACKWARD, -50))
            runCurrent()
            assertEquals(listOf(acknowledged, TransportEffect.Transport(10, PlayerFeedback(PlayerAction.SEEK_BACKWARD, -50))), pulses)
            input.value = checkNotNull(input.value).copy(mode = Mode.VIDEO)
            runCurrent()
            assertNull(model.state.value.session)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun replacementGetsItsOwnFirstFrameDeadlineAndLateFramesRecover() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val idle = TransportState(1, false, Timeline(null, null, false), Commands())
            val first = VideoPlayback(route.id, idle, "", "Phone", null, null, loading = true,
                result = null, mode = route.mode)
            val snapshots = MutableStateFlow<VideoPlayback?>(first)
            val retries = mutableListOf<MediaItem>()
            val model = VideoViewModel(VideoRepository(route, object : VideoController {
                override val playback = snapshots
                override fun replay(item: MediaItem) = error("Unexpected replay")
                override fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit) =
                    error("Regular mirroring has no transport")
                override fun retry(item: MediaItem) { retries += item }
                override fun disconnect(item: MediaItem) = error("Unexpected disconnect")
            }))
            runCurrent()
            advanceTimeBy(24_000)
            snapshots.value = first.copy(transport = idle.copy(item = 2))
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(VideoStatus.Loading, model.state.value.session?.status)
            advanceTimeBy(24_000)
            runCurrent()
            assertEquals(VideoStatus.MirrorTimeout, model.state.value.session?.status)
            model.handleEvent(VideoEvent.Retry)
            runCurrent()
            assertEquals(2L, retries.single().id)
            assertEquals(81L, retries.single().route.id)
            snapshots.value = first.copy(transport = idle.copy(item = 2), loading = false)
            runCurrent()
            assertEquals(VideoStatus.Ready, model.state.value.session?.status)
            model.viewModelScope.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }
}
