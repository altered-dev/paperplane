package tv.airplay.airplay.session

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import tv.airplay.protocol.DacpController
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/** All mutations are on the service main thread. RAOP can synchronously query from its native thread. */
internal class ReceiverVolume(
    private val audio: AudioManager,
    private val dacp: DacpController,
    private val setGain: (Float) -> Unit
) {
    internal data class Level(val index: Int, val max: Int, val fixed: Boolean) {
        val fraction get() = index.toFloat() / max
        val db get() = if (index == 0) -144f else -30f + 30f * fraction
        fun indexFor(senderFraction: Float) = (senderFraction.coerceIn(0f, 1f) * max).roundToInt()
    }

    internal class Reports {
        private val recent = LinkedHashMap<Level, Long>()
        private var latest: Level? = null

        fun sent(level: Level, now: Long) {
            recent.entries.removeAll { it.value <= now }
            recent[level] = now + 2_200L
            latest = level
        }

        fun superseded(fraction: Float, now: Long): Boolean {
            val newest = latest ?: return false
            if (newest.indexFor(fraction) == newest.index) return false
            return recent.any { (level, until) -> until > now && level.indexFor(fraction) == level.index }
        }

        fun clear() { recent.clear(); latest = null }
    }

    private class Step(val before: Float?, val up: Boolean, val target: Level) {
        var accepted = false
        var reported = false
        fun advances(value: Float): Boolean = before == null || if (up) value > before else value < before
    }

    private val main = Handler(Looper.getMainLooper())
    private var active = false
    private var earlyDb: Float? = null
    private var lastSystem: Level? = null
    private var senderFraction: Float? = null
    @Volatile private var softwareDb: Float? = null
    private var gain = 1f
    private var target: Level? = null
    private var hintUp = true
    private var steps = 0
    private var step: Step? = null
    private var late: Step? = null
    private var lateUntil = 0L
    private var reportDeviceLevel = false
    private val reports = Reports()
    private val timeout = Runnable {
        val wanted = target
        val ignoredStep = step?.let { it.accepted && !it.reported } == true
        late = step
        lateUntil = SystemClock.elapsedRealtime()+1500
        stopDrive()
        if (ignoredStep && wanted != null && dacp.available) {
            reportDeviceLevel = true
            report(wanted)
        }
    }

    private fun systemLevel(): Level? = try {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) null else Level(audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0,max),max,audio.isVolumeFixed)
    } catch (_: RuntimeException) { null }

    fun queryDb(): Float = softwareDb ?: systemLevel()?.db ?: 0f

    fun begin() {
        if (active) return
        active = true
        lastSystem = systemLevel()
        earlyDb?.let(::senderChanged)
        earlyDb = null
    }

    fun end() {
        active = false
        remoteUnavailable()
        lastSystem = null
        senderFraction = null
        earlyDb = null
        softwareDb = null
        changeGain(1f)
    }

    fun remoteUnavailable() {
        stopDrive()
        late = null
        reports.clear()
        reportDeviceLevel = false
    }

    fun senderChanged(db: Float) {
        if (!db.isFinite()) return
        if (!active) { earlyDb = db; return }
        val fraction = ((db+30f)/30f).coerceIn(0f,1f)
        if (reports.superseded(fraction, SystemClock.elapsedRealtime())) return
        val previous = senderFraction
        senderFraction = fraction
        val pending = step
        if (pending != null) {
            if (fraction == previous) return // Repeated reports do not acknowledge a step.
            if (pending.advances(fraction)) {
                pending.reported = true
                advanceWhenConfirmed(pending)
                return
            }
            stopDrive() // An adjustment in the opposite direction came from the phone.
        }
        val expired = late
        late = null
        if (expired != null && SystemClock.elapsedRealtime() <= lateUntil && expired.advances(fraction) &&
            expired.before?.let { abs(fraction-it)<=.12f } == true) return
        val before = systemLevel()
        if (before != null && !before.fixed) {
            val index = before.indexFor(fraction)
            val after = if (before.index == index) before else try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,index,0)
                systemLevel()
            } catch (_: RuntimeException) { null }
            if (after != null) lastSystem = after
            if (after?.index == index) {
                softwareDb = null
                changeGain(1f)
                return
            }
        }
        // A fixed-volume route or denied system write still honors the sender in this session.
        softwareDb = fractionToDb(fraction)
        changeGain(if (fraction == 0f) 0f else 10f.pow(fractionToDb(fraction)/20f))
    }

    fun poll() {
        if (!active) return
        val level = systemLevel() ?: return
        val previous = lastSystem
        lastSystem = level
        if (previous == null || level == previous || level.fixed) return
        softwareDb = null
        changeGain(1f)
        if (!dacp.available) return
        if (reportDeviceLevel) {
            report(level)
            return
        }
        target = level
        hintUp = level.fraction > previous.fraction
        steps = 0
        late = null
        if (step == null) drive()
    }

    private fun report(level: Level) {
        reports.sent(level, SystemClock.elapsedRealtime())
        dacp.reportDeviceVolume(level.db) { accepted ->
            if (!accepted) {
                reports.clear()
                reportDeviceLevel = false
            }
        }
    }

    private fun drive() {
        val wanted = target ?: return
        val current = senderFraction
        if (!dacp.available || steps >= 24 || current != null && wanted.indexFor(current) == wanted.index) {
            stopDrive()
            return
        }
        val next = Step(current, current?.let { wanted.fraction > it } ?: hintUp, wanted)
        step = next
        steps++
        main.postDelayed(timeout,2200)
        dacp.volumeStep(next.up) { accepted ->
            if (step === next) {
                next.accepted = accepted
                if (accepted) advanceWhenConfirmed(next) else stopDrive()
            }
        }
    }

    private fun advanceWhenConfirmed(confirmed: Step) {
        if (!confirmed.accepted || !confirmed.reported) return
        main.removeCallbacks(timeout)
        step = null
        val actual = senderFraction ?: return stopDrive()
        val actualIndex = confirmed.target.indexFor(actual)
        val crossed = if (confirmed.up) actualIndex >= confirmed.target.index else actualIndex <= confirmed.target.index
        if (target == confirmed.target && crossed) stopDrive() else drive()
    }

    private fun stopDrive() {
        main.removeCallbacks(timeout)
        dacp.cancelVolumeSteps()
        target = null
        step = null
        steps = 0
    }

    private fun changeGain(next: Float) {
        if (gain == next) return
        gain = next
        setGain(next)
    }

    private fun fractionToDb(fraction: Float) = if (fraction <= 0f) -144f else -30f+30f*fraction
}
