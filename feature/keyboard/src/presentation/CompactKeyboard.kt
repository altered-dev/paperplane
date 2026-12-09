package tv.airplay.app

import org.jetbrains.compose.resources.stringResource

import tv.airplay.network.NetworkStatus

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.airplay.keyboard.android.KeyboardRuntime
import tv.airplay.ui.*

@Composable
fun CompactKeyboard(runtime: KeyboardRuntime, networks: NetworkStatus, open: () -> Unit) {
    val state by runtime.state.collectAsState()
    val context = LocalContext.current
    val network = remember(state.address) { networks.current() }
    val first = remember { FocusRequester() }
    LaunchedEffect(state.connected, state.pin.isNotEmpty(), state.address.isEmpty()) {
        withFrameNanos {}
        first.requestFocus()
    }
    Box(Modifier.fillMaxWidth().padding(bottom = 24.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(1072.dp).height(256.dp).clip(RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            PaperplaneBackdrop()
            PaperplaneMark(Modifier.align(Alignment.TopStart).offset(x = 18.dp, y = 42.dp).size(48.dp))
            if (state.connected) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Heading("Вводите текст в браузере", 39)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Action("Отключиться", runtime::disconnect, Modifier.focusRequester(first))
                        Action("Открыть клавиатуру", open)
                    }
                }
            } else {
                val pairing = state.pin.isNotEmpty()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
                    Box(Modifier.size(208.dp), contentAlignment = Alignment.TopCenter) {
                        val square = Modifier.size(176.dp)
                        when {
                            pairing -> Box(square.background(Color(0xff2b302e), RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center) {
                                Text(state.pin, color = Ice, fontSize = 48.sp,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
                            }
                            state.address.isNotEmpty() -> QrWithAddress(state.address, 176.dp)
                        }
                    }
                    Column(Modifier.width(520.dp)) {
                        Box(Modifier.height(52.dp), contentAlignment = Alignment.CenterStart) {
                            val title = when {
                                pairing -> "Введите код"
                                state.error != null -> "Клавиатура недоступна"
                                state.address.isEmpty() -> "Запуск сервера"
                                else -> stringResource(ScanQrCodeLabel)
                            }
                            Text(title, style = waitingHeadingStyle(true), color = Ice)
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
                            if (pairing || state.error != null) {
                                Text(if (pairing) "в браузере, чтобы подключить клавиатуру к устройству" else keyboardErrorText(state.error).orEmpty(),
                                    color = Muted, fontSize = 20.sp, lineHeight = 24.sp)
                            } else NetworkConnection(network.name, network.ethernet, compact = true) {
                                openTvSettings(context, if (network.ethernet) Settings.ACTION_WIRELESS_SETTINGS else Settings.ACTION_WIFI_SETTINGS)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            if (pairing) Action("Отменить", runtime::cancelPairing, Modifier.focusRequester(first), primary = true)
                            else LabeledSwitch(stringResource(RequestCodeLabel), state.requirePin, Modifier.focusRequester(first),
                                glyph = "lock", onCheckedChange = runtime::setRequirePin)
                            Action("Открыть клавиатуру", open)
                        }
                    }
                }
            }
        }
    }
}
