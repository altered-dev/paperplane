package tv.airplay.music.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import tv.airplay.player.PlayerCommand
import tv.airplay.music.data.MusicRepository
import tv.airplay.music.Music
import tv.airplay.music.domain.controller.MusicController
import tv.airplay.music.platform.ArtworkSource
import tv.airplay.music.domain.controller.MusicPlayback
import tv.airplay.presentation.ScreenEvents
import tv.airplay.presentation.TransientFeedback
import tv.airplay.presentation.TransportEffect
import tv.airplay.presentation.TransportFeedback
import tv.airplay.music.platform.MusicDiagnostics

internal data class MusicUi(
    val session: MusicPlayback? = null, val controls: Boolean = false, val leavePending: Boolean = false,
)
internal sealed interface MusicEvent {
    data object Back : MusicEvent
    data object LeaveHandled : MusicEvent
    data class Controls(val visible: Boolean) : MusicEvent
    data class Transport(val event: PlayerCommand) : MusicEvent
    data object Retry : MusicEvent
    data object Disconnect : MusicEvent
}

@HiltViewModel(assistedFactory = MusicViewModel.Factory::class)
internal class MusicViewModel(
    private val sessions: MusicRepository,
    val diagnostics: MusicDiagnostics? = null,
    val artwork: ArtworkSource = ArtworkSource { null },
) :
    ViewModel() {
    @AssistedInject
    constructor(@Assisted key: Music, controller: MusicController, diagnostics: MusicDiagnostics, artwork: ArtworkSource) :
        this(MusicRepository(key.sessionId, controller, diagnostics), diagnostics, artwork)

    @AssistedFactory
    interface Factory {
        fun create(key: Music): MusicViewModel
    }

    private val current = MutableStateFlow(MusicUi())
    private val events = ScreenEvents(viewModelScope)
    private val delivery = TransientFeedback<TransportEffect>()
    val state = current.asStateFlow()
    val effects = delivery.effects

    fun handleEvent(event: MusicEvent) = events.post { onEvent(event) }
    override fun onCleared() = events.close()

    private fun publish(next: MusicUi) { current.value = next }
    private val transport = TransportFeedback { item, command, complete ->
        sessions.execute(item, command.mediaCommand()) { complete(it?.playerFeedback()) }
    }

    init {
        viewModelScope.launch {
            sessions.playback.collect { session ->
                events.latest {
                    publish(state.value.withPlayback(session))
                }
            }
        }
    }

    private fun onEvent(event: MusicEvent) {
        val current = state.value
        if (event is MusicEvent.Transport) diagnostics?.event("music.ui.command") {
            val transport = current.session?.transport
            "command=${event.event} item=${transport?.item} allowed=${transport?.playerState()?.supports(event.event)}"
        }
        val session = current.session ?: return
        when (event) {
            MusicEvent.Back -> if (current.controls && session.error == null) controls(false) else publish(current.copy(leavePending = true))
            MusicEvent.LeaveHandled -> publish(current.copy(leavePending = false))
            is MusicEvent.Controls -> controls(event.visible)
            MusicEvent.Disconnect -> sessions.disconnect(session)
            MusicEvent.Retry -> sessions.retry(session)
            is MusicEvent.Transport -> transport.submit(session.transport.playerState(), event.event,
                { controls(true) }, delivery::offer) { result ->
                events.post {
                    diagnostics?.event("music.ui.feedback") {
                        "effect=$result expected=${state.value.session?.transport?.item} accepted=${state.value.session?.transport?.item == result.item}"
                    }
                    if (state.value.session?.transport?.item == result.item) {
                        if (result is TransportEffect.Transport) controls(true)
                        delivery.offer(result)
                    }
                }
            }
        }
    }

    private fun controls(visible: Boolean) = publish(state.value.copy(controls = visible))
}

private fun MusicUi.withPlayback(playback: MusicPlayback?): MusicUi {
    val showControls = when {
        playback == null -> false
        playback.transport.item != session?.transport?.item -> true
        else -> controls
    }
    return copy(session = playback, controls = showControls, leavePending = playback != null && leavePending)
}
