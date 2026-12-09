package tv.airplay.protocol

import tv.airplay.domain.media.SenderPlaybackControl
import tv.airplay.domain.media.SenderStatus as PlayStatus
import tv.airplay.domain.media.SenderSeekResult as SeekResponse

import android.graphics.BitmapFactory
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import tv.airplay.domain.MusicCommand
import tv.airplay.domain.SenderPlayback
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

interface DacpTransport {
    fun supports(command: MusicCommand): Boolean
    fun send(command: MusicCommand, scanMillis: Long, completed: (Boolean) -> Unit)
    fun readStatus(completed: (PlayStatus?) -> Unit)
    fun seekTo(positionMs: Int, completed: (SeekResponse) -> Unit)
}

/** Discovers the sender's DACP service and serializes transport commands. */
class DacpController(private val nsd: NsdManager, private val diagnostic: ((String, String) -> Unit)? = null,
                     private val availabilityChanged: (Boolean) -> Unit) : DacpTransport, SenderPlaybackControl {
    private class Sender(val service: String, val token: String)
    private class Target(val sender: Sender, val address: InetAddress, val port: Int)
    private class HttpRejection(val status: Int) : IOException("DACP command failed")

    private val main = Handler(Looper.getMainLooper())
    private val io = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(24))
    // At most one active download and the most recent pending track. Transport has its own worker.
    private val artworkIo = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(1))
    private val statusIo = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue<Runnable>(1))
    @Volatile private var statusGeneration = 0L
    private var sender: Sender? = null
    private var resolving = false
    private var attempts = 0
    private var retryAfter = 0L
    private var scanPending = false
    @Volatile private var target: Target? = null
    @Volatile private var volumeGeneration = 0L
    @Volatile private var artworkGeneration = 0L
    @Volatile private var seekGeneration = 0L
    private val unsupported = mutableSetOf<MusicCommand>()
    @Volatile private var capabilityGeneration = 0L

    private fun enqueueTransport(onFull: () -> Unit = {}, action: () -> Unit) {
        try {
            io.execute(action)
        } catch (_: RejectedExecutionException) {
            onFull()
        }
    }

    override val available: Boolean get() = target != null
    override val scanning: Boolean get() = scanPending

    override fun supports(command: MusicCommand): Boolean = available && command !in unsupported

    fun targetsPeer(peer: InetAddress?): Boolean = peer != null && target?.address == peer

    fun targetsCredentials(credentials: DacpPeerHandoff.Credentials): Boolean =
        target?.sender?.let { it.service.equals("iTunes_Ctrl_${credentials.id}", ignoreCase = true) &&
            it.token == credentials.token } == true

    override fun resetItemCapabilities() {
        capabilityGeneration++
        unsupported.clear()
    }

    fun update(id: String, token: String) {
        if (!id.matches(Regex("[a-fA-F0-9]{1,32}")) || !token.matches(Regex("[0-9]{1,32}"))) {
            Log.d(TAG, "Ignored malformed DACP metadata")
            diagnostic?.invoke("discovery", "credentials rejected: invalid format")
            return
        }
        val name = "iTunes_Ctrl_$id"
        if (sender?.let { it.service.equals(name, ignoreCase = true) && it.token == token } == true) {
            refreshDiscovery()
            return
        }
        reset()
        sender = Sender(name, token)
        Log.d(TAG, "Received DACP metadata, resolving sender")
        resolve()
    }

    override fun refreshDiscovery() {
        if (sender != null && !available && !resolving && attempts >= 5 && SystemClock.elapsedRealtime() >= retryAfter) {
            attempts = 0
            resolve()
        }
    }

    @Suppress("DEPRECATION")
    private fun resolve() {
        val requested = sender ?: return
        if (resolving || available || attempts >= 5) return
        resolving = true
        attempts++
        diagnostic?.invoke("discovery", "resolving _dacp._tcp · attempt=$attempts")
        val info = NsdServiceInfo().apply {
            serviceName = requested.service
            serviceType = "_dacp._tcp."
        }
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                main.post {
                    diagnostic?.invoke("discovery", "resolve failed · NSD=$errorCode current=${sender === requested}")
                    resolutionFinished(requested, null)
                }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host
                val port = info.port
                main.post {
                    resolutionFinished(requested, if (host != null && port in 1..65535) Target(requested, host, port) else null)
                }
            }
        }
        try {
            nsd.resolveService(info, listener)
        } catch (_: RuntimeException) {
            resolutionFinished(requested, null)
        }
    }

    private fun resolutionFinished(requested: Sender, result: Target?) {
        resolving = false
        if (sender !== requested) {
            resolve()
            return
        }
        if (result != null) {
            target = result
            diagnostic?.invoke("discovery", "target resolved · attempt=$attempts")
            Log.i(TAG, "Music remote ready")
            availabilityChanged(true)
            if (Log.isLoggable(QUEUE_TAG, Log.DEBUG)) inspectQueue(result)
        } else if (attempts < 5) {
            main.postDelayed({ if (sender === requested) resolve() }, 750)
        } else {
            retryAfter = SystemClock.elapsedRealtime() + 15_000
            Log.w(TAG, "Sender DACP service was not resolved")
        }
    }

    /** Opt-in device diagnostic. Only report the sender's status and returned count. */
    private fun inspectQueue(endpoint: Target) {
        enqueueTransport {
            if (target !== endpoint) return@enqueueTransport
            val connection = open(endpoint, "playqueue-contents", "span=5")
            try {
                val http = connection.responseCode
                val result = if (http == 200) DataInputStream(connection.inputStream).use { input ->
                    if (input.readInt() != 0x63655152) return@use "unexpected response" // ceQR
                    val size = input.readInt()
                    if (size !in 8..65536) return@use "invalid length"
                    val fields = ByteBuffer.wrap(ByteArray(size).also(input::readFully))
                    var status: Int? = null
                    var count: Int? = null
                    while (fields.remaining() >= 8) {
                        val tag = fields.int
                        val length = fields.int
                        if (length !in 0..fields.remaining()) return@use "invalid field"
                        when {
                            tag == 0x6d737474 && length == 4 -> status = fields.int // mstt
                            tag == 0x6d72636f && length == 4 -> count = fields.int // mrco
                            else -> fields.position(fields.position() + length)
                        }
                    }
                    "DMAP status=$status, reported count=$count"
                } else "no queue returned"
                Log.d(QUEUE_TAG, "playqueue-contents HTTP $http: $result")
            } catch (e: IOException) {
                Log.d(QUEUE_TAG, "Queue unavailable: ${e.javaClass.simpleName}")
            } finally {
                connection.disconnect()
            }
        }
    }

    override fun submit(command: MusicCommand, scanMillis: Long, completed: (Boolean) -> Unit) =
        submit(command, scanMillis, scopedToItem = false, completed)

    override fun send(command: MusicCommand, scanMillis: Long, completed: (Boolean) -> Unit) =
        submit(command, scanMillis, scopedToItem = true, completed)

    private fun submit(command: MusicCommand, scanMillis: Long, scopedToItem: Boolean, completed: (Boolean) -> Unit) {
        val endpoint = target ?: return completed(false)
        if (!supports(command)) return completed(false)
        val item = capabilityGeneration
        val scans = command == MusicCommand.REWIND || command == MusicCommand.FAST_FORWARD
        if (scans && scanPending) return completed(false)
        if (scans) scanPending = true
        enqueueTransport(onFull = {
            if (scans) scanPending = false
            completed(false)
        }) {
            var success = false
            var rejected = false
            try {
                if (target === endpoint && item == capabilityGeneration) {
                    val action = when (command) {
                        MusicCommand.PLAY -> "play"
                        MusicCommand.PAUSE -> "pause"
                        MusicCommand.TOGGLE -> "playpause"
                        MusicCommand.PREVIOUS -> "previtem"
                        MusicCommand.NEXT -> "nextitem"
                        MusicCommand.REWIND -> "beginrew"
                        MusicCommand.FAST_FORWARD -> "beginff"
                    }
                    request(endpoint, action)
                    if (scans) {
                        Thread.sleep(scanMillis)
                        if (target === endpoint && (!scopedToItem || item == capabilityGeneration)) request(endpoint, "playresume")
                    }
                    success = true
                    val detail = if (scans) " (${scanMillis}ms)" else ""
                    Log.i(TAG, "Accepted ${command.name} from TV$detail")
                }
            } catch (error: IOException) {
                val status = (error as? HttpRejection)?.status
                rejected = status in setOf(404, 405, 501) || scopedToItem && status in setOf(400, 401, 403)
                Log.w(TAG, "Music command ${command.name} failed: ${status ?: error.javaClass.simpleName}")
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                main.post {
                    if (scans && target === endpoint) scanPending = false
                    val current = target === endpoint && item == capabilityGeneration
                    if (rejected && current) unsupported.add(command)
                    completed(success && current)
                }
            }
        }
    }

    /** Each next relative step is requested only after the sender reports its resulting RAOP volume. */
    fun volumeStep(up: Boolean, completed: (Boolean) -> Unit) {
        volumeCommand(if (up) "volumeup" else "volumedown", null, completed)
    }

    fun reportDeviceVolume(db: Float, completed: (Boolean) -> Unit) {
        cancelVolumeSteps()
        volumeCommand("setproperty", "dmcp.device-volume=$db", completed)
    }

    private fun volumeCommand(action: String, query: String?, completed: (Boolean) -> Unit) {
        val endpoint = target ?: return completed(false)
        val generation = volumeGeneration
        enqueueTransport(onFull = { completed(false) }) {
            if (target !== endpoint || generation != volumeGeneration) return@enqueueTransport
            val success = try {
                request(endpoint, action, query)
                true
            } catch (error: IOException) {
                Log.w(TAG, "Volume command failed: ${error.javaClass.simpleName}")
                false
            }
            main.post {
                if (target === endpoint && generation == volumeGeneration) completed(success)
            }
        }
    }

    fun cancelVolumeSteps() { volumeGeneration++ }

    override fun cancelSeek() { seekGeneration++ }

    private var lastStatusSummary: String? = null

    /** Read the current item without altering playback or blocking transport commands. The DMAP
     * timing fields do not advertise write access to dacp.playingtime. */
    override fun readStatus(completed: (PlayStatus?) -> Unit) {
        val endpoint = target ?: return completed(null)
        val generation = ++statusGeneration
        statusIo.queue.clear()
        statusIo.execute {
            var http = -1
            val status = try { fetchStatus(endpoint) { http = it } } catch (error: IOException) {
                diagnostic?.invoke("status I/O", error.javaClass.simpleName)
                null
            }
            main.post {
                if (target !== endpoint || generation != statusGeneration) {
                    diagnostic?.invoke("status", "discarded stale response · HTTP=$http")
                    return@post
                }
                val timed = status != null && status.duration > 0 && status.remaining in 0..status.duration
                val summary = "http=$http parsed=${status != null} playback=${status?.playback} timed=$timed"
                diagnostic?.invoke("status", summary)
                if (summary != lastStatusSummary) {
                    Log.i(TAG, "Sender status $summary")
                    lastStatusSummary = summary
                }
                completed(status)
            }
        }
    }

    private fun fetchStatus(endpoint: Target, received: (Int) -> Unit): PlayStatus? {
        val connection = open(endpoint, "playstatusupdate", "revision-number=1")
        val tags = diagnostic?.let { mutableMapOf<String, Int>() }
        try {
            val code = connection.responseCode
            received(code)
            if (code != 200) return null
            val fields = DataInputStream(connection.inputStream).use { input ->
                if (input.readInt() != 0x636d7374) return null // cmst
                val size = input.readInt()
                if (size !in 8..65536) return null
                ByteBuffer.wrap(ByteArray(size).also(input::readFully))
            }
            var title = ""
            var artist = ""
            var duration = -1
            var remaining = -1
            var playback: SenderPlayback? = null
            var itemIdentity: String? = null
            while (fields.remaining() >= 8) {
                val tag = fields.int
                val size = fields.int
                if (tags != null) {
                    val name = (3 downTo 0).map { shift -> ((tag ushr (shift * 8)) and 255).toChar() }
                        .joinToString("") { if (it in ' '..'~') it.toString() else "?" }
                    tags[name] = (tags[name] ?: 0) + 1
                }
                if (size !in 0..fields.remaining()) return null
                val end = fields.position() + size
                when (tag) {
                    0x6d737474 -> if (size != 4 || fields.int != 200) return null // mstt
                    0x63617374 -> if (size == 4) duration = fields.int // cast
                    0x63616e74 -> if (size == 4) remaining = fields.int // cant
                    0x63617073 -> if (size == 1) playback = when (fields.get().toInt()) { // caps
                        2 -> SenderPlayback.STOPPED
                        3 -> SenderPlayback.PAUSED
                        4, 5, 6 -> SenderPlayback.PLAYING
                        else -> null
                    }
                    0x63616e6e -> title = String(fields.array(), fields.position(), size, Charsets.UTF_8) // cann
                    0x63616e61 -> artist = String(fields.array(), fields.position(), size, Charsets.UTF_8) // cana
                    0x63616e70 -> if (size == 16) { // canp: database, playlist, container item, item
                        val id = ByteArray(size).also(fields::get)
                        if (id.any { it.toInt() != 0 }) itemIdentity = id.joinToString("") { "%02x".format(it) }
                    }
                }
                fields.position(end)
            }
            return if (!fields.hasRemaining() && (playback != null || title.isNotBlank() || duration > 0 || itemIdentity != null))
                PlayStatus(title, artist, duration, remaining, playback, itemIdentity) else null
        } finally {
            if (tags != null) diagnostic?.invoke("status fields", tags.entries.joinToString().ifEmpty { "no fields decoded" })
            connection.disconnect()
        }
    }

    /** DACP absolute playback time is in milliseconds. RAOP progress supplies the resulting position. */
    override fun seekTo(positionMs: Int, completed: (SeekResponse) -> Unit) {
        val endpoint=target ?: return completed(SeekResponse.FAILED)
        val generation=++seekGeneration
        enqueueTransport(onFull = { completed(SeekResponse.FAILED) }) {
            if (target !== endpoint || generation!=seekGeneration) return@enqueueTransport
            fun send(method: String): Int {
                val connection=open(endpoint,"setproperty","dacp.playingtime=${positionMs.coerceAtLeast(0)}")
                return try {
                    connection.requestMethod=method
                    connection.responseCode.also { diagnostic?.invoke("seek", "$method setproperty HTTP=$it") }
                } finally { connection.disconnect() }
            }
            val status=try {
                val result=send("POST")
                if (result in unsupportedSeekStatuses && target===endpoint && generation==seekGeneration) {
                    Log.i(TAG,"Absolute seek POST returned $result; trying GET")
                    send("GET")
                } else result
            } catch (_: IOException) { -1 }
            main.post {
                if(target===endpoint && generation==seekGeneration) {
                    Log.i(TAG,"Absolute seek to ${positionMs}ms: HTTP $status")
                    completed(when (status) {
                        in 200..299 -> SeekResponse.ACCEPTED
                        in unsupportedSeekStatuses -> SeekResponse.UNSUPPORTED
                        else -> SeekResponse.FAILED
                    })
                }
            }
        }
    }

    /** Main-thread entry point. Superseded or disconnected requests never deliver to a later session. */
    fun requestArtwork(completed: (ByteArray?) -> Unit) {
        cancelArtwork()
        val endpoint = target ?: return completed(null)
        val generation = artworkGeneration
        artworkIo.execute {
            if (target !== endpoint || generation != artworkGeneration) return@execute
            val image = try { fetchArtwork(endpoint, generation) } catch (_: IOException) { null }
            main.post { if (target === endpoint && generation == artworkGeneration) completed(image) }
        }
    }

    fun cancelArtwork() {
        artworkGeneration++
        artworkIo.queue.clear()
    }

    private fun fetchArtwork(endpoint: Target, generation: Long): ByteArray? {
        val connection = open(endpoint, "nowplayingartwork", "mw=640&mh=640")
        val expires = SystemClock.elapsedRealtime() + 5_000
        try {
            connection.setRequestProperty("Accept", "image/*")
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            diagnostic?.invoke("artwork", "nowplayingartwork HTTP=$code")
            if (code != HttpURLConnection.HTTP_OK) return null
            val type = connection.getHeaderField("Content-Type")?.substringBefore(';')?.trim()
            if (type != null && !type.startsWith("image/", ignoreCase = true)) return null
            val length = connection.contentLengthLong
            if (length == 0L || length > MAX_ARTWORK_BYTES) return null
            val output = ByteArrayOutputStream(if (length > 0) length.toInt() else 8192)
            val buffer = ByteArray(8192)
            connection.inputStream.use { input ->
                while (generation == artworkGeneration && target === endpoint && SystemClock.elapsedRealtime() < expires) {
                    val remaining = MAX_ARTWORK_BYTES - output.size()
                    val count = input.read(buffer, 0, minOf(buffer.size, remaining + 1))
                    if (count < 0) {
                        if (output.size() == 0 || length >= 0 && output.size().toLong() != length) return null
                        val bytes = output.toByteArray()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        return bytes.takeIf { bounds.outWidth > 0 && bounds.outHeight > 0 }
                    }
                    if (count > remaining) return null
                    output.write(buffer, 0, count)
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun open(endpoint: Target, action: String, query: String? = null): HttpURLConnection {
        val url = URI("http", null, endpoint.address.hostAddress, endpoint.port, "/ctrl-int/1/$action", query, null).toURL()
        return (url.openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 1_500
            readTimeout = 1_500
            setRequestProperty("Active-Remote", endpoint.sender.token)
        }
    }

    private fun request(endpoint: Target, action: String, query: String? = null) {
        val connection = open(endpoint, action, query)
        try {
            val status = connection.responseCode
            val label = if (query?.startsWith("dmcp.device-volume=") == true) "device-volume" else action
            diagnostic?.invoke("command", "$label HTTP=$status")
            if (status !in 200..299) {
                Log.w(TAG, "DACP $action returned HTTP $status")
                throw HttpRejection(status)
            }
        } finally {
            connection.disconnect()
        }
    }

    fun reset() {
        diagnostic?.invoke("discovery", "reset · hadCredentials=${sender != null} hadTarget=$available")
        lastStatusSummary = null
        resetItemCapabilities()
        statusGeneration++
        statusIo.queue.clear()
        cancelSeek()
        cancelArtwork()
        cancelVolumeSteps()
        val wasAvailable = available
        sender = null
        target = null
        attempts = 0
        retryAfter = 0L
        scanPending = false
        if (wasAvailable) availabilityChanged(false)
    }

    fun close() {
        reset()
        io.shutdownNow()
        artworkIo.shutdownNow()
        statusIo.shutdownNow()
    }

    companion object {
        private val unsupportedSeekStatuses = setOf(400, 404, 405, 501)
        private const val TAG = "AirPlayDACP"
        private const val QUEUE_TAG = "PaperplaneQueue"
        private const val MAX_ARTWORK_BYTES = 2_000_000
    }
}
