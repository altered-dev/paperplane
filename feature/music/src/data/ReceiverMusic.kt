package tv.airplay.music.data

import tv.airplay.receiver.session.*

import tv.airplay.diagnostics.PlaybackTrace

import tv.airplay.domain.media.*

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import tv.airplay.domain.*
import tv.airplay.music.domain.playback.MusicTimeline
import tv.airplay.music.domain.playback.MusicSuspension
import tv.airplay.music.domain.playback.musicRateCommand
import tv.airplay.music.domain.playback.audiblyPlaying
import tv.airplay.receiver.ReceiverBinding

fun musicPlayback(context: Context): MusicPlaybackFactory =
    MusicPlaybackFactory { binding, remote, audio, reprime, reportBuffer, update ->
        ReceiverMusic(context, binding, remote, audio, reprime, reportBuffer, update)
    }

private class ReceiverMusic(
    private val context: Context,
    private val controller: ReceiverBinding,
    private val dacp: SenderPlaybackControl,
    private val audio: PlaybackAudioState,
    private val reprime: () -> Unit,
    private val reportBuffer: () -> Unit,
    private val updateSession: () -> Unit,
) : MusicPlaybackSession {
    private val timeline = MusicTimeline(SystemClock::elapsedRealtime)
    private val suspension = MusicSuspension(SystemClock::elapsedRealtime)
    private var sourceApplication: SenderApplication? = null
    override val senderApp get() = sourceApplication?.displayName
    private var musicIntendsPlayback = false
    private var nextMusicReportAt = 0L
    private var musicStartedAt = 0L
    private var statusKey: Pair<String,String>? = null
    private var nextStatusAt = 0L
    private var statusEpoch = 0L
    private var playIntent = 0L
    private var requestedPlaying: Boolean? = null
    override var musicPlaying = false
        private set
    override val musicWantsPlayback get() = requestedPlaying ?: musicIntendsPlayback

    override fun audioChanged() {
        publishMusicPlaying(audiblyPlaying(musicIntendsPlayback, audio.running, audio.interrupted))
    }

    override fun reset() {
        PlaybackTrace.event("music.lifecycle") { "reset item=${controller.itemId} previous playing=$musicPlaying suspended=${suspension.suspended} statusKey=$statusKey" }
        timeline.reset()
        clearMusicLifecycle()
        musicIntendsPlayback = false
        musicPlaying = false
    }

    override fun clearSender() {
        PlaybackTrace.changed("music.source") { "cleared previous=${sourceApplication?.bundleId}" }
        sourceApplication = null
    }

    override fun sourceChanged(application: SenderApplication?) {
        if (sourceApplication == application) return
        sourceApplication = application
        PlaybackTrace.changed("music.source") { "bundle=${application?.bundleId} name='${application?.displayName}' activeMode=${(controller.state as? ReceiverState.Active)?.mode}" }
        if ((controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC) return
        controller.nextItem()
        timeline.resetCapabilities()
        dacp.cancelSeek()
        dacp.resetItemCapabilities()
        requestedPlaying = null
        updateSession()
    }

    override fun trackChanged(track: Track) {
        if (timeline.identify(track.title, track.artist, preserveApplicationEvidence = sourceApplication != null)) {
            controller.nextItem()
            dacp.cancelSeek()
            dacp.resetItemCapabilities()
            requestedPlaying = null
        }
        PlaybackTrace.changed("music.track") { "item=${controller.itemId} title='${track.title}' artist='${track.artist}' coverBytes=${track.artwork?.size} bundle=${sourceApplication?.bundleId}" }
    }

    override fun remoteChanged(available: Boolean) {
        timeline.resetCapabilities(preserveApplicationEvidence = sourceApplication != null)
        statusKey = null
        controller.musicControls(available)
        PlaybackTrace.event("music.remote") { "available=$available keepAppEvidence=${sourceApplication != null} item=${controller.itemId}" }
    }

    override fun streamStarting(newItem: Boolean): Boolean {
        val resumed = suspension.suspended
        suspension.streamStarted()
        nextMusicReportAt = SystemClock.elapsedRealtime() + 1_000
        musicIntendsPlayback = true
        publishMusicPlaying(false)
        if (newItem) {
            controller.nextItem()
            musicStartedAt = SystemClock.elapsedRealtime()
        }
        PlaybackTrace.event("music.lifecycle") { "stream starting item=${controller.itemId} new=$newItem resumed=$resumed bundle=${sourceApplication?.bundleId}" }
        return resumed
    }

    override fun flushed() {
        if ((controller.state as? ReceiverState.Active)?.mode == Mode.MUSIC && musicPlaying && !suspension.suspended) reprime()
    }

    override fun tick(verified: Boolean, connections: Int): Boolean {
        if (suspension.shouldEnd(verified, connections)) return false
        dacp.refreshDiscovery()
        checkMusicStatus()
        sendMusicSeek()
        val now = SystemClock.elapsedRealtime()
        if (!suspension.suspended && now >= nextMusicReportAt) {
            nextMusicReportAt = now + 5_000
            reportBuffer()
        }
        return true
    }

    override fun step(steps: Int, feedback: (MusicSeekResult) -> Unit) {
        timeline.step(steps, feedback)
        sendMusicSeek()
    }

    override fun progress(start: Long, curr: Long, end: Long) {
        if ((controller.state as? ReceiverState.Active)?.mode==Mode.MUSIC && timeline.progress(start,curr,end)) {
            if (!musicPlaying && audio.running && !audio.interrupted && requestedPlaying == null && timeline.senderAdvancing) {
                suspension.streamStarted()
                setMusicPlaying(true)
            }
            val pos=timeline.snapshot(dacp.available)
            Log.d("AirPlayDACP","Sender progress: ${pos.position}/${pos.duration}ms")
            sendMusicSeek()
            updateSession()
        }
    }

    override fun musicCommand(command: MusicCommand, completed: (Boolean) -> Unit) {
        if ((controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC) {
            PlaybackTrace.event("music.command") { "$command rejected=mode" }
            return completed(false)
        }
        val session = controller.sessionId
        val item = controller.itemId
        val desired = when(command) {
            MusicCommand.PLAY -> true
            MusicCommand.PAUSE -> false
            MusicCommand.TOGGLE -> !(requestedPlaying ?: musicIntendsPlayback)
            else -> null
        }
        if (desired != null && desired == (requestedPlaying ?: musicIntendsPlayback)) {
            PlaybackTrace.event("music.command") { "$command already requested playing=$desired; no DACP request" }
            return completed(true)
        }
        val remote = if (desired == null) command else musicRateCommand(desired, dacp::supports)
        if (remote == null) {
            PlaybackTrace.event("music.command") { "$command rejected=unsupported rate desired=$desired" }
            return completed(false)
        }
        val intent = if(desired != null) {
            requestedPlaying = desired
            ++playIntent
        } else playIntent
        PlaybackTrace.event("music.command") { "requested=$command selected=$remote session=$session item=$item desired=$desired" }
        dacp.submit(remote) { accepted ->
            PlaybackTrace.event("music.command.result") {
                "$remote accepted=$accepted scope=$session/$item current=${controller.sessionId}/${controller.itemId} intentCurrent=${intent == playIntent}"
            }
            if (session != controller.sessionId || item != controller.itemId ||
                (controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC) return@submit completed(false)
            if (desired != null && intent != playIntent) return@submit completed(false)
            if (desired != null) requestedPlaying = null
            completed(accepted)
            updateSession()
            if (!accepted) {
                Toast.makeText(context, "Не удалось выполнить команду. Попробуйте на iPhone.", Toast.LENGTH_SHORT).show()
                return@submit
            }
            if (command == MusicCommand.NEXT || command == MusicCommand.PREVIOUS) {
                timeline.trackCommandAccepted(command == MusicCommand.NEXT)
                if (musicPlaying) reprime()
                checkMusicStatus(force = true)
            }
            if (desired != null) {
                ++statusEpoch
                nextStatusAt = SystemClock.elapsedRealtime() + 1_800
                if (!desired) suspension.reported(SenderPlayback.PAUSED)
                if (!desired || !suspension.suspended) setMusicPlaying(desired)
            }
        }
    }

    private fun setMusicPlaying(requested: Boolean) {
        musicIntendsPlayback = requested
        publishMusicPlaying(audiblyPlaying(requested, audio.running, audio.interrupted))
    }

    private fun publishMusicPlaying(playing: Boolean) {
        if (musicPlaying == playing) return
        musicPlaying = playing
        timeline.playback(playing)
        updateSession()
    }

    private fun clearMusicLifecycle() {
        suspension.streamStarted()
        ++statusEpoch
        ++playIntent
        requestedPlaying = null
        statusKey = null
        nextStatusAt = 0L
    }

    override fun musicStreamStopped() {
        if ((controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC || suspension.suspended) return
        suspension.streamStopped()
        setMusicPlaying(false)
        Log.i("AirPlayTV","Music transport suspended")
        checkMusicStatus(force=true)
    }

    override fun musicPosition() = timeline.snapshot(dacp.available)

    override fun snapshot(base: SessionSnapshot, track: Track): SessionSnapshot {
        val time = musicPosition()
        PlaybackTrace.changed("music.runtime") {
            "item=${base.item} title='${track.title}' artist='${track.artist}' artBytes=${track.artwork?.size} bundle=${sourceApplication?.bundleId} " +
                "running=${audio.running} interrupted=${audio.interrupted} suspended=${suspension.suspended} wants=$musicIntendsPlayback " +
                "requested=$requestedPlaying playing=$musicPlaying dacp=${dacp.available}"
        }
        return base.copy(
            title = track.title,
            artist = track.artist,
            playing = musicPlaying,
            loading = musicStarting(track),
            musicFailure = audio.failure,
            timeline = Timeline(
                time.position.takeIf { time.positionKnown },
                time.duration.takeIf { it > 0 },
                time.seekable && !time.relative,
                accumulatesForward = time.accumulatesSteps,
            ),
        )
    }

    private fun musicStarting(track: Track): Boolean {
        val elapsed = SystemClock.elapsedRealtime() - musicStartedAt
        return audio.failure == null && (!audio.running && !audio.interrupted && !suspension.suspended ||
            elapsed < 250 || elapsed < 900 && track == Track())
    }

    override fun checkMusicStatus(force: Boolean) {
        val active=controller.state as? ReceiverState.Active ?: return
        if(active.mode!=Mode.MUSIC || !dacp.available) {
            PlaybackTrace.changed("music.status.gate") { "skipped mode=${active.mode} dacp=${dacp.available}" }
            return
        }
        val key=active.track.title to active.track.artist
        val now = SystemClock.elapsedRealtime()
        if(!force && statusKey==key && now < nextStatusAt) return
        statusKey=key
        nextStatusAt=now+5_000
        val epoch=++statusEpoch
        PlaybackTrace.changed("music.status.gate") { "read mode=MUSIC force=$force track=$key" }
        dacp.readStatus { status ->
            val current=controller.state as? ReceiverState.Active
            if (epoch!=statusEpoch || statusKey!=key || current?.mode!=Mode.MUSIC) {
                PlaybackTrace.event("music.status.result") { "ignored epochCurrent=${epoch==statusEpoch} keyCurrent=${statusKey==key} mode=${current?.mode}" }
                return@readStatus
            }
            if(status==null) {
                PlaybackTrace.changed("music.status.result") { "empty; retry after 15s" }
                nextStatusAt=SystemClock.elapsedRealtime()+15_000
                return@readStatus
            }
            if (current.track.title.isNotBlank() && status.title.isNotBlank() && current.track.title!=status.title) {
                PlaybackTrace.changed("music.status.result") { "ignored mismatched title actual='${current.track.title}' reported='${status.title}' artist='${status.artist}'" }
                if (suspension.suspended && status.playback != SenderPlayback.PAUSED) status.playback?.let(suspension::reported)
                return@readStatus
            }
            PlaybackTrace.changed("music.status.result") {
                "accepted title='${status.title}' artist='${status.artist}' playback=${status.playback} durationMs=${status.duration} confirmBlankTitle=${current.track.title.isBlank()}"
            }
            if (current.track.title.isBlank()) controller.metadata?.confirmSong(status.title, status.artist)
            if (timeline.status(status.title,status.artist,status.duration,status.remaining)) updateSession()
            status.playback?.let { state ->
                suspension.reported(state)
                if (!suspension.suspended && requestedPlaying == null) setMusicPlaying(state==SenderPlayback.PLAYING)
            }
        }
    }

    override fun seekMusic(ms: Int, feedback: (MusicSeekResult) -> Unit) {
        if ((controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC || !musicPosition().seekable) {
            feedback(MusicSeekResult.Failed)
            return
        }
        timeline.request(ms, feedback)
        sendMusicSeek()
    }

    private fun sendMusicSeek() {
        if(!dacp.available || dacp.scanning || (controller.state as? ReceiverState.Active)?.mode!=Mode.MUSIC) return
        val request=timeline.takeCommand() ?: return
        val session = controller.sessionId
        val item = controller.itemId
        fun completed(accepted: Boolean, unsupported: Boolean = false) {
            PlaybackTrace.event("music.seek.result") {
                "request=${request.id} accepted=$accepted unsupported=$unsupported scope=$session/$item current=${controller.sessionId}/${controller.itemId}"
            }
            if (session != controller.sessionId || item != controller.itemId ||
                (controller.state as? ReceiverState.Active)?.mode != Mode.MUSIC) return
            timeline.response(request.id, accepted, unsupported)
            sendMusicSeek()
            updateSession()
        }
        val target = request.target
        PlaybackTrace.event("music.seek.request") { "id=${request.id} absolute=${request.absolute} targetMs=$target forward=${request.forward} scanMs=${request.scanMillis}" }
        if (request.absolute && target != null) dacp.seekTo(target) { result ->
            completed(result == SenderSeekResult.ACCEPTED, result == SenderSeekResult.UNSUPPORTED)
        }
        else dacp.submit(if (request.forward) MusicCommand.FAST_FORWARD else MusicCommand.REWIND,
            request.scanMillis) { accepted -> completed(accepted) }
    }

}
