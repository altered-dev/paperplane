package tv.paperplane.castprobe

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

private const val base = "urn:x-cast:com.google.cast."
private const val heartbeat = "${base}tp.heartbeat"
private const val connection = "${base}tp.connection"
private const val auth = "${base}tp.deviceauth"
private const val receiverNs = "${base}receiver"
private const val mediaNs = "${base}media"
private const val platform = "receiver-0"

// Both probe applications handle the standard Cast media namespace.
private val mediaApplications = mapOf("CC1AD845" to LAB, "07A4434E" to "VK Видео")

private class AppSession(val appId: String, val displayName: String) {
    val id = UUID.randomUUID().toString()
    val transport = "media-$id"
}

internal class ProbeReceiver(private val activity: ProbeActivity) : AutoCloseable {
    private val nsd = activity.getSystemService(NsdManager::class.java)
    private val prefs = activity.getSharedPreferences("cast", Context.MODE_PRIVATE)
    private val uuid = prefs.getString("id", null) ?: UUID.randomUUID().toString().replace("-", "").also {
        prefs.edit().putString("id", it).apply()
    }
    private val clients = ConcurrentHashMap.newKeySet<SSLSocket>()
    private val workers = Executors.newFixedThreadPool(4)
    private val updates = Executors.newSingleThreadExecutor()
    @Volatile private var closed = false
    @Volatile private var server: SSLServerSocket? = null
    private var advertised = false
    private var session: AppSession? = null
    private val subscriptions = mutableMapOf<SSLSocket, String>()

    private val registration = object : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {
            event("DNS registered name=${info.serviceName} port=${server?.localPort}")
            activity.note("Выберите $LAB в меню Google Cast")
        }
        override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
            event("DNS registration failed code=$code")
            activity.note("Не удалось объявить приёмник в сети ($code)")
        }
        override fun onServiceUnregistered(info: NsdServiceInfo) { event("DNS stopped") }
        override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) { event("DNS stop failed code=$code") }
    }

    fun start() {
        Thread({
            try {
                // Fail before advertising if the ARM binary cannot be loaded.
                check(Wire.pack("a".toByteArray(), "b".toByteArray(), heartbeat.toByteArray(),
                    "{}".toByteArray(), false)?.let { Wire.unpack(it) } != null)
                val identity = Identity()
                activity.assets.open("eureka-root-ca.pem").use { root ->
                    activity.assets.open("eureka-gen1-ica.pem").use { intermediate ->
                        identity.checkDeviceIdentity(root, intermediate)
                    }
                }
                val socket = identity.serverContext().serverSocketFactory.createServerSocket() as SSLServerSocket
                socket.use {
                    socket.reuseAddress = true
                    try {
                        socket.bind(InetSocketAddress(8009))
                    } catch (_: java.net.BindException) {
                        socket.bind(InetSocketAddress(0))
                        event("Standard Cast port busy, using advertised port")
                    }
                    synchronized(this) {
                        if (closed) return@Thread
                        server = socket
                        val info = NsdServiceInfo().apply {
                            serviceName = LAB
                            // Android 11's DNS-SD backend takes subtypes after the base type.
                            serviceType = mediaApplications.keys.joinToString(
                                separator = ",", prefix = "_googlecast._tcp,"
                            ) { "_$it" }
                            port = socket.localPort
                            mapOf("id" to uuid, "ve" to "05", "fn" to LAB, "md" to "Paperplane",
                                "ca" to "5", "st" to "0", "rs" to "", "nf" to "0").forEach { (key, value) -> setAttribute(key, value) }
                        }
                        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration)
                        advertised = true
                    }
                    while (!closed) {
                        val client = socket.accept() as SSLSocket
                        synchronized(this) {
                            if (closed || clients.size >= 4) client.close()
                            else {
                                clients.add(client)
                                workers.execute { serve(client, identity) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (!closed) { event("START failed ${e.javaClass.simpleName}"); activity.note("Не удалось запустить приёмник") }
            } catch (e: LinkageError) {
                event("JNI failed ${e.javaClass.simpleName}")
                activity.note("Не удалось загрузить Open Screen")
            }
        }, "Cast-listener").start()
    }

    private fun send(socket: SSLSocket, from: String, to: String, ns: String, bytes: ByteArray, binary: Boolean = false) {
        val frame = requireNotNull(Wire.pack(from.toByteArray(), to.toByteArray(), ns.toByteArray(), bytes, binary))
        synchronized(socket) { socket.outputStream.write(frame) }
    }

    private fun serve(socket: SSLSocket, identity: Identity) {
        var stage = "TLS"
        try {
            socket.use {
                event("TCP accepted")
                socket.soTimeout = 12_000
                socket.startHandshake()
                event("TLS ready")
                socket.soTimeout = 75_000
                val input = DataInputStream(socket.inputStream)
                while (!closed) {
                    val len = input.readInt()
                    require(len in 1..65536)
                    val frame = ByteArray(len + 4)
                    ByteBuffer.wrap(frame).putInt(len)
                    input.readFully(frame, 4, len)
                    val msg = requireNotNull(Wire.unpack(frame))
                    val source = msg[0].decodeToString()
                    val dest = msg[1].decodeToString()
                    val ns = msg[2].decodeToString()
                    if (ns == auth && msg[4].decodeToString() == "1") {
                        stage = "AUTH"
                        event("AUTH challenge")
                        val answer = requireNotNull(identity.respond(msg[3]))
                        send(socket, dest, source, auth, answer, true)
                        event("AUTH reply sent")
                    } else if (msg[4].decodeToString() == "0") {
                        val data = JSONObject(msg[3].decodeToString())
                        val type = data.optString("type")
                        if (ns == heartbeat && type == "PING") {
                            send(socket, dest, source, ns, obj("type" to "PONG").toString().toByteArray())
                        } else {
                            if (ns == receiverNs || ns == mediaNs) stage = if (ns == receiverNs) "RECEIVER" else "MEDIA"
                            val work = FutureTask {
                                if (closed) null else handle(socket, source, dest, ns, type, data)
                            }
                            activity.runOnUiThread(work)
                            val reply = work.get(5, TimeUnit.SECONDS) ?: continue
                            send(socket, dest, source, ns, reply.toString().toByteArray())
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (!closed) event("END after=$stage reason=${e.javaClass.simpleName}")
        } finally {
            clients.remove(socket)
            activity.runOnUiThread { subscriptions.remove(socket) }
        }
    }

    private fun receiverStatus(): JSONObject {
        val status = obj("volume" to obj("level" to 1, "muted" to false, "controlType" to "fixed"),
            "isActiveInput" to true, "standBy" to false, "applications" to JSONArray())
        session?.let { active ->
            val application = obj("appId" to active.appId, "sessionId" to active.id,
                "transportId" to active.transport, "displayName" to active.displayName,
                "statusText" to "", "isIdleScreen" to false,
                "namespaces" to JSONArray().put(obj("name" to mediaNs)))
            status.put("applications", JSONArray().put(application))
        }
        return obj("type" to "RECEIVER_STATUS", "status" to status)
    }

    private fun handle(socket: SSLSocket, source: String, dest: String, ns: String, type: String, data: JSONObject): JSONObject? {
        fun safeId(id: String) = id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) } ?: "(invalid)"
        val active = session
        if (ns == mediaNs && type == "LOAD") {
            event("MEDIA load app=${active?.appId} activeTransport=${dest == active?.transport}")
        }
        if (ns == connection && dest == active?.transport) {
            if (type == "CONNECT") subscriptions[socket] = source
            if (type == "CLOSE") subscriptions.remove(socket)
        }
        val reply = when {
            ns == receiverNs && dest == platform -> when (type) {
                "GET_STATUS" -> receiverStatus()
                "GET_APP_AVAILABILITY" -> {
                    val ids = data.optJSONArray("appId") ?: return null
                    val result = JSONObject()
                    for (i in 0 until ids.length()) {
                        val id = ids.optString(i)
                        event("APP availability id=${safeId(id)}")
                        result.put(id, if (id in mediaApplications) "APP_AVAILABLE" else "APP_UNAVAILABLE")
                    }
                    obj("type" to type, "availability" to result)
                }
                "LAUNCH" -> {
                    val id = safeId(data.optString("appId"))
                    event("APP launch id=$id")
                    val name = mediaApplications[id]
                    if (name == null) obj("type" to "LAUNCH_ERROR", "reason" to "NOT_FOUND")
                    else {
                        if (active?.appId != id) {
                            if (active != null) activity.reset()
                            subscriptions.clear()
                            session = AppSession(id, name)
                        }
                        receiverStatus()
                    }
                }
                "STOP" -> {
                    if (!data.has("sessionId") || data.optString("sessionId") == active?.id) {
                        activity.reset()
                        subscriptions.clear()
                        session = null
                    }
                    receiverStatus()
                }
                else -> return null
            }
            ns == mediaNs && dest == active?.transport -> {
                subscriptions[socket] = source
                if (type == "GET_STATUS" || activity.command(type, data))
                    obj("type" to "MEDIA_STATUS", "status" to activity.status())
                else obj("type" to (if (type == "LOAD") "LOAD_FAILED" else "INVALID_REQUEST"))
            }
            else -> return null
        }
        reply.put("requestId", data.optInt("requestId", 0))
        return reply
    }

    fun updated() {
        val from = session?.transport ?: return
        if (closed) return
        val subscribers = subscriptions.toMap()
        val data = obj("type" to "MEDIA_STATUS", "requestId" to 0, "status" to activity.status()).toString().toByteArray()
        updates.execute {
            subscribers.forEach { (socket, to) -> runCatching { send(socket, from, to, mediaNs, data) } }
        }
    }

    @Synchronized override fun close() {
        closed = true
        if (advertised) runCatching { nsd.unregisterService(registration) }
        server?.close()
        clients.forEach { runCatching { it.close() } }
        workers.shutdownNow()
        updates.shutdownNow()
    }
}
