package tv.airplay.airplay.data

import tv.airplay.domain.media.PlaybackAudioState

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import tv.airplay.protocol.AirPlayEngine

/** Owns focus and native audio attempts. A late native result cannot revive a replaced stream. */
class ReceiverAudio(
    private val audio: AudioManager,
    private val main: Handler,
    private val worker: AirPlayWorker,
    private val engine: AirPlayEngine,
    private val allowVideoPlayback: (Boolean) -> Unit,
    private val disconnected: () -> Unit,
    private val changed: () -> Unit,
) : PlaybackAudioState {
    private data class Stream(val format: Int, val samples: Int, val mirror: Boolean)
    private var stream: Stream? = null
    @Volatile private var revision = 0L
    private var mirrorStartedAt = 0L
    private var nextBufferSampleAt = 0L
    private var granted = false
    private var request: AudioFocusRequest? = null
    private val standby = MirrorAudioStandby(worker::post, { delay, action ->
        val task = Runnable(action)
        main.postDelayed(task, delay)
        val cancel = { main.removeCallbacks(task) }
        cancel
    }, engine::standbyAudio, engine::stopAudio, ::abandonFocus)
    override var interrupted = false
        private set
    override var running = false
        private set
    override var failure: String? = null
        private set
    val mirrorAudio get() = stream?.mirror == true

    fun requestFocus(): Boolean {
        if (granted) return !interrupted
        lateinit var attempt: AudioFocusRequest
        attempt = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change ->
                if (granted && request === attempt) focusChanged(change)
            }, main).build()
        granted = audio.requestAudioFocus(attempt) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) request = attempt
        return granted
    }

    fun abandonFocus() {
        val previous = request
        request = null
        granted = false
        interrupted = false
        if (previous != null) audio.abandonAudioFocusRequest(previous)
        allowVideoPlayback(true)
    }

    fun configure(format: Int, samples: Int, mirror: Boolean) {
        if (!mirror) {
            if (mirrorAudio) reset() else endStandby()
        }
        ++revision
        stream = Stream(format, samples, mirror)
        running = false
    }

    fun start() {
        val current = stream ?: return
        val beforeFocus = SystemClock.elapsedRealtime()
        val hasFocus = requestFocus()
        val afterFocus = SystemClock.elapsedRealtime()
        Log.i("AirPlayTV", "Audio focus granted=$hasFocus screen=${current.mirror} elapsedMs=$afterFocus waitMs=${afterFocus - beforeFocus}")
        if (!hasFocus) {
            endStandby()
            if (!current.mirror && !interrupted) failure = "Не удалось получить доступ к звуку"
            return
        }
        failure = null
        standby.resume()
        val attempt = ++revision
        worker.post {
            if (revision != attempt) return@post
            val entered = SystemClock.elapsedRealtime()
            Log.i("AirPlayTV", "Audio worker screen=${current.mirror} elapsedMs=$entered queuedMs=${entered - afterFocus}")
            val started = engine.audio(current.format, current.samples, current.mirror)
            Log.i("AirPlayTV", "Audio output start returned=$started durationMs=${SystemClock.elapsedRealtime() - entered}")
            main.post {
                if (revision == attempt && stream === current) {
                    running = started
                    if (started && current.mirror) {
                        mirrorStartedAt = entered
                        nextBufferSampleAt = entered + 10_000
                        observeStartup(attempt, entered)
                    }
                    if (!current.mirror && !started) failure = "Не удалось запустить звук"
                    changed()
                }
            }
        }
    }

    private fun observeStartup(attempt: Long, entered: Long) {
        for (delay in listOf(250L, 1_000L, 3_000L)) {
            val deadline = entered + delay
            main.postDelayed({
                if (revision == attempt) worker.post {
                    if (revision == attempt) engine.reportMirrorBuffer(entered)
                }
            }, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
    }

    fun sampleMirrorPlayback() {
        val now = SystemClock.elapsedRealtime()
        if (!running || !mirrorAudio || now < nextBufferSampleAt) return
        val attempt = revision
        val startedAt = mirrorStartedAt
        nextBufferSampleAt = now + 10_000
        worker.post {
            if (revision == attempt) engine.reportMirrorBuffer(startedAt)
        }
    }

    private fun clearStream() {
        ++revision
        stream = null
        running = false
        failure = null
    }

    fun reset() {
        clearStream()
        standby.hardClose()
    }

    fun endStandby() {
        if (standby.retained) {
            standby.hardClose()
            if (stream == null) abandonFocus()
        }
    }

    fun teardown(mirrorVisible: Boolean) {
        val wasMirror = mirrorAudio
        clearStream()
        standby.teardown(wasMirror, mirrorVisible, granted && !interrupted)
    }

    private fun focusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> disconnected()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (standby.retained && stream == null) {
                    endStandby()
                    changed()
                    return
                }
                interrupted = true
                allowVideoPlayback(false)
                ++revision
                running = false
                standby.hardClose()
                changed()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (!interrupted) return
                interrupted = false
                allowVideoPlayback(true)
                start()
                changed()
            }
        }
    }
}
