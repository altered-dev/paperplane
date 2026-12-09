package tv.airplay.transfer.android

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tv.airplay.network.LocalSubnet
import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure
import tv.airplay.transfer.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale

internal class TransferFault(val status: Int, val code: String) : RuntimeException(code)

internal fun requireTransfer(condition: Boolean, status: Int, code: String) {
    if (!condition) throw TransferFault(status, code)
}

private fun QueueFailure.httpError(): Pair<Int, String> = when (this) {
    QueueFailure.CONFLICTING_REQUEST -> 409 to "request_conflict"
    QueueFailure.INVALID_MANIFEST -> 400 to "manifest"
    QueueFailure.FULL -> 429 to "queue_full"
    QueueFailure.NO_SPACE -> 507 to "no_space"
    QueueFailure.FILE_NOT_FOUND -> 404 to "unknown_file"
    QueueFailure.CLOSED -> 410 to "closed"
    QueueFailure.NOT_READY -> 409 to "not_ready"
    QueueFailure.CANCELLED -> 410 to "cancelled"
    QueueFailure.INVALID_LENGTH -> 400 to "length"
    QueueFailure.INVALID_REQUEST -> 400 to "request"
    QueueFailure.NOT_FAILED -> 409 to "not_failed"
    QueueFailure.OFFER_NOT_FOUND -> 404 to "unknown_offer"
}

private fun UploadFailure.wireCode() = when (this) {
    UploadFailure.INVALID_LENGTH -> "length"
    else -> name.lowercase(Locale.ROOT)
}

private fun json(vararg entries:Pair<String,Any?>) = JSONObject().apply {
    entries.forEach { (key,value) -> put(key,value ?: JSONObject.NULL) }
}
private fun array(items:List<Any>) = JSONArray().apply {items.forEach {put(it)}}
private fun limits()=json("maxFiles" to 100,"maxBytes" to 9007199254740991L,"parallel" to 1,
    "thumbnailBytes" to THUMBNAIL_BYTES, "thumbnailEdge" to THUMBNAIL_EDGE)
private fun FileReceipt.dto()=json("fileId" to id,"offerId" to offerId,"clientFileId" to source.clientFileId,
    "name" to source.name,"size" to source.size,"state" to state.name.lowercase(Locale.ROOT),"written" to written,"attempt" to attempt,
    "errorCode" to failure?.wireCode(),"retryable" to (state == FileState.FAILED),"storedName" to storedName)
private fun OfferReceipt.dto(includeFiles: Boolean) = json("offerId" to id, "state" to state.name.lowercase(Locale.ROOT),
    "fileIds" to array(files.map { it.id }), "errorCode" to failure?.httpError()?.second).apply {
    if (includeFiles) put("files", array(files.map(FileReceipt::dto)))
}
private fun QueueReceipt.dto(): JSONObject {
    val included = visibleFiles.filter { it.state.visible }
    return json("revision" to revision,"receiverName" to receiverName,"offers" to array(offers.map { it.dto(includeFiles = false) }),
        "files" to array(visibleFiles.map(FileReceipt::dto)),"limits" to limits(),
        "summary" to json("savedCount" to included.count {it.state == FileState.SAVED},
            "totalCount" to included.size,"totalBytes" to included.sumOf {it.source.size},"writtenBytes" to included.sumOf {it.written},
            "active" to included.any {it.state.live}))
}
private suspend fun ApplicationCall.send(status:Int,data:JSONObject) =
    respondText(data.toString(),ContentType.Application.Json,HttpStatusCode.fromValue(status))

private suspend fun ApplicationCall.body():JSONObject {
    requireTransfer(request.contentType().withoutParameters()==ContentType.Application.Json,400,"content_type")
    val cap=128*1024
    requireTransfer((request.header("Content-Length")?.toLongOrNull() ?: 0)<=cap,413,"manifest_size")
    val ch=receiveChannel(); val buf=ByteArray(4096); val out=ByteArrayOutputStream()
    withTimeout(15000) {
        while(true) {
            val n=ch.readAvailable(buf,0,buf.size)
            if(n<0) break
            requireTransfer(out.size()+n<=cap,413,"manifest_size")
            out.write(buf,0,n)
        }
    }
    return JSONObject(out.toString("UTF-8"))
}
private fun JSONObject.string(key:String):String = get(key) as? String ?: throw TransferFault(400,"manifest")
private fun parseFiles(body:JSONObject):List<SourceFile> {
    val rows=body.getJSONArray("files")
    requireTransfer(rows.length() in 1..100,400,"manifest")
    return (0 until rows.length()).map {index->
        val row=rows.getJSONObject(index)
        val length=row.get("size")
        requireTransfer(length is Long || length is Int,400,"manifest")
        SourceFile(row.string("clientFileId"),row.string("name"),(length as Number).toLong(),row.optString("mime",""))
    }
}
private val assets=mapOf("/" to "text/html","/index.html" to "text/html","/sender.js" to "text/javascript",
    "/paperplane.svg" to "image/svg+xml",
    "/sender.css" to "text/css","/backdrop.js" to "text/javascript","/pin-entry.js" to "text/javascript","/thumbnails.js" to "text/javascript","/manrope.ttf" to "font/ttf","/upload.svg" to "image/svg+xml",
    "/attach_file.svg" to "image/svg+xml","/description.svg" to "image/svg+xml","/close.svg" to "image/svg+xml")

internal fun Application.transferRoutes(runtime:FileTransferRuntime, subnet:LocalSubnet, listenerId:Any) {
    routing {
        suspend fun ApplicationCall.serve() {
            response.headers.append("Cache-Control","no-store")
            response.headers.append("X-Content-Type-Options","nosniff")
            response.headers.append("Referrer-Policy","no-referrer")
            response.headers.append("Content-Security-Policy","default-src 'self'; img-src 'self' blob:; media-src 'self' blob:; style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'")
            try {
                requireTransfer(subnet.contains(request.local.remoteAddress),403,"network")
                val scope = runtime.checkOrigin(listenerId, request.header("Host"), request.header("Origin"))
                val path=request.path()
                if (!path.startsWith("/api/v1/")) {
                    val type=assets[path] ?: throw TransferFault(404,"not_found")
                    requireTransfer(request.httpMethod==HttpMethod.Get,405,"method")
                    val bytes=runtime.context.assets.open("file-transfer/"+path.drop(1).ifEmpty {"index.html"}).use {it.readBytes()}
                    return respondBytes(bytes,ContentType.parse(type))
                }
                handleApi(runtime, scope, path.removePrefix("/api/v1/").split('/'))
            } catch (rejection: BrowserPairingRejected) {
                val (status, code) = when (rejection.reason) {
                    PairingFailure.INVALID_ID -> 400 to "pairing_id"
                    PairingFailure.CANCELLED -> 410 to "pairing_cancelled"
                    PairingFailure.EXPIRED -> 410 to "pairing_expired"
                    PairingFailure.WRONG_PIN -> 403 to "invalid_pin"
                    PairingFailure.BUSY -> 429 to "pairing_busy"
                    PairingFailure.RATE_LIMITED -> 429 to "pin_rate_limit"
                }
                if (status == 429) response.headers.append("Retry-After", "2")
                send(status, json("code" to code, "retryable" to (status == 429)))
            } catch (rejection: QueueRejected) {
                val (status, code) = rejection.reason.httpError()
                sendError(status, code)
            } catch (failure: TransferFault) {
                sendError(failure.status, failure.code)
            } catch(e:JSONException){send(400,json("code" to "invalid_json","retryable" to false))}
            catch(e:TimeoutCancellationException){send(408,json("code" to "timeout","retryable" to true))}
            catch(e:CancellationException){throw e}
            catch(e:Exception){send(500,json("code" to "io_error","retryable" to true))}
        }
        get("/") {call.serve()}
        route("/{path...}") {handle {call.serve()}}
    }
}

private suspend fun ApplicationCall.sendError(status: Int, code: String) {
    if (status == 429) response.headers.append("Retry-After", "2")
    send(status, json("code" to code, "retryable" to (status in setOf(409, 429, 503, 507))))
}

private suspend fun ApplicationCall.handleApi(runtime: FileTransferRuntime, scope: Any, parts: List<String>) {
    val method=request.httpMethod
    val peer = request.local.remoteAddress
    if(parts.size==2 && parts[0]=="pairings" && method==HttpMethod.Get) {
        runtime.checkPairing(scope, parts[1], peer)
        return send(200,json("state" to "pending"))
    }
    if(parts==listOf("clients") && method==HttpMethod.Post) {
        val input = body()
        val cookie = request.cookies[runtime.browsers.profileCookieName]
        val device = runtime.browsers.identify(cookie, request.header("User-Agent"), input.optString("clientLabel"),
            input.optBoolean("desktopIPad"))
        val id = input.string("pairingId")
        val registration = runtime.registerBrowser(scope, id, if (input.has("pin")) input.string("pin") else null,
            device, peer, if (input.has("invite")) input.string("invite") else null, request.cookies[runtime.trustCookieName])
        registration?.trustCookie?.let { response.headers.append("Set-Cookie", it) }
        if (cookie != device.cookie) response.headers.append("Set-Cookie", device.setCookie)
        if (registration == null) return send(202, json("pairingId" to id))
        return send(201, json("token" to registration.token, "receiverName" to runtime.receiverName(),
            "revision" to registration.revision, "limits" to limits()))
    }
    val auth = request.header("Authorization")?.takeIf { it.startsWith("Bearer ") }
        ?: throw TransferFault(401, "unauthorized")
    val transfers = runtime.browserTransfers(scope, auth.removePrefix("Bearer "), peer)
    if (parts.size == 3 && parts[0] == "files" && parts[2] == "thumbnail" && method == HttpMethod.Put) {
        receiveThumbnail(transfers, parts[1])
        return send(200, json("fileId" to parts[1]))
    }
    if(parts.size==3 && parts[0]=="files" && parts[2]=="content" && method==HttpMethod.Put) {
        return receiveFile(runtime.storage, transfers, parts[1])
    }
    when {
        parts == listOf("state") && method == HttpMethod.Get -> {
            val (revision, snapshot) = transfers.snapshot(request.header("If-None-Match"))
            response.headers.append("ETag", "\"$revision\"")
            if (snapshot == null) respond(HttpStatusCode.NotModified) else send(200, snapshot.dto())
        }
        parts == listOf("offers") && method == HttpMethod.Post -> {
            val input = body()
            val offer = transfers.offer(input.string("requestId"), parseFiles(input))
            send(201, offer.dto(includeFiles = true))
        }
        parts.size == 2 && parts[0] == "offers" && method == HttpMethod.Delete ->
            send(200, json("revision" to transfers.cancelOffer(parts[1])))
        parts.size == 2 && parts[0] == "files" && method == HttpMethod.Delete ->
            send(200, transfers.cancelFile(parts[1]).dto())
        parts == listOf("cancel-all") && method == HttpMethod.Post ->
            send(200, json("revision" to transfers.cancelAll()))
        parts == listOf("dismiss") && method == HttpMethod.Post ->
            send(200, json("revision" to transfers.dismiss(body().getLong("throughRevision"))))
        parts.size == 3 && parts[0] == "files" && parts[2] == "retry" && method == HttpMethod.Post ->
            send(200, transfers.retry(parts[1], body().string("requestId")).dto())
        else -> throw TransferFault(404, "not_found")
    }
}

private suspend fun ApplicationCall.receiveFile(
    storage: DownloadStorage,
    transfers: FileTransferRuntime.BrowserTransfers,
    id: String,
) {
    val attempt = request.queryParameters["attempt"]?.toIntOrNull() ?: throw TransferFault(400, "attempt")
    val upload = transfers.beginUpload(id, attempt, request.contentType().withoutParameters() == ContentType.Application.OctetStream,
        request.header("Content-Length")?.toLongOrNull())
    upload.completed?.let { return send(200, it.dto()) }
    val ch=receiveChannel()
    val receipt = try {
        withContext(Dispatchers.IO) {
            val stage = storage.create(upload.name)
            val guard=launch {
                while(isActive) {
                    delay(250)
                    if (!upload.writing()) {
                        ch.cancel(IOException("cancelled")); break
                    }
                }
            }
            try {
                var bytes=0L
                val buffer=ByteArray(65536)
                while(true) {
                    val n=withTimeout(60000) {ch.readAvailable(buffer,0,buffer.size)}
                    if(n<0) break
                    requireQueue(n.toLong() <= upload.size - bytes, QueueFailure.INVALID_LENGTH)
                    stage.out.write(buffer,0,n); bytes+=n
                    upload.written(bytes)
                }
                stage.flushAndClose()
                upload.commit()
                val (name,uri)=stage.publish()
                upload.saved(name, uri)
            } catch(e:Exception) {
                runCatching {stage.abort()};throw e
            } finally {guard.cancel()}
        }
    } catch(e:Exception) {
        val failure = when {
            e is TransferFault && e.status == 401 -> UploadFailure.UNAUTHORIZED
            e is QueueRejected && e.reason == QueueFailure.INVALID_LENGTH -> UploadFailure.INVALID_LENGTH
            e is QueueRejected && e.reason == QueueFailure.CANCELLED -> UploadFailure.CANCELLED
            e is TimeoutCancellationException -> UploadFailure.TIMEOUT
            storage.free() < DISK_MARGIN -> UploadFailure.NO_SPACE
            else -> UploadFailure.INTERRUPTED
        }
        upload.fail(failure)
        if (failure == UploadFailure.NO_SPACE) throw QueueRejected(QueueFailure.NO_SPACE)
        throw e
    }
    send(200, receipt.dto())
}
