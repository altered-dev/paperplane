package tv.airplay.keyboard.android

import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject
import tv.airplay.network.LocalSubnet
import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure

private val assets = mapOf(
    "/paperplane.svg" to ("file-transfer/paperplane.svg" to "image/svg+xml"),
    "/" to ("keyboard/index.html" to "text/html"),
    "/keyboard.js" to ("keyboard/keyboard.js" to "text/javascript"),
    "/keyboard.css" to ("keyboard/keyboard.css" to "text/css"),
    "/keyboard.svg" to ("keyboard/keyboard.svg" to "image/svg+xml"),
    "/sender.css" to ("file-transfer/sender.css" to "text/css"),
    "/pin-entry.js" to ("file-transfer/pin-entry.js" to "text/javascript"),
    "/backdrop.js" to ("file-transfer/backdrop.js" to "text/javascript"),
    "/manrope.ttf" to ("file-transfer/manrope.ttf" to "font/ttf"),
)

internal fun Application.keyboardRoutes(runtime: KeyboardRuntime, subnet: LocalSubnet, id: Any) {
    routing {
        suspend fun ApplicationCall.serve() {
            response.headers.append("Cache-Control", "no-store")
            response.headers.append("X-Content-Type-Options", "nosniff")
            response.headers.append("Referrer-Policy", "no-referrer")
            response.headers.append("Content-Security-Policy",
                "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'")
            val host = request.header("Host")
            val origin = request.header("Origin")
            val peer = request.local.remoteAddress
            try {
                requireKeyboardRequest(subnet.contains(peer), 403, "network")
                withContext(Dispatchers.Main.immediate) { runtime.checkOrigin(id, host, origin) }
                val path = request.path()
                val asset = assets[path]
                if (asset != null) {
                    requireKeyboardRequest(request.httpMethod == HttpMethod.Get, 405, "method")
                    val content = runtime.context.assets.open(asset.first).use { it.readBytes() }
                    return respondBytes(content, ContentType.parse(asset.second))
                }
                requireKeyboardRequest(path.startsWith("/api/v1/"), 404, "not_found")
                val method = request.httpMethod
                val body = if (method == HttpMethod.Post) readJson() else JSONObject()
                val auth = request.header("Authorization")?.takeIf { it.startsWith("Bearer ") }?.substring(7)
                val (status, data) = withContext(Dispatchers.Main.immediate) {
                    runtime.checkOrigin(id, host, origin)
                    try {
                        runtime.handle(this@serve, path.removePrefix("/api/v1/"), method, peer, auth, body)
                    } finally {
                        runtime.publish()
                    }
                }
                sendJson(status, data)
            } catch (fault: BrowserPairingRejected) {
                val (status, code) = when (fault.reason) {
                    PairingFailure.INVALID_ID -> 400 to "pairing_id"
                    PairingFailure.CANCELLED -> 410 to "pairing_cancelled"
                    PairingFailure.EXPIRED -> 410 to "pairing_expired"
                    PairingFailure.WRONG_PIN -> 403 to "invalid_pin"
                    PairingFailure.BUSY -> 429 to "pairing_busy"
                    PairingFailure.RATE_LIMITED -> 429 to "pin_rate_limit"
                }
                sendJson(status, JSONObject().put("code", code))
            } catch (fault: KeyboardRequestRejected) {
                sendJson(fault.status, JSONObject().put("code", fault.code))
            } catch (_: JSONException) {
                sendJson(400, JSONObject().put("code", "invalid_json"))
            } catch (_: TimeoutCancellationException) {
                sendJson(408, JSONObject().put("code", "timeout"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                sendJson(500, JSONObject().put("code", "unavailable"))
            }
        }
        get("/") { call.serve() }
        route("/{path...}") { handle { call.serve() } }
    }
}

private fun KeyboardRuntime.handle(
    call: ApplicationCall,
    route: String,
    method: HttpMethod,
    peer: String,
    token: String?,
    body: JSONObject,
): Pair<Int, JSONObject> {
    if (method == HttpMethod.Post && route == "clients") {
        val id = body.string("pairingId")
        val pin = if (body.has("pin")) body.string("pin") else null
        val invite = if (body.has("invite")) body.string("invite") else null
        val retrySecret = if (body.has("retrySecret")) body.string("retrySecret") else null
        val cookie = call.request.cookies[browsers.profileCookieName]
        val device = browsers.identify(cookie, call.request.header("User-Agent"), body.optString("clientLabel"), body.optBoolean("desktopIPad"))
        val proof = call.request.cookies[trust.cookieName]
        val key = session.join(id, peer, pin, accepting, device, invite, retrySecret, trust.recognizes(device.id, proof))
        val pairedDevice = session.device ?: device
        if (cookie != pairedDevice.cookie) call.response.headers.append("Set-Cookie", pairedDevice.setCookie)
        if (key == null) return 202 to JSONObject().put("pairingId", id)
        if (!trust.recognizes(pairedDevice.id, proof)) call.response.headers.append("Set-Cookie", trust.remember(pairedDevice.id))
        return 201 to JSONObject().put("token", key).put("receiverName", receiverName())
    }
    if (method == HttpMethod.Get && route.startsWith("pairings/")) {
        session.checkPending(route.removePrefix("pairings/"), peer)
        return 200 to JSONObject().put("state", "pending")
    }
    requireKeyboardRequest(accepting, 503, "not_visible")
    session.authenticate(token, peer)
    val snapshot = when {
        method == HttpMethod.Get && route == "state" -> session.snapshot()
        method == HttpMethod.Post && route == "edit" -> session.edit(
            body.getLong("id"), body.getLong("revision"), body.string("text"),
            body.getInt("selectionStart"), body.getInt("selectionEnd"),
        )
        method == HttpMethod.Post && route == "action" -> session.action(body.getLong("id"), body.getLong("revision"))
        method == HttpMethod.Post && route == "disconnect" -> {
            disconnect()
            return 200 to JSONObject()
        }
        else -> throw KeyboardRequestRejected(404, "not_found")
    }
    return 200 to snapshot.json()
}

private fun FieldSnapshot.json(): JSONObject {
    val value = field?.let {
        JSONObject().put("text", it.text).put("selectionStart", it.selectionStart).put("selectionEnd", it.selectionEnd)
            .put("label", it.label).put("hint", it.hint).put("error", it.error).put("inputType", it.inputType)
            .put("imeOptions", it.imeOptions).put("actionLabel", it.actionLabel).put("readOnly", it.readOnly)
            .put("maxLength", it.maxLength ?: JSONObject.NULL)
    }
    return JSONObject().put("id", id).put("revision", revision).put("field", value ?: JSONObject.NULL)
}

private fun JSONObject.string(key: String) = get(key) as? String ?: throw JSONException(key)

private suspend fun ApplicationCall.sendJson(status: Int, json: JSONObject) {
    respondText(json.toString(), ContentType.Application.Json, HttpStatusCode.fromValue(status))
}

private suspend fun ApplicationCall.readJson(): JSONObject {
    requireKeyboardRequest(request.contentType().withoutParameters() == ContentType.Application.Json, 415, "content_type")
    // Escaped UTF-16 code units take at most six JSON bytes each.
    val cap = KeyboardSession.MAX_FIELD_LENGTH * 6 + 1024
    requireKeyboardRequest((request.header("Content-Length")?.toLongOrNull() ?: 0L) <= cap, 413, "body_too_large")
    val channel = receiveChannel()
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    withTimeout(10_000) {
        while (true) {
            val count = channel.readAvailable(buffer, 0, buffer.size)
            if (count < 0) break
            requireKeyboardRequest(output.size() + count <= cap, 413, "body_too_large")
            output.write(buffer, 0, count)
        }
    }
    return JSONObject(output.toString("UTF-8"))
}
