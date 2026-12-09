package tv.airplay.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import tv.airplay.ui.Ice
import tv.airplay.ui.Ink
import tv.airplay.ui.Mint
import tv.airplay.ui.Muted
import tv.airplay.ui.Rail
import ui.generated.resources.Res
import ui.generated.resources.fast_forward
import ui.generated.resources.rewind

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun TimelineRow(
    transport: PlayerState, panel: PanelFocus, placement: PlayerPlacement, upFocus: FocusRequester,
    modifier: Modifier, music: Boolean, controlsVisible: Boolean, onInput: () -> Unit, event: (PlayerCommand) -> Unit,
) {
    val timeline = transport.timeline
    val buffering = transport.buffering
    val canScan = transport.commands.scan
    val television = placement.television
    val railFocusable = transport.railFocusable
    val focus = panel.rail
    val downFocus = panel.stop
    val canRewind = transport.commands.rewind
    val canForward = transport.commands.forward
    val canSeek = transport.commands.seek && timeline.interactive
    val fadeDuration = placement.hudDuration
    if (transport.live) {
        Box(modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
            Text("Прямой эфир", color = Muted, fontSize = 18.sp)
        }
        return
    }
    val duration = timeline.durationMs
    val position = timeline.positionMs
    if (duration == null && position == null) return
    val showStepButtons = music && !television && LocalConfiguration.current.smallestScreenWidthDp >= 600 &&
        canScan && !canSeek && duration != null && duration > 0 && position != null
    val rewindLabel = stringResource(Res.string.rewind)
    val forwardLabel = stringResource(Res.string.fast_forward)
    val controlsAlpha = animateFloatAsState(if (controlsVisible) 1f else 0f, tween(fadeDuration), label = "Панель шкалы")
    val label = (if (music && position != null && duration != null) Modifier.widthIn(min = 58.dp) else Modifier)
        .graphicsLayer { alpha = controlsAlpha.value }
        .then(if (controlsVisible) Modifier else Modifier.clearAndSetSemantics {})
    fun step(forward: Boolean): Boolean {
        if (buffering || !(if (forward) canForward else canRewind)) return false
        onInput()
        event(PlayerCommand.Step(forward))
        return true
    }
    Row(modifier.height(if (showStepButtons) 56.dp else 48.dp),
        horizontalArrangement = Arrangement.spacedBy(if (music) 12.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (showStepButtons) {
            Box(Modifier.size(56.dp)) {
                ControlVisibility(controlsVisible && canRewind, fadeDuration) {
                    PlayerButton(rewindLabel, "fast_rewind", enabled = !buffering) { step(false) }
                }
            }
        }
        val timeStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
        if (position != null) Text(clock(position), label, color = Muted, style = timeStyle, maxLines = 1, softWrap = false)
        if (duration != null && duration > 0 && position != null) {
            var drag by remember(duration, buffering) { mutableStateOf<Float?>(null) }
            var focused by remember { mutableStateOf(false) }
            LaunchedEffect(controlsVisible) {
                if (!controlsVisible) {
                    delay(fadeDuration.toLong())
                    focused = false
                }
            }
            val railModifier = if (television) {
                Modifier.focusRequester(focus).focusProperties { up = upFocus; down = downFocus }
                    .onFocusChanged { if (controlsVisible) focused = it.hasFocus }
                    .onPreviewKeyEvent { key ->
                        when (key.key) {
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (key.type == KeyEventType.KeyDown && key.nativeKeyEvent.repeatCount == 0) {
                                    (if (key.key == Key.DirectionUp) upFocus else downFocus).requestFocus()
                                }
                                true
                            }
                            Key.DirectionLeft, Key.DirectionRight -> {
                                if (!buffering && key.type == KeyEventType.KeyDown) {
                                    val forward = key.key == Key.DirectionRight
                                    if (if (forward) canForward else canRewind) event(PlayerCommand.Step(forward))
                                    else if (canSeek) {
                                        val delta = if (forward) SEEK_STEP_MS else -SEEK_STEP_MS
                                        event(PlayerCommand.Seek((position.toLong() + delta).coerceIn(0L, duration.toLong()).toInt()))
                                    }
                                }
                                true
                            }
                            else -> false
                        }
                    }.focusable(enabled = railFocusable && controlsVisible)
            } else Modifier
            val stepAction by rememberUpdatedState(::step)
            val relativeTouch = if (!television && !showStepButtons && !canSeek && canScan && controlsVisible && !buffering) {
                Modifier.pointerInput(Unit) {
                    detectTapGestures { stepAction(it.x >= size.width / 2f) }
                }.pointerInput(Unit) {
                    var distance = 0f
                    detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                        if (distance != 0f) stepAction(distance > 0f)
                    }) { change, amount -> change.consume(); distance += amount }
                }
            } else Modifier
            val info = if (!controlsVisible || canSeek) Modifier else Modifier.semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat().coerceIn(0f, duration.toFloat()), 0f..duration.toFloat())
                contentDescription = "${clock(position)} из ${clock(duration)}"
                if (!showStepButtons && !buffering && canScan) customActions = buildList {
                    if (canRewind) add(CustomAccessibilityAction(rewindLabel) { step(false) })
                    if (canForward) add(CustomAccessibilityAction(forwardLabel) { step(true) })
                }
            }
            Box(Modifier.weight(1f).height(48.dp).then(railModifier).then(relativeTouch).then(info)) {
                val fraction = (drag ?: position.toFloat()) / duration
                if (canSeek && controlsVisible) {
                    Slider(drag ?: position.toFloat().coerceIn(0f, duration.toFloat()), { drag = it; onInput() },
                        modifier = Modifier.fillMaxSize().focusProperties { canFocus = !television }
                            .onFocusChanged { if (!television) focused = it.hasFocus },
                        enabled = !buffering, valueRange = 0f..duration.toFloat(),
                        thumb = { Box(Modifier.size(12.dp)) },
                        track = { Box(Modifier.fillMaxWidth().height(4.dp)) },
                        onValueChangeFinished = { drag?.let { event(PlayerCommand.Seek(it.toInt())) }; drag = null })
                }
                PlaybackRail(fraction, canSeek || canScan && !showStepButtons, focused, controlsAlpha, Modifier.fillMaxSize())
            }
            Text("−${clock((duration - position).coerceAtLeast(0))}", label, color = Muted, style = timeStyle,
                maxLines = 1, softWrap = false, textAlign = TextAlign.End)
        } else if (duration != null) Text("Длительность ${clock(duration)}", label, color = Muted, style = timeStyle)
        if (showStepButtons) {
            Box(Modifier.size(56.dp)) {
                ControlVisibility(controlsVisible && canForward, fadeDuration) {
                    PlayerButton(forwardLabel, "fast_forward", enabled = !buffering) { step(true) }
                }
            }
        }
    }
}

@Composable
private fun PlaybackRail(fraction: Float, showThumb: Boolean, focused: Boolean, controlsAlpha: State<Float>,
                         modifier: Modifier) {
    Canvas(modifier) {
        val radius = minOf(6.dp.toPx(), size.width / 2)
        val start = center.copy(x = radius)
        val end = center.copy(x = size.width - radius)
        val thumb = center.copy(x = start.x + (end.x - start.x) * fraction.coerceIn(0f, 1f))
        val alpha = controlsAlpha.value
        val quiet = 1f - alpha
        drawLine(Ice.copy(alpha = .18f * quiet), start, end, 2.dp.toPx(), cap = StrokeCap.Round)
        if (thumb.x > start.x) drawLine(Mint.copy(alpha = .48f * quiet), start, thumb, 2.dp.toPx(), cap = StrokeCap.Round)
        drawLine(Rail.copy(alpha = alpha), start, end, 4.dp.toPx(), cap = StrokeCap.Round)
        if (thumb.x > start.x) drawLine(Mint.copy(alpha = alpha), start, thumb, 4.dp.toPx(), cap = StrokeCap.Round)
        if (showThumb && focused) {
            drawCircle(Ink.copy(alpha = alpha), 11.dp.toPx(), thumb)
            drawCircle(Mint.copy(alpha = alpha), 11.dp.toPx(), thumb, style = Stroke(2.dp.toPx()))
        }
        if (showThumb) drawCircle(Mint.copy(alpha = alpha), radius, thumb)
    }
}

private fun clock(milliseconds: Int): String {
    val seconds = milliseconds / 1_000
    val minutes = seconds / 60
    val prefix = if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}" else minutes.toString()
    return "$prefix:${(seconds % 60).toString().padStart(2, '0')}"
}
