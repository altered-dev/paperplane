package tv.airplay.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

fun interface ProductHome {
    @Composable
    fun Content(settingsButton: @Composable (Modifier) -> Unit)
}
