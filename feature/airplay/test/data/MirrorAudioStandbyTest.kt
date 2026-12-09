package tv.airplay.airplay.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MirrorAudioStandbyTest {
    private class Fixture(retains: Boolean = true) {
        val native = ArrayDeque<() -> Unit>()
        val actions = mutableListOf<String>()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        val standby = MirrorAudioStandby(native::addLast, { delay, callback ->
            val timer = delay to callback
            timers.add(timer)
            val cancel: () -> Unit = { timers.remove(timer) }
            cancel
        }, { actions.add("pause/flush"); retains }, { actions.add("close") }, { actions.add("release focus") })

        fun drain() { while (native.isNotEmpty()) native.removeFirst()() }
        fun hold() = standby.teardown(mirrorStream = true, mirrorVisible = true, hasFocus = true)
    }

    @Test fun quickResumeRunsPauseFlushBeforeStartAndInvalidatesOldDeadline() {
        val f = Fixture()
        f.hold()
        f.standby.teardown(mirrorStream = false, mirrorVisible = true, hasFocus = true)
        val (delay, late) = f.timers.single()
        assertEquals(30_000L, delay)
        f.standby.resume()
        f.native.addLast { f.actions.add("start") }
        late()
        f.drain()
        assertEquals(listOf("pause/flush", "start"), f.actions)
    }

    @Test fun idleExpiryClosesAndReleasesFocusAndOwnerExitCancelsOldTimer() {
        val f = Fixture()
        f.hold()
        f.drain()
        f.timers.single().second()
        f.drain()
        assertFalse(f.standby.retained)
        assertEquals(listOf("pause/flush", "release focus", "close"), f.actions)
        f.hold()
        val old = f.timers.single().second
        f.standby.hardClose()
        old()
        f.drain()
        assertEquals(listOf("pause/flush", "close"), f.actions.takeLast(2))
    }

    @Test fun unsupportedOutputHardClosesBeforeQueuedResumeAndKeepsNewFocus() {
        val f = Fixture(retains = false)
        f.hold()
        f.standby.resume()
        f.native.addLast { f.actions.add("start") }
        f.drain()
        f.timers.single { it.first == 0L }.second()
        assertEquals(listOf("pause/flush", "close", "start"), f.actions)
    }

    @Test fun musicHiddenMirrorAndLostFocusCloseWithoutEnteringStandby() {
        val f = Fixture()
        f.standby.teardown(mirrorStream = false, mirrorVisible = true, hasFocus = true)
        f.drain()
        assertEquals(listOf("close"), f.actions)
        f.standby.teardown(mirrorStream = true, mirrorVisible = false, hasFocus = true)
        f.drain()
        f.standby.teardown(mirrorStream = true, mirrorVisible = true, hasFocus = false)
        f.drain()
        assertEquals(listOf("close", "release focus", "close", "release focus", "close"), f.actions)
        assertFalse(f.standby.retained)
    }
}
