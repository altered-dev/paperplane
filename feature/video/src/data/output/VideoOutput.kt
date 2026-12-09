package tv.airplay.video.data.output

import tv.airplay.domain.media.DirectVideoOutput

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import tv.airplay.domain.FrameSize
import tv.airplay.domain.Playback

class VideoOutput(private val context: Context) : DirectVideoOutput {
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    override val hasDirectVideo: Boolean get() = player != null
    private var clientGain = 1f
    private var senderTitle = ""
    override var wantsPlayback = false
        private set
    private var focusAllowsPlayback = true
    private var windowActive = true
    private var fallbackTitle = ""
    override val knownVideoTitle: String get() = senderTitle.ifBlank {
        player?.mediaMetadata?.let { info ->
            val title = info.title?.toString()?.trim().orEmpty().ifBlank { info.displayTitle?.toString()?.trim().orEmpty() }
            listOf(title, info.subtitle?.toString()?.trim().orEmpty())
                .filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        }.orEmpty()
    }

    override fun offerFallbackTitle(value: String) {
        if (player != null && knownVideoTitle.isBlank() && fallbackTitle.isBlank()) fallbackTitle = value.trim()
    }

    override fun setSenderTitle(value: String) {
        if(player==null) return
        val title=value.trim()
        if(title.isNotEmpty() && title!=senderTitle) {
            senderTitle=title
            Log.d("AirPlayTV","Video title received from sender")
        }
    }

    override fun setGain(gain: Float) {
        clientGain=gain
        player?.volume=gain
    }
    private var openSurface: Surface? = null
    private var rendered = false
    private var loadingTimeout: Runnable? = null
    private var onLoadTimeout: (() -> Unit)? = null

    fun attachVideo(surface: Surface) {
        if (openSurface !== surface) rendered = false
        openSurface = surface
        player?.let {
            it.setVideoSurface(surface)
            updatePlaybackPermission()
            watchFirstFrame()
        }
    }
    fun detachVideo(surface: Surface) {
        if (openSurface !== surface) return
        openSurface = null
        clearLoadingTimeout()
        player?.let {
            it.playWhenReady = false
            it.clearVideoSurface(surface)
        }
    }

    fun play(location: String, position: Int, finished: (String?) -> Unit) {
        endVideo()
        val uri = Uri.parse(location)
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrEmpty() || uri.userInfo != null) {
            finished("Неподдерживаемый адрес видео")
            return
        }
        val media = ExoPlayer.Builder(context).build()
        player = media
        media.volume=clientGain
        media.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
        openSurface?.let(media::setVideoSurface)
        media.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (player !== media) return
                Log.w("AirPlayTV", "Video failed: ${error.errorCodeName} (${error.cause?.javaClass?.simpleName})")
                val http = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                if (http != null) {
                    val resource = when {
                        http.dataSpec.uri == uri -> "initial"
                        http.dataSpec.uri.lastPathSegment?.endsWith(".m3u8", true) == true -> "child-playlist"
                        else -> "child-resource"
                    }
                    // Report only known phrases. Server replies may contain signed URLs.
                    val body = String(http.responseBody, 0, minOf(http.responseBody.size, 4096), Charsets.UTF_8)
                    val reason = listOf("user-agent", "user agent", "invalid ip", "ip mismatch", "expired",
                        "signature", "forbidden", "access denied", "bad request")
                        .firstOrNull { body.contains(it, ignoreCase = true) } ?: "unspecified"
                    Log.w("AirPlayTV", "Video HTTP ${http.responseCode}: resource=$resource bodyBytes=${http.responseBody.size} reason=$reason")
                }
                val message = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Источник видео не ответил вовремя"
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "Не удалось подключиться к источнику видео"
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> http?.let { "Источник отклонил запрос видео (HTTP ${it.responseCode})" }
                        ?: "Источник отклонил запрос видео"
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "Источник передал некорректный плейлист видео"
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "Формат плейлиста не поддерживается"
                    PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
                    PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION ->
                        "Не удалось воспроизвести защищённое видео на этом устройстве"
                    PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK -> {
                        val secureBuffer = generateSequence<Throwable>(error) { it.cause }
                            .any { cause -> cause.stackTrace.any { frame ->
                                frame.className == "android.media.MediaCodec" &&
                                    frame.methodName == "native_queueSecureInputBuffer"
                            } }
                        if (secureBuffer) "Не удалось воспроизвести защищённую дорожку на этом устройстве"
                        else "Не удалось воспроизвести видео (${error.errorCode})"
                    }
                    else -> "Не удалось воспроизвести видео (${error.errorCode})"
                }
                finished(message)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (player !== media) return
                if (state == Player.STATE_ENDED) finished(null)
            }
            override fun onRenderedFirstFrame() {
                if (player === media) {
                    rendered=true
                    clearLoadingTimeout()
                    Log.i("AirPlayTV", "Direct video rendered first frame")
                }
            }
        })
        onLoadTimeout = {
            if (player === media) finished("Время ожидания загрузки видео истекло")
        }
        media.setMediaItem(MediaItem.fromUri(uri), position.coerceAtLeast(0).toLong())
        wantsPlayback = true
        updatePlaybackPermission()
        watchFirstFrame()
        media.prepare()
    }

    override fun seek(position: Int) {
        player?.seekTo(position.coerceAtLeast(0).toLong())
    }

    override fun seekBy(milliseconds: Long): Int? {
        val media = player ?: return null
        if (!media.isCurrentMediaItemSeekable) return null
        val upper = media.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val from = media.currentPosition
        val position = (from + milliseconds).coerceIn(0L, upper)
        if (position == from) return null
        media.seekTo(position)
        Log.i("AirPlayTV", "TV video seek to ${position / 1000}s")
        return (position - from).toInt()
    }

    override fun rate(playing: Boolean) {
        wantsPlayback = playing
        updatePlaybackPermission()
    }

    override fun allowPlaybackForFocus(allowed: Boolean) {
        focusAllowsPlayback = allowed
        updatePlaybackPermission()
    }

    override fun setWindowActive(active: Boolean) {
        if (windowActive == active) return
        windowActive = active
        updatePlaybackPermission()
        watchFirstFrame()
    }

    private fun updatePlaybackPermission() {
        player?.playWhenReady = wantsPlayback && focusAllowsPlayback && windowActive && openSurface != null
    }

    override fun playback(): Playback {
        val media = player ?: return Playback()
        val size = media.videoSize
        val dimensions = FrameSize((size.width * size.pixelWidthHeightRatio).toInt(), size.height)
            .takeIf { it.width > 0 && it.height > 0 }
        val duration = media.duration
        return Playback(
            position = media.currentPosition.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            duration = duration.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            playing = media.isPlaying,
            ready = duration != C.TIME_UNSET || media.playbackState == Player.STATE_READY,
            frameSize = dimensions,
            buffering = media.playbackState == Player.STATE_BUFFERING || media.playbackState == Player.STATE_IDLE,
            seekable = media.isCurrentMediaItemSeekable,
            live = media.isCurrentMediaItemLive,
            title = knownVideoTitle.ifBlank { fallbackTitle },
            firstFrame = rendered,
            positionKnown = rendered || media.playbackState == Player.STATE_READY,
        )
    }

    override fun endVideo() {
        clearLoadingTimeout()
        onLoadTimeout = null
        wantsPlayback = false
        senderTitle=""
        fallbackTitle=""
        val previous = player
        rendered=false
        player = null
        previous?.release()
    }

    private fun clearLoadingTimeout() {
        loadingTimeout?.let(main::removeCallbacks)
        loadingTimeout = null
    }

    private fun watchFirstFrame() {
        clearLoadingTimeout()
        val timeout = onLoadTimeout ?: return
        if (windowActive && openSurface != null && !rendered) {
            loadingTimeout = Runnable(timeout).also { main.postDelayed(it, 25_000) }
        }
    }

}
