package tv.airplay.airplay.session

import kotlin.test.Test

class SenderApplicationTest {
    @Test
    fun senderApplicationUsesAnExplicitBundleIdentifier() {
        check(SenderApplications.identify("com.spotify.client")?.displayName == "Spotify")
        check(SenderApplications.identify("ph.telegra.Telegraph")?.displayName == "Telegram")
        check(SenderApplications.identify("com.apple.WebKit.WebContent") == null)
        check(SenderApplications.identify("AirPlay/980.77.1") == null)
        check(SenderApplications.identify("example.unknown.player")?.let {
            it.bundleId == "example.unknown.player" && it.displayName == null
        } == true)
    }
}
