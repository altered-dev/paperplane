package tv.airplay.ui.graphics

import kotlin.test.Test
import kotlin.test.assertEquals

class FitSizeTest {
    @Test
    fun frameFitsTvWithoutStretching() {
        assertEquals(498 to 1080, fitSize(498, 1080, 1920, 1080))
        assertEquals(1440 to 1080, fitSize(1024, 768, 1920, 1080))
        assertEquals(1920 to 1080, fitSize(2560, 1440, 1920, 1080))
    }
}
