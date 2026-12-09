package tv.airplay.music.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.airplay.diagnostics.PlaybackTrace
import tv.airplay.music.platform.ArtworkSource
import tv.airplay.music.platform.MusicDiagnostics
import tv.airplay.ui.graphics.ArtworkDecoder

fun playbackArtwork(read: (Long) -> ByteArray?): ArtworkSource = ArtworkSource { key ->
    val bytes = read(key)
    if (bytes == null) {
        PlaybackTrace.event("music.art.decode") { "key=$key bytes=null discarded=stale-or-missing" }
        return@ArtworkSource null
    }
    withContext(Dispatchers.Default) {
        try { ArtworkDecoder.decode(bytes, 1024) } catch (_: IllegalArgumentException) { null }
    }.also { bitmap ->
        PlaybackTrace.event("music.art.decode") {
            "key=$key bytes=${bytes.size} width=${bitmap?.width} height=${bitmap?.height}"
        }
    }
}

object MusicPlaybackDiagnostics : MusicDiagnostics {
    override fun changed(key: String, detail: () -> String) = PlaybackTrace.changed(key, detail)
    override fun event(key: String, detail: () -> String) = PlaybackTrace.event(key, detail)
}
