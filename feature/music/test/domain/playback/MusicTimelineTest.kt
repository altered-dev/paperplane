package tv.airplay.music.domain.playback

import tv.airplay.domain.media.MusicPosition
import tv.airplay.domain.media.MusicSeekResult

import kotlin.test.Test

class MusicTimelineTest {
    @Test
    fun durationCanArriveBeforePosition() {
        val timeline = MusicTimeline { 0L }
        timeline.identify("Первый", "")
        check(timeline.status("Первый", "", 90_000, -1))
        val durationOnly = timeline.snapshot(true)
        check(durationOnly.duration == 90_000 && !durationOnly.positionKnown && !durationOnly.seekable)
        check(timeline.status("Первый", "", 90_000, 90_000))
        val startsAtZero = timeline.snapshot(true)
        check(startsAtZero.position == 0 && startsAtZero.positionKnown && startsAtZero.seekable)
    }

    @Test
    fun lateProgressDoesNotRewindDisplayButSenderSeekDoes() {
        var time = 0L
        val timeline = MusicTimeline { time }
        val sample = 441L / 10
        fun stamps(position: Int) = timeline.progress(1, 1 + position * sample, 1 + 90_000 * sample)
        timeline.playback(true)
        check(stamps(20_000))
        time = 800
        check(stamps(20_020))
        check(timeline.snapshot(true).position >= 20_750)
        time += 100
        check(stamps(8_000))
        check(timeline.snapshot(true).position < 8_500)
    }

    @Test
    fun seekFeedbackUsesOnlyConfirmedSenderDisplacement() {
        val timeline = MusicTimeline { 0L }
        val feedback = mutableListOf<MusicSeekResult>()
        check(timeline.progress(1L, 882_001L, 3_969_001L))
        timeline.request(30_000, feedback::add)
        val first = checkNotNull(timeline.takeCommand())
        timeline.response(first.id, true)
        check(timeline.progress(1L, 1_323_001L, 3_969_001L))
        check(feedback == listOf(MusicSeekResult.Confirmed(10_000)))
        timeline.request(40_000, feedback::add)
        val second = checkNotNull(timeline.takeCommand())
        timeline.response(second.id, true)
        check(feedback == listOf(MusicSeekResult.Confirmed(10_000)))
        check(timeline.progress(1L, 1_764_001L, 3_969_001L))
        check(feedback == listOf(MusicSeekResult.Confirmed(10_000), MusicSeekResult.Confirmed(10_000)))
    }

    @Test
    fun rapidSeekStepsUseTheLatestSenderPositionInArrivalOrder() {
        val timeline = MusicTimeline { 0L }
        val feedback = mutableListOf<MusicSeekResult>()
        fun report(position: Int) = check(timeline.progress(1, 1 + position * 441L / 10, 3_969_001))

        report(20_000)
        listOf(1, 1, 1, -1).forEach { timeline.step(it, feedback::add) }
        val first = checkNotNull(timeline.takeCommand())
        check(first.forward && first.target == 30_000)
        check(timeline.takeCommand() == null)
        timeline.response(first.id, true)
        check(timeline.takeCommand() == null)
        report(31_500)

        val second = checkNotNull(timeline.takeCommand())
        check(second.forward && second.target == 41_500)
        report(42_000)
        check(timeline.takeCommand() == null)
        timeline.response(second.id, true)

        val third = checkNotNull(timeline.takeCommand())
        check(third.forward && third.target == 52_000)
        timeline.response(third.id, true)
        report(52_000)

        val fourth = checkNotNull(timeline.takeCommand())
        check(!fourth.forward && fourth.target == 42_000)
        timeline.response(fourth.id, true)
        report(41_800)
        check(timeline.takeCommand() == null)
        check(feedback == listOf(11_500, 10_500, 10_000, -10_200).map { MusicSeekResult.Confirmed(it) })
    }

    @Test
    fun seekBurstWithoutPositionAcknowledgesEachStepAndClearsOnItemChange() {
        val timeline = MusicTimeline { 0L }
        val feedback = mutableListOf<MusicSeekResult>()
        timeline.identify("Первый", "")
        repeat(3) { timeline.step(1, feedback::add) }
        repeat(2) {
            val command = checkNotNull(timeline.takeCommand())
            check(command.forward && command.target == null && !command.absolute)
            check(timeline.takeCommand() == null)
            timeline.response(command.id, true)
        }
        val last = checkNotNull(timeline.takeCommand())
        timeline.step(-1, feedback::add)
        check(timeline.identify("Второй", ""))
        timeline.response(last.id, true)
        check(timeline.takeCommand() == null)
        check(feedback == List(2) { MusicSeekResult.Acknowledged })
    }

    @Test
    fun threeMusicStepsPreferOneDirectJumpWithOneScanAsFallback() {
        val timeline = MusicTimeline { 0L }
        val feedback = mutableListOf<MusicSeekResult>()
        check(timeline.progress(1, 882_001, 3_969_001))
        check(!timeline.snapshot(true).accumulatesSteps)
        timeline.step(3, feedback::add)
        val direct = checkNotNull(timeline.takeCommand())
        check(direct.absolute && direct.target == 50_000)
        timeline.response(direct.id, false, unsupported = true)
        check(!timeline.snapshot(true).accumulatesSteps)
        val command = checkNotNull(timeline.takeCommand())
        check(!command.absolute && command.forward && command.scanMillis == 750L && command.target == 30_000)
        check(timeline.progress(1, 1_323_001, 3_969_001))
        timeline.response(command.id, true)
        check(feedback == listOf(MusicSeekResult.Confirmed(10_000)) && timeline.takeCommand() == null)
        timeline.step(-3)
        check(checkNotNull(timeline.takeCommand()).let { !it.absolute && it.scanMillis == 750L && it.target == 20_000 })
        timeline.resetCapabilities()
        check(!timeline.snapshot(true).accumulatesSteps)
    }

    @Test
    fun trackStepCapabilityRequiresAnObservedJumpWithinTheSameItem() {
        val timeline = MusicTimeline { 0L }
        val end = 3_969_000L
        fun report(start: Long, position: Int) = check(timeline.progress(start, start + position * 441L / 10, start + end))

        timeline.identify("First", "")
        report(1, 20_000)
        timeline.trackCommandAccepted(true)
        report(1, 20_100)
        check(!timeline.snapshot(true).trackStepForward)
        report(1, 30_000)
        check(timeline.snapshot(true).trackStepForward && !timeline.snapshot(true).trackStepBackward)
        timeline.trackCommandAccepted(false)
        report(1, 0)
        check(!timeline.snapshot(true).trackStepBackward)
        report(1, 30_000)
        timeline.trackCommandAccepted(false)
        report(1, 20_000)
        check(timeline.snapshot(true).trackStepBackward)

        check(timeline.identify("Second", ""))
        report(10_000_000, 20_000)
        timeline.trackCommandAccepted(true)
        report(20_000_000, 32_000)
        check(timeline.snapshot(true).let { !it.trackStepForward && !it.trackStepBackward })
    }

    @Test
    fun rejectedSeekStaysUnavailableAcrossTracksOnTheSameRoute() {
        var now = 0L
        val timeline = MusicTimeline { now }
        val duration = 3_969_000L
        timeline.identify("First", "")
        check(timeline.progress(1, 882_001, 1 + duration))
        timeline.step(3)
        val direct = checkNotNull(timeline.takeCommand())
        timeline.response(direct.id, false, unsupported = true)
        val shortScan = checkNotNull(timeline.takeCommand())
        timeline.response(shortScan.id, true)
        now += 6500
        check(!timeline.snapshot(true).seekable)

        timeline.identify("Second", "")
        check(timeline.progress(10_000_000, 10_882_000, 10_000_000 + duration))
        check(!timeline.snapshot(true).seekable)
        timeline.resetCapabilities(preserveApplicationEvidence = true)
        check(!timeline.snapshot(true).seekable)
        timeline.resetCapabilities()
        check(timeline.snapshot(true).seekable)
    }

    @Test
    fun confirmedAbsoluteSeekSurvivesATrackChangeForTheSameApplication() {
        val timeline = MusicTimeline { 0L }
        timeline.identify("First", "")
        check(timeline.progress(1, 882_001, 3_969_001))
        timeline.step(3)
        val seek = checkNotNull(timeline.takeCommand())
        timeline.response(seek.id, true)
        check(timeline.progress(1, 2_205_001, 3_969_001))
        check(timeline.snapshot(true).let { it.confirmed && !it.relative && it.accumulatesSteps })

        check(timeline.identify("Second", "", preserveApplicationEvidence = true))
        check(timeline.progress(10_000_000, 10_882_000, 13_969_000))
        check(timeline.snapshot(true).let { it.confirmed && !it.relative })
        timeline.resetCapabilities()
        check(!timeline.snapshot(true).confirmed)
    }

    @Test
    fun regularSenderProgressShowsPlaybackResumedAfterPausedTrackChange() {
        var now = 0L
        val timeline = MusicTimeline { now }
        timeline.identify("First", "")
        check(timeline.progress(1, 882_001, 3_969_001))
        check(timeline.identify("Second", ""))
        val next = 10_000_000L
        check(timeline.progress(next, next + 1_190, next + 3_969_000) && !timeline.senderAdvancing)
        now = 560L
        check(timeline.progress(next, next + 4_250, next + 3_969_000) && timeline.senderAdvancing)
    }

    @Test
    fun seekFailureIsReportedAfterBothDacpPathsRejectIt() {
        val timeline = MusicTimeline { 0L }
        val feedback = mutableListOf<MusicSeekResult>()
        check(timeline.progress(1L, 882_001L, 3_969_001L))
        timeline.request(30_000, feedback::add)
        timeline.response(checkNotNull(timeline.takeCommand()).id, false)
        check(feedback.isEmpty())
        timeline.response(checkNotNull(timeline.takeCommand()).id, false)
        check(feedback == listOf(MusicSeekResult.Failed))
    }

    @Test
    fun musicTiming() {
        var clock=100L
        val timeline=MusicTimeline { clock }
        timeline.identify("Первый","Исполнитель")
        timeline.playback(true)
        val start=0xffffa000L
        fun stamp(seconds: Int)=(start+seconds*44100L) and 0xffffffffL
        check(timeline.progress(start,stamp(10),stamp(180)))
        check(timeline.snapshot(true) == MusicPosition(10_000, 180_000, true, true, false, accumulatesSteps = false))
        clock+=1000
        timeline.playback(false)
        clock+=5000
        check(timeline.snapshot(false)==MusicPosition(11_000,180_000,false))
        check(!timeline.status("Первый","Исполнитель",180000,160000)) // RAOP already supplied the clock.
        clock+=30_000
        check(timeline.takeCommand()==null) // Discovering the sender must never move playback.
        timeline.request(75_000)
        val forward=checkNotNull(timeline.takeCommand())
        check(!forward.absolute && forward.forward && forward.target==21_000 && timeline.takeCommand()==null)
        timeline.response(forward.id,true)
        check(!timeline.snapshot(true).confirmed && timeline.snapshot(true).position==11_000)
        check(timeline.progress(start,stamp(16),stamp(180)))
        check(timeline.snapshot(true) == MusicPosition(16_000, 180_000, true, true, true, accumulatesSteps = false))
        timeline.identify("Второй","Исполнитель")
        check(timeline.snapshot(true).duration==0)
        check(!timeline.progress(12,12,12))
        check(!timeline.progress(80,70,100))
        check(!timeline.status("Первый","Исполнитель",180000,160000))
        check(timeline.status("Второй","Исполнитель",180000,160000))
        check(timeline.snapshot(true) == MusicPosition(20_000, 180_000, true, true, false, accumulatesSteps = false))
        check(timeline.takeCommand()==null)
        timeline.request(30_000)
        val rejected=checkNotNull(timeline.takeCommand())
        timeline.response(rejected.id,false)
        val exact=checkNotNull(timeline.takeCommand())
        check(exact.absolute && exact.target==30_000 && timeline.snapshot(true).relative)
        timeline.progress(start,stamp(30),stamp(180))
        check(!timeline.snapshot(true).confirmed)
        timeline.response(exact.id,true)
        check(timeline.snapshot(true)==MusicPosition(30_000,180_000,true,false,true))
        timeline.request(89_000)
        val drag=checkNotNull(timeline.takeCommand())
        check(drag.absolute && drag.target==89_000)
        timeline.resetCapabilities() // Another DACP endpoint or item may have different capabilities.
        timeline.response(drag.id,true)
        check(timeline.snapshot(true) == MusicPosition(30_000, 180_000, true, true, false, accumulatesSteps = false))
        timeline.request(50_000)
        val noop=checkNotNull(timeline.takeCommand())
        timeline.response(noop.id,true)
        timeline.progress(start,stamp(30),stamp(180))
        clock+=6500
        val alternate=checkNotNull(timeline.takeCommand())
        check(alternate.absolute)
        timeline.response(alternate.id,false)
        check(!timeline.snapshot(true).seekable && timeline.takeCommand()==null)
        timeline.reset()
        check(timeline.snapshot(true)==MusicPosition())
    }
}
