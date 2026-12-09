package io.github.jqssun.airplay.renderer

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import io.github.jqssun.airplay.renderer.DecoderSelector.Companion.videoCaps
import tv.airplay.domain.FrameSize
import tv.airplay.domain.MirrorProfile
import tv.airplay.video.data.output.canStartMirrorDecoder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class VideoRenderer(ctx: Context) {

    private val lock = Object()
    private val pipeline = VideoPipeline()
    val renderedFrameCount get() = pipeline.renderedFrameCount
    @Volatile var decodedSize: FrameSize? = null
        private set
    val selector = DecoderSelector(ctx)
    private var avcDecoder: MediaCodecInfo? = null
    private var hevcDecoder: MediaCodecInfo? = null
    private var maxFps = 0
    private var codec: MediaCodec? = null
    private var events: DecoderEvents? = null
    private val callbackThread = lazy { HandlerThread("AirPlay video buffers").apply { start() } }
    private val outputLock = Any()
    private var currentH265 = false
    private var videoWidth = 0
    private var videoHeight = 0
    private var firstFrameQueued = false

    // stats
    @Volatile var renderedFps = 0; private set
    @Volatile var bitrateBps = 0L; private set
    @Volatile var inputPackets = 0L; private set
    @Volatile var decodedBuffers = 0L; private set
    @Volatile var codecName = ""; private set
    @Volatile var droppedFrames = 0L; private set
    @Volatile var framePacingJitterUs = 0L; private set

    var enforceSdr = true
    var keyAllowFrameDrop = true
    var scheduledOutputBufferRelease = true
    var benchmarkLog = false
    var benchmarkLogCallback: ((String) -> Unit)? = null
    private var swapsAtLastReport = 0L
    private var _bytesThisSec = 0L
    private var _lastStatReset = 0L
    private val _frameIntervalsNs = LongArray(120)
    private var _frameIntervalIdx = 0
    private var _frameIntervalCount = 0
    private var _lastOutputFrameNs = 0L

    fun setResolution(w: Int, h: Int) = synchronized(lock) {
        if (w == videoWidth && h == videoHeight) return@synchronized
        videoWidth = w
        videoHeight = h
        pipeline.setVideoSize(w, h)
        stopCodec()
    }

    // doesn't restart codec; decoder renders into pipeline's own persistent surface
    fun setSurface(surface: Surface) = pipeline.setDisplaySurface(surface)

    fun clearSurface(surface: Surface) = pipeline.clearDisplaySurface(surface)

    fun setWindowActive(active: Boolean) = pipeline.setWindowActive(active)

    fun selectDecoders(w: Int, h: Int, fps: Int, h265: Boolean?): Boolean = synchronized(lock) {
        avcDecoder = selector.avc()
        hevcDecoder = if (h265 != false) selector.hevc(avcDecoder, w, h, fps, force = h265 == true) else null
        maxFps = fps
        Log.i(TAG, "decoders: avc=${avcDecoder?.name} hevc=${hevcDecoder?.name}")
        hevcDecoder != null
    }

    // unknown limits default to 1080p
    fun maxResolution(): Pair<Int, Int> =
        listOfNotNull(avcDecoder?.let { it to DecoderSelector.AVC }, hevcDecoder?.let { it to DecoderSelector.HEVC })
            .map { (info, mime) ->
                runCatching { info.videoCaps(mime).let { it.supportedWidths.upper to it.supportedHeights.upper } }
                    .getOrDefault(1920 to 1080)
            }
            .reduceOrNull { (w1, h1), (w2, h2) -> minOf(w1, w2) to minOf(h1, h2) } ?: (1920 to 1080)

    // codec per mirror session; pipeline persists across sessions
    fun startSession() = synchronized(lock) { _resetStats() }

    fun stopSession() = synchronized(lock) {
        stopCodec()
        pipeline.discardFrame()
    }

    private fun _resetStats() {
        renderedFps = 0; bitrateBps = 0; inputPackets = 0; decodedBuffers = 0; codecName = ""
        droppedFrames = 0; framePacingJitterUs = 0
        swapsAtLastReport = renderedFrameCount
        _bytesThisSec = 0
        _lastStatReset = android.os.SystemClock.elapsedRealtime()
    }

    private fun _updateStats(size: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        val elapsed = now - _lastStatReset
        if (_lastStatReset == 0L) _lastStatReset = now
        else if (elapsed >= 1000) {
            val swaps = renderedFrameCount
            renderedFps = (((swaps - swapsAtLastReport).coerceAtLeast(0L) * 1_000L) / elapsed).toInt()
            swapsAtLastReport = swaps
            bitrateBps = _bytesThisSec * 8_000 / elapsed
            framePacingJitterUs = synchronized(outputLock) { _computeFramePacingJitterUs() }
            _bytesThisSec = 0
            _lastStatReset = now
            if (benchmarkLog) _emitBenchmarkLine()
        }
        _bytesThisSec += size
        inputPackets++
    }

    private fun _emitBenchmarkLine() {
        val msg = "swapsPerSecond=$renderedFps inputBitrate=${bitrateBps / 1000}kbps " +
            "dequeueJitter=${framePacingJitterUs}us inputPackets=$inputPackets decodedBuffers=$decodedBuffers " +
            "dropped=$droppedFrames codec=$codecName " +
            "res=${videoWidth}x${videoHeight}"
        Log.i(BENCH_TAG, msg)
        benchmarkLogCallback?.invoke(msg)
    }

    fun feedFrame(data: ByteArray, ntpTimeNs: Long, isH265: Boolean, current: () -> Boolean): Boolean {
        return synchronized(lock) {
            _updateStats(data.size)
            if (videoWidth == 0 || videoHeight == 0) return false

            if (codec == null || events?.failed == true || isH265 != currentH265) {
                // a stale reference frame decodes to corruption, so wait for a keyframe to (re)start
                if (!canStartMirrorDecoder(data, isH265)) {
                    if (codec != null) stopCodec()
                    return false
                }
                stopCodec()
            }

            try {
                if (codec == null) startCodec(isH265)
                _feedToCodec(data, ntpTimeNs, current)
            } catch (e: Exception) {
                Log.w(TAG, "Codec error, resetting", e)
                stopCodec()
                false
            }
        }
    }

    private fun _feedToCodec(data: ByteArray, ntpTimeNs: Long, current: () -> Boolean): Boolean {
        val c = codec ?: return false
        val inputs = events?.input ?: return false
        // Backpressure reaches the mirror TCP reader. A slow codec must not drop a reference picture.
        while (current()) {
            val idx = inputs.poll(50, TimeUnit.MILLISECONDS) ?: continue
            if (idx < 0 || !current()) return false
            val buf = checkNotNull(c.getInputBuffer(idx))
            buf.clear()
            buf.put(data)
            c.queueInputBuffer(idx, 0, data.size, ntpTimeNs / 1000, 0)
            if (!firstFrameQueued) Log.d(TAG, "First mirror input queued timestampKnown=${ntpTimeNs > 0}")
            firstFrameQueued = true
            return true
        }
        return false
    }

    private fun startCodec(h265: Boolean) {
        if (maxFps == 0) selectDecoders(MirrorProfile.WIDTH, MirrorProfile.HEIGHT, MirrorProfile.FPS, MirrorProfile.HEVC)
        pipeline.start()
        pipeline.setVideoSize(videoWidth, videoHeight)
        val s = pipeline.inputSurface ?: return
        currentH265 = h265
        val mime = if (h265) DecoderSelector.HEVC else DecoderSelector.AVC
        val info = (if (h265) hevcDecoder else avcDecoder) ?: error("no decoder selected for $mime")

        firstFrameQueued = false
        try {
            _startWithLadder(info, mime, s, h265)
        } catch (e: Exception) {
            // strict hw decoders reject configs beyond their real limits
            val sw = selector.software(mime, videoWidth, videoHeight) ?: throw e
            Log.w(TAG, "Hardware decoder failed, trying software fallback", e)
            _startWithLadder(sw, mime, s, h265)
        }
        Log.i(TAG, "Video codec started: $mime ${videoWidth}x${videoHeight} ($codecName)")
    }

    private fun _startWithLadder(info: MediaCodecInfo, mime: String, s: Surface, h265: Boolean) {
        var tryNum = 0
        while (true) {
            val format = _format(mime, info)
            val more = selector.lowLatencyOptions(format, info, mime, tryNum)
            try {
                _startDecoder(MediaCodec.createByCodecName(info.name), format, s, h265)
                return
            } catch (e: Exception) {
                if (!more) throw e
                Log.w(TAG, "configure try $tryNum failed: $format", e)
                tryNum++
            }
        }
    }

    private fun _format(mime: String, info: MediaCodecInfo) = MediaFormat.createVideoFormat(mime, videoWidth, videoHeight).apply {
        setInteger(MediaFormat.KEY_FRAME_RATE, maxFps)
        if (selector.adaptive(info, mime)) {
            setInteger(MediaFormat.KEY_MAX_WIDTH, videoWidth)
            setInteger(MediaFormat.KEY_MAX_HEIGHT, videoHeight)
        }
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(videoWidth * videoHeight * 3 / 4, 1024 * 1024))
        if (enforceSdr) {
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            setInteger(MediaFormat.KEY_ALLOW_FRAME_DROP, if (keyAllowFrameDrop) 1 else 0)
        }
    }

    private fun _startDecoder(c: MediaCodec, format: MediaFormat, surface: Surface, h265: Boolean) {
        val callbacks = DecoderEvents()
        try {
            c.setCallback(callbacks, Handler(callbackThread.value.looper))
            c.configure(format, surface, null, 0)
            c.start()
        } catch (e: Exception) {
            callbacks.retire()
            try { c.release() } catch (_: Exception) {}
            throw e
        }
        codec = c
        events = callbacks
        codecName = (if (h265) "H.265" else "H.264") + " (${c.name})"
    }

    private fun stopCodec() {
        events?.retire()
        events = null
        decodedSize = null
        _frameIntervalIdx = 0
        _frameIntervalCount = 0
        _lastOutputFrameNs = 0L
        codec?.let {
            runCatching { it.stop() }.onFailure { error -> Log.w(TAG, "Decoder stop failed", error) }
            runCatching { it.release() }.onFailure { error -> Log.w(TAG, "Decoder release failed", error) }
        }
        codec = null
    }

    /** Output arrives independently of new input, including the last frame of an idle mirror. */
    private inner class DecoderEvents : MediaCodec.Callback() {
        val input = LinkedBlockingQueue<Int>()
        private val clock = MirrorFrameClock()
        private var active = true
        private var outputCount = 0L
        @Volatile var failed = false
            private set

        fun retire(): Unit = synchronized(outputLock) {
            active = false
            input.clear()
            input.offer(-1)
        }

        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            synchronized(outputLock) { if (active) input.offer(index) }
        }

        override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) {
            fail(error)
        }

        private fun fail(error: RuntimeException): Unit = synchronized(outputLock) {
            if (active) {
                failed = true
                retire()
                Log.w(TAG, "Mirror decoder callback failed", error)
            }
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            synchronized(outputLock) {
                if (!active) return
                try {
                    updateDimensions(format)
                } catch (error: RuntimeException) {
                    fail(error)
                }
            }
        }

        private fun updateDimensions(format: MediaFormat) {
            fun dimension(key: String, start: String, end: String): Int {
                val full = if (format.containsKey(key)) format.getInteger(key) else 0
                return if (format.containsKey(end)) {
                    format.getInteger(end) - (if (format.containsKey(start)) format.getInteger(start) else 0) + 1
                } else full
            }
            val width = dimension(MediaFormat.KEY_WIDTH, "crop-left", "crop-right")
            val height = dimension(MediaFormat.KEY_HEIGHT, "crop-top", "crop-bottom")
            if (width > 0 && height > 0) {
                val size = FrameSize(width, height)
                if (decodedSize != size) Log.d(TAG, "Decoded mirror frame ${width}×$height")
                decodedSize = size
                pipeline.setDisplayAspect(width, height)
            }
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            synchronized(outputLock) {
                if (!active) return
                try {
                    if (scheduledOutputBufferRelease) {
                        codec.releaseOutputBuffer(index, clock.releaseAt(info.presentationTimeUs, System.nanoTime()))
                    } else {
                        codec.releaseOutputBuffer(index, true)
                    }
                    decodedBuffers++
                    _recordOutputFrameTime()
                    outputCount++
                    if (outputCount == 1L) {
                        Log.d(TAG, "First decoded mirror buffer released timestampKnown=${info.presentationTimeUs > 0}")
                    } else if (outputCount == 30L) {
                        Log.i(TAG, "Mirror decoder released 30 frames")
                    }
                } catch (error: IllegalStateException) {
                    fail(error)
                }
            }
        }
    }

    fun release() = synchronized(lock) {
        stopCodec()
        if (callbackThread.isInitialized()) {
            callbackThread.value.quitSafely()
            callbackThread.value.join()
        }
        pipeline.release()
        _resetStats()
    }

    private fun _recordOutputFrameTime() {
        val now = System.nanoTime()
        if (_lastOutputFrameNs > 0) {
            _frameIntervalsNs[_frameIntervalIdx % _frameIntervalsNs.size] = now - _lastOutputFrameNs
            _frameIntervalIdx++
            _frameIntervalCount++
        }
        _lastOutputFrameNs = now
    }

    private fun _computeFramePacingJitterUs(): Long {
        val count = _frameIntervalCount.coerceAtMost(_frameIntervalsNs.size)
        if (count < 2) return 0

        var sum = 0.0
        var sumSq = 0.0
        for (i in 0 until count) {
            val interval = _frameIntervalsNs[i].toDouble()
            sum += interval
            sumSq += interval * interval
        }
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return (kotlin.math.sqrt(variance.coerceAtLeast(0.0)) / 1000.0).toLong()
    }

    companion object {
        private const val TAG = "VideoRenderer"
        private const val BENCH_TAG = "BENCHMARK"
    }
}
