package tv.airplay.keyboard.android

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import tv.airplay.browser.BrowserPairing
import tv.airplay.browser.BrowserProfile
import tv.airplay.browser.BrowserPairingRejected
import tv.airplay.browser.PairingFailure
import tv.airplay.browser.PairingRequest
import tv.airplay.device.DeviceConnections
import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform

class KeyboardSessionTest {
    private var time = 0L
    private var sequence = 0
    private val device = BrowserProfile("web:example", "example", "device=example", "iPhone", DevicePlatform.IOS)
    private val opened = mutableListOf<String>()
    private val closed = mutableListOf<String>()
    private val connections = object : DeviceConnections {
        override fun connected(method: DeviceMethod, session: String, device: String, peer: String, name: String, platform: DevicePlatform) {
            assertEquals(DeviceMethod.KEYBOARD, method)
            assertEquals(this@KeyboardSessionTest.device.id, device)
            opened += session
        }
        override fun disconnected(method: DeviceMethod, session: String) {
            closed += session
        }
    }
    private val session = KeyboardSession({ time }, PairingStub(), { "token-${++sequence}" }, true, connections)
    private val id = "1".repeat(32)
    private val peer = "192.168.3.8"

    @Test fun rememberedBrowserGetsNewSessionAfterDisconnectWithoutPin() {
        val first = assertNotNull(session.join(id, peer, null, true, device, trusted = true))
        session.reset()
        val second = assertNotNull(session.join("2".repeat(32), peer, null, true, device, trusted = true))
        assertEquals("", session.pendingPin)
        assertFailsWith<KeyboardRequestRejected> { session.authenticate(first, peer) }
        session.authenticate(second, peer)
    }

    @Test fun onlyPairedBrowserCanResumeAndSecondPhoneSeesBusy() {
        assertNull(session.join(id, peer, null, true, device))
        assertEquals("0042", session.pendingPin)
        assertEquals(PairingFailure.WRONG_PIN,
            assertFailsWith<BrowserPairingRejected> { session.join(id, peer, "1111", true, device) }.reason)
        assertEquals(emptyList(), opened)
        val proof = "e".repeat(32)
        val token = assertNotNull(session.join(id, peer, "0042", true, device, retrySecret = proof))
        assertEquals("", session.pendingPin)
        assertFailsWith<KeyboardRequestRejected> { session.join(id, peer, null, true, device) }
        assertFailsWith<KeyboardRequestRejected> { session.join(id, peer, null, true, device, retrySecret = "f".repeat(32)) }
        assertEquals(token, session.join(id, peer, null, true, device, retrySecret = proof))
        assertEquals(1, opened.size)
        assertFalse(token in opened)
        assertFailsWith<KeyboardRequestRejected> { session.join(id, peer, null, false, device, retrySecret = proof) }
        assertEquals("keyboard_busy", assertFailsWith<KeyboardRequestRejected> {
            session.join("2".repeat(32), peer, null, true, device)
        }.code)
        assertFailsWith<KeyboardRequestRejected> { session.authenticate(token, "192.168.3.9") }
        session.authenticate(token, peer)
        time += 30_000
        assertFailsWith<KeyboardRequestRejected> { session.authenticate(token, peer) }
        assertFalse(session.connected)
        assertEquals(opened, closed)
        session.requirePin = false
        val invite = session.address("http://tv").substringAfter("#invite=")
        assertNotNull(session.join("2".repeat(32), peer, null, true, device, invite))
        session.reset()
        assertFailsWith<KeyboardRequestRejected> { session.authenticate(token, peer) }
        assertFailsWith<KeyboardRequestRejected> { session.join(id, peer, null, false, device) }
        assertEquals(opened, closed)
    }

    @Test fun cancelIsVisibleToThePendingBrowser() {
        session.join(id, peer, null, true, device)
        session.cancelPairing()
        assertEquals(PairingFailure.CANCELLED,
            assertFailsWith<BrowserPairingRejected> { session.checkPending(id, peer) }.reason)
    }

    @Test fun editsMatchLiveGenerationAndRevisionAndReturnFilteredText() {
        val first = Editor()
        session.attach(first)
        val before = session.snapshot()
        val result = session.edit(before.id, before.revision, "abc", 3, 1)
        assertEquals("ABC", result.field?.text)
        assertEquals(3, result.field?.selectionStart)
        assertEquals(1, result.field?.selectionEnd)
        first.field = first.field.copy(text = "TV!")
        assertFailsWith<KeyboardRequestRejected> { session.edit(result.id, result.revision, "old", 3, 3) }
        val local = session.snapshot()
        val second = Editor()
        second.field = first.field
        session.attach(second)
        session.detach(first)
        assertFailsWith<KeyboardRequestRejected> { session.action(local.id, local.revision) }
        val current = session.snapshot()
        session.action(current.id, current.revision)
        assertEquals(0, first.actions)
        assertEquals(1, second.actions)
        session.detach(second)
        assertNull(session.snapshot().field)
    }

    @Test fun protectedAndPartialValuesAreNeverReturned() {
        val editor = Editor()
        session.attach(editor)
        for (type in listOf(0x81, 0x91, 0xe1, 0x12)) {
            editor.field = KeyboardField("hidden", 6, 6, inputType = type)
            assertNull(session.snapshot().field)
        }
        editor.field = KeyboardField("partial", 70, 70)
        assertNull(session.snapshot().field)
        editor.field = KeyboardField("a", 1, 1, readOnly = true)
        val readOnly = session.snapshot()
        assertFailsWith<KeyboardRequestRejected> { session.edit(readOnly.id, readOnly.revision, "b", 1, 1) }
    }

    private class Editor : KeyboardEditor {
        var field = KeyboardField("", 0, 0)
        var actions = 0
        override fun snapshot() = field
        override fun edit(text: String, selectionStart: Int, selectionEnd: Int): Boolean {
            field = field.copy(text = text.uppercase(), selectionStart = selectionStart, selectionEnd = selectionEnd)
            return true
        }
        override fun action(): Boolean { actions++; return true }
    }
}
