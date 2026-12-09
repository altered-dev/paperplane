package tv.airplay.setup.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.airplay.setup.domain.ReceiverNameIssue
import tv.airplay.domain.ReceiverState
import tv.airplay.presentation.ScreenEvents
import tv.airplay.presentation.PendingDestinations
import tv.airplay.setup.data.SetupEnvironment
import tv.airplay.setup.data.SetupRepository
import tv.airplay.setup.domain.NameEdit
import tv.airplay.setup.domain.RenameReceiver
import tv.airplay.setup.domain.validateReceiverName
import tv.airplay.setup.domain.controller.SetupStatus

internal sealed interface HomeEvent {
    data object Resume : HomeEvent
    data object Pause : HomeEvent
    data object AllowBackground : HomeEvent
    data object NetworkSettings : HomeEvent
    data object Retry : HomeEvent
    data object Disconnect : HomeEvent
    data object TogglePin : HomeEvent
    data class Rename(val value: String) : HomeEvent
}

internal enum class HomeEffect { OverlaySettings, NetworkSettings }

internal data class HomeUi(val environment: SetupEnvironment, val nameError: String? = null) {
    val receiver get() = environment.status.receiver
    val advertisedNames get() = environment.status.advertisedNames
    val network get() = environment.network
    val overlay get() = environment.overlay
    val settings get() = environment.settings
}

@HiltViewModel
internal class HomeViewModel @Inject constructor(
    private val repository: SetupRepository,
    private val rename: RenameReceiver,
) : ViewModel() {
    private val current = MutableStateFlow(HomeUi(repository.read()))
    private val events = ScreenEvents(viewModelScope)
    private val delivery = PendingDestinations<HomeEffect>()
    val state = current.asStateFlow()
    val effects = delivery.effects

    fun handleEvent(event: HomeEvent) = events.post { onEvent(event) }
    override fun onCleared() = events.close()

    private fun publish(next: HomeUi) { current.value = next }
    private var resumed = false
    private var pendingOverlay = false
    private var requested = false
    private var networkRefresh: Job? = null

    init {
        viewModelScope.launch {
            repository.changes.collect { status ->
                events.latest { refresh(status) }
            }
        }
    }

    private fun watchNetwork() {
        if (networkRefresh != null) return
        networkRefresh = viewModelScope.launch {
            while (true) {
                delay(1_000)
                events.latest { refresh() }
            }
        }
    }

    private fun refresh(status: SetupStatus? = null) {
        val cached = state.value.environment.takeUnless { resumed }
        val environment = repository.read(status, cached)
        val next = state.value.copy(environment = environment)
        publish(next)
        if (next.receiver !is ReceiverState.Disabled) requested = false
        if (resumed && !requested) requested = repository.startIfReady(environment)
    }

    private fun onEvent(event: HomeEvent) {
        when (event) {
            HomeEvent.Resume -> {
                resumed = true
                watchNetwork()
                if (pendingOverlay && repository.applyBackgroundPermission()) pendingOverlay = false
                refresh()
            }
            HomeEvent.Pause -> {
                networkRefresh?.cancel()
                networkRefresh = null
                resumed = false
                requested = false
            }
            HomeEvent.AllowBackground -> {
                pendingOverlay = true
                delivery.offer(HomeEffect.OverlaySettings)
            }
            HomeEvent.NetworkSettings -> delivery.offer(HomeEffect.NetworkSettings)
            HomeEvent.Retry -> repository.startIfConnected()
            HomeEvent.Disconnect -> repository.disconnect()
            HomeEvent.TogglePin -> {
                repository.togglePin()
                refresh()
            }
            is HomeEvent.Rename -> {
                when (val edit = validateReceiverName(event.value)) {
                    is NameEdit.Accepted -> {
                        rename(edit)
                        publish(state.value.copy(environment = repository.read(cached = state.value.environment), nameError = null))
                    }
                    is NameEdit.Rejected -> publish(state.value.copy(nameError = when (edit.issue) {
                        ReceiverNameIssue.EMPTY -> "Введите название устройства"
                        ReceiverNameIssue.CONTROL_CHARACTER -> "Уберите управляющие символы"
                        ReceiverNameIssue.TOO_LONG -> "Не больше 60 байт"
                    }))
                }
            }
        }
    }
}
