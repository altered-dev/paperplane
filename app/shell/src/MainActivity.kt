package tv.airplay.app

import tv.airplay.receiver.session.*

import tv.airplay.diagnostics.presentation.DiagnosticsPanel
import tv.airplay.receiver.presentation.ReceiverWindow
import tv.airplay.ui.ScreenBrand

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tv.airplay.music.Music
import tv.airplay.music.presentation.MusicRoute
import tv.airplay.video.presentation.VideoRoute
import tv.airplay.setup.Home
import tv.airplay.ui.LocalScreenBrand
import tv.airplay.ui.PaperplaneBackdrop
import tv.airplay.ui.PaperplaneTheme
import tv.airplay.ui.IconAction
import tv.airplay.devices.presentation.DeviceSettingsScreen
import tv.airplay.ui.reducedMotion
import tv.airplay.video.Video
import tv.airplay.domain.ReceiverStart
import tv.airplay.domain.media.SurfaceOutput
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import javax.inject.Named
import tv.airplay.devices.data.ForgetDevice
import tv.airplay.devices.data.SavedDeviceRepository

@AndroidEntryPoint(ComponentActivity::class)
class MainActivity : Hilt_MainActivity() {
    @Inject lateinit var sessions: ReceiverRepository
    @Inject lateinit var receiver: ReceiverStart
    @Inject lateinit var devices: SavedDeviceRepository
    @Inject lateinit var forgetDevice: ForgetDevice
    @Inject lateinit var home: ProductHome
    @JvmField @Inject @field:Named("deviceSettingsIcon") var deviceSettingsIcon: Int = 0
    private lateinit var receptionWindow: ReceiverWindow
    private val diagnostics = DiagnosticsPanel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receptionWindow = ReceiverWindow(sessions, receiver, ::finish) { moveTaskToBack(true) }
        receptionWindow.restore(savedInstanceState, intent.getBooleanExtra("session", false))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            PaperplaneTheme {
                CompositionLocalProvider(LocalScreenBrand provides { ScreenBrand() }) {
                    PaperplaneNav(sessions.state, sessions, devices.state, forgetDevice::invoke, home, deviceSettingsIcon,
                        receptionWindow::observe) { receptionWindow.leaveMusic(it.sessionId) }
                }
                diagnostics.Content()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        diagnostics.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receptionWindow.opened(intent.getBooleanExtra("session", false))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        receptionWindow.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        receptionWindow.started()
    }

    override fun onStop() {
        receptionWindow.stopped(isChangingConfigurations)
        super.onStop()
    }

}

@Composable
private fun PaperplaneNav(
    snapshots: StateFlow<SessionSnapshot>,
    surface: SurfaceOutput,
    savedDevices: StateFlow<List<tv.airplay.device.SavedDevice>>,
    forgetDevice: (String) -> Unit,
    home: ProductHome,
    deviceSettingsIcon: Int,
    observeSession: (ReceiverState) -> Unit,
    leaveMusic: (Music) -> Unit,
) {
    val navigation = remember(snapshots) {
        snapshots.map(SessionSnapshot::navigation).distinctUntilChanged()
    }
    val current by navigation.collectAsStateWithLifecycle(snapshots.value.navigation())
    val route = current.key
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val pairing = current.receiver is ReceiverState.Pairing
    val showSettings = settingsOpen && !pairing
    val showReceiverChrome = route == null || showSettings
    val reduced = reducedMotion()
    val settingsOffset = with(LocalDensity.current) { 24.dp.roundToPx() }
    val settingsMotion = if (reduced || pairing) 0 else settingsOffset
    val stack = remember(route, showSettings) { buildList<NavKey> {
        add(Home)
        if (route != null) add(route)
        if (showSettings) add(DeviceSettingsRoute)
    } }
    LaunchedEffect(current.receiver) { observeSession(current.receiver) }
    Box(Modifier.fillMaxSize()) {
        if (showReceiverChrome) PaperplaneBackdrop()
        NavDisplay(
            backStack = stack,
            modifier = Modifier.fillMaxSize(),
            onBack = { settingsOpen = false },
            transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
            popTransitionSpec = { fadeIn() togetherWith fadeOut() },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
            entryProvider = entryProvider {
                entry<Home> {
                    val settingsButton: @Composable (Modifier) -> Unit = { modifier ->
                        IconAction(
                            androidx.compose.ui.res.painterResource(deviceSettingsIcon),
                            "Настройки",
                            onClick = { settingsOpen = true },
                            modifier = modifier,
                        )
                    }
                    home.Content(settingsButton)
                }
                entry<Music> { key -> MusicRoute(key) { leaveMusic(key) } }
                entry<Video> { VideoRoute(it, surface) }
                entry<DeviceSettingsRoute>(
                    metadata = NavDisplay.transitionSpec { settingsTransition(settingsMotion) } +
                        NavDisplay.popTransitionSpec { settingsTransition(-settingsMotion) } +
                        NavDisplay.predictivePopTransitionSpec { settingsTransition(-settingsMotion) },
                ) {
                    val devices by savedDevices.collectAsStateWithLifecycle()
                    DeviceSettingsScreen(devices, forgetDevice, onBack = { settingsOpen = false })
                }
            },
        )
        if (showReceiverChrome) ScreenBrand()
    }
}

private fun settingsTransition(offset: Int): ContentTransform {
    if (offset == 0) return EnterTransition.None togetherWith ExitTransition.None
    val enter = fadeIn(tween(190, delayMillis = 45)) + slideInHorizontally(tween(235)) { offset }
    val exit = fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { -offset }
    return enter togetherWith exit
}

private data class NavigationState(val key: NavKey?, val receiver: ReceiverState)

private data object DeviceSettingsRoute : NavKey, java.io.Serializable

private fun SessionSnapshot.navigation(): NavigationState {
    val key = when (val mode = mode) {
        Mode.MIRROR, Mode.VIDEO -> Video(id, mode)
        Mode.MUSIC -> Music(id)
        null -> null
    }
    return NavigationState(key, receiver)
}
