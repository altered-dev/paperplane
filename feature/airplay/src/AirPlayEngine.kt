package tv.airplay.protocol

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.SystemClock
import android.util.Log
import io.github.jqssun.airplay.bridge.NativeBridge
import io.github.jqssun.airplay.bridge.RaopCallbackHandler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import tv.airplay.domain.Playback
import tv.airplay.domain.Settings
import tv.airplay.domain.AdvertisedNames
import tv.airplay.domain.MirrorProfile

class AirPlayEngine(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val key = context.filesDir.resolve("airplay.key")
    private val registrations = mutableListOf<NsdManager.RegistrationListener>()
    @Volatile private var handle = 0L
    private var audioSetup: AudioSetup? = null
    private var audioObserver: RaopCallbackHandler? = null
    private var clientGain = 1f
    private var videoWindowActive = true
    private val audioDebug = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN)

    @Synchronized
    fun start(id: ByteArray, settings: Settings, callbacks: RaopCallbackHandler,
              advertised: (AdvertisedNames) -> Unit, result: (String?) -> Unit) {
        stop()
        try {
            val setup = AudioSetup(::configureAudio)
            audioSetup = setup
            audioObserver = callbacks
            val receiver = object : RaopCallbackHandler by callbacks {
                override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) {
                    val received = SystemClock.elapsedRealtime()
                    Log.i("AirPlayTV", "Audio SETUP received elapsedMs=$received screen=$usingScreen codec=$ct samples=$spf")
                    val observation = callbacks.audioSetupReceived(ct, spf, usingScreen)
                    val announcement = setup.announce(AudioProfile.forStream(usingScreen)) {
                        NativeBridge.nativeServerAudioFormat(handle, ct, spf)
                    }
                    callbacks.audioSetupResult(observation, announcement.name)
                    when (announcement) {
                        AudioSetup.Announcement.READY -> callbacks.onAudioFormat(ct, spf, usingScreen)
                        AudioSetup.Announcement.FAILED -> result("Не удалось настроить вывод звука")
                        AudioSetup.Announcement.CLOSED -> Unit
                    }
                }
            }
            handle = NativeBridge.nativeInit(receiver, id, settings.name, key.path, false, settings.pin)
            check(handle != 0L) { "Не удалось запустить AirPlay" }
            NativeBridge.nativeSetDisplaySize(handle, MirrorProfile.WIDTH, MirrorProfile.HEIGHT, MirrorProfile.FPS)
            NativeBridge.nativeSetPlist(handle, "maxFPS", MirrorProfile.FPS)
            NativeBridge.nativeSetH265Enabled(handle, MirrorProfile.HEVC)
            NativeBridge.nativeSetCodecs(handle, true, true)
            NativeBridge.nativeSetHlsEnabled(handle, true)
            NativeBridge.nativeSetFeature(handle, NativeBridge.FT_MIRROR, true)
            NativeBridge.nativeSetFeature(handle, NativeBridge.FT_AUDIO, true)
            val port = NativeBridge.nativeStart(handle, 7000)
            check(port > 0) { "Не удалось открыть порт AirPlay" }
            val pending = java.util.concurrent.atomic.AtomicInteger(2)
            val video = java.util.concurrent.atomic.AtomicReference(settings.name)
            val audio = java.util.concurrent.atomic.AtomicReference(settings.name)
            val registered = {
                if (pending.decrementAndGet() == 0) {
                    advertised(AdvertisedNames(video.get(), audio.get()))
                    result(null)
                }
            }
            register("_airplay._tcp.", settings.name, port, NativeBridge.nativeGetAirplayTxtRecords(handle), result) { name ->
                video.set(name)
                registered()
            }
            register("_raop._tcp.", checkNotNull(NativeBridge.nativeGetRaopServiceName(handle)), port,
                NativeBridge.nativeGetRaopTxtRecords(handle), result) { name ->
                audio.set(name.substringAfter('@').ifBlank { settings.name })
                registered()
            }
        } catch (error: Exception) {
            stop()
            Log.e("AirPlayTV", "Receiver startup failed", error)
            result(error.message ?: "Ошибка запуска AirPlay")
        } catch (error: LinkageError) {
            stop()
            Log.e("AirPlayTV", "Could not load native receiver", error)
            result("Не удалось загрузить ядро AirPlay")
        }
    }

    private fun register(
        type: String,
        name: String,
        port: Int,
        txt: Map<String, String>?,
        result: (String?) -> Unit,
        registered: (String) -> Unit
    ) {
        val service = NsdServiceInfo().apply {
            serviceType = type
            serviceName = name
            setPort(port)
            checkNotNull(txt).forEach { (key, value) -> setAttribute(key, value) }
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i("AirPlayTV", "Registered $type on $port")
                registered(info.serviceName?.takeIf { it.isNotBlank() } ?: name)
            }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) {
                result("Ошибка обнаружения AirPlay ($code)")
            }
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {
                Log.w("AirPlayTV", "NSD unregistration failed ($code)")
            }
        }
        nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        registrations.add(listener)
    }

    @Synchronized
    fun stop() {
        registrations.forEach { runCatching { nsd.unregisterService(it) } }
        registrations.clear()
        audioSetup?.close()
        audioSetup = null
        audioObserver = null
        if (handle == 0L) return
        NativeBridge.nativeStop(handle)
        NativeBridge.nativeDestroy(handle)
        handle = 0
    }

    @Synchronized
    fun audio(format: Int, samples: Int, usingScreen: Boolean): Boolean {
        if (handle == 0L) return false
        val profile = AudioProfile.forStream(usingScreen)
        if (audioSetup?.prepareOutput(profile) != true) {
            Log.w("AirPlayTV", "Could not configure ${profile.name.lowercase()} audio")
            return false
        }
        NativeBridge.nativeServerAudioFormat(handle, format, samples)
        applyAudioGain()
        return NativeBridge.nativeServerAudioStart(handle).also {
            if (!it) Log.w("AirPlayTV", "Could not start audio output")
        }
    }

    private fun configureAudio(profile: AudioProfile): Boolean {
        val configured = NativeBridge.nativeServerAudioConfigure(
            handle, profile.cushionMs, 95, profile.outputFrames,
            forceSwAlac = true, forceSwAac = profile == AudioProfile.SCREEN,
            realtimePriority = false, lowLatency = profile.lowLatency, benchmarkLog = false,
        )
        if (configured) {
            Log.i("AirPlayTV", "Audio profile ${profile.name.lowercase()}: cushion=${profile.cushionMs}ms")
        }
        return configured
    }

    @Synchronized
    fun reportMusicBuffer() {
        if (audioSetup?.profile == AudioProfile.MUSIC) reportBuffer("Music buffer")
    }

    @Synchronized
    fun reportMirrorBuffer(startedAt: Long) {
        if (audioSetup?.profile == AudioProfile.SCREEN) {
            reportBuffer("Screen buffer sinceStartMs=${SystemClock.elapsedRealtime() - startedAt}")
        }
    }

    private fun reportBuffer(label: String) {
        if (handle == 0L || !NativeBridge.nativeServerAudioDebug(handle, audioDebug)) return
        // Offsets and field widths follow the pinned upstream AudioDebugData.
        val backlogMs = audioDebug.getShort(0).toUShort()
        val cushionMs = audioDebug.getShort(2).toUShort()
        val trims = audioDebug.getInt(4).toUInt()
        val drops = audioDebug.getInt(8).toUInt()
        val gaps = audioDebug.getInt(12).toUInt()
        val underruns = audioDebug.getInt(16).toUInt()
        val xruns = audioDebug.getInt(30)
        val decodeErrors = audioDebug.getInt(34)
        val packets = if (audioSetup?.profile == AudioProfile.SCREEN) {
            val count = audioDebug.getInt(38).toUInt()
            val missing = audioDebug.getInt(42).toUInt()
            val resets = audioDebug.getInt(46).toUInt()
            val encodedMs = audioDebug.getInt(50)
            val decodedMs = audioDebug.getInt(54)
            val outputMs = audioDebug.getInt(58)
            " packets=$count missingAfterReorder=$missing seqResets=$resets" +
                " firstPacketMs=$encodedMs firstSignalDecodedMs=$decodedMs firstSignalOutputMs=$outputMs"
        } else ""
        val summary = "$label: ${backlogMs}ms/${cushionMs}ms " +
            "trims=$trims drops=$drops gaps=$gaps underruns=$underruns xruns=$xruns decodeErrors=$decodeErrors$packets"
        Log.d("AirPlayTV", summary)
        audioObserver?.audioBufferSample(audioSetup?.profile == AudioProfile.SCREEN, summary)
    }

    @Synchronized
    fun standbyAudio(): Boolean {
        val retained = handle != 0L && audioSetup?.profile == AudioProfile.SCREEN &&
            NativeBridge.nativeServerAudioStandby(handle)
        Log.i("AirPlayTV", "Screen output standby retained=$retained")
        return retained
    }

    @Synchronized
    fun stopAudio() {
        if (handle != 0L) NativeBridge.nativeServerAudioStop(handle)
    }

    @Synchronized
    fun reprimeMusic() {
        if (handle == 0L || audioSetup?.profile != AudioProfile.MUSIC) return
        NativeBridge.nativeServerAudioStop(handle)
        if (!NativeBridge.nativeServerAudioStart(handle)) Log.w("AirPlayTV", "Could not restart music output after FLUSH")
    }

    @Synchronized
    fun gain(value: Float) {
        clientGain = value
        applyAudioGain()
    }

    @Synchronized
    fun setVideoWindowActive(active: Boolean) {
        videoWindowActive = active
        applyAudioGain()
    }

    private fun applyAudioGain() {
        if (handle == 0L) return
        val gain = if (!videoWindowActive && audioSetup?.profile == AudioProfile.SCREEN) 0f else clientGain
        NativeBridge.nativeServerAudioSetClientGain(handle, gain)
    }

    @Synchronized
    fun playback(value: Playback) {
        if (handle != 0L) NativeBridge.nativeUpdatePlaybackInfo(
            handle, value.position / 1000f, value.duration / 1000f,
            if (value.playing) 1f else 0f, value.ready
        )
    }

}
