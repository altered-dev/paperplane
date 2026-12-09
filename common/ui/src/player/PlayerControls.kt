package tv.airplay.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.airplay.ui.AirPlayGlyph
import tv.airplay.ui.AirPlayIcon
import tv.airplay.ui.Ice
import tv.airplay.ui.Muted
import tv.airplay.ui.OnMint
import tv.airplay.ui.Symbol
import tv.airplay.ui.rememberActionBackground
import tv.airplay.ui.focusRing

@Composable
fun ControlVisibility(visible: Boolean, duration: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, modifier, enter = fadeIn(tween(duration)), exit = fadeOut(tween(duration))) { content() }
}

@Composable
fun SourceAndStop(glyph: AirPlayGlyph, sender: String, senderApp: String?, focus: FocusRequester, upFocus: FocusRequester,
                          modifier: Modifier, showStop: Boolean, fadeDuration: Int, stop: () -> Unit) {
    Row(modifier.height(56.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            val source = listOfNotNull(sender.takeIf { it.isNotEmpty() }, senderApp).joinToString(" · ")
            if (source.isNotEmpty()) {
                AirPlayIcon(glyph, Modifier.size(20.dp), Ice)
                Text(source, color = Muted, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        ControlVisibility(showStop, fadeDuration) {
            PlayerButton("Отключиться", "stop", Modifier.focusRequester(focus)
                .focusProperties { up = upFocus; previous = upFocus }, variant = PlayerButtonVariant.Disconnect, onClick = stop)
        }
    }
}

enum class PlayerButtonVariant { Transport, Disconnect }

@Composable
fun PlayerButton(
    label: String,
    glyph: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusable: Boolean = true,
    variant: PlayerButtonVariant = PlayerButtonVariant.Transport,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val primary = variant == PlayerButtonVariant.Disconnect
    val background = rememberActionBackground(interaction, primary, enabled, transparent = true)
    Box(modifier.size(56.dp).focusProperties { canFocus = focusable }.focusRing(focused, 28).clip(CircleShape)
        .then(background)
        .clickable(interaction, null, enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Symbol(glyph, Modifier.size(if (primary) 32.dp else 30.dp),
            if (!enabled) Muted.copy(alpha = .45f) else if (primary) OnMint else Ice)
    }
}
