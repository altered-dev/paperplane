package tv.airplay.music.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.airplay.music.Music

@Composable
fun MusicRoute(key: Music, leave: () -> Unit) {
    val model = hiltViewModel<MusicViewModel, MusicViewModel.Factory> { factory -> factory.create(key) }
    val currentLeave by rememberUpdatedState(leave)
    val ui by model.state.collectAsStateWithLifecycle()
    MusicScreen(key, remember(model) { model::handleEvent }, ui, model.effects, model.artwork, model.diagnostics) {
        currentLeave()
    }
}
