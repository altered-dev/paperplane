package tv.airplay.app

import android.content.Context
import tv.airplay.domain.Settings
import tv.airplay.receiver.ReceiverComponent
import tv.airplay.setup.domain.controller.ReceiverSettings

internal class AndroidReceiverSettings(
    private val context: Context,
    private val controller: ReceiverComponent,
) : ReceiverSettings {
    override fun current(): Settings = controller.settings
    override fun update(settings: Settings) = controller.configure(settings)
    override fun overlayGranted(): Boolean = android.provider.Settings.canDrawOverlays(context)
}

