package tv.airplay.app

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet
import javax.inject.Named
import tv.airplay.devices.data.ForgetDevice
import tv.airplay.devices.data.SavedDeviceRepository
import tv.airplay.domain.ReceiverServer
import ru.ghghgrnt.paperplane.R
import tv.airplay.receiver.session.ReceiverRepository
import tv.airplay.setup.presentation.HomeRoute

@Module
@InstallIn(SingletonComponent::class)
object AirPlayOnlyBindings {
    @Provides
    @Named("deviceSettingsIcon")
    fun deviceSettingsIcon(): Int = R.drawable.pp_device_settings

    @Provides
    @ElementsIntoSet
    fun servers(): Set<ReceiverServer> = emptySet()

    @Provides
    fun forgetDevice(devices: SavedDeviceRepository, sessions: ReceiverRepository): ForgetDevice =
        ForgetDevice(devices, sessions::forgetDevice, emptyList())

    @Provides
    fun home(): ProductHome = ProductHome { settingsButton ->
        HomeRoute(settingsButton = settingsButton) { _, _, airPlay ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                airPlay()
                settingsButton(
                    Modifier.align(Alignment.TopEnd).padding(top = maxHeight * .05f + 4.dp, end = maxWidth * .05f),
                )
            }
        }
    }
}
