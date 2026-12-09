package tv.airplay.airplay.session

import kotlin.test.Test

class SeekBurstTest {
    @Test
    fun seekBurstCommitsOneNetDisplacementForTheCurrentItem() {
        var scheduled: Runnable? = null
        val commands = mutableListOf<Pair<Int, Int>>()
        val feedback = mutableListOf<Int?>()
        val burst = SeekBurst<Int, Int>(reschedule = { scheduled = it }) { item, steps, reply ->
            commands += item to steps
            reply(steps)
        }
        listOf(true, true, false, true).forEach { burst.add(1, it, feedback::add) }
        check(commands.isEmpty() && feedback.isEmpty())
        checkNotNull(scheduled).run()
        check(commands == listOf(1 to 2) && feedback == listOf(2))

        burst.add(1, true, feedback::add)
        burst.add(2, false, feedback::add)
        burst.add(2, true, null)
        checkNotNull(scheduled).run()
        check(commands == listOf(1 to 2) && feedback == listOf(2, null, null))
    }
}
