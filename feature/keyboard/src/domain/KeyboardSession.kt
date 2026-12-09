package tv.airplay.keyboard.android

import tv.airplay.browser.BrowserPairing
import tv.airplay.browser.BrowserProfile
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform
import java.util.UUID

internal data class FieldSnapshot(val id: Long, val revision: Long, val field: KeyboardField?)

/** Confined to main so validating focus and committing an edit are one operation. */
internal class KeyboardSession(
    private val now: () -> Long,
    private val pairing: BrowserPairing,
    private val newToken: () -> String,
    var requirePin: Boolean,
    private val connections: DeviceConnections,
) {
    private data class Client(val id: String, val peer: String, val token: String, val retrySecret: String?,
                              val device: BrowserProfile<DevicePlatform>, val session: String, var seen: Long)
    private var client: Client? = null
    private var editor: KeyboardEditor? = null
    private var fieldId = 0L
    private var revision = 0L
    private var field: KeyboardField? = null

    val pendingPin: String get() = pairing.pending()?.pin.orEmpty()
    val connected: Boolean get() = client != null

    fun address(origin: String) = pairing.address(origin, requirePin)

    val device: BrowserProfile<DevicePlatform>? get() = client?.device

    fun join(id: String, peer: String, pin: String?, accepting: Boolean, device: BrowserProfile<DevicePlatform>,
             invite: String? = null, retrySecret: String? = null, trusted: Boolean = false): String? {
        tick()
        requireKeyboardRequest(accepting, 503, "not_visible")
        client?.let {
            // A lost successful pairing response can be retried by its original browser.
            requireKeyboardRequest(it.id == id && it.peer == peer && retrySecret != null && retrySecret == it.retrySecret, 409, "keyboard_busy")
            return it.token
        }
        requireKeyboardRequest(retrySecret == null || RETRY_SECRET.matches(retrySecret), 400, "invalid_retry_secret")
        if (!pairing.authorize(id, peer, pin, requirePin, invite, trusted)) return null
        val token = newToken()
        val session = UUID.randomUUID().toString()
        client = Client(id, peer, token, retrySecret, device, session, now())
        connections.connected(DeviceMethod.KEYBOARD, session, device.id, peer, device.name, device.platform)
        pairing.clear()
        return token
    }

    fun checkPending(id: String, peer: String) { pairing.checkPending(id, peer) }
    fun cancelPairing() { pairing.pending()?.let { pairing.cancel(it.id) } }
    fun changePinPolicy(required: Boolean) {
        cancelPairing()
        pairing.clear()
        requirePin = required
    }
    fun reset() {
        client?.let { connections.disconnected(DeviceMethod.KEYBOARD, it.session) }
        client = null
        cancelPairing()
        pairing.clear()
        field = null
        revision++
    }

    fun tick() {
        if (client?.let { now() - it.seen >= 30_000 } == true) reset()
    }

    fun authenticate(token: String?, peer: String) {
        tick()
        val owner = client
        requireKeyboardRequest(owner != null && token == owner.token && peer == owner.peer, 401, "unauthorized")
        owner?.seen = now()
    }

    fun attach(value: KeyboardEditor) {
        if (editor !== value) {
            editor = value
            fieldId++
            revision++
            field = null
        }
    }

    fun detach(value: KeyboardEditor) {
        if (editor !== value) return
        editor = null
        field = null
        fieldId++
        revision++
    }

    fun refresh(value: KeyboardEditor) {
        if (editor === value && connected) snapshot()
    }

    fun snapshot(): FieldSnapshot {
        val current = editor?.snapshot()?.takeIf {
            it.text.length <= MAX_FIELD_LENGTH && it.selectionStart in 0..it.text.length &&
                it.selectionEnd in 0..it.text.length && !sensitive(it.inputType)
        }
        if (current != field) {
            field = current
            revision++
        }
        return FieldSnapshot(fieldId, revision, current)
    }

    fun edit(id: Long, expected: Long, text: String, start: Int, end: Int): FieldSnapshot {
        val before = writable(id, expected)
        requireKeyboardRequest(text.length <= MAX_FIELD_LENGTH && start in 0..text.length && end in 0..text.length, 400, "invalid_edit")
        requireKeyboardRequest(before.maxLength?.let { text.length <= it || text == before.text } != false, 400, "invalid_edit")
        requireKeyboardRequest(editor?.edit(text, start, end) == true, 409, "editor_changed")
        return snapshot()
    }

    fun action(id: Long, expected: Long): FieldSnapshot {
        writable(id, expected)
        requireKeyboardRequest(editor?.action() == true, 409, "editor_changed")
        return snapshot()
    }

    private fun writable(id: Long, expected: Long): KeyboardField {
        val before = snapshot()
        requireKeyboardRequest(before.id == id && before.revision == expected && before.field?.readOnly == false, 409, "editor_changed")
        return requireNotNull(before.field)
    }

    private fun sensitive(type: Int): Boolean {
        val variation = type and 0xff0
        return when (type and 0xf) {
            1 -> variation == 0x80 || variation == 0x90 || variation == 0xe0
            2 -> variation == 0x10
            else -> false
        }
    }

    companion object {
        const val MAX_FIELD_LENGTH = 65_536
        private val RETRY_SECRET = Regex("[0-9a-f]{32}")
    }
}
