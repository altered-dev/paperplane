package tv.airplay.protocol

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.InetAddress

/** RAOP reports a numeric peer. Never initiate DNS while binding sender credentials. */
fun numericPeerAddress(address: String): InetAddress? {
    val literal = address.substringBefore('%')
    val numeric = if (':' in literal) literal.matches(Regex("[0-9a-fA-F:.]+"))
        else literal.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) && literal.split('.').all { it.toInt() <= 255 }
    return if (numeric) runCatching { InetAddress.getByName(literal) }.getOrNull() else null
}

/** Some Apple senders advertise their name in Bonjour before sending a media SETUP. */
@Suppress("DEPRECATION")
class SenderDiscovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var listener: NsdManager.DiscoveryListener? = null
    private var version = 0

    fun cancel() {
        version++
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
    }

    fun lookup(address: String, found: (String) -> Unit) {
        cancel()
        val request = version
        // JNI provides a numeric address only. Never initiate a DNS lookup for a supplied name.
        val peer = numericPeerAddress(address) ?: return
        val pending = ArrayDeque<NsdServiceInfo>()
        var resolving = false
        fun next() {
            if (request != version || resolving || pending.isEmpty()) return
            val service = pending.removeFirst()
            resolving = true
            val resolve = object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                    main.post { resolving = false; next() }
                }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    main.post {
                        if (request != version) return@post
                        resolving = false
                        val name = info.serviceName.trim()
                        if (info.host == peer && name.isNotEmpty() && !name.matches(Regex("[0-9A-Fa-f:.-]{12,}"))) {
                            cancel()
                            found(name)
                        } else next()
                    }
                }
            }
            try { nsd.resolveService(service, resolve) }
            catch (_: RuntimeException) { resolving = false; main.post { next() } }
        }
        main.postDelayed({
            if (request != version) return@postDelayed
            val discovery = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onStartDiscoveryFailed(type: String, error: Int) = Unit
                override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
                override fun onServiceFound(info: NsdServiceInfo) {
                    main.post {
                        if (request == version && pending.size < 24) { pending.addLast(info); next() }
                    }
                }
            }
            listener = discovery
            runCatching { nsd.discoverServices("_companion-link._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery) }
            main.postDelayed({ if (request == version) cancel() }, 6500)
        }, 500)
    }
}
