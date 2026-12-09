package tv.airplay.music.platform

/** Optional local observer for tracing the selected entry, accepted input and rendered music UI. */
interface MusicDiagnostics {
    fun changed(key: String, detail: () -> String)
    fun event(key: String, detail: () -> String)
}
