package tv.airplay.video.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.airplay.domain.media.SurfaceOutput
import tv.airplay.video.Video

@Composable
fun VideoRoute(key: Video, surface: SurfaceOutput) {
    val model = hiltViewModel<VideoViewModel, VideoViewModel.Factory> { factory -> factory.create(key) }
    val ui by model.state.collectAsStateWithLifecycle()
    VideoScreen(key.route, ui, surface, model.effects, remember(model) { model::handleEvent })
}
