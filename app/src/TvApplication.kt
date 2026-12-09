package tv.airplay.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import tv.airplay.diagnostics.presentation.startPlaybackDiagnostics

@HiltAndroidApp(Application::class)
class TvApplication : Hilt_TvApplication() {
    override fun onCreate() {
        super.onCreate()
        syncKeyboardImeComponent(this)
        startPlaybackDiagnostics(this)
    }
}
