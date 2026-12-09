package tv.airplay.ui

import androidx.compose.ui.text.AnnotatedString
import org.jetbrains.compose.resources.stringResource
import ui.generated.resources.Res
import ui.generated.resources.cancel
import ui.generated.resources.enter_code
import ui.generated.resources.request_code
import ui.generated.resources.scan_qr_code

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ButtonLabelWeight = FontWeight.Medium

@Composable
fun waitingHeadingStyle(wide: Boolean) = MaterialTheme.typography.headlineLarge.copy(
    fontSize = if (wide) 39.sp else 32.sp,
    lineHeight = if (wide) 57.sp else 44.sp,
)

@Composable
fun PairingCodeScreen(code: String, instruction: AnnotatedString, modifier: Modifier = Modifier, onCancel: () -> Unit) {
    val initial = remember { FocusRequester() }
    val television = isTv()
    LaunchedEffect(television) { if (television) initial.requestFocus() }
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        val cardWidth = minOf(500.dp, maxWidth)
        val exactTv = television && maxWidth >= 1120.dp
        val portrait = !television && maxHeight > maxWidth
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.height(42.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.enter_code), color = Muted, style = MaterialTheme.typography.titleMedium)
            }
            Box(Modifier.width(cardWidth).height(if (portrait) 150.dp else if (exactTv) 125.dp else 110.dp)
                .background(Color(0xff2b302e), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                Text(code, color = Ice, fontSize = if (portrait) (256f / 3).sp else 64.sp,
                    lineHeight = if (portrait) 104.sp else 80.sp, letterSpacing = 4.sp,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
            }
            Box(Modifier.heightIn(min = 46.dp), contentAlignment = Alignment.Center) {
                Text(
                    instruction,
                    color = Muted, textAlign = TextAlign.Center, fontSize = if (portrait) 21.sp else 24.sp,
                )
            }
            Box(Modifier.height(82.dp), contentAlignment = Alignment.Center) {
                Action(stringResource(Res.string.cancel), onCancel, Modifier.focusRequester(initial), primary = true)
            }
        }
    }
}

@Composable
fun LabeledSwitch(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    glyph: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val reduced = reducedMotion()
    val easing = remember { CubicBezierEasing(.25f, .1f, .25f, 1f) }
    val position by animateFloatAsState(
        if (checked) 1f else 0f,
        tween(if (reduced) 0 else 200, easing = easing),
        label = "Switch thumb",
    )
    val track = rememberSwitchTrack(checked, interaction) { position }
    Row(
        modifier.onFocusChanged { focused = it.isFocused }.focusRing(focused, 10)
            .toggleable(checked, interaction, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
            .height(52.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (glyph != null) Symbol(glyph, Modifier.size(22.dp), Muted)
        Text(label, fontWeight = ButtonLabelWeight, fontSize = 18.sp, color = Ice)
        Box(Modifier.size(width = 44.dp, height = 26.dp).then(track))
    }
}

val RequestCodeLabel = Res.string.request_code
val ScanQrCodeLabel = Res.string.scan_qr_code
