package tv.airplay.video.presentation.player

import tv.airplay.player.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import tv.airplay.presentation.TransportEffect
import tv.airplay.ui.AirPlayGlyph
import tv.airplay.ui.Ice
import tv.airplay.ui.LocalScreenBrand
import tv.airplay.domain.FrameSize
import tv.airplay.domain.Mode
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.SurfaceOutput

@Composable
fun SurfacePlayer(
    route: SessionRoute, frame: FrameSize?, output: SurfaceOutput,
    transport: PlayerState, effects: Flow<TransportEffect>, visible: Boolean,
    sender: String, senderApp: String?,
    onControls: (Boolean) -> Unit, onCommand: (PlayerCommand) -> Unit, onDisconnect: () -> Unit,
    title: String, attachSurface: Boolean = true, cover: (@Composable BoxScope.() -> Unit)? = null,
) {
    val focus = remember { PanelFocus() }
    var input by remember(transport.item) { mutableLongStateOf(0L) }
    val send: (PlayerCommand) -> Unit = { command ->
        if (!transport.buffering && transport.supports(command)) {
            onControls(true)
            onCommand(command)
        }
    }
    val keys = if (cover == null) Modifier.transportKeys(transport.commands, send) else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).then(keys).onPreviewKeyEvent {
        if (visible && it.type == KeyEventType.KeyDown) input = android.os.SystemClock.elapsedRealtime()
        false
    }) {
        if (attachSurface) PlayerSurface(route, frame, output, Modifier.align(Alignment.Center))
        if (cover != null) {
            cover()
            LocalScreenBrand.current()
            return@BoxWithConstraints
        }
        val placement = placement(focus, transport, false)
        val commands = transport.commands
        val primary = if (transport.surfacePlaybackCommand != null) focus.surface else focus.stop
        val aboveRail = when {
            primary == focus.surface -> focus.surface
            commands.previous && !transport.buffering -> focus.previous
            commands.next && !transport.buffering -> focus.next
            else -> focus.stop
        }
        TransportTouchTarget(transport, visible, focus, onControls, send, Modifier.focusProperties {
            if (visible) {
                if (commands.previous && !transport.buffering) left = focus.previous
                if (commands.next && !transport.buffering) right = focus.next
                if (transport.railFocusable) up = focus.rail
                down = placement.downFocus
            }
        })
        ControlVisibility(visible, placement.hudDuration) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .64f))) {
                LocalScreenBrand.current()
                if (title.isNotBlank()) Text(title, color = Ice, fontSize = if (placement.portrait) 32.sp else 42.sp,
                    lineHeight = if (placement.portrait) 36.sp else 47.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = placement.horizontal + 56.dp, vertical = placement.bottom))
                if (commands.previous) PlayerButton("Предыдущая серия", "arrow_back",
                    Modifier.align(Alignment.CenterStart).padding(start = placement.horizontal).focusRequester(focus.previous)
                        .focusProperties { down = placement.downFocus; up = primary; right = primary },
                    enabled = !transport.buffering) {
                    send(PlayerCommand.Skip(false))
                }
                if (commands.next) PlayerButton("Следующая серия", "arrow_forward",
                    Modifier.align(Alignment.CenterEnd).padding(end = placement.horizontal).focusRequester(focus.next)
                        .focusProperties { down = placement.downFocus; up = primary; left = primary },
                    enabled = !transport.buffering) {
                    send(PlayerCommand.Skip(true))
                }
            }
        }
        ControlVisibility(visible, placement.hudDuration, Modifier.align(Alignment.BottomCenter)
            .padding(horizontal = placement.horizontal).padding(bottom = placement.bottom + 68.dp)) {
            TimelineRow(transport, focus, placement, aboveRail, Modifier.fillMaxWidth(), music = false,
                controlsVisible = true, onInput = { input = android.os.SystemClock.elapsedRealtime() }, event = send)
        }
        ControlVisibility(visible, placement.hudDuration, Modifier.align(Alignment.BottomCenter)) {
            SourceAndStop(if (route.mode == Mode.MIRROR) AirPlayGlyph.Mirror else AirPlayGlyph.Video, sender, senderApp, focus.stop,
                if (transport.railFocusable) focus.rail else aboveRail,
                Modifier.fillMaxWidth().padding(start = placement.horizontal, end = placement.horizontal, bottom = placement.bottom),
                true, placement.hudDuration, onDisconnect)
        }
        TransportOverlay(transport, effects, visible, (transport.playing != false || !commands.playPause) && !transport.buffering,
            { onControls(false) }, input, Modifier.align(Alignment.Center))
        LaunchedEffect(placement.television, visible) {
            if (placement.television) {
                if (!visible) delay(placement.hudDuration.toLong())
                (if (visible) primary else focus.surface).requestFocus()
            }
        }
    }
}
