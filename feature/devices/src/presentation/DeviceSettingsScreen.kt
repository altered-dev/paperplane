package tv.airplay.devices.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import devices.generated.resources.Res
import devices.generated.resources.back
import devices.generated.resources.browser_platform
import devices.generated.resources.devices
import devices.generated.resources.empty_detail
import devices.generated.resources.empty_title
import devices.generated.resources.forget_device
import devices.generated.resources.pp_device_arrow_back
import devices.generated.resources.pp_device_delete
import devices.generated.resources.pp_device_generic
import devices.generated.resources.pp_device_laptop_mac
import devices.generated.resources.pp_device_linux
import devices.generated.resources.pp_device_phone_iphone
import devices.generated.resources.pp_device_web_asset
import devices.generated.resources.pp_device_windows
import devices.generated.resources.settings
import devices.generated.resources.unknown_platform
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform
import tv.airplay.device.SavedDevice
import tv.airplay.ui.IconAction
import tv.airplay.ui.Ice
import tv.airplay.ui.isTv
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val cardColor = Color(0xff2b302e)
private val detailColor = Color(0xffbdc9c3)

@Composable
fun DeviceSettingsScreen(
    devices: List<SavedDevice>,
    onForget: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = isTv()
    val backFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val list = rememberLazyListState()
    var pendingIndex by remember { mutableStateOf<Int?>(if (tv) 0 else null) }
    val target = pendingIndex?.coerceAtMost(devices.lastIndex)?.takeIf { it >= 0 }
    val targetId = target?.let { devices[it].id }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(pendingIndex, targetId, windowFocused) {
        if (pendingIndex == null || !windowFocused) return@LaunchedEffect
        inputMode.requestInputMode(InputMode.Keyboard)
        if (target == null) {
            backFocus.requestFocus()
        } else {
            if (list.layoutInfo.visibleItemsInfo.none { it.key == targetId }) list.scrollToItem(target)
            snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == targetId } }.first { it }
            rowFocus.requestFocus()
        }
        pendingIndex = null
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val safe = maxHeight * .05f
        val side = if (maxWidth < 600.dp) 16.dp else 48.dp
        val width = minOf(864.dp, maxWidth - side * 2)
        val contentLeft = (maxWidth - width) / 2
        val brandSpace = maxWidth * .05f + if (maxWidth < 600.dp) 52.dp else 72.dp
        Column(Modifier.fillMaxSize().padding(top = safe), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = maxOf(contentLeft, brandSpace), end = side).heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                IconAction(painterResource(Res.drawable.pp_device_arrow_back), stringResource(Res.string.back), onBack, Modifier.focusRequester(backFocus))
                Text(stringResource(Res.string.settings), color = Ice, fontSize = 32.sp, lineHeight = 39.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(24.dp))
            Column(Modifier.width(width).weight(1f)) {
                Text(stringResource(Res.string.devices), color = Ice, fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                if (devices.isEmpty()) {
                    Column(Modifier.fillMaxWidth().heightIn(min = 144.dp).background(cardColor, RoundedCornerShape(20.dp))
                        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                        Text(stringResource(Res.string.empty_title), color = Ice, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(Res.string.empty_detail), color = detailColor, fontSize = 16.sp,
                            lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                    }
                } else {
                    LazyColumn(state = list, contentPadding = PaddingValues(bottom = safe),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(devices, key = { _, device -> device.id }) { index, device ->
                            val focus = if (index == target) Modifier.focusRequester(rowFocus) else Modifier
                            DeviceCard(device, focus.focusProperties { if (index == 0) up = backFocus }) {
                                onForget(device.id)
                                if (tv) pendingIndex = index
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceCard(device: SavedDevice, deleteModifier: Modifier, forget: () -> Unit) {
    val (icon, platform) = when (device.platform) {
        DevicePlatform.IOS -> Res.drawable.pp_device_phone_iphone to "iOS"
        DevicePlatform.MACOS -> Res.drawable.pp_device_laptop_mac to "macOS"
        DevicePlatform.LINUX -> Res.drawable.pp_device_linux to "Linux"
        DevicePlatform.WINDOWS -> Res.drawable.pp_device_windows to "Windows"
        DevicePlatform.BROWSER -> Res.drawable.pp_device_web_asset to stringResource(Res.string.browser_platform)
        DevicePlatform.OTHER -> Res.drawable.pp_device_generic to stringResource(Res.string.unknown_platform)
    }
    Row(Modifier.fillMaxWidth().background(cardColor, RoundedCornerShape(20.dp))
        .heightIn(min = 88.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(32.dp), tint = detailColor)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(device.name, color = Ice, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$platform · ${connectionSummary(device)}", color = detailColor, fontSize = 16.sp,
                lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        }
        IconAction(
            painterResource(Res.drawable.pp_device_delete),
            stringResource(Res.string.forget_device, device.name),
            forget,
            deleteModifier,
        )
    }
}

private val locale = Locale.forLanguageTag("ru")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", locale)
private val dateFormat = DateTimeFormatter.ofPattern("d MMMM", locale)
private val olderDateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", locale)

private fun connectionSummary(device: SavedDevice): String {
    if (device.active.isNotEmpty()) {
        val methods = DeviceMethod.entries.filter { it in device.active }.map { it.label() }
        val labels = if (methods.size == 1) methods.single() else methods.dropLast(1).joinToString(", ") + " и " + methods.last()
        return "Подключено · $labels"
    }
    val zone = ZoneId.systemDefault()
    val seen = Instant.ofEpochMilli(device.lastSeen).atZone(zone)
    val today = LocalDate.now(zone)
    val day = when (seen.toLocalDate()) {
        today -> "Сегодня"
        today.minusDays(1) -> "Вчера"
        else -> seen.format(if (today.year == seen.year) dateFormat else olderDateFormat)
    }
    return "$day в ${seen.format(timeFormat)} · ${device.lastMethod.label()}"
}

private fun DeviceMethod.label() = when (this) {
    DeviceMethod.AIRPLAY -> "AirPlay"
    DeviceMethod.FILES -> "Файлы"
    DeviceMethod.KEYBOARD -> "Клавиатура"
}
