package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test

class ShortDramaVisiblePageSessionTest {
    @Test fun pauseAndDisposeProduceOneLeaveEvenWithoutPlayback() {
        val session=DramaVisiblePageSession()
        session.resume(100)
        session.resume(150)
        assertEquals(200L,session.leave(300))
        assertNull(session.leave(400))
    }
    @Test fun resumeStartsNewSegmentAndExcludesArbitraryBackgroundTime() {
        val session=DramaVisiblePageSession()
        session.resume(100)
        assertEquals(200L,session.leave(300))
        session.resume(100_000)
        assertEquals(50L,session.leave(100_050))
        assertNull(session.leave(200_000))
    }
    @Test fun hiddenPageNeverInventsAVisitAndClockRegressionIsClamped() {
        val session=DramaVisiblePageSession()
        assertNull(session.leave(500))
        session.resume(100)
        assertEquals(0L,session.leave(90))
    }
}
