package tv.airplay.music

import androidx.lifecycle.viewModelScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import tv.airplay.domain.Mode
import tv.airplay.domain.TransportCommand
import tv.airplay.domain.media.SessionRoute
import tv.airplay.music.data.MusicRepository
import tv.airplay.music.domain.controller.MusicController
import tv.airplay.music.domain.controller.MusicPlayback
import tv.airplay.music.presentation.MusicEvent
import tv.airplay.music.presentation.MusicViewModel
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.Timeline
import tv.airplay.domain.media.TransportAction
import tv.airplay.presentation.TransportEffect
import tv.airplay.player.PlayerCommand
import tv.airplay.domain.media.TransportState

@OptIn(ExperimentalCoroutinesApi::class)
class MusicViewModelTest {
    @Test
    fun backHidesControlsThenLeavesWithoutStoppingPlaybackAndOldAcknowledgementsExpire() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val first = TransportState(1, true, Timeline(null, null, false), Commands(playPause = true))
            val snapshots = MutableStateFlow<MusicPlayback?>(MusicPlayback(81, first, "", "", null, "Phone", null, false, null))
            var complete: ((Feedback?) -> Unit)? = null
            val sessions = object : MusicController {
                override val playback = snapshots
                override fun retry(item: MediaItem) = error("Unexpected retry")
                override fun disconnect(item: MediaItem) = error("Back must keep playback")
                override fun execute(item: MediaItem, command: TransportCommand, completed: (Feedback?) -> Unit) {
                    assertEquals(MediaItem(SessionRoute(81, Mode.MUSIC), 1), item)
                    assertEquals(TransportCommand.TogglePlayback, command)
                    complete = completed
                }
            }
            val model = MusicViewModel(MusicRepository(81, sessions))
            val feedback = mutableListOf<TransportEffect>()
            backgroundScope.launch { model.effects.collect { feedback += it } }
            runCurrent()
            model.handleEvent(MusicEvent.Transport(PlayerCommand.TogglePlayback))
            runCurrent()
            snapshots.value = checkNotNull(snapshots.value).copy(transport = first.copy(item = 2))
            runCurrent()
            model.handleEvent(MusicEvent.Back)
            runCurrent()
            assertFalse(model.state.value.controls)
            checkNotNull(complete)(Feedback(TransportAction.PAUSE))
            runCurrent()
            assertTrue(feedback.isEmpty())
            assertFalse(model.state.value.leavePending)
            assertFalse(model.state.value.controls)
            model.handleEvent(MusicEvent.Back)
            runCurrent()
            assertTrue(model.state.value.leavePending)
            snapshots.value = checkNotNull(snapshots.value).copy(title = "Updated while paused")
            runCurrent()
            assertTrue(model.state.value.leavePending)
            model.handleEvent(MusicEvent.LeaveHandled)
            runCurrent()
            assertFalse(model.state.value.leavePending)
            snapshots.value = checkNotNull(snapshots.value).copy(sessionId = 82)
            runCurrent()
            assertTrue(model.state.value.session == null)
            model.viewModelScope.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }
}
