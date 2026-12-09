package tv.airplay.setup.presentation

import org.jetbrains.compose.resources.stringResource

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import tv.airplay.ui.paperplaneTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import tv.airplay.domain.AdvertisedNames
import tv.airplay.domain.ReceiverState
import tv.airplay.setup.Home
import tv.airplay.network.LocalNetwork
import tv.airplay.ui.Action
import tv.airplay.ui.AirPlayGlyph
import tv.airplay.ui.AirPlayIcon
import tv.airplay.ui.Busy
import tv.airplay.ui.Heading
import tv.airplay.ui.Ice
import tv.airplay.ui.Message
import tv.airplay.ui.Mint
import tv.airplay.ui.Muted
import tv.airplay.ui.NetworkConnection
import tv.airplay.ui.OnMint
import tv.airplay.ui.ButtonLabelWeight
import tv.airplay.ui.PairingCodeScreen
import tv.airplay.ui.LabeledSwitch
import tv.airplay.ui.RequestCodeLabel
import tv.airplay.ui.waitingHeadingStyle
import tv.airplay.ui.Rail
import tv.airplay.ui.Symbol
import tv.airplay.ui.focusRing
import tv.airplay.ui.isTv
import tv.airplay.ui.reducedMotion

@Composable
internal fun HomeScreen(
    onEvent: (HomeEvent) -> Unit,
    ui: HomeUi,
    effects: Flow<HomeEffect>,
    settingsButton: (@Composable (Modifier) -> Unit)?,
    tabs: HomeTabs,
) {
    val context = LocalContext.current
    val overlaySettings = remember(context) { findOverlaySettings(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ethernet by androidx.compose.runtime.rememberUpdatedState(ui.network.ethernet)
    LifecycleResumeEffect(onEvent) {
        onEvent(HomeEvent.Resume)
        onPauseOrDispose { onEvent(HomeEvent.Pause) }
    }
    LaunchedEffect(effects, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            effects.collect { effect ->
                val result = when (effect) {
                    HomeEffect.OverlaySettings -> runCatching {
                        overlaySettings?.let { context.startActivity(it) }
                    }
                    HomeEffect.NetworkSettings -> runCatching {
                        val action = if (ethernet) Settings.ACTION_WIRELESS_SETTINGS else Settings.ACTION_WIFI_SETTINGS
                        context.startActivity(Intent(action))
                    }
                        .recoverCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                }
                if (result.isFailure) android.widget.Toast.makeText(context,
                    "Откройте нужный раздел в настройках Android", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val receiver = ui.receiver
    val tabState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var askedForWifiName by rememberSaveable { mutableStateOf(false) }
    val wifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onEvent(HomeEvent.Resume)
    }
    LaunchedEffect(receiver == ReceiverState.Ready, ui.network.wifiPermissionMissing) {
        if (receiver == ReceiverState.Ready && ui.network.wifiPermissionMissing && !askedForWifiName) {
            askedForWifiName = true
            wifiPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
    Box(Modifier.fillMaxSize()) {
        when {
            receiver is ReceiverState.Pairing -> {
                val cancel = { onEvent(HomeEvent.Disconnect) }
                BackHandler(onBack = cancel)
                val instruction = buildAnnotatedString {
                    if (receiver.senderName.isBlank()) append("на вашем iPhone, iPad или Mac, чтобы подключить AirPlay")
                    else {
                        append("на устройстве ")
                        withStyle(SpanStyle(fontSize = 24.sp)) { append("«${receiver.senderName}»") }
                        append(", чтобы подключить AirPlay")
                    }
                }
                PairingCodeScreen(receiver.code, instruction, onCancel = cancel)
            }
            receiver is ReceiverState.Connected -> Connected(receiver.senderName, settingsButton) { onEvent(HomeEvent.Disconnect) }
            else -> tabState.SaveableStateProvider("home-tabs") {
                tabs(ui.network, { onEvent(HomeEvent.NetworkSettings) }) {
                    AirPlayHome(ui, canRequestOverlay = overlaySettings != null && !ui.overlay, onEvent = onEvent)
                }
            }
        }
    }
}

private fun findOverlaySettings(context: Context): Intent? {
    val settings = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        val appSettings = Intent(settings).setData(Uri.fromParts("package", context.packageName, null))
        if (appSettings.resolveActivity(context.packageManager) != null) return appSettings
    }
    // Chiron ships without an Activity for this action. Check before showing the entry point.
    // Devices with the standard settings screen use the same path.
    return settings.takeIf { it.resolveActivity(context.packageManager) != null }
}

@Composable
private fun AirPlayHome(ui: HomeUi, canRequestOverlay: Boolean, onEvent: (HomeEvent) -> Unit) {
    val receiver = ui.receiver
    Box(Modifier.fillMaxSize()) {
        when {
            !ui.network.connected -> Message(
                "Подключитесь к сети Wi-Fi",
                "Для работы AirPlay это устройство должно находиться\nв одной сети с вашим iPhone, iPad или Mac",
                "Настройки Wi-Fi" to { onEvent(HomeEvent.NetworkSettings) },
                initialFocus = false,
            )
            receiver is ReceiverState.Error -> Message("Что-то пошло не так",
                "Не получилось запустить сервер AirPlay. Попробуйте ещё раз",
                "Обновить" to { onEvent(HomeEvent.Retry) }, initialFocus = false)
            receiver == ReceiverState.Ready -> Waiting(
                ui.settings.name, ui.nameError, ui.settings.pin, canRequestOverlay, ui.network, ui.advertisedNames, onEvent,
            )
            else -> Busy("Загрузка AirPlay", Modifier.align(Alignment.Center))
        }
    }
}


@Composable
private fun Connected(sender: String, settingsButton: (@Composable (Modifier) -> Unit)?, disconnect: () -> Unit) {
    val focus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    var returnToSettings by rememberSaveable { mutableStateOf(false) }
    val television = isTv()
    BackHandler {
        if (television && returnToSettings) focus.requestFocus() else disconnect()
    }
    LaunchedEffect(television) {
        if (television) {
            if (returnToSettings && settingsButton != null) settingsFocus.requestFocus() else focus.requestFocus()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        settingsButton?.invoke(Modifier.align(Alignment.TopEnd).padding(top = maxHeight * .05f + 4.dp, end = maxWidth * .05f)
            .focusRequester(settingsFocus).focusProperties { down = focus }
            .onFocusChanged { if (it.isFocused) returnToSettings = true })
        Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.heightIn(min = 80.dp), contentAlignment = Alignment.Center) {
                Heading(if (sender.isNotBlank()) "Подключено к «$sender»" else "Подключено к AirPlay")
            }
            CastInstructions(
                "Запустите", listOf("повтор экрана", "музыку", "видео"),
                MaterialTheme.typography.bodyLarge, 24.dp, "для начала трансляции на это устройство",
            )
            Action("Отключиться", disconnect, Modifier.focusRequester(focus).focusProperties {
                if (settingsButton != null) up = settingsFocus
            }.onFocusChanged { if (it.isFocused) returnToSettings = false }, primary = true)
        }
    }
}

@Composable
private fun rotatingMode(): Int {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val start = android.os.SystemClock.elapsedRealtime() - mode * 3_800L
        while (true) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - start
            mode = (elapsed / 3_800 % 3).toInt()
            delay(3_800 - elapsed % 3_800)
        }
    }
    return mode
}

@Composable
private fun CastInstructions(
    prefix: String,
    labels: List<String>,
    style: TextStyle,
    iconSize: androidx.compose.ui.unit.Dp,
    suffix: String? = null,
    modifier: Modifier = Modifier,
    mode: Int = rotatingMode(),
) {
    val animation = updateTransition(mode, label = "Способ передачи")
    val duration = if (reducedMotion()) 0 else 450
    val easing = remember { CubicBezierEasing(.25f, .1f, .25f, 1f) }
    val visibility = labels.mapIndexed { index, label ->
        animation.animateFloat(transitionSpec = { tween(duration, easing = easing) }, label = label) {
            if (it == index) 1f else 0f
        }
    }
    Layout(modifier = modifier.fillMaxWidth().clipToBounds(), content = {
        Text(prefix, style = style, color = Ice)
        labels.forEachIndexed { index, label ->
            val glyph = when (index) {
                0 -> AirPlayGlyph.Mirror
                1 -> AirPlayGlyph.Audio
                else -> AirPlayGlyph.Video
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(iconSize / 3)) {
                AirPlayIcon(glyph, Modifier.size(iconSize))
                Text(label, style = style, color = Mint)
            }
        }
        if (suffix != null) Text(suffix, style = style, color = Ice, textAlign = TextAlign.Center)
    }) { measurables, constraints ->
        val available = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val lead = measurables.first().measure(available)
        val cast = labels.indices.map { measurables[it + 1].measure(available) }
        val tail = if (suffix != null) measurables.last().measure(available) else null
        val gap = (iconSize / 3).toPx()
        val castHeight = cast.maxOf { it.height }
        val castMaxWidth = cast.maxOf { it.width }
        val separateLead = lead.width + castMaxWidth + gap > width
        val separateTail = tail != null && (separateLead || lead.width + castMaxWidth + tail.width + 2 * gap > width)
        val lineHeight = maxOf(castHeight, if (separateLead) 0 else lead.height,
            if (separateTail) 0 else tail?.height ?: 0)
        val occupiedHeight = lineHeight + (if (separateLead) lead.height else 0) + (if (separateTail) tail.height else 0)
        val height = constraints.constrainHeight(occupiedHeight)
        layout(width, height) {
            val top = (height - occupiedHeight) / 2
            val rowTop = top + if (separateLead) lead.height else 0
            val before = if (separateLead) 0f else lead.width + gap
            val after = if (separateTail || tail == null) 0f else tail.width + gap
            var actionWidth = 0f
            cast.forEachIndexed { index, box -> actionWidth += visibility[index].value * box.width }
            val start = (width - before - actionWidth - after) / 2f
            val actionX = start + before
            fun Placeable.placeCentered(x: Float, row: Int, rowHeight: Int, offsetY: Float = 0f, opacity: Float = 1f) {
                placeRelativeWithLayer(0, row + (rowHeight - this.height) / 2) {
                    translationX = x
                    translationY = offsetY
                    alpha = opacity
                }
            }
            if (separateLead) lead.placeCentered((width - lead.width) / 2f, top, lead.height)
            else lead.placeCentered(start, rowTop, lineHeight)
            cast.forEachIndexed { index, box ->
                val opacity = visibility[index].value
                if (opacity > 0f) {
                    val slide = (1f - opacity) * lineHeight * .83f * if (index == mode) 1f else -1f
                    box.placeCentered(actionX + (actionWidth - box.width) / 2f, rowTop, lineHeight, slide, opacity)
                }
            }
            if (tail != null) {
                if (separateTail) tail.placeCentered((width - tail.width) / 2f, rowTop + lineHeight, tail.height)
                else tail.placeCentered(actionX + actionWidth + gap, rowTop, lineHeight)
            }
        }
    }
}

@Composable
private fun Waiting(
    name: String, error: String?, pin: Boolean, canRequestOverlay: Boolean, network: LocalNetwork,
    advertised: AdvertisedNames?, event: (HomeEvent) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(name, TextRange(name.length)))
    }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var nameFocused by remember { mutableStateOf(false) }
    var editorFocused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val inputFocus = remember { FocusRequester() }
    val buttonFocus = remember { FocusRequester() }
    val television = isTv()
    var returnToName by remember { mutableStateOf(false) }
    val castMode = rotatingMode()
    val announced = advertised?.let { if (castMode == 1) it.audio else it.videoAndMirror }
    fun submit() {
        submitted = true
        event(HomeEvent.Rename(draft.text))
    }
    LaunchedEffect(submitted, name, error) {
        if (submitted && error == null && name == draft.text.trim()) {
            editing = false
            submitted = false
            keyboard?.hide()
        } else if (submitted && error != null) {
            inputFocus.requestFocus()
        }
    }
    LaunchedEffect(editing) {
        if (editing) {
            returnToName = true
            inputFocus.requestFocus()
            keyboard?.show()
        } else if (returnToName && television) {
            returnToName = false
            buttonFocus.requestFocus()
        }
    }
    BackHandler(editing) {
        editing = false
        submitted = false
        keyboard?.hide()
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp)) {
        val wide = maxWidth >= 900.dp
        val maxNameWidth = maxWidth * .84f
        val availableHeight = maxHeight
        val headingStyle = waitingHeadingStyle(wide)
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CastInstructions("Нажмите", listOf("Повтор экрана", "Выбор аудиовыхода", "AirPlay в видео"),
                headingStyle, 34.dp, modifier = Modifier.heightIn(min = 66.dp), mode = castMode)
            FlowRow(modifier = Modifier.heightIn(min = 70.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
                Text("и выберите", style = headingStyle, color = Ice)
                val nameModifier = Modifier.widthIn(max = maxNameWidth)
                    .paperplaneTextField(nameFocused && !editing)
                    .padding(horizontal = 10.dp)
                if (editing) {
                    BasicTextField(draft, { draft = it; submitted = false },
                        modifier = Modifier.focusRequester(inputFocus).onFocusChanged { focus ->
                            val lost = editorFocused && !focus.isFocused
                            editorFocused = focus.isFocused
                            if (lost && editing && !submitted) submit()
                        }.heightIn(min = 58.dp).then(nameModifier),
                        singleLine = true, textStyle = headingStyle.copy(color = Mint),
                        cursorBrush = SolidColor(Mint),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        decorationBox = { field -> Box(contentAlignment = Alignment.Center) { field() } })
                    if (submitted && error != null) Text(error, color = Ice, fontSize = 16.sp)
                } else {
                    Box(Modifier.focusRequester(buttonFocus).onFocusChanged { nameFocused = it.isFocused }
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = "Изменить имя") {
                            draft = TextFieldValue(name, TextRange(name.length))
                            editing = true
                        }.heightIn(min = 58.dp).then(nameModifier), contentAlignment = Alignment.Center) {
                        Text(announced ?: name, color = Mint, style = headingStyle, fontWeight = ButtonLabelWeight, textAlign = TextAlign.Center)
                    }
                }
                Text("в списке устройств", style = headingStyle, color = Ice, textAlign = TextAlign.Center)
            }
            if (!editing || availableHeight >= 470.dp) {
                NetworkConnection(network.name, network.ethernet) { event(HomeEvent.NetworkSettings) }
            }
        }
        if (!editing || availableHeight >= 470.dp) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp).heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LabeledSwitch(stringResource(RequestCodeLabel), pin, glyph = "lock") { event(HomeEvent.TogglePin) }
            if (canRequestOverlay) Action("Открывать плеер поверх приложений", { event(HomeEvent.AllowBackground) })
        }
    }
}


