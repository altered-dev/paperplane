package tv.airplay.transfer.ui

import org.jetbrains.compose.resources.stringResource

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import java.text.NumberFormat
import java.util.Locale
import tv.airplay.transfer.TransferView
import tv.airplay.ui.*

internal val CardFill = Color(0xff2b302e)

internal fun receivedFileCount(saved: Int, total: Int): String {
    val count = when {
        saved % 100 in 11..14 -> "Загружено $saved файлов"
        saved % 10 == 1 -> "Загружен $saved файл"
        saved % 10 in 2..4 -> "Загружено $saved файла"
        else -> "Загружено $saved файлов"
    }
    return if (saved == total) count else "$count из $total"
}

internal fun bytes(value: Long): String {
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var number = value.toDouble()
    var unit = 0
    while (number >= 1000 && unit < units.lastIndex) {
        number /= 1000
        unit++
    }
    val formatted = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru")).apply { maximumFractionDigits = 1 }
    return "${formatted.format(number)} ${units[unit]}"
}

@Composable
internal fun TransferWaiting(current: TransferView, network: String, ethernet: Boolean, settings: () -> Unit,
                             retry: () -> Unit, setRequirePin: (Boolean) -> Unit, safe: Dp,
                             folderFocus: FocusRequester, openFolder: () -> Unit) {
    BrowserWaiting(current.address, current.error, "Приём файлов недоступен", network, ethernet, settings, retry, safe) {
        LabeledSwitch(stringResource(RequestCodeLabel), current.requirePin, glyph = "lock", onCheckedChange = setRequirePin)
        Action("Открыть папку", openFolder, Modifier.focusRequester(folderFocus))
    }
}


