package tv.airplay.receiver.presentation

import tv.airplay.diagnostics.PlaybackTrace

import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import tv.airplay.domain.Mode
import tv.airplay.domain.media.MusicPosition
import tv.airplay.ui.graphics.ArtworkDecoder
import tv.airplay.domain.Playback
import tv.airplay.domain.ReceiverState
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** All public calls and MediaSession writes run on the service's main thread. */
internal class SessionMetadata(private val session: MediaSession) {
    private data class Description(val title: String, val artist: String, val sender: String,
                                   val mode: Mode, val duration: Int)

    private val main = Handler(Looper.getMainLooper())
    private val decoder = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(1))
    private var description: Description? = null
    private var artwork: ByteArray? = null
    private var thumbnail: Bitmap? = null
    private var generation = 0L
    private var closed = false

    fun update(active: ReceiverState.Active?, video: Playback?, music: MusicPosition?, mirrorDuration: Int?) {
        if (closed) return
        val next = when (active?.mode) {
            Mode.MUSIC -> Description(active.track.title.ifBlank { "Музыка по AirPlay" },
                active.track.artist, active.senderName, Mode.MUSIC, music?.duration ?: 0)
            Mode.VIDEO -> Description(video?.title?.takeIf(String::isNotBlank) ?: "Видео по AirPlay",
                "", active.senderName, Mode.VIDEO, video?.takeUnless { it.live }?.duration ?: 0)
            Mode.MIRROR -> Description("Повтор экрана", "", active.senderName, Mode.MIRROR, mirrorDuration ?: 0)
            null -> null
        }
        val bytes = active?.takeIf { it.mode == Mode.MUSIC }?.track?.artwork
            ?.takeIf { it.size in 1..2_000_000 }
        val changed = artwork !== bytes && !artwork.contentEquals(bytes)
        if (!changed && description == next) return
        description = next
        if (changed) {
            artwork = bytes
            thumbnail = null
            val request = ++generation
            decoder.queue.clear()
            if (bytes != null) decoder.execute {
                val result = try { ArtworkDecoder.decode(bytes, 320) } catch (_: IllegalArgumentException) { null } ?: return@execute
                main.post {
                    if (closed || request != generation) {
                        result.recycle()
                    } else {
                        thumbnail = result
                        publish()
                    }
                }
            }
        }
        // A track or mode change clears stale metadata immediately, even while decoding new art.
        publish()
    }

    private fun publish() {
        val item = description
        PlaybackTrace.changed("session.metadata") {
            "mode=${item?.mode} title='${item?.title}' artist='${item?.artist}' sender='${item?.sender}' durationMs=${item?.duration} " +
                "artBytes=${artwork?.size} thumbnail=${thumbnail != null}"
        }
        if (item == null) {
            session.setMetadata(null)
            return
        }
        val metadata = MediaMetadata.Builder().apply {
            putString(MediaMetadata.METADATA_KEY_TITLE, item.title)
            putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, item.title)
            if (item.artist.isNotBlank()) putString(MediaMetadata.METADATA_KEY_ARTIST, item.artist)
            val subtitle = item.artist.ifBlank { item.sender }
            if (subtitle.isNotBlank()) putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
            val detail = when {
                item.sender.isNotBlank() && item.sender != subtitle -> item.sender
                item.mode == Mode.VIDEO && item.title != "Видео по AirPlay" -> "Видео по AirPlay"
                else -> ""
            }
            if (detail.isNotEmpty()) putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, detail)
            if (item.duration > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, item.duration.toLong())
            thumbnail?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        }
        session.setMetadata(metadata.build())
    }

    fun close() {
        if (closed) return
        closed = true
        generation++
        decoder.shutdownNow()
        description = null
        artwork = null
        thumbnail = null
        session.setMetadata(null)
    }
}
