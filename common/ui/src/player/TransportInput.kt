package tv.airplay.player

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun Modifier.transportKeys(commands: PlayerButtons, event: (PlayerCommand) -> Unit): Modifier = onPreviewKeyEvent {
    if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val command = when (it.key) {
        Key.MediaPlayPause -> PlayerCommand.TogglePlayback.takeIf { commands.playPause }
        Key.MediaPlay -> PlayerCommand.SetPlaying(true).takeIf { commands.play }
        Key.MediaPause -> PlayerCommand.SetPlaying(false).takeIf { commands.pause }
        Key.MediaNext -> PlayerCommand.Skip(true).takeIf { commands.next }
        Key.MediaPrevious -> PlayerCommand.Skip(false).takeIf { commands.previous }
        Key.MediaFastForward -> PlayerCommand.Step(true).takeIf { commands.forward }
        Key.MediaRewind -> PlayerCommand.Step(false).takeIf { commands.rewind }
        else -> when (it.nativeKeyEvent.keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> PlayerCommand.Step(true).takeIf { commands.forward }
            android.view.KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> PlayerCommand.Step(false).takeIf { commands.rewind }
            else -> null
        }
    }
    if (command != null && (command is PlayerCommand.Step || it.nativeKeyEvent.repeatCount == 0)) event(command)
    command != null
}

val PlayerState.surfacePlaybackCommand: PlayerCommand?
    get() = when {
        commands.playPause -> PlayerCommand.TogglePlayback
        commands.pause && playing != false -> PlayerCommand.SetPlaying(false)
        commands.play && playing != true -> PlayerCommand.SetPlaying(true)
        else -> null
    }

@Composable
fun TransportTouchTarget(transport: PlayerState, visible: Boolean, focus: PanelFocus,
                        onControls: (Boolean) -> Unit, onTransport: (PlayerCommand) -> Unit, modifier: Modifier = Modifier) {
    val railFocusable = transport.railFocusable
    val surfaceAction = {
        val command = transport.surfacePlaybackCommand
        if (command != null && !transport.buffering) onTransport(command) else onControls(!visible)
    }
    Box(modifier.fillMaxSize().focusRequester(focus.surface)
        .focusProperties {
            if (visible) {
                down = if (railFocusable) focus.rail else focus.stop
                next = down
            }
        }.onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionCenter && it.nativeKeyEvent.repeatCount == 0) {
                surfaceAction()
                true
            } else if (it.type == KeyEventType.KeyDown && !visible &&
                (it.key == Key.DirectionUp || it.key == Key.DirectionDown ||
                    it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) {
                onControls(true)
                true
            } else false
        }.focusable()
        .semantics {
            contentDescription = "Управление трансляцией"
            onClick { surfaceAction(); true }
        }.playerTaps(transport.item, transport.commands.scan, surfaceAction) { onTransport(PlayerCommand.Step(it > 0)) })
}

@Composable
private fun Modifier.playerTaps(item: Long, seek: Boolean, toggle: () -> Unit, step: (Int) -> Unit): Modifier {
    val onToggle by rememberUpdatedState(toggle)
    val onStep by rememberUpdatedState(step)
    return pointerInput(item, seek) {
        coroutineScope {
            var pending: Job? = null
            var previousSide = 0
            var previousTime = 0L
            detectTapGestures { point ->
                val side = when {
                    !seek -> 0
                    point.x < size.width / 3f -> -1
                    point.x > size.width * 2f / 3f -> 1
                    else -> 0
                }
                val now = android.os.SystemClock.elapsedRealtime()
                pending?.cancel()
                when {
                    side == 0 -> onToggle()
                    side == previousSide && now - previousTime < SEEK_BURST_WINDOW_MS -> onStep(side)
                    else -> pending = launch { delay(SEEK_BURST_WINDOW_MS); onToggle() }
                }
                previousSide = side
                previousTime = now
            }
        }
    }
}
