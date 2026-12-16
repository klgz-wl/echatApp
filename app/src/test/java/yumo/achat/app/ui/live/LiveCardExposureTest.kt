package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LiveCardExposureTest {
 @Test fun thresholdDedupeAndRealNewVisit(){val gate=LiveCardExposure();assertFalse(gate.claim("a",49.0,100.0));assertTrue(gate.claim("a",50.0,100.0));assertFalse(gate.claim("a",100.0,100.0));assertTrue(gate.claim("b",100.0,100.0));gate.endVisit();assertTrue(gate.claim("a",50.0,100.0))}
 @Test fun invalidGeometryCannotExpose(){val gate=LiveCardExposure();assertFalse(gate.claim("a",1.0,0.0));assertFalse(gate.claim("a",Double.NaN,100.0));assertFalse(gate.claim("a",1.0,Double.POSITIVE_INFINITY))}
}
