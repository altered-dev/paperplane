package tv.airplay.keyboard.android

import android.content.res.Configuration
import tv.airplay.domain.ReceiverServer

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.airplay.network.LocalSubnet
import tv.airplay.browser.BrowserAccess
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DevicePlatform

private typealias KeyboardEngine = EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>
private data class LanLink(val network: Network, val address: LinkAddress)

/** Process-owned LAN endpoint. UI and IME call its lifecycle and editor methods on main. */
class KeyboardRuntime(
    context: Context,
    private val imeSelected: () -> Boolean,
    connections: DeviceConnections,
    internal val browsers: BrowserAccess<DevicePlatform>,
    internal val receiverName: () -> String,
) : ReceiverServer {
    internal val context: Context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("paperplane.keyboard", Context.MODE_PRIVATE)
    private val trustedBrowsers = this.context.getSharedPreferences("paperplane.keyboard.trust", Context.MODE_PRIVATE)
    internal val trust = browsers.trust(
        "paperplane_keyboard_trust",
        { trustedBrowsers.getString(it, null) },
        { id, digest -> trustedBrowsers.edit().putString(id, digest).apply() },
    )
    private val random = SecureRandom()
    internal val session = KeyboardSession(
        SystemClock::elapsedRealtime,
        browsers.pairing(SystemClock::elapsedRealtime) { random.nextInt(10_000).toString().padStart(4, '0') },
        { UUID.randomUUID().toString() + UUID.randomUUID().toString() },
        preferences.getBoolean("require_pin", true),
        connections,
    )
    private val mutableState = MutableStateFlow(KeyboardView(requirePin = session.requirePin))
    val state = mutableState.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null
    private var enabled = false
    override val hasActiveConnection: Boolean
        get() = enabled && (session.connected || session.pendingPin.isNotEmpty())
    internal val accepting: Boolean get() = enabled && imeSelected()
    private var listenerId: Any? = null
    private var address = ""
    private var error: String? = null

    override fun open() {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        if (mode != Configuration.UI_MODE_TYPE_TELEVISION) return
        enabled = true
        if (worker == null) worker = scope.launch { listen() }
        wake.trySend(Unit)
    }

    fun setRequirePin(value: Boolean) {
        if (session.requirePin == value) return
        session.changePinPolicy(value)
        preferences.edit().putBoolean("require_pin", value).apply()
        publish()
    }

    fun cancelPairing() { session.cancelPairing(); publish() }
    fun disconnect() { session.reset(); publish(); wake.trySend(Unit) }
    fun forgetDevice(device: String) {
        trust.forget(device)
        if (session.device?.id == device) disconnect()
    }
    fun attachEditor(editor: KeyboardEditor) { session.attach(editor) }
    fun refreshEditor(editor: KeyboardEditor) { session.refresh(editor) }
    fun detachEditor(editor: KeyboardEditor) { session.detach(editor) }

    override fun close() {
        enabled = false
        listenerId = null
        address = ""
        disconnect()
    }

    internal fun checkOrigin(id: Any, host: String?, origin: String?) {
        requireKeyboardRequest(enabled && id === listenerId && address.isNotEmpty() &&
            address == "http://" + host && (origin == null || origin == address), 403, "origin")
    }

    internal fun publish() {
        mutableState.value = KeyboardView(session.address(address), session.pendingPin, session.requirePin, session.connected, error)
    }

    private suspend fun listen() {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val changes = Channel<Unit>(Channel.CONFLATED)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private fun changed() { changes.trySend(Unit); wake.trySend(Unit) }
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed()
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = changed()
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        val registered = runCatching { manager.registerNetworkCallback(request, callback) }.isSuccess
        var link: LanLink? = null
        var engine: KeyboardEngine? = null
        changes.trySend(Unit)
        try {
            while (enabled) {
                session.tick()
                if (!accepting && (session.connected || session.pendingPin.isNotEmpty())) session.reset()
                if (!registered || changes.tryReceive().isSuccess || engine == null) {
                    val next = withContext(Dispatchers.IO) { runCatching { lanLink(manager) }.getOrNull() }
                    if (next != link || engine == null) {
                        listenerId = null
                        address = ""
                        if (next != link) session.reset()
                        engine?.let { withContext(Dispatchers.IO) { it.stop(0, 1000) } }
                        engine = null
                        link = next
                        error = if (next == null) "no_network" else null
                        if (next != null && enabled) {
                            val id = Any()
                            val started = withContext(Dispatchers.IO) { start(next.address, id) }
                            engine = started?.first
                            if (started == null) error = "server_unavailable"
                            else if (enabled) {
                                listenerId = id
                                address = started.second
                            } else {
                                withContext(Dispatchers.IO) { started.first.stop(0, 1000) }
                                engine = null
                            }
                        }
                    }
                }
                publish()
                withTimeoutOrNull(1_000) { wake.receive() }
            }
        } finally {
            listenerId = null
            address = ""
            session.reset()
            error = null
            publish()
            if (registered) runCatching { manager.unregisterNetworkCallback(callback) }
            engine?.let { withContext(Dispatchers.IO) { it.stop(0, 1000) } }
            worker = null
            if (enabled) open()
        }
    }

    private fun lanLink(manager: ConnectivityManager): LanLink? {
        val active = manager.activeNetwork
        return manager.allNetworks.sortedBy { it != active }.firstNotNullOfOrNull { network ->
            val caps = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) {
                return@firstNotNullOfOrNull null
            }
            manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
                it.prefixLength in 1..32 && it.address is Inet4Address &&
                    !it.address.isLinkLocalAddress && !it.address.isLoopbackAddress
            }?.let { LanLink(network, it) }
        }
    }

    private suspend fun start(link: LinkAddress, id: Any): Pair<KeyboardEngine, String>? {
        val host = link.address as Inet4Address
        val subnet = LocalSubnet(host, link.prefixLength)
        for (port in listOf(8081, 0)) {
            val engine = embeddedServer(CIO, host = host.hostAddress, port = port) {
                keyboardRoutes(this@KeyboardRuntime, subnet, id)
            }
            try {
                engine.start(wait = false)
                val bound = engine.engine.resolvedConnectors().single().port
                return engine to "http://${host.hostAddress}:$bound"
            } catch (failure: Exception) {
                runCatching { engine.stop(0, 500) }
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                if (port == 0) android.util.Log.w("PaperplaneKeyboard", "HTTP listener unavailable", failure)
            }
        }
        return null
    }
}
