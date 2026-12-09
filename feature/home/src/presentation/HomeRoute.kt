package tv.airplay.setup.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.airplay.network.LocalNetwork

typealias HomeTabs = @Composable (LocalNetwork, () -> Unit, @Composable () -> Unit) -> Unit

@Composable
fun HomeRoute(settingsButton: (@Composable (Modifier) -> Unit)? = null, tabs: HomeTabs = { _, _, content -> content() }) {
    val model: HomeViewModel = hiltViewModel()
    val ui by model.state.collectAsStateWithLifecycle()
    HomeScreen(remember(model) { model::handleEvent }, ui, model.effects, settingsButton, tabs)
}
