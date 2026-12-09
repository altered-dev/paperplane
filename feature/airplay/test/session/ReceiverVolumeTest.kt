package tv.airplay.airplay.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiverVolumeTest {
    @Test
    fun deviceVolumeReportsUseRaopDecibelsAndIgnoreOnlyRecentSupersededLevels() {
        val reports = ReceiverVolume.Reports()
        val first = ReceiverVolume.Level(10, 100, false)
        assertEquals(-144f, first.copy(index = 0).db)
        assertEquals(-27f, first.db)
        assertEquals(0f, first.copy(index = 100).db)
        reports.sent(first, 0)
        reports.sent(first.copy(index = 11), 200)
        assertTrue(reports.superseded(.10f, 500))
        assertFalse(reports.superseded(.11f, 500))
        assertFalse(reports.superseded(.14f, 500))
        assertFalse(reports.superseded(.10f, 2_201))
        reports.clear()
        assertFalse(reports.superseded(.10f, 500))
    }

    @Test
    fun sourceAndReceiverUseTheSameHardwareDetents() {
        for (maximum in listOf(15, 25, 100)) {
            for (index in 1 until maximum) {
                val target = ReceiverVolume.Level(index, maximum, fixed = false)
                assertEquals(index, target.indexFor(target.fraction))
                assertEquals(index - 1, target.indexFor((index - 1f) / maximum))
                assertEquals(index + 1, target.indexFor((index + 1f) / maximum))
                assertEquals(index, target.indexFor((index + 0.4f) / maximum))
            }
        }
    }
}
