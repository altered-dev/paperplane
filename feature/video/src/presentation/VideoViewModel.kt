package tv.airplay.video.presentation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import tv.airplay.domain.Mode
import tv.airplay.player.PlayerCommand
import tv.airplay.presentation.ScreenEvents
import tv.airplay.presentation.TransientFeedback
import tv.airplay.presentation.TransportEffect
import tv.airplay.presentation.TransportFeedback
import tv.airplay.video.data.VideoRepository
import tv.airplay.video.Video
import tv.airplay.video.domain.controller.VideoController
import tv.airplay.video.domain.VideoSession
import tv.airplay.video.domain.VideoStatus

internal data class VideoUi(val session: VideoSession? = null, val controls: Boolean = false)
internal sealed interface VideoEvent {
    data object Back : VideoEvent
    data class Controls(val visible: Boolean) : VideoEvent
    data class Transport(val event: PlayerCommand) : VideoEvent
    data object Retry : VideoEvent
    data object Replay : VideoEvent
    data object Disconnect : VideoEvent
}

@HiltViewModel(assistedFactory = VideoViewModel.Factory::class)
internal class VideoViewModel(private val sessions: VideoRepository) :
    ViewModel() {
    @AssistedInject
    constructor(@Assisted key: Video, controller: VideoController) : this(VideoRepository(key.route, controller))

    @AssistedFactory
    interface Factory {
        fun create(key: Video): VideoViewModel
    }

    private val current = MutableStateFlow(VideoUi())
    private val events = ScreenEvents(viewModelScope)
    private val delivery = TransientFeedback<TransportEffect>()
    val state = current.asStateFlow()
    val effects = delivery.effects

    fun handleEvent(event: VideoEvent) = events.post { onEvent(event) }
    override fun onCleared() = events.close()

    private fun publish(next: VideoUi) { current.value = next }
    private val transport = TransportFeedback(
        execute = { item, command, complete ->
            sessions.execute(item, command.mediaCommand()) { complete(it?.playerFeedback()) }
        },
        previewSeek = sessions.route.mode == Mode.VIDEO,
    )

    init {
        viewModelScope.launch {
            sessions.playback.collect { session ->
                events.latest {
                    val current = state.value
                    val sameItem = session != null && session.transport.item == current.session?.transport?.item
                    publish(VideoUi(session, sameItem && current.controls))
                }
            }
        }
    }

    private fun onEvent(event: VideoEvent) {
        val current = state.value
        val session = current.session ?: return
        when (event) {
            VideoEvent.Back -> if (current.controls && session.status == VideoStatus.Ready) controls(false)
                else sessions.disconnect(session)
            is VideoEvent.Controls -> controls(event.visible)
            VideoEvent.Disconnect -> sessions.disconnect(session)
            VideoEvent.Retry -> sessions.retry(session)
            VideoEvent.Replay -> sessions.replay(session)
            is VideoEvent.Transport -> if (session.status == VideoStatus.Ready) transport.submit(session.transport.playerState(), event.event,
                { controls(true) }, delivery::offer) { result ->
                events.post {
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
