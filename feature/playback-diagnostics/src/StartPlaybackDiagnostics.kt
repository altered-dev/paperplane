package tv.airplay.diagnostics.presentation

import android.app.Application
import android.content.pm.ApplicationInfo
import tv.airplay.diagnostics.PlaybackTrace

fun startPlaybackDiagnostics(application: Application) {
    PlaybackTrace.start(
        application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        application.packageName,
        application.noBackupFilesDir.resolve("playback-trace"),
    )
    if (!PlaybackTrace.enabled) return
    Thread({
        try {
            @Suppress("DEPRECATION")
            val names = application.packageManager.getInstalledApplications(0).map { it.packageName }.sorted()
            PlaybackTrace.event("TV · пакеты") { "Число пакетов на ТВ по данным PackageManager: ${names.size}" }
            names.chunked(8).forEachIndexed { index, page ->
                PlaybackTrace.event("TV · пакеты ${(index + 1).toString().padStart(3, '0')}") { page.joinToString() }
            }
        } catch (error: SecurityException) {
            PlaybackTrace.event("TV · пакеты") { "PackageManager: ${error.javaClass.simpleName}" }
        }
    }, "Paperplane-package-inventory").start()
}
