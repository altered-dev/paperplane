package tv.airplay.video.data.output

import tv.airplay.domain.media.MirrorFrames
import tv.airplay.domain.media.MirrorVideoOutput

import android.content.Context
import android.util.Log
import android.view.Surface
import io.github.jqssun.airplay.renderer.VideoRenderer
import java.util.concurrent.Executors
import tv.airplay.domain.FrameSize
import tv.airplay.domain.MirrorProfile

/** Owns decoder calls independently of AirPlay's callback thread and the display surface. */
class MirrorOutput(context: Context) : MirrorVideoOutput {
    private data class Batch(val frame: MirrorPacket?, val size: FrameSize?, val reset: Boolean, val close: Boolean, val source: Input?)

    private val renderer = VideoRenderer(context)
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "AirPlay mirror decoder") }
    private val pending = MirrorPackets(MAX_PACKETS, MAX_QUEUED_BYTES, MirrorProfile.FPS * 2)
    private val lock = pending.lock
    private var source: Input? = null
    private var firstInput = true
    private var pendingSize: FrameSize? = null
    private var scheduled = false
    private var reset = false
    private var closed = false

    override val frameCount get() = renderer.renderedFrameCount
    override val frameSize get() = renderer.decodedSize

    override fun size(width: Int, height: Int) = synchronized(lock) {
        if (closed || width !in 1..4096 || height !in 1..4096) return@synchronized
        pendingSize = FrameSize(width, height)
        pending.sizeAnnounced()
        schedule()
    }

    override fun input(open: () -> Boolean): Input = synchronized(lock) {
        val existing = source
        if (existing != null && existing.live()) return@synchronized existing
        if (existing != null) {
            clearPackets()
            schedule()
        }
        Input(open).also { source = it; lock.notifyAll() }
    }

    inner class Input internal constructor(private val open: () -> Boolean) : MirrorFrames {
        internal fun live() = open()

        override fun frame(data: ByteArray, time: Long, hevc: Boolean) =
            accept(this, data, time, hevc)
    }

    private fun accept(input: Input, data: ByteArray, time: Long, hevc: Boolean): Unit = synchronized(lock) {
        if (closed || source !== input || !input.live() || data.isEmpty()) return@synchronized
        if (firstInput) {
            firstInput = false
            val sync = data.size <= MAX_QUEUED_BYTES && canStartMirrorDecoder(data, hevc)
            Log.i("AirPlayTV", "First mirror packet sized=${pending.sized} sync=$sync")
        }
        when (pending.offerWhenReady(MirrorPacket(data, time, hevc)) { !closed && source === input && input.live() }) {
            MirrorPackets.Offer.GAP -> Log.w("AirPlayTV", "Mirror input queue full; waiting for a sync picture")
            MirrorPackets.Offer.WAITING, MirrorPackets.Offer.CLOSED -> return@synchronized
            MirrorPackets.Offer.FULL -> error("Producer returned while the mirror input queue was full")
            MirrorPackets.Offer.RESYNC -> reset = true
            MirrorPackets.Offer.QUEUED -> Unit
        }
        if (pending.sized) schedule()
    }

    override fun stop() = synchronized(lock) {
        if (closed) return@synchronized
        clearPackets()
        schedule()
    }

    fun attach(surface: Surface) = renderer.setSurface(surface)

    fun detach(surface: Surface) = renderer.clearSurface(surface)

    override fun setWindowActive(active: Boolean) = renderer.setWindowActive(active)

    override fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true
        clearPackets()
        schedule()
        worker.shutdown()
    }

    private fun clearPackets() {
        pending.clear(endSession = true)
        source = null
        pendingSize = null
        firstInput = true
        reset = true
    }

    private fun schedule() {
        if (!scheduled) {
            scheduled = true
            worker.execute(::decodePending)
        }
    }

    private fun decodePending() {
        while (true) {
            val batch = synchronized(lock) {
                val packet = pending.next()
                if (packet == null && pendingSize == null && !reset && !closed) {
                    scheduled = false
                    return
                }
                Batch(packet, pendingSize, reset, closed, source).also {
                    reset = false
                    pendingSize = null
                }
            }
            if (batch.close) {
                renderer.release()
                return
            }
            try {
                if (batch.reset) renderer.stopSession()
                batch.size?.let { renderer.setResolution(it.width, it.height) }
                batch.frame?.let {
                    val accepted = renderer.feedFrame(it.bytes, it.time, it.hevc) {
                        synchronized(lock) { !closed && !reset && source === batch.source && batch.source?.live() == true }
                    }
                    if (accepted) {
                        synchronized(lock) { if (source === batch.source) pending.inputAccepted() }
                    }
                }
            } catch (error: RuntimeException) {
                Log.w("AirPlayTV", "Mirror decoder requires another keyframe", error)
                synchronized(lock) {
                    pending.clear(endSession = false)
                    reset = true
                }
            }
        }
    }

    private companion object {
        const val MAX_PACKETS = 8
        const val MAX_QUEUED_BYTES = 16 * 1024 * 1024
    }
}
