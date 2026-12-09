package tv.airplay.devices.data

import tv.airplay.device.DevicePlatform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BrowserDeviceTest {
    @Test fun recognizesDesktopIPadAndKeepsTheSameIdAcrossConnections() {
        val first = BrowserDevice.identify(null, "Macintosh", "", true)
        val repeat = BrowserDevice.identify(first.cookie, "Macintosh", "", false)
        assertEquals(first.id, repeat.id)
        assertEquals("iPad", first.name)
        assertEquals(DevicePlatform.IOS, first.platform)
        assertEquals(DevicePlatform.MACOS, repeat.platform)
    }

    @Test fun recognizesOtherPlatformsAndBoundsUntrustedInputs() {
        val windows = BrowserDevice.identify("invalid; Domain=unsafe", "Windows NT", "Desk\u202etop\n", false)
        assertNotEquals("invalid; Domain=unsafe", windows.cookie)
        assertTrue("Domain=" !in windows.setCookie)
        assertEquals("Desktop", windows.name)
        assertEquals(DevicePlatform.WINDOWS, windows.platform)
        assertEquals(DevicePlatform.LINUX, BrowserDevice.identify(null, "X11; Linux", "", false).platform)
        assertEquals(DevicePlatform.BROWSER, BrowserDevice.identify(null, "Android Linux", "", false).platform)
        assertEquals(48, BrowserDevice.identify(null, null, "a".repeat(200), false).name.length)
    }
}
