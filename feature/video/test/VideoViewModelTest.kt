package tv.airplay.video

import androidx.lifecycle.viewModelScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import tv.airplay.domain.Mode
import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.Timeline
import tv.airplay.domain.media.TransportState
import tv.airplay.video.data.VideoRepository
import tv.airplay.video.domain.controller.VideoController
import tv.airplay.video.domain.controller.VideoPlayback
import tv.airplay.domain.media.VideoResult
import tv.airplay.video.presentation.VideoEvent
import tv.airplay.video.presentation.VideoViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class VideoViewModelTest {
    @Test
    fun backDismissesControlsAndRecoveryTargetsOnlyTheDisplayedItem() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val key = Video(41)
        val route = SessionRoute(key.sessionId, Mode.VIDEO)
        val playing = VideoPlayback(
            sessionId = 41,
            transport = TransportState(5, true, Timeline(20, 300, true), Commands(playPause = true)),
            title = "Film", sender = "Phone", senderApp = null, frameSize = null, loading = false, result = null,
        )
        val snapshots = MutableStateFlow<VideoPlayback?>(playing)
        val commands = mutableListOf<Pair<String, MediaItem>>()
        val sessions = object : VideoController {
            override val playback = snapshots
            override fun retry(item: MediaItem) { commands += "retry" to item }
            override fun replay(item: MediaItem) { commands += "replay" to item }
            override fun disconnect(item: MediaItem) { commands += "disconnect" to item }
            override fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit) =
                error("Unexpected transport command")
        }
        val model = VideoViewModel(VideoRepository(route, sessions))
        try {
            runCurrent()
            model.handleEvent(VideoEvent.Controls(true))
            model.handleEvent(VideoEvent.Back)
            model.handleEvent(VideoEvent.Replay)
            runCurrent()
            assertFalse(model.state.value.controls)
            assertEquals(emptyList(), commands)
            model.handleEvent(VideoEvent.Back)
            runCurrent()

            snapshots.value = playing.copy(transport = playing.transport.copy(item = 6), result = VideoResult.Failed("offline"))
            runCurrent()
            model.handleEvent(VideoEvent.Replay)
            model.handleEvent(VideoEvent.Retry)
            runCurrent()
            snapshots.value = playing.copy(transport = playing.transport.copy(item = 7), result = VideoResult.Finished)
            runCurrent()
            model.handleEvent(VideoEvent.Retry)
            model.handleEvent(VideoEvent.Replay)
            runCurrent()
            snapshots.value = playing.copy(sessionId = 42, result = VideoResult.Finished)
            runCurrent()
            model.handleEvent(VideoEvent.Back)
            model.handleEvent(VideoEvent.Replay)
            runCurrent()
            assertEquals(
                listOf("disconnect" to MediaItem(route, 5), "retry" to MediaItem(route, 6), "replay" to MediaItem(route, 7)),
                commands,
            )
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
