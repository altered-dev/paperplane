package tv.airplay.player

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.airplay.ui.isTv
import tv.airplay.ui.reducedMotion

data class PlayerPlacement(
    val television: Boolean,
    val portrait: Boolean,
    val horizontal: Dp,
    val bottom: Dp,
    val hudDuration: Int,
    val primaryAvailable: Boolean,
    val primaryFocus: FocusRequester,
    val previousFocus: FocusRequester,
    val nextFocus: FocusRequester,
    val downFocus: FocusRequester,
)

class PanelFocus(
    val surface: FocusRequester = FocusRequester(),
    val stop: FocusRequester = FocusRequester(),
    val rail: FocusRequester = FocusRequester(),
    val primary: FocusRequester = FocusRequester(),
    val previous: FocusRequester = FocusRequester(),
    val next: FocusRequester = FocusRequester(),
)

val PlayerState.railFocusable: Boolean get() = !live && timeline.positionMs != null &&
    (timeline.durationMs ?: 0) > 0 && (commands.scan || timeline.interactive && (commands.seek || buffering))

@Composable
fun BoxWithConstraintsScope.placement(focus: PanelFocus, transport: PlayerState, primaryAvailable: Boolean): PlayerPlacement {
    val television = isTv()
    return PlayerPlacement(television, !television && maxHeight > maxWidth,
        if (television) 64.dp else maxWidth * .05f, if (television) 36.dp else maxHeight * .05f,
        if (reducedMotion()) 0 else 180, primaryAvailable, focus.primary, focus.previous, focus.next,
        if (transport.railFocusable) focus.rail else focus.stop)
}
