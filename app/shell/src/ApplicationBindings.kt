package tv.airplay.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import tv.airplay.devices.data.SavedDeviceRepository
import tv.airplay.diagnostics.PlaybackTrace
import tv.airplay.domain.ReceiverStart
import tv.airplay.receiver.data.AndroidSettings
import tv.airplay.airplay.data.AirPlayDeviceId
import tv.airplay.receiver.ReceiverComponent
import tv.airplay.receiver.session.ReceiverRepository
import tv.airplay.receiver.session.ReceptionFactory
import tv.airplay.receiver.session.ReceptionOutputs
import tv.airplay.airplay.data.AirPlayWorker
import tv.airplay.protocol.AirPlayEngine
import tv.airplay.video.data.output.MirrorOutput
import tv.airplay.video.data.output.VideoOutput
import tv.airplay.receiver.service.observeDeviceName
import tv.airplay.receiver.presentation.ReceiverDisplayAdapter
import tv.airplay.receiver.presentation.ReceiverSystemMedia
import tv.airplay.airplay.session.AirPlaySession
import tv.airplay.airplay.session.AirPlayListener
import tv.airplay.music.data.musicPlayback
import tv.airplay.video.data.session.videoPlayback
import tv.airplay.video.data.output.VideoSurfaceAttachments
import tv.airplay.music.data.MusicPlaybackDiagnostics
import tv.airplay.music.data.playbackArtwork
import tv.airplay.music.domain.controller.MusicController
import tv.airplay.music.platform.ArtworkSource
import tv.airplay.music.platform.MusicDiagnostics
import tv.airplay.setup.domain.controller.ReceiverSettings
import tv.airplay.setup.domain.controller.SetupController
import tv.airplay.video.domain.controller.VideoController
import tv.airplay.receiver.ReceiverSessionControl
import tv.airplay.receiver.ReceiverTransport
import tv.airplay.setup.data.HomeReceiverStatus
import tv.airplay.music.data.MusicSessionController
import tv.airplay.video.data.VideoSessionController
import tv.airplay.network.AndroidNetworkStatus
import tv.airplay.network.NetworkStatus
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ApplicationBindings {
    @Provides
    @Singleton
    fun network(@ApplicationContext context: Context): NetworkStatus = AndroidNetworkStatus(context)

    @Provides
    @Singleton
    fun savedDevices(@ApplicationContext context: Context): SavedDeviceRepository =
        SavedDeviceRepository(context)

    @Provides
    @Singleton
    fun receiverSettings(@ApplicationContext context: Context) = AndroidSettings(context)

    @Provides
    @Singleton
    fun receiver(@ApplicationContext context: Context, settings: AndroidSettings, service: ReceiverStart): ReceiverComponent =
        ReceiverComponent(
            settings, SystemClock::elapsedRealtime, SystemClock::elapsedRealtimeNanos,
            startService = service::requestStart,
            canOpenOverOtherApps = { android.provider.Settings.canDrawOverlays(context) },
            metadataDecision = PlaybackTrace::event,
        ).also { observeDeviceName(context, it) }

    @Provides
    fun receiverStart(@ApplicationContext context: Context): ReceiverStart = ReceiverStart {
        context.startForegroundService(Intent(context, ReceiverService::class.java).setAction(ReceiverService.START))
    }

    @Provides
    fun setupController(sessions: ReceiverRepository): SetupController = HomeReceiverStatus(sessions)

    @Provides
    fun setupSettings(@ApplicationContext context: Context, receiver: ReceiverComponent): ReceiverSettings =
        AndroidReceiverSettings(context, receiver)

    @Provides
    fun music(sessions: ReceiverRepository): MusicController =
        MusicSessionController(sessions, ReceiverSessionControl(sessions), ReceiverTransport(sessions))

    @Provides
    fun video(sessions: ReceiverRepository): VideoController =
        VideoSessionController(sessions, ReceiverSessionControl(sessions), ReceiverTransport(sessions), sessions)

    @Provides
    fun artwork(sessions: ReceiverRepository): ArtworkSource = playbackArtwork(sessions::artworkBytes)

    @Provides
    fun musicDiagnostics(): MusicDiagnostics = MusicPlaybackDiagnostics

    @Provides
    @Singleton
    fun receptionFactory(@ApplicationContext context: Context, controller: ReceiverComponent,
                         deviceId: AirPlayDeviceId,
                         devices: SavedDeviceRepository): ReceptionFactory {
        val worker = AirPlayWorker()
        return ReceptionFactory {
            val engine = AirPlayEngine(context)
            val mirror = MirrorOutput(context)
            val video = VideoOutput(context)
            val main = Handler(Looper.getMainLooper())
            val screen = { Intent(context, MainActivity::class.java) }
            val system = ReceiverSystemMedia(context, main, screen)
            val media = AirPlaySession(context, controller, main, worker, engine,
                video, mirror, devices,
                { valid -> VideoSurfaceAttachments(mirror, video, valid) },
                musicPlayback(context), videoPlayback(context, video), system)
            val listener = AirPlayListener(worker, engine, mirror, deviceId::read, media)
            ReceptionOutputs(listener, media, ReceiverDisplayAdapter(context, system, screen), system)
        }
    }
}
