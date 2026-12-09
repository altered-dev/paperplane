package tv.airplay.setup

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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import tv.airplay.domain.ReceiverState
import tv.airplay.domain.Settings
import tv.airplay.setup.data.SetupRepository
import tv.airplay.setup.domain.RenameReceiver
import tv.airplay.network.LocalNetwork
import tv.airplay.network.NetworkStatus
import tv.airplay.setup.domain.controller.ReceiverSettings
import tv.airplay.setup.domain.controller.SetupController
import tv.airplay.setup.domain.controller.SetupStatus
import tv.airplay.setup.presentation.HomeEffect
import tv.airplay.setup.presentation.HomeEvent
import tv.airplay.setup.presentation.HomeViewModel

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    @Test
    fun returningFromOverlaySettingsResumesOneReceiverAndOneNetworkPoll() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var starts = 0
        var networkReads = 0
        var overlayGranted = false
        var saved = Settings()
        val receiver = object : SetupController {
            override val changes = MutableStateFlow(SetupStatus(ReceiverState.Disabled, null))
            override fun current() = changes.value
            override fun start() {
                starts++
                changes.value = SetupStatus(ReceiverState.Ready, null)
            }
            override fun disconnect() = error("Unexpected disconnect")
        }
        val settings = object : ReceiverSettings {
            override fun current() = saved
            override fun update(settings: Settings) { saved = settings }
            override fun overlayGranted() = overlayGranted
        }
        val network = NetworkStatus {
            networkReads++
            LocalNetwork(connected = true, name = "Test Wi-Fi", ethernet = false)
        }
        val model = HomeViewModel(SetupRepository(receiver, settings, network), RenameReceiver(settings))
        try {
            model.handleEvent(HomeEvent.Resume)
            model.handleEvent(HomeEvent.AllowBackground)
            model.handleEvent(HomeEvent.Pause)
            runCurrent()
            val pausedReads = networkReads
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(pausedReads, networkReads)
            assertEquals(1, starts)
            val destinations = mutableListOf<HomeEffect>()
            backgroundScope.launch { model.effects.collect { destinations.add(it) } }
            runCurrent()
            assertEquals(listOf(HomeEffect.OverlaySettings), destinations)

            overlayGranted = true
            model.handleEvent(HomeEvent.Resume)
            model.handleEvent(HomeEvent.Resume)
            runCurrent()
            val resumedReads = networkReads
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(resumedReads + 1, networkReads)
            assertEquals(1, starts)
            assertTrue(model.state.value.overlay)
            model.handleEvent(HomeEvent.Rename("  Living room  "))
            runCurrent()
            assertEquals("Living room", saved.name)
            assertFalse(saved.usesDeviceName)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
