package tv.airplay.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import tv.airplay.presentation.TransportEffect
import tv.airplay.ui.Busy
import tv.airplay.ui.Ice
import tv.airplay.ui.Symbol
import tv.airplay.ui.reducedMotion

@Composable
fun TransportOverlay(
    ui: PlayerState, effects: Flow<TransportEffect>, controls: Boolean, autoHide: Boolean,
    onHide: () -> Unit, lastInput: Long, modifier: Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pulse by remember(ui.item) { mutableStateOf<PlayerFeedback?>(null) }
    var pulseAt by remember(ui.item) { mutableStateOf(0L) }
    var stepPulse by remember(ui.item) { mutableStateOf(false) }
    val timelineForPreview by rememberUpdatedState(ui.timeline)
    LaunchedEffect(effects, lifecycle, ui.item) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previewId: Long? = null
            var stepAt = 0L
            var stepOrigin: PlayerTimeline? = null
            var requestedDelta = 0L
            effects.collect { effect ->
                if (effect.item != ui.item) return@collect
                when (effect) {
                    is TransportEffect.SeekPreview -> {
                        val now = android.os.SystemClock.elapsedRealtime()
                        val accumulates = effect.step && timelineForPreview.accumulatesStep(effect.deltaMs > 0)
                        if (!accumulates || stepOrigin == null || now - stepAt >= SEEK_BURST_WINDOW_MS) {
                            requestedDelta = 0
                            stepOrigin = timelineForPreview.takeIf { accumulates }
                        }
                        requestedDelta += effect.deltaMs
                        stepAt = now
                        previewId = effect.id
                        stepPulse = effect.step
                        val from = stepOrigin?.positionMs
                        val duration = stepOrigin?.durationMs
                        val delta = if (from != null && duration != null) {
                            val start = from.coerceIn(0, duration)
                            (start + requestedDelta).coerceIn(0L, duration.toLong()) - start
                        } else requestedDelta
                        pulse = delta.takeIf { it != 0L }?.let {
                            PlayerFeedback(PlayerAction.seek(it > 0),
                                it.takeIf { !effect.step || timelineForPreview.accumulatesStep(it > 0) }
                                    ?.coerceIn(Int.MIN_VALUE.toLong() + 1, Int.MAX_VALUE.toLong())?.toInt())
                        }
                        pulseAt = now
                    }
                    is TransportEffect.SeekResult -> if (previewId == effect.id && effect.feedback == null) {
                        pulse = null
                    }
                    is TransportEffect.Transport -> {
                        previewId = null
                        stepOrigin = null
                        stepPulse = false
                        pulse = effect.feedback
                        pulseAt = android.os.SystemClock.elapsedRealtime()
                    }
                }
            }
        }
    }
    LaunchedEffect(ui.timeline.accumulatesForward, ui.timeline.accumulatesBackward) {
        val active = pulse
        if (stepPulse && active?.deltaMs != null && !ui.timeline.accumulatesStep(active.deltaMs > 0)) {
            pulse = active.copy(deltaMs = null)
        }
    }
    LaunchedEffect(pulseAt) {
        delay(700)
        pulse = null
    }

    val hide by rememberUpdatedState(onHide)
    LaunchedEffect(controls, autoHide, pulseAt, ui.item, lastInput) {
        if (controls && autoHide) { delay(5_000); hide() }
    }
    if (ui.buffering && pulse == null) Busy("Буферизация", modifier)
    pulse?.let { TransportPulse(it, pulseAt, modifier) }
}

private fun PlayerTimeline.accumulatesStep(forward: Boolean) =
    if (forward) accumulatesForward else accumulatesBackward

@Composable
private fun TransportPulse(feedback: PlayerFeedback, time: Long, modifier: Modifier) {
    val reduced = reducedMotion()
    val progress = remember { Animatable(0f) }
    val ease = remember { CubicBezierEasing(0f, 0f, .58f, 1f) }
    LaunchedEffect(time, reduced) {
        if (reduced) progress.snapTo(.5f) else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(700, easing = androidx.compose.animation.core.LinearEasing))
        }
    }
    Column(modifier.size(80.dp).graphicsLayer {
        val phase = progress.value
        val rise = ease.transform((phase / .18f).coerceIn(0f, 1f))
        val fall = ease.transform(((phase - .65f) / .35f).coerceIn(0f, 1f))
        alpha = minOf(rise, 1f - fall)
        val scale = when {
            phase < .18f -> .86f + .14f * rise
            phase <= .65f -> 1f
            else -> 1f + .08f * fall
        }
        scaleX = scale
        scaleY = scale
    }.background(Color(0xf019201e), CircleShape),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Symbol(when (feedback.action) {
            PlayerAction.PLAY -> "play_arrow"
            PlayerAction.PAUSE -> "pause"
            PlayerAction.SEEK_BACKWARD -> "fast_rewind"
            PlayerAction.SEEK_FORWARD -> "fast_forward"
            PlayerAction.PREVIOUS -> "skip_previous"
            PlayerAction.NEXT -> "skip_next"
        }, Modifier.size(38.dp))
        feedback.deltaMs?.let {
            val seconds = kotlin.math.abs(it) / 1_000
            if (seconds > 0) Text("${if (it < 0) "−" else "+"}$seconds с", color = Ice, fontSize = 14.sp)
        }
    }
}
