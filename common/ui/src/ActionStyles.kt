package tv.airplay.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.style.CommonStyle
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.StyleResolver
import androidx.compose.foundation.style.disabled
import androidx.compose.foundation.style.hovered
import androidx.compose.foundation.style.pressed
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.stylePropertyOf
import androidx.compose.foundation.style.styleResolver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal val PrimaryPressed = Color(0xff8bd5b6)
internal val PrimaryHovered = Color(0xffb1f1d6)
internal val ControlPressed = Color(0xff464f49)
internal val ControlHovered = Color(0xff3a433d)

@OptIn(ExperimentalFoundationStyleApi::class)
private val ActionFill = stylePropertyOf("PaperplaneActionFill") { Control }

@OptIn(ExperimentalFoundationStyleApi::class)
private val PrimaryAction = CommonStyle {
    ActionFill.provide(Mint)
    hovered { ActionFill.provide(PrimaryHovered) }
    pressed { ActionFill.provide(PrimaryPressed) }
    disabled { ActionFill.provide(Control) }
}

@OptIn(ExperimentalFoundationStyleApi::class)
private val SecondaryAction = CommonStyle {
    ActionFill.provide(Control)
    hovered { ActionFill.provide(ControlHovered) }
    pressed { ActionFill.provide(ControlPressed) }
}

@OptIn(ExperimentalFoundationStyleApi::class)
private val PlayerAction = CommonStyle {
    ActionFill.provide(Color.Transparent)
    hovered { ActionFill.provide(ControlHovered) }
    pressed { ActionFill.provide(ControlPressed) }
    disabled { ActionFill.provide(Control) }
}

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
internal fun rememberActionBackground(
    interaction: MutableInteractionSource,
    primary: Boolean,
    enabled: Boolean,
    transparent: Boolean = false,
): Modifier {
    val style = when {
        primary -> PrimaryAction
        transparent -> PlayerAction
        else -> SecondaryAction
    }
    val state = rememberUpdatedStyleState(interaction) { it.isEnabled = enabled }
    val resolver = remember(style, state) { StyleResolver(style, state) }
    return Modifier.styleResolver(resolver).drawBehind {
        drawRect(resolver.resolve { ActionFill.value })
    }
}

@OptIn(ExperimentalFoundationStyleApi::class)
private val SwitchTrack = stylePropertyOf("PaperplaneSwitchTrack") { Rail }

@OptIn(ExperimentalFoundationStyleApi::class)
private val SwitchThumb = stylePropertyOf("PaperplaneSwitchThumb") { Ice }

@OptIn(ExperimentalFoundationStyleApi::class)
private val SwitchChecked = CommonStyle {
    SwitchTrack.provide(Mint)
    SwitchThumb.provide(OnMint)
}

@OptIn(ExperimentalFoundationStyleApi::class)
private val SwitchUnchecked = CommonStyle {}

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
internal fun rememberSwitchTrack(checked: Boolean, interaction: MutableInteractionSource, position: () -> Float): Modifier {
    val style = if (checked) SwitchChecked else SwitchUnchecked
    val state = rememberUpdatedStyleState(interaction) { it.isEnabled = true }
    val resolver = remember(style, state) { StyleResolver(style, state) }
    return Modifier.styleResolver(resolver).drawBehind {
        drawRoundRect(resolver.resolve { SwitchTrack.value }, cornerRadius = CornerRadius(size.height / 2))
        drawCircle(resolver.resolve { SwitchThumb.value }, radius = 8.dp.toPx(),
            center = Offset(13.dp.toPx() + 18.dp.toPx() * position(), size.height / 2))
    }
}
