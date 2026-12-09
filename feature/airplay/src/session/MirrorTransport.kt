package tv.airplay.airplay.session

import tv.airplay.receiver.session.*

import tv.airplay.domain.MusicCommand
import tv.airplay.domain.SEEK_STEP_MS
import tv.airplay.domain.SenderPlayback
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.Feedback
import tv.airplay.domain.media.MediaItem
import tv.airplay.domain.media.MirrorPlayback
import tv.airplay.domain.media.Timeline
import tv.airplay.domain.media.TransportAction
import tv.airplay.domain.media.SenderStatus as PlayStatus
import tv.airplay.domain.media.SenderSeekResult as SeekResponse
import tv.airplay.protocol.DacpTransport
import kotlin.math.abs

/** DACP is optional for a mirrored screen. All observations and replies belong to a verified peer and media item. */
internal class MirrorTransport(
    private val remote: DacpTransport,
    private val currentItem: () -> MediaItem?,
    private val itemChanged: () -> Unit,
    private val now: () -> Long,
    private val changed: () -> Unit,
) {
    private enum class ExactSeek { UNKNOWN, CONFIRMED, REJECTED }
    private var scope: MediaItem? = null
    private var status: PlayStatus? = null
    private var identity: String? = null
    private var observedAt = 0L
    private var exactSeek = ExactSeek.UNKNOWN
    private var nextRead = 0L
    private var readId = 0L
    private var commandId = 0L
    private var awaiting: ((PlayStatus) -> Feedback?)? = null
    private var reply: ((Feedback?) -> Unit)? = null
    private var expires = 0L
    private var unchangedSeekReports = 0

    fun reset() {
        ++readId
        ++commandId
        scope = null
        status = null
        identity = null
        exactSeek = ExactSeek.UNKNOWN
        nextRead = 0
        finish(null)
    }

    private fun finish(feedback: Feedback?) {
        val completed = reply
        reply = null
        awaiting = null
        unchangedSeekReports = 0
        completed?.invoke(feedback)
    }

    private fun sync(item: MediaItem?) {
        if (scope != item) {
            reset()
            scope = item
        }
    }

    private val PlayStatus.position: Int? get() =
        if (duration > 0 && remaining in 0..duration) duration - remaining else null

    fun snapshot(): MirrorPlayback {
        val item = currentItem() ?: return MirrorPlayback()
        val sample = status.takeIf { item == scope && now() - observedAt <= 3_500L }
        val playing = sample?.playback?.let { it == SenderPlayback.PLAYING }
        val toggle = remote.supports(MusicCommand.TOGGLE)
        val play = remote.supports(MusicCommand.PLAY)
        val pause = remote.supports(MusicCommand.PAUSE)
        val timed = sample?.position != null && exactSeek != ExactSeek.REJECTED
        val exact = timed && exactSeek == ExactSeek.CONFIRMED
        return MirrorPlayback(
            playback = sample?.playback,
            timeline = Timeline(sample?.position, sample?.duration?.takeIf { it > 0 }, exact,
                accumulatesForward = timed, accumulatesBackward = timed),
            commands = Commands(
                playPause = toggle || when (playing) { true -> pause; false -> play; null -> false },
                previous = remote.supports(MusicCommand.PREVIOUS),
                next = remote.supports(MusicCommand.NEXT),
                rewind = timed || remote.supports(MusicCommand.REWIND),
                forward = timed || remote.supports(MusicCommand.FAST_FORWARD),
                seek = exact,
                play = play || toggle && playing == false,
                pause = pause || toggle && playing == true,
            ),
            title = sample?.title.orEmpty(),
        )
    }

    fun tick() {
        val item = currentItem()
        sync(item)
        if (item == null) return
        if (reply != null && now() >= expires) {
            ++commandId
            val ineffectiveSeek = unchangedSeekReports >= 2
            if (ineffectiveSeek) exactSeek = ExactSeek.REJECTED
            finish(null)
            if (ineffectiveSeek) changed()
        }
        if (now() >= nextRead) read(item)
    }

    private fun read(item: MediaItem) {
        val reading = ++readId
        // The HTTP reader has a 1.5 s timeout. A slow in-flight read must be allowed to return.
        nextRead = now() + 3_000
        remote.readStatus { sample ->
            if (reading != readId || currentItem() != item) return@readStatus
            nextRead = now() + if (sample == null) 2_500 else if (reply != null) 250 else 1_000
            val key = sample?.itemIdentity ?: sample?.takeIf { it.title.isNotBlank() }?.let { "${it.title}\u0000${it.artist}" }
            if (identity != null && key != null && identity != key) {
                reset()
                itemChanged()
                scope = currentItem()
            }
            if (key != null) identity = key
            status = sample
            observedAt = now()
            if (sample != null) awaiting?.invoke(sample)?.let(::finish)
            changed()
        }
    }

    fun execute(item: MediaItem, command: SessionCommand, completed: (Feedback?) -> Unit) {
        if (currentItem() != item) return completed(null)
        sync(item)
        val state = snapshot()
        val playing = state.playback?.let { it == SenderPlayback.PLAYING }
        when (command) {
            SessionCommand.TogglePlayback, is SessionCommand.SetPlaying -> {
                val desired = (command as? SessionCommand.SetPlaying)?.playing ?: playing?.not()
                if (command is SessionCommand.SetPlaying && desired == playing) return completed(null)
                val direct = when (desired) { true -> MusicCommand.PLAY; false -> MusicCommand.PAUSE; null -> null }
                val rate = when {
                    command == SessionCommand.TogglePlayback && remote.supports(MusicCommand.TOGGLE) -> MusicCommand.TOGGLE
                    direct != null && remote.supports(direct) -> direct
                    remote.supports(MusicCommand.TOGGLE) && (command == SessionCommand.TogglePlayback || playing != null) -> MusicCommand.TOGGLE
                    else -> return completed(null)
                }
                val id = begin(completed)
                fun result(accepted: Boolean) {
                    acknowledged(item, id, accepted) { sample ->
                        when {
                            desired == true && sample.playback == SenderPlayback.PLAYING -> Feedback(TransportAction.PLAY)
                            desired == false && sample.playback == SenderPlayback.PAUSED -> Feedback(TransportAction.PAUSE)
                            else -> null
                        }
                    }
                }
                remote.send(rate, 0) { accepted ->
                    if (!valid(item, id)) return@send
                    if (!accepted && !remote.supports(rate) && rate != MusicCommand.TOGGLE &&
                        playing != null && remote.supports(MusicCommand.TOGGLE)) {
                        remote.send(MusicCommand.TOGGLE, 0, ::result)
                    } else result(accepted)
                }
            }
            is SessionCommand.Skip -> {
                val skip = if (command.next) MusicCommand.NEXT else MusicCommand.PREVIOUS
                if (!remote.supports(skip)) return completed(null)
                val id = begin(completed)
                remote.send(skip, 0) { accepted -> acknowledged(item, id, accepted, null) }
            }
            is SessionCommand.Seek -> {
                val position = state.timeline.positionMs ?: return completed(null)
                val duration = state.timeline.durationMs ?: return completed(null)
                if (!state.commands.seek) return completed(null)
                seek(item, command.positionMs.coerceIn(0, duration), position, completed, 0)
            }
            else -> completed(null)
        }
    }

    fun step(item: MediaItem, steps: Int, completed: (Feedback?) -> Unit) {
        if (steps == 0 || currentItem() != item) return completed(null)
        sync(item)
        val state = snapshot()
        if (!(if (steps > 0) state.commands.forward else state.commands.rewind)) return completed(null)
        val start = state.timeline.positionMs
        val duration = state.timeline.durationMs
        if (start != null && duration != null && exactSeek != ExactSeek.REJECTED) {
            val target = (start + steps.toLong() * SEEK_STEP_MS).coerceIn(0, duration.toLong()).toInt()
            seek(item, target, start, completed, steps)
        } else scan(item, steps, begin(completed))
    }

    private fun seek(item: MediaItem, target: Int, start: Int, completed: (Feedback?) -> Unit, fallbackSteps: Int) {
        if (start == target) return completed(null)
        val id = begin(completed)
        val sampledAt = observedAt
        val wasPlaying = status?.playback == SenderPlayback.PLAYING
        remote.seekTo(target) { result ->
            if (!valid(item, id)) return@seekTo
            when (result) {
                SeekResponse.ACCEPTED -> acknowledged(item, id, true) { sample ->
                    val position = sample.position ?: return@acknowledged null
                    val withoutSeek = start + if (wasPlaying) now() - sampledAt else 0L
                    val nearTarget = abs(position.toLong() - target) <= 1_500
                    val onOriginalTimeline = abs(position - withoutSeek) <= 1_500
                    if (!nearTarget || onOriginalTimeline) {
                        unchangedSeekReports = if (!nearTarget && onOriginalTimeline && now() - sampledAt >= 1_000) {
                            unchangedSeekReports + 1
                        } else 0
                        return@acknowledged null
                    }
                    exactSeek = ExactSeek.CONFIRMED
                    Feedback(seekAction(target > start), position - start)
                }
                SeekResponse.UNSUPPORTED -> {
                    exactSeek = ExactSeek.REJECTED
                    changed()
                    if (fallbackSteps != 0) scan(item, fallbackSteps, id) else finish(null)
                }
                SeekResponse.FAILED -> finish(null)
            }
        }
    }

    private fun scan(item: MediaItem, steps: Int, id: Long) {
        val command = if (steps > 0) MusicCommand.FAST_FORWARD else MusicCommand.REWIND
        if (!remote.supports(command)) return finish(null)
        val millis = abs(steps.toLong()).coerceAtMost(4L) * 750L
        remote.send(command, millis) { accepted -> acknowledged(item, id, accepted, null) }
    }

    private fun begin(completed: (Feedback?) -> Unit): Long {
        finish(null)
        reply = completed
        expires = now() + 7_000
        return ++commandId
    }

    private fun valid(item: MediaItem, id: Long) = id == commandId && item == currentItem()

    private fun acknowledged(item: MediaItem, id: Long, accepted: Boolean, confirm: ((PlayStatus) -> Feedback?)?) {
        if (!valid(item, id)) return
        if (accepted && confirm != null) awaiting = confirm else finish(null)
        read(item)
        changed()
    }
}
