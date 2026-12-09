package tv.airplay.diagnostics.presentation

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import tv.airplay.diagnostics.PlaybackTrace

class DiagnosticsPanel {
    private val visible = mutableStateOf(false)

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!PlaybackTrace.enabled || event.keyCode !in setOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO)) return false
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) visible.value = !visible.value
        return true
    }

    @Composable
    fun Content() {
        if (PlaybackTrace.enabled && visible.value) PlaybackTracePanel { visible.value = false }
    }
}
