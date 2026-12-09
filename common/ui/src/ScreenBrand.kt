package tv.airplay.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalScreenBrand = staticCompositionLocalOf<@Composable () -> Unit> { {} }
