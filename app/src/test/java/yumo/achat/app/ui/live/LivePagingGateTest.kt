package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LivePagingGateTest {
    @Test fun sameTailIsClaimedOnceBeforeCallerUpdatesLoadingAndRefreshCreatesNewGeneration() {
        val gate=LivePagingGate()
        assertTrue(gate.claim(0,20,"last",18,false,false,true,true))
        assertFalse(gate.claim(0,20,"last",19,false,false,true,true))
        assertTrue(gate.claim(0,40,"next",38,false,false,true,true))
        assertTrue(gate.claim(1,20,"last",18,false,false,true,true))
    }
    @Test fun blockedOrNotNearEndDoesNotConsumeTail() {
        val gate=LivePagingGate()
        assertFalse(gate.claim(0,20,"last",14,false,false,true,true))
        assertFalse(gate.claim(0,20,"last",18,true,false,true,true))
        assertFalse(gate.claim(0,20,"last",18,false,true,true,true))
        assertFalse(gate.claim(0,20,"last",18,false,false,false,true))
        assertFalse(gate.claim(0,20,"last",18,false,false,true,false))
        assertFalse(gate.claim(0,0,"",0,false,false,true,true))
        assertTrue(gate.claim(0,20,"last",15,false,false,true,true))
    }
}
