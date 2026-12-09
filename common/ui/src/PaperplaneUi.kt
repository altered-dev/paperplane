package tv.airplay.ui

import android.graphics.Paint
import android.graphics.RectF

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.Font
import ui.generated.resources.Res
import ui.generated.resources.pp_manrope
import kotlin.math.roundToInt

val Ink = Color(0xff151717)
val Mint = Color(0xff9de8ca)
val Ice = Color(0xffedf7f2)
val Muted = Ice.copy(alpha = .79f)
val Control = Color(0xff303533)
val OnMint = Color(0xff15251e)
val Rail = Color(0xff56615b)
private val LocalReducedMotion = compositionLocalOf { false }
@Composable
fun PaperplaneTheme(inputPanel: Boolean = false, content: @Composable () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scaleKey = android.provider.Settings.Global.ANIMATOR_DURATION_SCALE
    fun reduce() = android.provider.Settings.Global.getFloat(resolver, scaleKey, 1f) == 0f
    var reduced by remember(resolver) { mutableStateOf(reduce()) }
    DisposableEffect(resolver) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = reduce() }
        }
        resolver.registerContentObserver(android.provider.Settings.Global.getUriFor(scaleKey), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val regular = Font(Res.font.pp_manrope, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400)))
    val medium = Font(Res.font.pp_manrope, ButtonLabelWeight, variationSettings = FontVariation.Settings(FontVariation.weight(500)))
    val semibold = Font(Res.font.pp_manrope, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600)))
    val font = remember(regular, medium, semibold) { FontFamily(regular, medium, semibold) }
    val body = TextStyle(fontFamily = font, fontWeight = FontWeight.Normal,
        platformStyle = PlatformTextStyle(includeFontPadding = false))
    val heading = body.copy(fontWeight = FontWeight.SemiBold)
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Mint, onPrimary = Ink, background = Ink, onBackground = Ice,
            surface = Ink, onSurface = Ice, secondary = Muted),
        typography = Typography(
            headlineLarge = heading.copy(fontSize = 52.sp, lineHeight = 58.sp),
            titleMedium = heading.copy(fontSize = 24.sp, lineHeight = 29.sp),
            bodyLarge = body.copy(fontSize = 24.sp, lineHeight = 36.sp),
            labelLarge = body.copy(fontSize = 19.sp, lineHeight = 24.sp),
        ),
        content = {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                if (isTv()) TvDesignViewport(inputPanel, content) else content()
            }
        },
    )
}

@Composable
private fun TvDesignViewport(inputPanel: Boolean, content: @Composable () -> Unit) {
    val systemDensity = LocalDensity.current
    BoxWithConstraints(if (inputPanel) Modifier.fillMaxWidth() else Modifier.fillMaxSize()) {
        val widthScale = constraints.maxWidth / 1280f
        val designScale = if (inputPanel) widthScale else minOf(widthScale, constraints.maxHeight / 720f)
        val density = if (designScale > 0f) Density(designScale, systemDensity.fontScale) else systemDensity
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

@Composable
fun isTv(): Boolean =
    LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

@Composable
fun reducedMotion(): Boolean = LocalReducedMotion.current

@Composable
fun PaperplaneBackdrop(modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    val reduced = reducedMotion()
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val frame = produceState<BackdropGrid.Frame?>(null, bounds, density, lifecycle, reduced) {
        if (bounds.width <= 0 || bounds.height <= 0) return@produceState
        val grid = withContext(Dispatchers.Default) { BackdropGrid(bounds, density) }
        if (reduced) {
            value = withContext(Dispatchers.Default) { grid.frame(0) }
            return@produceState
        }
        var tick = 0
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val start = android.os.SystemClock.elapsedRealtime()
                value = withContext(Dispatchers.Default) { grid.frame(tick) }
                tick = (tick + 1) % BackdropGrid.LOOP_TICKS
                delay((110 - (android.os.SystemClock.elapsedRealtime() - start)).coerceAtLeast(1))
            }
        }
    }
    Box(modifier.fillMaxSize().onSizeChanged { bounds = it }.background(Ink).drawWithCache {
        val dimensions = IntSize(size.width.roundToInt(), size.height.roundToInt())
        val destination = RectF(0f, 0f, size.width, size.height)
        val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xffb8c0ba.toInt() }
        onDrawBehind {
            val current = frame.value ?: return@onDrawBehind
            if (current.bounds == dimensions) drawIntoCanvas {
                it.nativeCanvas.drawBitmap(current.mask, null, destination, tint)
            }
        }
    })
}

@Composable
fun Action(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val background = rememberActionBackground(interaction, primary, enabled)
    val text = if (primary && enabled) OnMint else Ice
    Box(
        modifier.heightIn(min = 56.dp).focusRing(focused && isTv(), 28).clip(CircleShape)
            .then(background)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, textAlign = TextAlign.Center, color = if (enabled) text else text.copy(alpha = .45f),
            fontWeight = ButtonLabelWeight, style = MaterialTheme.typography.labelLarge)
    }
}

fun Modifier.paperplaneTextField(focused: Boolean): Modifier =
    focusRing(focused, radius = 9, bottomRadius = 2)
        .background(Color(0xff24332d), RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
        .drawBehind {
            val y = size.height - 1.dp.toPx()
            drawLine(Mint, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
        }

fun Modifier.focusRing(focused: Boolean, radius: Int, bottomRadius: Int = radius,
                       opacity: () -> Float = { 1f }): Modifier = drawBehind {
    if (focused) {
        val alpha = opacity()
        if (alpha <= 0f) return@drawBehind
        val ring = Mint.copy(alpha = alpha)
        val gap = 5.dp.toPx()
        val top = CornerRadius(radius.dp.toPx() + gap)
        val bottom = CornerRadius(bottomRadius.dp.toPx() + gap)
        if (top == bottom) {
            drawRoundRect(ring, Offset(-gap, -gap), Size(size.width + gap * 2, size.height + gap * 2),
                top, style = Stroke(2.dp.toPx()))
        } else {
            val outline = Path().apply {
                addRoundRect(RoundRect(-gap, -gap, size.width + gap, size.height + gap, top, top, bottom, bottom))
            }
            drawPath(outline, ring, style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
fun Busy(label: String, modifier: Modifier = Modifier) {
    val reduced = reducedMotion()
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduced) {
        if (!reduced) {
            val start = androidx.compose.runtime.withFrameNanos { it }
            while (true) androidx.compose.runtime.withFrameNanos { frame ->
                rotation = ((frame - start) % 1_150_000_000) / 1_150_000_000f * 360f
            }
        }
    }
    Canvas(modifier.size(58.dp).semantics { contentDescription = label }) {
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Butt)
        val inset = stroke.width / 2
        val bounds = Size(size.width - stroke.width, size.height - stroke.width)
        drawArc(Color(0xff3e5149), 0f, 360f, false, Offset(inset, inset), bounds, style = stroke)
        drawArc(Mint, -135f + rotation, 180f, false, Offset(inset, inset), bounds, style = stroke)
    }
}

enum class MessageLayout { Standard, LongDescription, ShortDescription, TitleOnly }

@Composable
fun Message(
    title: String,
    description: String?,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>? = null,
    layout: MessageLayout = MessageLayout.Standard,
    initialFocus: Boolean = true,
) {
    val initial = remember { FocusRequester() }
    val television = isTv()
    LaunchedEffect(television, initialFocus) { if (television && initialFocus) initial.requestFocus() }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = if (television) 64.dp else 36.dp)) {
        val narrow = maxWidth < 520.dp
        val standardTv = television && maxWidth >= 1100.dp && LocalDensity.current.fontScale <= 1f
        val center = maxHeight / 2
        if (standardTv) {
            val headingTop = when (layout) {
                MessageLayout.Standard -> center - 120.dp
                MessageLayout.LongDescription -> center - 117.dp
                MessageLayout.ShortDescription -> center - 98.dp
                MessageLayout.TitleOnly -> center - 66.dp
            }
            val descriptionTop = when (layout) {
                MessageLayout.Standard -> center - 52.dp
                MessageLayout.LongDescription -> center - 48.dp
                else -> center - 36.dp
            }
            val actionsTop = when (layout) {
                MessageLayout.Standard -> center + 53.dp
                MessageLayout.LongDescription -> center + 54.dp
                else -> center + 55.dp
            }
            Box(Modifier.align(Alignment.TopCenter).padding(top = headingTop)) {
                Heading(title, if (layout == MessageLayout.TitleOnly) 42 else null)
            }
            if (description != null) Text(
                description, modifier = Modifier.align(Alignment.TopCenter).padding(top = descriptionTop),
                color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            )
            Row(Modifier.align(Alignment.TopCenter).padding(top = actionsTop), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Action(primary.first, primary.second, Modifier.focusRequester(initial), primary = true)
                secondary?.let { Action(it.first, it.second) }
            }
            return@BoxWithConstraints
        }
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 840.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Heading(title)
            if (description != null) {
                Spacer(Modifier.height(14.dp))
                Text(description, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(24.dp))
            if (narrow) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Action(primary.first, primary.second, Modifier.focusRequester(initial), primary = true)
                    secondary?.let { Action(it.first, it.second) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action(primary.first, primary.second, Modifier.focusRequester(initial), primary = true)
                    secondary?.let { Action(it.first, it.second) }
                }
            }
        }
    }
}

@Composable
fun Heading(title: String, size: Int? = null) {
    val compact = !isTv() && LocalConfiguration.current.screenWidthDp < 900
    Text(title, color = Ice, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge,
        fontSize = size?.sp ?: if (compact) 42.sp else 52.sp, lineHeight = size?.sp ?: if (compact) 49.sp else 58.sp)
}

