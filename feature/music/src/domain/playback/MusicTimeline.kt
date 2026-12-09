package tv.airplay.music.domain.playback

import kotlin.math.abs
import tv.airplay.domain.SEEK_STEP_MS
import tv.airplay.domain.media.MusicPosition
import tv.airplay.domain.media.MusicSeekResult

/** Seek confirmation requires a user command and a matching sender position report. A known
 * application can carry confirmed transport behavior across items on the same session. */
class MusicTimeline(private val now: () -> Long) {
    private enum class Method { UNKNOWN, RELATIVE, ABSOLUTE, NONE }
    data class Command(val id: Long, val target: Int?, val forward: Boolean, val absolute: Boolean, val scanMillis: Long)
    private sealed interface Intent {
        data class Step(val count: Int) : Intent
        data class Position(val milliseconds: Int) : Intent
    }
    private data class Request(val intent: Intent, val feedback: (MusicSeekResult) -> Unit)
    private data class TrackStepProbe(val forward: Boolean, val position: Int, val at: Long, val playing: Boolean)
    private class Attempt(val command: Command, val from: Int, val at: Long, val playing: Boolean,
                          val alternate: Boolean, val feedback: (MusicSeekResult) -> Unit) {
        var sent = false
        var accepted = false
        var observed = false
        var observedDelta: Int? = null
    }

    private var method = Method.UNKNOWN
    private var absoluteUnavailable = false
    private var absoluteIgnored = false
    private var relativeUnavailable = false
    private var trackStepProbe: TrackStepProbe? = null
    private var trackStepForward = false
    private var trackStepBackward = false
    private var pending: Attempt? = null
    private val queued = ArrayDeque<Request>()
    private var serial = 0L
    private var track: Pair<String, String>? = null
    private var startCounter: Long? = null
    private var lastStartChange = Long.MIN_VALUE
    private var sampledAt = 0L
    private var base = 0
    private var duration = 0
    private var positionKnown = false
    private var moving = false
    private var senderPosition = 0
    private var senderSampleAt: Long? = null
    var senderAdvancing = false
        private set

    fun resetCapabilities(preserveApplicationEvidence: Boolean = false) {
        if (!preserveApplicationEvidence) {
            absoluteUnavailable = false
            relativeUnavailable = false
        }
        resetItemSeek(preserveApplicationEvidence)
    }

    private fun resetItemSeek(preserveApplicationEvidence: Boolean) {
        if (!preserveApplicationEvidence || method == Method.NONE) method = Method.UNKNOWN
        absoluteIgnored = false
        trackStepProbe = null
        trackStepForward = false
        trackStepBackward = false
        pending = null
        queued.clear()
    }

    fun reset() {
        resetCapabilities()
        track = null
        startCounter = null
        lastStartChange = Long.MIN_VALUE
        duration = 0
        base = 0
        positionKnown = false
        moving = false
        senderSampleAt = null
        senderAdvancing = false
    }

    fun identify(title: String, artist: String, preserveApplicationEvidence: Boolean = false): Boolean {
        if (title.isBlank()) return false
        val previous = track
        val changed = previous != null && (previous.first != title ||
            previous.second.isNotBlank() && artist.isNotBlank() && previous.second != artist)
        if (changed) {
            resetItemSeek(preserveApplicationEvidence)
            // New RAOP progress may have arrived just before the metadata naming this item.
            if (lastStartChange < now() - 1500) {
                duration = 0
                base = 0
                positionKnown = false
            }
        }
        track = title to artist
        return changed
    }

    fun playback(playing: Boolean) {
        if (moving == playing) return
        base = position()
        sampledAt = now()
        moving = playing
        senderSampleAt = null
        senderAdvancing = false
    }

    /** A read-only playstatusupdate can fill a missing RAOP report, never establish seek support. */
    fun status(title: String, artist: String, length: Int, remaining: Int): Boolean {
        val current = track ?: return false
        if (title != current.first || artist.isNotEmpty() && current.second.isNotEmpty() &&
            artist != current.second || length <= 0) return false
        val learnedDuration = duration == 0
        if (learnedDuration) duration = length
        val learnedPosition = !positionKnown && remaining in 0..length
        if (learnedPosition) {
            base = length - remaining
            sampledAt = now()
            positionKnown = true
        }
        return learnedDuration || learnedPosition
    }

    fun progress(start: Long, current: Long, end: Long): Boolean {
        val total = (end - start) and 0xffffffffL
        val elapsed = (current - start) and 0xffffffffL
        if (total == 0L || elapsed > total || end == 0L && start < 0xf0000000L) return false
        val sameItem = startCounter == start
        val clockPosition = position()
        val reported = (elapsed * 1000 / 44100).toInt()
        val arrival = now()
        val reportedDuration = (total * 1000 / 44100).toInt()
        observeTrackStep(sameItem, reported, reportedDuration, arrival)
        val sampleInterval = senderSampleAt?.let { arrival - it }
        senderAdvancing = sameItem && pending == null && sampleInterval != null &&
            reported - senderPosition in 40..sampleInterval.coerceIn(0L, 10_000).toInt() + 1_200
        senderPosition = reported
        senderSampleAt = arrival
        if (!sameItem) lastStartChange = now()
        startCounter = start
        duration = reportedDuration
        base = if (sameItem && moving && pending == null && reported < clockPosition &&
            clockPosition - reported <= 1_100) clockPosition.coerceAtMost(duration) else reported
        positionKnown = true
        sampledAt = now()
        pending?.takeIf { it.sent }?.let { attempt ->
            val target = attempt.command.target ?: return@let
            val advance = if (attempt.playing) (sampledAt - attempt.at).coerceAtLeast(0) else 0L
            val normal = (attempt.from + advance).coerceAtMost(duration.toLong())
            val intended = (target + advance).coerceAtMost(duration.toLong())
            val delta = reported - normal
            attempt.observed = true
            if ((if (attempt.command.forward) delta >= 650 else delta <= -650) &&
                (!attempt.command.absolute || abs(reported - intended) <= 1800)) {
                attempt.observedDelta = delta.toInt()
            }
            confirm(attempt)
        }
        return duration > 0
    }

    private fun position() = (base + if (moving) (now() - sampledAt).coerceAtLeast(0) else 0L)
        .coerceIn(0, duration.toLong()).toInt()

    fun snapshot(remote: Boolean): MusicPosition {
        expire()
        val interactive = remote && positionKnown && duration > 0 && method != Method.NONE && !seekUnavailable
        return MusicPosition(position(), duration, interactive, interactive && method != Method.ABSOLUTE,
            interactive && (method == Method.ABSOLUTE || method == Method.RELATIVE), positionKnown,
            accumulatesSteps = interactive && method == Method.ABSOLUTE,
            trackStepForward = remote && trackStepForward, trackStepBackward = remote && trackStepBackward)
    }

    fun trackCommandAccepted(forward: Boolean) {
        if (positionKnown && startCounter != null && pending == null) {
            trackStepProbe = TrackStepProbe(forward, position(), now(), moving)
        }
    }

    private fun observeTrackStep(sameItem: Boolean, reported: Int, reportedDuration: Int, arrival: Long) {
        val probe = trackStepProbe ?: return
        if (!sameItem || abs(reportedDuration - duration) > 500 || arrival - probe.at > 2_000) {
            trackStepProbe = null
            return
        }
        val expected = probe.position + if (probe.playing) arrival - probe.at else 0L
        val delta = reported - expected
        // Some players use previous to restart the current item. That is distinct from step seek.
        if (reported < 1_500 || reported > reportedDuration - 1_500) {
            if (abs(delta) >= 4_000) trackStepProbe = null
            return
        }
        if (probe.forward && delta in 4_000L..60_000L) trackStepForward = true
        else if (!probe.forward && delta in -60_000L..-4_000L) trackStepBackward = true
        else return
        trackStepProbe = null
    }

    fun request(target: Int, feedback: (MusicSeekResult) -> Unit = {}) {
        enqueue(Intent.Position(target), feedback)
    }

    fun step(count: Int, feedback: (MusicSeekResult) -> Unit = {}) {
        if (count == 0) feedback(MusicSeekResult.Failed) else enqueue(Intent.Step(count), feedback)
    }

    private fun enqueue(intent: Intent, feedback: (MusicSeekResult) -> Unit) {
        trackStepProbe = null
        if (method == Method.NONE || seekUnavailable || queued.size >= 32) {
            feedback(MusicSeekResult.Failed)
            return
        }
        queued.addLast(Request(intent, feedback))
    }

    private fun prepareNext() {
        while (pending == null && queued.isNotEmpty()) {
            val (intent, feedback) = queued.removeFirst()
            if (!positionKnown || duration <= 0) {
                if (intent is Intent.Step) prepare(null, intent.count > 0, false, false, SCAN_STEP_MS, feedback)
                else feedback(MusicSeekResult.Failed)
                continue
            }
            val from = position()
            val requested = when (intent) {
                is Intent.Position -> intent.milliseconds.coerceIn(0, duration)
                is Intent.Step -> stepTarget(from, intent.count)
            }
            if (abs(requested - from) < 650) {
                feedback(MusicSeekResult.Failed)
                continue
            }
            val forward = requested > from
            val absolute = canUseAbsoluteSeek && (method == Method.ABSOLUTE ||
                intent is Intent.Step && abs(intent.count.toLong()) > 1)
            val relative = stepTarget(from, if (forward) 1 else -1)
            prepare(if (absolute) requested else relative, forward, absolute, false, scanLength(from, relative), feedback)
        }
    }

    private fun stepTarget(from: Int, steps: Int): Int =
        (from + steps.toLong() * SEEK_STEP_MS).coerceIn(0L, duration.toLong()).toInt()

    private fun scanLength(from: Int, target: Int) =
        (abs(target - from) * SCAN_STEP_MS / SEEK_STEP_MS).coerceAtLeast(1)

    private val canUseAbsoluteSeek get() = !absoluteUnavailable && !absoluteIgnored
    private val seekUnavailable get() = absoluteUnavailable && relativeUnavailable

    private fun prepare(target: Int?, forward: Boolean, absolute: Boolean, alternate: Boolean, scanMillis: Long,
                        feedback: (MusicSeekResult) -> Unit) {
        pending = Attempt(Command(++serial, target, forward, absolute, scanMillis), position(), now(), moving,
            alternate, feedback)
    }

    fun takeCommand(): Command? {
        expire()
        prepareNext()
        val attempt = pending ?: return null
        if (attempt.sent) return null
        attempt.sent = true
        return attempt.command
    }

    fun response(id: Long, accepted: Boolean, unsupported: Boolean = false) {
        val attempt = pending?.takeIf { it.command.id == id } ?: return
        if (attempt.command.target == null) {
            pending = null
            attempt.feedback(if (accepted) MusicSeekResult.Acknowledged else MusicSeekResult.Failed)
            return
        }
        if (!accepted) {
            if (attempt.command.absolute && unsupported) absoluteUnavailable = true
            failed(attempt)
            return
        }
        attempt.accepted = true
        confirm(attempt)
    }

    private fun confirm(attempt: Attempt) {
        val delta = attempt.observedDelta
        if (attempt.accepted && delta != null) {
            method = if (attempt.command.absolute) Method.ABSOLUTE else Method.RELATIVE
            pending = null
            attempt.feedback(MusicSeekResult.Confirmed(delta))
        }
    }

    private fun failQueued() {
        while (queued.isNotEmpty()) queued.removeFirst().feedback(MusicSeekResult.Failed)
    }

    private fun expire() {
        val attempt = pending ?: return
        if (now() - attempt.at < 6500) return
        if (attempt.sent && attempt.accepted && attempt.observed && attempt.observedDelta == null) {
            if (attempt.command.absolute) absoluteIgnored = true
            failed(attempt)
        }
        else {
            // No sender report: the first command might already have moved playback.
            pending = null
            if (attempt.command.target != null) {
                method = Method.NONE
                if (attempt.sent && attempt.accepted && !attempt.command.absolute && absoluteUnavailable)
                    relativeUnavailable = true
            }
            attempt.feedback(if (attempt.accepted) MusicSeekResult.Acknowledged else MusicSeekResult.Failed)
            if (method == Method.NONE) failQueued()
        }
    }

    private fun failed(attempt: Attempt) {
        pending = null
        if (attempt.alternate || attempt.observedDelta != null || !attempt.command.absolute && !canUseAbsoluteSeek) {
            if (!attempt.command.absolute && attempt.observedDelta == null && absoluteUnavailable)
                relativeUnavailable = true
            method = Method.NONE
            attempt.feedback(MusicSeekResult.Failed)
            failQueued()
            return
        }
        method = Method.UNKNOWN
        // Fulfil the same explicit directional gesture via the other DACP method once.
        val from = position()
        val target = stepTarget(from, if (attempt.command.forward) 1 else -1)
        if (abs(target - from) >= 650)
            prepare(target, attempt.command.forward, !attempt.command.absolute, true, scanLength(from, target),
                attempt.feedback)
        else attempt.feedback(MusicSeekResult.Failed)
    }

    private companion object {
        const val SCAN_STEP_MS = 750L
    }
}
