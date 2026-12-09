package tv.airplay.setup.presentation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import kotlinx.coroutines.awaitCancellation
import tv.airplay.ui.*

@Composable
fun HomeTabs(
    filePairing: Boolean,
    hasFiles: Boolean,
    fileProgress: Float?,
    fileStatus: String?,
    keyboardPairing: Boolean,
    onFilesClick: () -> Unit,
    cancelFilePairing: () -> Unit,
    modifier: Modifier = Modifier,
    settingsButton: @Composable (Modifier) -> Unit,
    filePairingContent: @Composable () -> Unit,
    airPlay: @Composable () -> Unit,
    keyboard: @Composable () -> Unit,
    files: @Composable (Dp) -> Unit,
) {
    val activity = LocalActivity.current
    val tv = isTv()
    val tabs = if (tv) HomeTab.entries else listOf(HomeTab.AirPlay, HomeTab.Files)
    var selected by rememberSaveable(tv) { mutableStateOf(HomeTab.AirPlay) }
    var focusedTab by remember { mutableStateOf<HomeTab?>(null) }
    val tabFocus = remember(tabs) { tabs.associateWith { FocusRequester() } }
    val settingsFocus = remember { FocusRequester() }
    var returnToSettings by rememberSaveable { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current
    val fullPairing = filePairing && (selected != HomeTab.Files || !hasFiles)
    val hideTabs = fullPairing || (selected == HomeTab.Keyboard && keyboardPairing)
    var firstFocus by remember { mutableStateOf(true) }
    LaunchedEffect(hideTabs, windowFocused) {
        if (hideTabs) {
            firstFocus = true
            return@LaunchedEffect
        }
        if (!tv || !windowFocused || !firstFocus) return@LaunchedEffect
        inputMode.requestInputMode(InputMode.Keyboard)
        withFrameNanos {}
        if (returnToSettings) settingsFocus.requestFocus() else tabFocus.getValue(selected).requestFocus()
        firstFocus = false
    }
    BackHandler(enabled = fullPairing || !hideTabs) {
        when {
            fullPairing -> cancelFilePairing()
            focusedTab == selected -> activity?.finish()
            else -> tabFocus.getValue(selected).requestFocus()
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val safe = maxHeight * .05f
        if (fullPairing) {
            filePairingContent()
        } else {
            TabBody(selected, tabs) { tab ->
                when (tab) {
                    HomeTab.AirPlay -> airPlay()
                    HomeTab.Keyboard -> keyboard()
                    HomeTab.Files -> files(safe)
                }
            }
            if (!hideTabs) {
                settingsButton(
                    Modifier.align(Alignment.TopEnd).padding(top = safe + 4.dp, end = maxWidth * .05f)
                        .focusRequester(settingsFocus).onFocusChanged { if (it.isFocused) returnToSettings = true }
                        .focusProperties { left = tabFocus.getValue(tabs.last()) }
                )
                HomeTabRow(selected, fileProgress, fileStatus, tabFocus, settingsFocus,
                    Modifier.align(Alignment.TopCenter).padding(top = safe),
                    compact = !tv && maxWidth < 520.dp,
                    onTabFocus = { tab, focused ->
                        if (focused) {
                            returnToSettings = false
                            focusedTab = tab
                            selected = tab
                        } else if (focusedTab == tab) focusedTab = null
                    }) {
                    selected = it
                    if (it == HomeTab.Files) onFilesClick()
                }
            }
        }
    }
}

private enum class HomeTab { AirPlay, Files, Keyboard }

@Composable
private fun HomeTabRow(selected: HomeTab, fileProgress: Float?, fileStatus: String?, focus: Map<HomeTab, FocusRequester>, settingsFocus: FocusRequester,
                          modifier: Modifier, compact: Boolean, onTabFocus: (HomeTab, Boolean) -> Unit, choose: (HomeTab) -> Unit) {
    Row(modifier.focusProperties {
        onEnter = { focus.getValue(selected).requestFocus() }
    }.focusGroup().background(Ink, CircleShape).selectableGroup().padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((tab, requester) in focus) {
            val checked = tab == selected
            val indicator = tab == HomeTab.Files && !checked && fileProgress != null
            var focused by remember { mutableStateOf(false) }
            val color = if (checked) Mint else Ice
            Row(Modifier.focusRequester(requester).focusProperties {
                if (tab == focus.keys.last()) right = settingsFocus
            }.onFocusChanged {
                if (it.isFocused != focused) onTabFocus(tab, it.isFocused)
                focused = it.isFocused
            }
                .focusRing(focused, 26).clip(CircleShape).background(if (checked) Color(0xff24332d) else Ink)
                .selectable(checked, role = Role.Tab) { choose(tab) }.height(52.dp).padding(horizontal = if (compact) 8.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 10.dp)) {
                when {
                    indicator -> CircularProgressIndicator(progress = { fileProgress ?: 0f }, modifier = Modifier.size(24.dp), color = Mint, strokeWidth = 3.dp)
                    compact -> Unit
                    tab == HomeTab.Files -> Symbol("upload_file", Modifier.size(25.dp), color)
                    tab == HomeTab.Keyboard -> Symbol("keyboard", Modifier.size(25.dp), color)
                    else -> AirPlayIcon(AirPlayGlyph.Video, Modifier.size(25.dp), color)
                }
                val label = when {
                    indicator -> fileStatus.orEmpty()
                    tab == HomeTab.Files -> "Файлы"
                    tab == HomeTab.Keyboard -> "Клавиатура"
                    else -> "AirPlay"
                }
                Text(label, color = color, fontSize = if (compact) 16.sp else 19.sp, fontWeight = ButtonLabelWeight)
            }
        }
    }
}

@Composable
private fun TabBody(selected: HomeTab, available: List<HomeTab>, content: @Composable (HomeTab) -> Unit) {
    val reduced = reducedMotion()
    val tabs = rememberSaveableStateHolder()
    val target = selected.ordinal.toFloat()
    val position = remember { Animatable(target) }
    LaunchedEffect(target, reduced) {
        if (reduced) position.snapTo(target)
        else if (position.value != target) {
            // Mount the entering pane before starting the clock on a slow TV.
            withFrameNanos {}
            position.animateTo(target, tween(280))
        }
    }
    Box(Modifier.fillMaxSize()) {
        for (tab in available) key(tab) {
            val active = tab == selected
            val onScreen by remember(position, tab) {
                derivedStateOf { kotlin.math.abs(tab.ordinal - position.value) < 1f }
            }
            if (active || (!reduced && onScreen)) {
                val owner = rememberLifecycleOwner(if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED)
                val interaction = if (active) {
                    // This full-size hit target keeps empty areas of the entering pane above outgoing controls.
                    Modifier.pointerInput(Unit) { awaitCancellation() }
                } else {
                    Modifier.clearAndSetSemantics {}.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()
                }
                Box(Modifier.fillMaxSize().zIndex(if (active) 1f else 0f).then(interaction).graphicsLayer {
                    val distance = (tab.ordinal - position.value).coerceIn(-1f, 1f)
                    alpha = if (reduced) 1f else 1f - kotlin.math.abs(distance)
                    translationX = if (reduced) 0f else distance * 24.dp.toPx()
                }) {
                    CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                        tabs.SaveableStateProvider(tab.name) { content(tab) }
                    }
                }
            }
        }
    }
}
