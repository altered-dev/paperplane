package tv.airplay.devices.data

import java.util.UUID
import tv.airplay.browser.BrowserProfile
import tv.airplay.device.DevicePlatform

internal object BrowserDevice {
        const val COOKIE_NAME = "paperplane_device"
        private val cookieFormat = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

        fun identify(cookie: String?, userAgent: String?, clientLabel: String, desktopIPad: Boolean): BrowserProfile<DevicePlatform> {
            val id = cookie?.takeIf(cookieFormat::matches) ?: UUID.randomUUID().toString()
            val agent = userAgent.orEmpty().take(1024)
            val ipad = "iPad" in agent || desktopIPad && "Macintosh" in agent
            val platform = when {
                ipad || "iPhone" in agent || "iPod" in agent -> DevicePlatform.IOS
                "Android" in agent -> DevicePlatform.BROWSER
                "Macintosh" in agent || "Mac OS X" in agent -> DevicePlatform.MACOS
                "Windows" in agent -> DevicePlatform.WINDOWS
                "Linux" in agent -> DevicePlatform.LINUX
                else -> DevicePlatform.BROWSER
            }
            val label = clientLabel.take(128).filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }
                .trim().take(48)
            val name = label.takeIf { it.isNotBlank() && it != "Браузер" } ?: when (platform) {
                DevicePlatform.IOS -> if (ipad) "iPad" else if ("iPod" in agent) "iPod" else "iPhone"
                DevicePlatform.MACOS -> "Mac"
                DevicePlatform.WINDOWS -> "Компьютер с Windows"
                DevicePlatform.LINUX -> "Компьютер с Linux"
                DevicePlatform.BROWSER, DevicePlatform.OTHER -> when {
                    "Android" in agent -> "Устройство Android"
                    "Firefox/" in agent -> "Firefox"
                    "Chrome/" in agent -> "Chrome"
                    else -> "Браузер"
                }
            }
            return BrowserProfile(
                id = "web:$id",
                cookie = id,
                setCookie = "$COOKIE_NAME=$id; Path=/; Max-Age=31536000; HttpOnly; SameSite=Strict",
                name = name,
                platform = platform,
            )
        }
}
