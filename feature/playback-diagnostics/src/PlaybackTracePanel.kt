package tv.airplay.diagnostics.presentation

import tv.airplay.diagnostics.PlaybackRecord
import tv.airplay.diagnostics.PlaybackTrace
import tv.airplay.ui.PaperplaneMark

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val panelColor = Color(0xFF0E1722)
private val infoColor = Color(0xFFB9D9EC)

@Composable
fun PlaybackTracePanel(close: () -> Unit) {
    var snapshot by remember { mutableStateOf(PlaybackTrace.snapshot()) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(paused) {
        while (!paused) {
            if ((snapshot.recent.firstOrNull()?.number ?: 0L) != PlaybackTrace.number) snapshot = PlaybackTrace.snapshot()
            delay(350)
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var tab by remember { mutableStateOf(TraceTab.STATE) }
        val focus = remember { FocusRequester() }
        Column(Modifier.fillMaxSize().background(panelColor).onPreviewKeyEvent {
            if (it.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU || it.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_INFO) {
                if (it.type == KeyEventType.KeyUp) close()
                true
            } else false
        }.padding(horizontal = 28.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PaperplaneMark(Modifier.size(36.dp))
                Text("Диагностика AirPlay", color = Color.White, fontSize = 21.sp, modifier = Modifier.weight(1f))
                TraceButton("Состояние", Modifier.focusRequester(focus)) { tab = TraceTab.STATE }
                TraceButton("История") { tab = TraceTab.HISTORY }
                TraceButton("Пакеты ТВ") { tab = TraceTab.PACKAGES }
                TraceButton(if (paused) "Обновлять" else "Зафиксировать") { paused = !paused }
                TraceButton("Закрыть", click = close)
            }
            Text(tab.caption,
                color = infoColor, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))
            key(tab) {
                val entries = when (tab) {
                    TraceTab.STATE -> snapshot.latest.filterNot { it.key.startsWith("TV · пакеты") }
                    TraceTab.HISTORY -> snapshot.recent
                    TraceTab.PACKAGES -> snapshot.latest.filter { it.key.startsWith("TV · пакеты") }
                }
                val state = rememberLazyListState()
                val scope = rememberCoroutineScope()
                var focused by remember { mutableStateOf(false) }
                LazyColumn(state = state, modifier = Modifier.fillMaxSize().onFocusChanged { focused = it.hasFocus }
                    .border(1.dp, if (focused) infoColor else Color.Transparent)
                    .onPreviewKeyEvent { key ->
                        if (key.key != Key.DirectionDown && key.key != Key.DirectionUp) return@onPreviewKeyEvent false
                        if (key.key == Key.DirectionUp && !state.canScrollBackward) return@onPreviewKeyEvent false
                        if (key.type == KeyEventType.KeyDown) scope.launch {
                            val step = state.layoutInfo.viewportSize.height * .30f
                            state.scrollBy(if (key.key == Key.DirectionDown) step else -step)
                        }
                        true
                    }.focusable()) {
                    items(entries, key = { if (tab == TraceTab.HISTORY) it.number.toString() else it.key }) { record ->
                        Text(record.line, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp,
                            fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth().padding(4.dp))
                    }
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

private enum class TraceTab(val caption: String) {
    STATE("Последнее наблюдение каждого вида · время от запуска приложения"),
    HISTORY("Последние 300 событий · новые сверху"),
    PACKAGES("Пакеты Android, видимые Paperplane на ТВ · приложение iPhone указано в RX · audio source"),
}

@Composable
private fun TraceButton(label: String, modifier: Modifier = Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(label, color = if (focused) panelColor else Color.White, fontSize = 14.sp, fontWeight = tv.airplay.ui.ButtonLabelWeight,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.background(if (focused) infoColor else Color(0xFF283949),
            RoundedCornerShape(4.dp)).clickable(onClick = click).padding(horizontal = 9.dp, vertical = 6.dp))
}
