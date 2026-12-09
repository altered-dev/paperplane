package tv.airplay.video.data.output

internal class MirrorPacket(val bytes: ByteArray, val time: Long, val hevc: Boolean)

/** A gap invalidates dependent pictures, but the continuous prefix is still decodable. */
internal class MirrorPackets(private val limit: Int, private val byteLimit: Int, private val startupLimit: Int = limit) {
    enum class Offer { QUEUED, FULL, GAP, WAITING, RESYNC, CLOSED }
    val lock = Object()
    private val packets = ArrayDeque<MirrorPacket>()
    private var bytes = 0
    private var waitingForKey = false
    private var starting = true
    var sized = false
        private set

    fun sizeAnnounced() { sized = true }

    fun inputAccepted() {
        if (packets.size <= limit / 2) starting = false
    }

    /** Wait only when the decoder can consume this queue. An unsized stream may announce its size on this thread. */
    fun offerWhenReady(packet: MirrorPacket, current: () -> Boolean): Offer = synchronized(lock) {
        var result = if (current()) offer(packet) else Offer.CLOSED
        while (result == Offer.FULL) {
            try {
                lock.wait(50)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return@synchronized Offer.CLOSED
            }
            result = if (current()) offer(packet) else Offer.CLOSED
        }
        result
    }

    fun offer(packet: MirrorPacket): Offer {
        val packetLimit = if (starting) startupLimit else limit
        val overflow = packets.size >= packetLimit || packet.bytes.size > byteLimit - bytes
        if (overflow && sized && !waitingForKey && packet.bytes.size <= byteLimit) return Offer.FULL
        val result = if (overflow || waitingForKey) {
            if (packet.bytes.size > byteLimit || !canStartMirrorDecoder(packet.bytes, packet.hevc)) {
                val firstGap = !waitingForKey
                waitingForKey = true
                return if (firstGap) Offer.GAP else Offer.WAITING
            }
            packets.clear()
            bytes = 0
            waitingForKey = false
            Offer.RESYNC
        } else Offer.QUEUED
        packets.addLast(packet)
        bytes += packet.bytes.size
        return result
    }

    fun next(): MirrorPacket? = synchronized(lock) {
        if (sized) packets.removeFirstOrNull()?.also {
            bytes -= it.bytes.size
            lock.notifyAll()
        } else null
    }

    fun clear(endSession: Boolean) = synchronized(lock) {
        packets.clear()
        bytes = 0
        waitingForKey = false
        starting = true
        if (endSession) sized = false
        lock.notifyAll()
    }
}

/** Pinned UxPlay emits four-byte Annex B start codes and prepends parameter sets to the access unit. */
internal fun canStartMirrorDecoder(data: ByteArray, hevc: Boolean): Boolean {
    for (i in 0..data.size - 5) {
        if (data[i] != 0.toByte() || data[i + 1] != 0.toByte() || data[i + 2] != 0.toByte() ||
            data[i + 3] != 1.toByte()) continue
        val nal = data[i + 4].toInt()
        if (hevc) {
            val type = (nal shr 1) and 0x3f
            if (type == 19 || type == 20 || type == 21 || type == 32 || type == 33) return true
        } else if (nal and 0x1f == 5 || nal and 0x1f == 7) return true
    }
    return false
}
