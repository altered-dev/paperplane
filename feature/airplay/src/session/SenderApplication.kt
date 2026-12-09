package tv.airplay.airplay.session

import tv.airplay.domain.media.SenderApplication

internal object SenderApplications {
        private val bundlePattern = Regex("[A-Za-z0-9][A-Za-z0-9_-]*(?:\\.[A-Za-z0-9][A-Za-z0-9_-]*)+")

        fun identify(rawBundleId: String): SenderApplication? {
            if (rawBundleId.length > 80 || !bundlePattern.matches(rawBundleId)) return null
            val id = rawBundleId.lowercase()
            if (id == "com.apple.webkit" || id.startsWith("com.apple.webkit.") ||
                id == "com.apple.airplay" || id.startsWith("com.apple.airplay.")) return null

            val displayName = when (id) {
                "com.spotify.client" -> "Spotify"
                "org.videolan.vlc-ios" -> "VLC"
                "ph.telegra.telegraph" -> "Telegram"
                "com.google.ios.youtube" -> "YouTube"
                "com.apple.music" -> "Apple Music"
                "com.apple.podcasts" -> "Apple Podcasts"
                "com.apple.mobilesafari" -> "Safari"
                else -> null
            }
            return SenderApplication(id, displayName)
        }
}
