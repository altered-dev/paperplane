package tv.airplay.receiver

import kotlin.test.Test

class AirPlayDeviceNameTest {
    @Test
    fun advertisedDeviceNameFallsBackAndPreservesUtf8Boundaries() {
        check(airPlayDeviceName(" TV-Station ", "YNDX-00077") == "TV-Station")
        check(airPlayDeviceName("  ", "Планшет") == "Планшет")
        check(airPlayDeviceName(null, null) == "Paperplane")
        check(airPlayDeviceName("а".repeat(29) + "🛋", null) == "а".repeat(29))
    }
}
