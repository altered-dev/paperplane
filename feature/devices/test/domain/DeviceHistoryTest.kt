package tv.airplay.devices.domain

import tv.airplay.device.DeviceMethod
import tv.airplay.device.DevicePlatform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeviceHistoryTest {
    private var time = 100L
    private val history = DeviceHistory(emptyList()) { time }
    private val mac = DevicePlatform.MACOS

    @Test fun tabsHaveIndependentPresenceAndOneRememberedProfile() {
        history.connect(DeviceMethod.FILES, "tab-1", "web:a", "peer", "Mac", mac)
        history.connect(DeviceMethod.FILES, "tab-2", "web:a", "peer", "Mac", mac)
        history.connect(DeviceMethod.KEYBOARD, "keys", "web:a", "peer", "Mac", mac)
        history.disconnect(DeviceMethod.FILES, "tab-1")
        assertEquals(setOf(DeviceMethod.FILES, DeviceMethod.KEYBOARD), history.snapshot().single().active)
        time = 200
        history.disconnect(DeviceMethod.KEYBOARD, "keys")
        time = 300
        history.disconnect(DeviceMethod.FILES, "tab-2")
        val restored = DeviceHistory(history.records()) { time }
        val d = restored.snapshot().single()
        assertTrue(d.active.isEmpty())
        assertEquals(300L, d.lastSeen)
        assertEquals(DeviceMethod.FILES, d.lastMethod)
        restored.forgetIfIdle(d.id)
        assertTrue(restored.snapshot().isEmpty())
    }

    @Test fun verifiedSenderMayDeliverModelAfterConnectingAndStillJoinBrowserProfile() {
        history.connect(DeviceMethod.KEYBOARD, "tab", "web:a", "peer", "Mac", mac)
        history.connect(DeviceMethod.AIRPLAY, "stream", "air:key", "peer", "AirPlay", DevicePlatform.OTHER)
        history.connect(DeviceMethod.AIRPLAY, "stream", "air:key", "peer", "MacBook Air", mac)
        val d = history.snapshot().single()
        assertEquals("MacBook Air", d.name)
        assertEquals(setOf("air:key","web:a"), history.identities(d.id))
        assertEquals(setOf(DeviceMethod.AIRPLAY, DeviceMethod.KEYBOARD), d.active)
        history.forgetIfIdle(d.id)
        assertEquals(d, history.snapshot().single())
        history.disconnect(DeviceMethod.AIRPLAY, "stream")
        assertEquals(setOf(DeviceMethod.KEYBOARD), history.snapshot().single().active)
    }

    @Test fun ambiguousProfilesAndReusedAddressesStaySeparate() {
        history.connect(DeviceMethod.FILES, "a", "web:a", "peer", "Mac", mac)
        history.connect(DeviceMethod.FILES, "b", "web:b", "peer", "Mac", mac)
        history.connect(DeviceMethod.AIRPLAY, "stream", "air:key", "peer", "MacBook", mac)
        assertEquals(3, history.snapshot().size)
        history.disconnect(DeviceMethod.AIRPLAY, "stream")
        history.disconnect(DeviceMethod.FILES, "a")
        history.disconnect(DeviceMethod.FILES, "b")
        history.connect(DeviceMethod.AIRPLAY, "next", "air:other", "peer", "MacBook", mac)
        assertEquals(4, history.snapshot().size)
    }
}
