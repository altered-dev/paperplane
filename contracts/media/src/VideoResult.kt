package tv.airplay.domain.media

sealed interface VideoResult {
    data object Finished : VideoResult
    data class Failed(val message: String) : VideoResult
}
