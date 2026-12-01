package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test

class DramaExposureGateTest {
    @Test fun offscreenOrBackgroundNeverConsumesExposure() {
        val gate = DramaExposureGate()
        assertFalse(gate.claim("history", visible = false, resumed = true, enabled = true))
        assertFalse(gate.claim("history", visible = true, resumed = false, enabled = true))
        assertFalse(gate.claim("history", visible = true, resumed = true, enabled = false))
        assertTrue(gate.claim("history", visible = true, resumed = true, enabled = true))
        assertFalse(gate.claim("history", visible = true, resumed = true, enabled = true))
    }
    @Test fun eachBannerAndPageVisitHaveIndependentExposure() {
        val gate = DramaExposureGate()
        assertTrue(gate.claim("banner:1", true, true, true))
        assertTrue(gate.claim("banner:2", true, true, true))
        assertTrue(DramaExposureGate().claim("banner:1", true, true, true))
    }
}
