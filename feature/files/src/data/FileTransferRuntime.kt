package tv.airplay.transfer.android

import tv.airplay.domain.ReceiverServer

import android.content.Context
import android.net.LinkAddress
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.net.NetworkRequest
import android.net.LinkProperties
import android.os.SystemClock
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import android.util.Base64
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform
import tv.airplay.browser.BrowserAccess
import tv.airplay.browser.BrowserProfile
import tv.airplay.network.LocalSubnet
import tv.airplay.transfer.*

private typealias Engine = EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>
private data class LanLink(val network: Network, val address: LinkAddress)
internal class Client(val token: String, val label: String, val peer: String, val device: BrowserProfile<DevicePlatform>, var seen: Long) {
    val thumbnailInProgress = AtomicBoolean()
    val session = UUID.randomUUID().toString()
    var present = false
}

class FileTransferRuntime(
    context: Context,
    private val connections: DeviceConnections,
    internal val browsers: BrowserAccess<DevicePlatform>,
    internal val receiverName: () -> String,
) : ReceiverServer {
    internal val context=context.applicationContext
    internal val storage=DownloadStorage(this.context)
    private val lock=Any()
    private var queue=TransferQueue(SystemClock::elapsedRealtime)
    private val clients=mutableMapOf<String,Client>()
    private var requestScope = Any()
    private val random=SecureRandom()
    private var lastReceiverName:String? = null
    private val settings=context.getSharedPreferences("file_transfer",Context.MODE_PRIVATE)
    private val trustedBrowsers = context.getSharedPreferences("paperplane.files.trust", Context.MODE_PRIVATE)
    internal val trust = browsers.trust(
        "paperplane_files_trust",
        { trustedBrowsers.getString(it, null) },
        { id, digest -> trustedBrowsers.edit().putString(id, digest).apply() },
    )
    internal val pairing=browsers.pairing(SystemClock::elapsedRealtime) {random.nextInt(10000).toString().padStart(4,'0')}
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var worker:Job?=null
    private var started=false
    private var previousFiles=emptyList<FileView>()
    private var publishedQueue: TransferQueue? = null
    private var publishedRevision = -1L
    private var publishedHistory = emptyList<FileView>()
    private var publishedFiles = emptyList<FileView>()
    private var engine:Engine?=null
    private var link:LanLink?=null
    internal var listenerId: Any? = null
        private set
    internal var origin=""
    private var requirePin=settings.getBoolean("require_pin",true)
    private var error:String?=null
    private val model=MutableStateFlow(TransferView())
    val state=model.asStateFlow()
    override val hasActiveConnection: Boolean get() = synchronized(lock) {
        started && (clients.values.any { it.present } || queue.active || pairing.pending() != null)
    }
    internal val accepting get()=started && (android.os.Build.VERSION.SDK_INT >= 29 ||
        context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    internal fun publish() {
        val request = pairing.pending()
        if (queue !== publishedQueue || queue.revision != publishedRevision || previousFiles !== publishedHistory) {
            publishedQueue = queue
            publishedRevision = queue.revision
            publishedHistory = previousFiles
            publishedFiles = previousFiles + queue.visibleFiles().map(TransferFile::view)
        }
        model.value = TransferView(
            address = pairing.address(origin, requirePin),
            pin = request?.pin.orEmpty(),
            files = publishedFiles,
            error = error,
            pairingId = request?.id.orEmpty(),
            requirePin = requirePin,
            connectedClients = clients.size,
        )
    }
    private fun committed(source:TransferQueue,file:TransferFile,name:String,uri:String) {
        file.uri=uri
        source.saved(file,name)
        if (source !== queue || file.owner !in clients) {
            previousFiles = previousFiles.map {
                if (it.id == file.id) file.view().copy(thumbnail = it.thumbnail) else it
            }
        }
        publish()
    }
    override fun open(): Unit = synchronized(lock) {
        started=true
        if (worker?.isActive!=true) worker=scope.launch {
            try {
                while (synchronized(lock) { started }) {
                    try {
                        loop()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.util.Log.w("FileTransfer", "Listener unavailable", failure)
                        val old = synchronized(lock) {
                            reset()
                            error = "server_unavailable"
                            publish()
                            engine.also { engine = null }
                        }
                        old?.stop(0, 1000)
                        delay(2000)
                    }
                }
            } finally {
                val old = synchronized(lock) {
                    reset()
                    engine.also { engine = null }
                }
                old?.stop(0, 1000)
                synchronized(lock) {
                    worker = null
                    if (started) open()
                }
            }
        }
    }
    override fun close() = synchronized(lock) {
        started = false
        reset()
    }
    fun cancelFile(id:String) {synchronized(lock){
        previousFiles=previousFiles.filterNot {it.id==id && it.state != FileState.SAVED}
        runCatching {queue.cancel(queue.file(null,id))}; publish()
    }}
    fun cancelAll() {synchronized(lock){
        previousFiles=previousFiles.filter {it.state == FileState.SAVED}
        queue.offers.values.forEach(queue::cancelOffer); publish()
    }}
    fun dismiss() {synchronized(lock){previousFiles=emptyList();queue.dismiss(null,queue.revision); error=null; publish()}}
    fun cancelPairing(id:String) = synchronized(lock) { pairing.cancel(id); publish() }

    fun setRequirePin(value:Boolean) = synchronized(lock) {
        requirePin=value
        settings.edit().putBoolean("require_pin",value).apply()
        pairing.clear()
        publish()
    }

    internal fun checkOrigin(listener: Any, host: String?, browserOrigin: String?): Any = synchronized(lock) {
        requireTransfer(listenerId === listener && origin == "http://$host", 403, "host")
        requireTransfer(browserOrigin == null || browserOrigin == origin, 403, "origin")
        requestScope
    }

    internal fun checkPairing(scope: Any, id: String, peer: String) = synchronized(lock) {
        requireTransfer(scope === requestScope, 410, "pairing_expired")
        pairing.checkPending(id, peer)
    }

    internal val trustCookieName get() = trust.cookieName

    internal fun registerBrowser(
        scope: Any,
        id: String,
        pin: String?,
        device: BrowserProfile<DevicePlatform>,
        peer: String,
        invite: String?,
        proof: String?,
    ): ClientRegistration? = synchronized(lock) {
        requireTransfer(scope === requestScope, 410, "pairing_expired")
        val trusted = trust.recognizes(device.id, proof)
        val client = register(id, pin, device, peer, invite, trusted) ?: return@synchronized null
        ClientRegistration(client.token, queue.revision, if (trusted) null else trust.remember(device.id))
    }

    internal fun browserTransfers(scope: Any, token: String, peer: String): BrowserTransfers = synchronized(lock) {
        val client = clients[token]?.takeIf { scope === requestScope && it.peer == peer }
            ?: throw TransferFault(401, "unauthorized")
        seen(client)
        BrowserTransfers(client, queue)
    }

    internal inner class BrowserTransfers(private val client: Client, private val source: TransferQueue) {
        private val token get() = client.token

        fun snapshot(ifNoneMatch: String?): Pair<Long, QueueReceipt?> = onQueue {
            val revision = it.revision
            val receipt = if (ifNoneMatch == "\"$revision\"") null else {
                val owned = it.offers.values.filter { offer -> offer.owner == token }
                QueueReceipt(revision, receiverName(), owned.map(Offer::receipt),
                    owned.flatMap(Offer::files).filterNot { file -> file.clientHidden }.map(TransferFile::receipt))
            }
            revision to receipt
        }

        fun offer(request: String, files: List<SourceFile>): OfferReceipt {
            val free = storage.free()
            return onQueue {
                requireTransfer(accepting, 503, "not_visible")
                val existed = it.offers.values.any { offer -> offer.owner == token && offer.requestId == request }
                val offer = it.offer(token, client.label, request, files)
                try {
                    if (!existed) it.decide(offer.id, true, free)
                    offer.receipt()
                } finally {
                    publish()
                }
            }
        }

        fun cancelOffer(id: String): Long = onQueue {
            val offer = it.offers[id]?.takeIf { offer -> offer.owner == token }
                ?: throw QueueRejected(QueueFailure.OFFER_NOT_FOUND)
            it.cancelOffer(offer)
            publish()
            it.revision
        }

        fun cancelFile(id: String): FileReceipt = onQueue {
            val file = it.file(token, id)
            it.cancel(file)
            publish()
            file.receipt()
        }

        fun cancelAll(): Long = onQueue {
            it.offers.values.filter { offer -> offer.owner == token }.forEach(it::cancelOffer)
            publish()
            it.revision
        }

        fun dismiss(through: Long): Long = onQueue {
            it.dismiss(token, through)
            it.revision
        }

        fun retry(id: String, request: String): FileReceipt {
            val free = storage.free()
            return onQueue {
                requireTransfer(accepting, 503, "not_visible")
                val file = it.file(token, id)
                it.retry(file, request, free)
                publish()
                file.receipt()
            }
        }

        fun beginThumbnail(id: String) = onQueue {
            it.thumbnailTarget(token, id)
            requireTransfer(client.thumbnailInProgress.compareAndSet(false, true), 429, "thumbnail_busy")
        }

        fun endThumbnail() { client.thumbnailInProgress.set(false) }

        fun attachThumbnail(id: String, jpeg: ByteArray) = onQueue {
            it.attachThumbnail(token, id, jpeg)
            publish()
        }

        fun beginUpload(id: String, attempt: Int, binary: Boolean, length: Long?): FileUpload {
            val free = storage.free()
            return onQueue {
                val file = it.file(token, id)
                if (file.state == FileState.SAVED) return@onQueue FileUpload(source, client, file, attempt, file.receipt())
                requireTransfer(binary, 400, "content_type")
                requireQueue(length == null || length == file.source.size, QueueFailure.INVALID_LENGTH)
                it.begin(file, attempt)
                if (free < it.reserve + DISK_MARGIN) {
                    it.fail(file, attempt, UploadFailure.NO_SPACE)
                    publish()
                    throw QueueRejected(QueueFailure.NO_SPACE)
                }
                FileUpload(source, client, file, attempt)
            }
        }

        private fun <T> onQueue(action: (TransferQueue) -> T): T = synchronized(lock) {
            requireTransfer(source === queue && clients[token] === client, 401, "unauthorized")
            action(source)
        }
    }

    internal inner class FileUpload(
        private val source: TransferQueue,
        private val client: Client,
        private val file: TransferFile,
        private val attempt: Int,
        val completed: FileReceipt? = null,
    ) {
        val name get() = file.source.name
        val size get() = file.source.size

        private fun isCurrent() = source === queue && clients[client.token] === client

        fun writing() = synchronized(lock) {
            isCurrent() && file.attempt == attempt && (file.state == FileState.WRITING || file.state == FileState.COMMITTING)
        }

        fun written(bytes: Long) = synchronized(lock) {
            requireTransfer(isCurrent(), 401, "unauthorized")
            source.written(file, attempt, bytes)
            seen(client)
        }

        fun commit() = synchronized(lock) {
            requireTransfer(isCurrent(), 401, "unauthorized")
            source.commit(file, attempt)
        }

        fun saved(name: String, uri: String): FileReceipt = synchronized(lock) {
            committed(source, file, name, uri)
            file.receipt()
        }

        fun fail(failure: UploadFailure) = synchronized(lock) {
            source.fail(file, attempt, failure)
            publish()
        }
    }

    private fun register(id:String,code:String?,device:BrowserProfile<DevicePlatform>,peer:String,invite:String?,trusted:Boolean):Client? {
        requireTransfer(accepting,503,"not_visible")
        val now=SystemClock.elapsedRealtime()
        val existing = clients.values.firstOrNull { trusted && it.device.id == device.id && it.peer == peer }
        requireTransfer(existing != null || clients.size < 4,429,"client_limit")
        val allowed=pairing.authorize(id,peer,code,requirePin,invite,trusted)
        publish()
        if(!allowed) return null
        if (existing != null) return existing.also(::seen)
        val token=Base64.encodeToString(ByteArray(32).also(random::nextBytes),Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
        val base=device.name
        var name=base; var i=2
        while(clients.values.any { it.label==name }) {name="$base $i"; i++}
        return Client(token,name,peer,device,now).also {
            clients[token]=it
            seen(it)
            queue.changed()
            publish()
        }
    }

    private fun seen(client: Client) {
        client.seen = SystemClock.elapsedRealtime()
        if (!client.present) {
            client.present = true
            val device = client.device
            connections.connected(DeviceMethod.FILES, client.session, device.id, client.peer, device.name, device.platform)
        }
    }

    private fun absent(client: Client) {
        if (client.present) {
            client.present = false
            connections.disconnected(DeviceMethod.FILES, client.session)
        }
    }

    fun forgetDevice(device: String) = synchronized(lock) {
        trust.forget(device)
        clients.values.filter { it.device.id == device }.forEach(::removeClient)
        publish()
    }

    private fun removeClient(client: Client) {
        val owned = queue.offers.values.filter { it.owner == client.token }
        val retained = owned.flatMap { it.files }.filter { it.visible && !it.tvHidden }.map { file ->
            val view = file.view()
            if (file.live) view.copy(written = 0, state = FileState.FAILED) else view
        }
        retainFiles(retained)
        owned.forEach(queue::cancelOffer)
        queue.forget(client.token)
        clients.remove(client.token)
        absent(client)
    }
    private fun reset() {
        listenerId=null
        origin=""; link=null
        disconnectClients()
    }
    fun disconnectClients() = synchronized(lock) {
        val retained = queue.visibleFiles().map { file ->
            val view = file.view()
            if (file.state == FileState.SAVED) view else view.copy(written = 0, state = FileState.FAILED)
        }
        retainFiles(retained)
        queue.offers.values.forEach(queue::cancelOffer)
        queue=TransferQueue(SystemClock::elapsedRealtime)
        requestScope = Any()
        clients.values.forEach(::absent)
        clients.clear()
        pairing.clear(); publish()
    }

    private fun retainFiles(files: List<FileView>) {
        if (files.isEmpty()) return
        val recent = (previousFiles + files).takeLast(200)
        var thumbnailBudget = 2 * 1024 * 1024
        previousFiles = recent.asReversed().map { file ->
            val size = file.thumbnail?.size ?: 0
            if (size > thumbnailBudget) file.copy(thumbnail = null) else {
                thumbnailBudget -= size
                file
            }
        }.asReversed()
    }
    private suspend fun loop() {
        storage.recover()
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val dirty = AtomicBoolean(true)
        fun watcher() = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { dirty.set(true) }
            override fun onLost(network: Network) { dirty.set(true) }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) { dirty.set(true) }
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) { dirty.set(true) }
        }
        val lan = watcher()
        val default = watcher()
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        manager.registerNetworkCallback(request, lan)
        try {
            manager.registerDefaultNetworkCallback(default)
            try {
                maintainListener(dirty)
            } finally {
                manager.unregisterNetworkCallback(default)
            }
        } finally {
            manager.unregisterNetworkCallback(lan)
        }
    }
    private suspend fun maintainListener(dirty: AtomicBoolean) {
        var currentLink:LanLink?=null
        while(synchronized(lock) { started }) {
            if (dirty.getAndSet(false)) currentLink=localAddress()
            val selected=currentLink
            if(synchronized(lock) {link!=selected || (engine!=null && origin.isEmpty())}) {
                val old=synchronized(lock) {reset();engine.also {engine=null}}
                old?.stop(0,1000)
            }
            if(selected!=null && engine==null) {
                try {
                    val host=selected.address.address as Inet4Address
                    val subnet=LocalSubnet(host, selected.address.prefixLength)
                    val id = Any()
                    val server=try {start(host,8080,subnet,id)}
                        catch(cancelled:kotlinx.coroutines.CancellationException) {throw cancelled}
                        catch(first:Exception) {start(host,0,subnet,id)}
                    val port=server.engine.resolvedConnectors().single().port
                    synchronized(lock){
                        engine=server; link=selected
                        if (started) { listenerId=id; origin="http://${host.hostAddress}:$port" }
                        error=null; publish()
                    }
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                  catch(e:Exception){android.util.Log.w("FileTransfer","HTTP listener unavailable",e);synchronized(lock){error="server_unavailable";publish()}}
            } else if(selected==null) synchronized(lock){error="no_network";publish()}
            synchronized(lock) {
                val now=SystemClock.elapsedRealtime()
                val displayName=receiverName()
                if(displayName!=lastReceiverName) {
                    lastReceiverName=displayName
                    queue.changed()
                }
                queue.tick()
                clients.values.filter { now-it.seen >= 30_000 }.forEach(::absent)
                clients.values.filter {now-it.seen>=600000 && queue.offers.values.none {o->o.owner==it.token && o.files.any {f->f.live}}}
                    .forEach(::removeClient)
                publish()
            }
            delay(500)
        }
    }
    private fun start(host:Inet4Address,port:Int,subnet:LocalSubnet,id:Any):Engine {
        val server=embeddedServer(CIO,host=host.hostAddress,port=port) { transferRoutes(this@FileTransferRuntime,subnet,id) }
        try { return server.start(wait=false) }
        catch(failure:Exception) { runCatching { server.stop(0,500) }; throw failure }
    }

    private fun localAddress():LanLink? {
        val manager=context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val candidates=manager.allNetworks.mapNotNull { network ->
            val c=manager.getNetworkCapabilities(network) ?: return@mapNotNull null
            if(c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            val wired=c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if(!wired && !c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@mapNotNull null
            val address=manager.getLinkProperties(network)?.linkAddresses?.firstOrNull {
                it.prefixLength in 1..32 && it.address is Inet4Address && !it.address.isLinkLocalAddress && !it.address.isLoopbackAddress
            } ?: return@mapNotNull null
            (if(network==manager.activeNetwork) 0 else if(wired) 1 else 2) to LanLink(network,address)
        }
        return candidates.minByOrNull {it.first}?.second
    }
}
