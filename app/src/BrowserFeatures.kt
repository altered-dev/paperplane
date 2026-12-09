package tv.airplay.app

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Named
import javax.inject.Singleton
import tv.airplay.browser.BrowserAccess
import tv.airplay.device.DevicePlatform
import tv.airplay.devices.data.ForgetDevice
import tv.airplay.devices.data.SavedBrowserAccess
import tv.airplay.devices.data.SavedDeviceRepository
import tv.airplay.domain.ReceiverServer
import tv.airplay.keyboard.android.KeyboardRuntime
import tv.airplay.receiver.ReceiverComponent
import tv.airplay.receiver.session.ReceiverRepository
import ru.ghghgrnt.paperplane.R
import tv.airplay.setup.presentation.HomeRoute
import tv.airplay.setup.presentation.HomeTabs
import tv.airplay.transfer.android.FileTransferRuntime
import tv.airplay.transfer.ui.rememberFilesPanel

@Module
@InstallIn(SingletonComponent::class)
object BrowserFeatures {
    @Provides
    @Named("deviceSettingsIcon")
    fun deviceSettingsIcon(): Int = R.drawable.pp_device_settings

    @Provides
    fun browsers(): BrowserAccess<DevicePlatform> = SavedBrowserAccess

    @Provides
    @Singleton
    fun files(@ApplicationContext context: Context, devices: SavedDeviceRepository,
              browsers: BrowserAccess<DevicePlatform>, receiver: ReceiverComponent): FileTransferRuntime =
        FileTransferRuntime(context, devices, browsers) { receiver.settings.name }

    @Provides
    @Singleton
    fun keyboard(@ApplicationContext context: Context, devices: SavedDeviceRepository,
                 browsers: BrowserAccess<DevicePlatform>, receiver: ReceiverComponent): KeyboardRuntime =
        KeyboardRuntime(context, { keyboardIsSelected(context) }, devices, browsers) { receiver.settings.name }

    @Provides
    @IntoSet
    fun filesServer(files: FileTransferRuntime): ReceiverServer = files

    @Provides
    @IntoSet
    fun keyboardServer(keyboard: KeyboardRuntime): ReceiverServer = keyboard

    @Provides
    fun forgetDevice(devices: SavedDeviceRepository, sessions: ReceiverRepository,
                     files: FileTransferRuntime, keyboard: KeyboardRuntime): ForgetDevice =
        ForgetDevice(devices, sessions::forgetDevice, listOf(files::forgetDevice, keyboard::forgetDevice))

    @Provides
    fun home(keyboardRuntime: KeyboardRuntime): ProductHome = ProductHome { settingsButton ->
        HomeRoute(settingsButton = settingsButton) { network, settings, airPlay ->
            val files = rememberFilesPanel(network.name, network.ethernet, settings)
            KeyboardRoute(keyboardRuntime, network, settings) { keyboardPairing, keyboard ->
                HomeTabs(
                    filePairing = files.pairing,
                    hasFiles = files.hasFiles,
                    fileProgress = files.progress,
                    fileStatus = files.progressLabel,
                    keyboardPairing = keyboardPairing,
                    onFilesClick = files.onTabClick,
                    cancelFilePairing = files.cancelPairing,
                    settingsButton = settingsButton,
                    filePairingContent = files.pairingContent,
                    airPlay = airPlay,
                    keyboard = keyboard,
                    files = files.content,
                )
            }
        }
    }
}
