package io.github.jqssun.airplay.bridge

/** JNI looks up these exact method names on the callback object, including the patched sender events. */
interface RaopCallbackHandler : RaopPeerEvents, RaopAudioEvents, RaopVideoEvents

interface RaopPeerEvents {
    fun onLog(message: String)
    fun onConnectionInit()
    fun onConnectionDestroy()
    fun onConnectionReset(reason: Int)
    fun onDisplayPin(pin: String)
    fun onSenderName(name: String)
    fun onSenderModel(model: String)
    fun onSenderAddress(address: String)
    fun onVerifiedDevice(message: String)
    fun onDevicePaired(key: String)
    fun canResumeDevice(key: String): Boolean
    fun onDacpPeer(address: String, id: String, token: String)
    fun onDacpId(dacpId: String, activeRemote: String)
}

interface RaopAudioEvents {
    /** Kotlin engine observations. Native JNI only calls onAudioFormat and the media callbacks below. */
    fun audioSetupReceived(codec: Int, samples: Int, screen: Boolean): Long = 0L
    fun audioSetupResult(observation: Long, outcome: String) = Unit
    fun audioBufferSample(screen: Boolean, summary: String) = Unit
    fun onAudioSourceApp(bundleId: String)
    fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean)
    fun onAudioTeardown()
    fun onClientVolume(db: Float)
    fun onClientVolumeQuery(): Float
    fun onMetadata(data: ByteArray)
    fun onCoverArt(data: ByteArray)
    fun onProgress(start: Long, curr: Long, end: Long)
}

interface RaopVideoEvents {
    fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean)
    fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float)
    fun onMirrorRunning(running: Boolean)
    fun onVideoSourceApp(bundleId: String)
    fun onVideoPlay(location: String, startPositionSeconds: Float)
    fun onVideoScrub(positionSeconds: Float)
    fun onVideoRate(rate: Float)
    fun onVideoStop()
    fun onVideoSessionPoll()
}
