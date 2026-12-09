package tv.airplay.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun NetworkConnection(name: String, ethernet: Boolean, compact: Boolean = false, settings: () -> Unit) {
    Row(Modifier.heightIn(min = if (compact) 48.dp else 58.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Устройство подключено к сети", color = Muted, fontSize = 22.sp)
        var focused by remember { mutableStateOf(false) }
        Row(Modifier.onFocusChanged { focused = it.isFocused }.focusRing(focused, 8)
            .clickable(interactionSource = null, indication = null, role = Role.Button,
                onClickLabel = "Настройки сети", onClick = settings)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(if (ethernet) "ethernet" else "wifi", Modifier.size(24.dp), Muted)
            Text(name, color = Muted, fontSize = 22.sp, fontWeight = ButtonLabelWeight)
        }
    }
}
