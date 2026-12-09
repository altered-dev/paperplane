package tv.airplay.music.presentation

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import tv.airplay.player.PlayerCommand
import tv.airplay.music.Music
import tv.airplay.music.blurArtwork
import tv.airplay.music.platform.ArtworkSource
import tv.airplay.music.platform.MusicDiagnostics
import tv.airplay.music.domain.controller.MusicPlayback
import tv.airplay.player.ControlVisibility
import tv.airplay.ui.LocalScreenBrand
import tv.airplay.player.PanelFocus
import tv.airplay.player.PlayerButton
import tv.airplay.player.PlayerPlacement
import tv.airplay.player.SourceAndStop
import tv.airplay.player.TimelineRow
import tv.airplay.player.TransportOverlay
import tv.airplay.player.TransportTouchTarget
import tv.airplay.player.placement
import tv.airplay.player.railFocusable
import tv.airplay.player.transportKeys
import tv.airplay.presentation.TransportEffect
import tv.airplay.ui.AirPlayGlyph
import tv.airplay.ui.Busy
import tv.airplay.ui.Control
import tv.airplay.ui.Ice
import tv.airplay.ui.Message
import tv.airplay.ui.MessageLayout
import tv.airplay.ui.Mint
import tv.airplay.ui.Muted
import tv.airplay.ui.PaperplaneBackdrop
import tv.airplay.ui.Symbol
import tv.airplay.ui.focusRing
import tv.airplay.ui.isTv
import tv.airplay.ui.reducedMotion

@Composable
internal fun MusicScreen(
    key: Music,
    onEvent: (MusicEvent) -> Unit,
    ui: MusicUi,
    effects: Flow<TransportEffect>,
    source: ArtworkSource,
    diagnostics: MusicDiagnostics?,
    leave: () -> Unit,
) {
    BackHandler { onEvent(MusicEvent.Back) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ui.leavePending, lifecycle) {
        if (ui.leavePending) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            leave()
            onEvent(MusicEvent.LeaveHandled)
        }
    }
    val session = ui.session
    val focus = remember { PanelFocus() }
    var input by remember(session?.transport?.item) { mutableLongStateOf(0L) }
    val send = { action: PlayerCommand -> onEvent(MusicEvent.Transport(action)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        if (ui.controls) input = android.os.SystemClock.elapsedRealtime()
        else if (session != null && !session.loading && session.error == null) {
            val vertical = it.key == Key.DirectionUp || it.key == Key.DirectionDown
            if (vertical || it.key == Key.DirectionLeft || it.key == Key.DirectionRight || it.key == Key.DirectionCenter) {
                onEvent(MusicEvent.Controls(true))
                if (vertical) return@onPreviewKeyEvent true
            }
        }
        false
    }.then(if (session != null) Modifier.transportKeys(session.transport.playerState().commands, send) else Modifier)) {
        if (session == null) {
            if (diagnostics != null) SideEffect { diagnostics.changed("music.ui") { "entry=${key.sessionId} body=empty session=null" } }
            return@BoxWithConstraints
        }
        val music = musicVisual(session.title, session.artist, session.artwork, source)
        if (diagnostics != null) SideEffect {
            diagnostics.changed("music.ui") {
                val body = when { session.error != null -> "error"; session.loading -> "loading"; else -> "controls" }
                "entry=${key.sessionId} item=${session.transport.item} body=$body title='${music.title}' artist='${music.artist}' " +
                    "artKey=${session.artwork} bitmap=${music.artwork != null} ambient=${music.ambient != null} " +
                    "sender='${session.sender}' app='${session.senderApp}' hud=${ui.controls} playing=${session.transport.playing} " +
                    "actions=${session.transport.commands}"
            }
        }
        val fadeDuration = if (reducedMotion()) 0 else 360
        MusicBackground(music, fadeDuration)
        if (session.error != null) {
            Message("Что-то пошло не так", session.error, "Повторить" to { onEvent(MusicEvent.Retry) },
                "Отключиться" to { onEvent(MusicEvent.Disconnect) }, layout = MessageLayout.ShortDescription)
            LocalScreenBrand.current()
            return@BoxWithConstraints
        }
        if (session.loading) {
            Busy("Загрузка музыки", Modifier.align(Alignment.Center))
            LocalScreenBrand.current()
            return@BoxWithConstraints
        }
        val transport = session.transport.playerState()
        val commands = transport.commands
        val artworkAvailable = !transport.buffering && (commands.playPause || isTv() && (commands.previous || commands.next))
        val placement = placement(focus, transport, artworkAvailable)
        ControlVisibility(ui.controls, placement.hudDuration) { LocalScreenBrand.current() }
        val aboveRail = if (artworkAvailable) focus.primary else focus.surface
        TransportTouchTarget(transport, ui.controls, focus, { onEvent(MusicEvent.Controls(it)) }, send)
        MusicControls(session, ui.controls, music, placement, fadeDuration, diagnostics, send)
        val width = if (placement.portrait) maxWidth * (642f / 800f) else minOf(maxWidth * .64f, 790.dp)
        TimelineRow(transport, focus, placement, aboveRail,
            Modifier.align(if (placement.portrait) Alignment.BottomStart else Alignment.BottomCenter)
                .padding(start = if (placement.portrait) placement.horizontal else 0.dp).width(width)
                .padding(bottom = placement.bottom + 60.dp),
            music = true, controlsVisible = ui.controls, onInput = { input = android.os.SystemClock.elapsedRealtime() }, event = send)
        SourceAndStop(AirPlayGlyph.Audio, session.sender, session.senderApp, focus.stop,
            if (transport.railFocusable) focus.rail else aboveRail,
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = placement.horizontal,
                end = placement.horizontal, bottom = placement.bottom), ui.controls, placement.hudDuration) {
            onEvent(MusicEvent.Disconnect)
        }
        val passive = !commands.playPause && !commands.scan && !commands.previous && !commands.next
        TransportOverlay(transport, effects, ui.controls, !transport.buffering && (transport.playing == true || passive),
            { onEvent(MusicEvent.Controls(false)) }, input, Modifier.align(Alignment.Center))
        LaunchedEffect(placement.television, ui.controls, artworkAvailable) {
            if (placement.television) {
                if (!ui.controls) delay(placement.hudDuration.toLong())
                when {
                    artworkAvailable -> focus.primary
                    ui.controls && !commands.playPause -> focus.stop
                    else -> focus.surface
                }.requestFocus()
            }
        }
    }
}

@Composable
private fun MusicBackground(music: MusicVisual, fadeDuration: Int) {
    if (music.ambient == null) PaperplaneBackdrop()
    ArtworkFade(music.ambient, fadeDuration) { ambient, layer ->
        if (ambient != null) {
            Box(layer) {
                Image(ambient.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color(0xb0071015), Color(0x94080f14), Color(0xbd070e14)))))
            }
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.MusicControls(
    session: MusicPlayback, controls: Boolean, music: MusicVisual,
    placement: PlayerPlacement, fadeDuration: Int, diagnostics: MusicDiagnostics?, event: (PlayerCommand) -> Unit,
) {
    val television = placement.television
    val portrait = placement.portrait
    val horizontal = placement.horizontal
    val hudDuration = placement.hudDuration
    val artworkAvailable = placement.primaryAvailable
    val artworkFocus = placement.primaryFocus
    val commands = session.transport.playerState().commands
    val canToggle = commands.playPause && !session.transport.buffering
    val artworkSize = when {
        portrait -> maxWidth * (491f / 800f)
        television -> maxHeight * .46f
        else -> maxHeight * (363f / 800f)
    }
    val side = minOf(artworkSize, maxWidth - horizontal * 2 - 144.dp).coerceAtLeast(96.dp)
    val titleSize = if (television) 32 else if (portrait) 52 else 42
    val artistSize = if (television) 21 else if (portrait) 32 else 26
    val tabletReferenceHeight = if (portrait) 1280f else 800f
    val referenceSize = television && maxHeight >= 680.dp
    val onlyAudio = music.title.isBlank() && music.artist.isBlank() && music.artwork == null &&
        !commands.playPause && !commands.scan && !commands.next && !commands.previous
    if (diagnostics != null) SideEffect {
        diagnostics.changed("music.ui.controls") {
            "item=${session.transport.item} tv=$television onlyAudio=$onlyAudio metadataRow=${!referenceSize || !onlyAudio} " +
                "cover=${if (music.artwork == null) "placeholder" else "bitmap"} canToggle=$canToggle hud=$controls " +
                "previousShown=${controls && commands.previous} nextShown=${controls && commands.next} " +
                "senderHint=${controls && !commands.playPause && !commands.scan && !commands.next && !commands.previous}"
        }
    }
    val stack = when {
        referenceSize -> Modifier.align(Alignment.TopCenter).padding(top = if (onlyAudio) 173.dp else 105.dp)
        television -> Modifier.align(Alignment.Center)
        // The tablet boards center the artwork and metadata 44 dp above the window center.
        else -> Modifier.align(Alignment.Center).padding(bottom = maxHeight * (88f / tabletReferenceHeight))
    }
    Column(stack.fillMaxWidth().padding(horizontal = horizontal),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!referenceSize || !onlyAudio) {
            val titleHeight = if (referenceSize) 46.dp else (titleSize * 1.12f + 10).dp
            Box(Modifier.heightIn(min = titleHeight), contentAlignment = Alignment.TopCenter) {
                Crossfade(music.title, Modifier.fillMaxWidth(), animationSpec = tween(fadeDuration),
                    label = "Название трека") { TrackTitle(it, titleSize) }
            }
            val artistGap = if (portrait) 32 else 16
            val artistHeight = if (referenceSize) 45.dp else (artistSize * 1.4f + artistGap).dp
            Box(Modifier.heightIn(min = artistHeight), contentAlignment = Alignment.TopCenter) {
                Crossfade(music.artist, Modifier.fillMaxWidth(), animationSpec = tween(fadeDuration),
                    label = "Исполнитель") {
                    if (it.isNotBlank()) Text(it, Modifier.fillMaxWidth(), color = Muted, fontSize = artistSize.sp,
                        lineHeight = (artistSize * 1.4f).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(56.dp)) {
                ControlVisibility(controls && commands.previous, hudDuration) {
                    PlayerButton("Предыдущий трек", "arrow_back", focusable = !television) {
                        event(PlayerCommand.Skip(false))
                    }
                }
            }
            Artwork(music.artwork, session.transport.playing == true, canToggle, commands.previous, commands.next,
                television, artworkAvailable, side, artworkFocus,
                if (controls) placement.downFocus else FocusRequester.Default,
                fadeDuration, controls, hudDuration, event)
            Box(Modifier.size(56.dp)) {
                ControlVisibility(controls && commands.next, hudDuration) {
                    PlayerButton("Следующий трек", "arrow_forward", focusable = !television) {
                        event(PlayerCommand.Skip(true))
                    }
                }
            }
        }
        ControlVisibility(controls && !commands.playPause && !commands.scan &&
            !commands.previous && !commands.next, hudDuration) {
            Text(if (session.sender.isBlank()) "Управляйте музыкой на устройстве отправителя"
                else "Управляйте музыкой на ${session.sender}", color = Muted, fontSize = 18.sp,
                lineHeight = 36.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun TrackTitle(title: String, size: Int) {
    if (title.isNotBlank()) Text(title, Modifier.fillMaxWidth(), color = Ice, fontSize = size.sp, lineHeight = (size * 1.125f).sp,
        style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, maxLines = 1,
        overflow = TextOverflow.Ellipsis)
}

@Composable
private fun musicVisual(title: String, artist: String, key: Long?, repository: ArtworkSource): MusicVisual {
    val pictures = produceState(MusicVisual(), key, repository) {
        if (key == null && value.artwork != null) delay(4_000)
        val bitmap = if (key != null) repository.artwork(key) else null
        val ambient = bitmap?.let { withContext(Dispatchers.Default) { blurArtwork(it) } }
        value = MusicVisual(artwork = bitmap, ambient = ambient)
    }.value
    return pictures.copy(title = title, artist = artist)
}

private data class MusicVisual(
    val title: String = "",
    val artist: String = "",
    val artwork: Bitmap? = null,
    val ambient: Bitmap? = null,
)

@Composable
private fun Artwork(
    bitmap: Bitmap?, playing: Boolean, canToggle: Boolean, canGoBack: Boolean, canGoNext: Boolean,
    television: Boolean, canFocus: Boolean,
    side: androidx.compose.ui.unit.Dp, focus: FocusRequester, downFocus: FocusRequester, fadeDuration: Int,
    showFocus: Boolean, hudDuration: Int,
    event: (PlayerCommand) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ringAlpha by animateFloatAsState(if (focused && showFocus) 1f else 0f, tween(hudDuration), label = "Фокус обложки")
    val action = if (canToggle) Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button,
        onClickLabel = if (playing) "Пауза" else "Продолжить") { event(PlayerCommand.TogglePlayback) }
    else Modifier.focusable(enabled = canFocus, interactionSource = interaction)
    Box(Modifier.size(side).focusRequester(focus).focusProperties { down = downFocus; next = downFocus }
        .onPreviewKeyEvent { key ->
            if (!television || key.key != Key.DirectionLeft && key.key != Key.DirectionRight) return@onPreviewKeyEvent false
            val next = key.key == Key.DirectionRight
            if (key.type == KeyEventType.KeyDown && key.nativeKeyEvent.repeatCount == 0 &&
                (if (next) canGoNext else canGoBack)) event(PlayerCommand.Skip(next))
            true
        }
        .focusRing(true, 14, opacity = { ringAlpha }).clip(RoundedCornerShape(14.dp)).background(Control).then(action),
        contentAlignment = Alignment.Center) {
        ArtworkFade(bitmap, fadeDuration) { cover, layer ->
            if (cover != null) Image(cover.asImageBitmap(), null, layer, contentScale = ContentScale.Crop)
            else Box(layer.background(Control), contentAlignment = Alignment.Center) {
                Symbol("music_note", Modifier.size(side * .24f), Mint)
            }
        }
        if (!playing && canToggle) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .4f)))
            Symbol("play_arrow", Modifier.size(side * .24f))
        }
    }
}

@Composable
private fun ArtworkFade(bitmap: Bitmap?, duration: Int, content: @Composable (Bitmap?, Modifier) -> Unit) {
    var blend by remember { mutableStateOf(ArtworkBlend(bitmap)) }
    LaunchedEffect(bitmap, duration) {
        val previous = blend
        if (bitmap === previous.current && previous.fade == null) return@LaunchedEffect
        if (duration > 0 && bitmap !== previous.current) {
            val fade = Animatable(0f)
            val old = if ((previous.fade?.value ?: 1f) < .5f) previous.outgoing else previous.current
            blend = ArtworkBlend(bitmap, old, fade)
            fade.animateTo(1f, tween(duration))
        }
        blend = ArtworkBlend(bitmap)
    }
    val frame = blend
    if (frame.fade != null) content(frame.outgoing, Modifier.fillMaxSize())
    content(frame.current, Modifier.fillMaxSize().graphicsLayer { alpha = frame.fade?.value ?: 1f })
}

private data class ArtworkBlend(
    val current: Bitmap?,
    val outgoing: Bitmap? = null,
    val fade: Animatable<Float, AnimationVector1D>? = null,
)
