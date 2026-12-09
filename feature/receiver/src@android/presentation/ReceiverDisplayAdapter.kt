package tv.airplay.receiver.presentation

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import tv.airplay.receiver.ReceiverDisplay

class ReceiverDisplayAdapter(
    private val context: Context,
    private val systemMedia: ReceiverSystemMedia,
    private val screenIntent: () -> Intent,
) : ReceiverDisplay {
    override fun listening() = systemMedia.updateNotification("Приёмник включён")
    override fun backgroundMusic() = systemMedia.updateNotification("Музыка с iPhone")
    override fun failed(message: String) = systemMedia.updateNotification(message)

    override fun present(background: Boolean) {
        systemMedia.updateNotification("Подключение AirPlay")
        if (background && Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(screenIntent().putExtra("session", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }.onFailure { Log.w("AirPlayTV", "Couldn't present session", it) }
        }
    }
}
