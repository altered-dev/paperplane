package tv.airplay.devices.data

import tv.airplay.browser.BrowserAccess
import tv.airplay.browser.BrowserPairing
import tv.airplay.browser.BrowserTrust
import tv.airplay.device.DevicePlatform
import tv.airplay.devices.domain.BrowserPinPairing

object SavedBrowserAccess : BrowserAccess<DevicePlatform> {
    override val profileCookieName = BrowserDevice.COOKIE_NAME

    override fun identify(cookie: String?, userAgent: String?, clientLabel: String, desktopIPad: Boolean) =
        BrowserDevice.identify(cookie, userAgent, clientLabel, desktopIPad)

    override fun pairing(now: () -> Long, newPin: () -> String): BrowserPairing =
        BrowserPinPairing(now, newPin)

    override fun trust(cookieName: String, read: (String) -> String?, write: (String, String?) -> Unit): BrowserTrust =
        StoredBrowserTrust(cookieName, read, write = write)
}
