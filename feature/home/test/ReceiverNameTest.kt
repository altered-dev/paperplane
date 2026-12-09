package tv.airplay.setup.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceiverNameTest {
    @Test
    fun nameLimitCountsUtf8RatherThanUtf16CodeUnits() {
        assertNull(receiverNameIssue("Я".repeat(30)))
        assertNull(receiverNameIssue("✈️".repeat(10)))
        assertEquals(ReceiverNameIssue.TOO_LONG, receiverNameIssue("Я".repeat(31)))
        assertEquals(ReceiverNameIssue.CONTROL_CHARACTER, receiverNameIssue("A\nB"))
    }
}
