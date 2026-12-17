package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoHomeLoadTimingTest {
    @Test fun cachedRequestBeforeVisitDoesNotIncludeOtherPageDwell() {
        assertEquals(120L, videoHomeLoadDuration(548000, 0, 548120))
        assertEquals(80L, videoHomeLoadDuration(600000, 0, 600080))
    }
    @Test fun loadingFromEmptyRetainsMountStartUntilFirstReadyFrame() {
        assertEquals(3000L, videoHomeLoadDuration(1000, null, 4000))
        assertEquals(3000L, videoHomeLoadDuration(1000, 500, 4000))
    }
    @Test fun requestStartedDuringVisitUsesItsActualStartAndNeverNegative() {
        assertEquals(2000L, videoHomeLoadDuration(1000, 2000, 4000))
        assertEquals(0L, videoHomeLoadDuration(1000, 2000, 1500))
    }
}
