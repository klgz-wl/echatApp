package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LiveMediaPolicyTest {
 @Test fun firstFrameRequiresBothNativeFactsAndLaterComposite() {
  val gate=LiveFirstFrameGate()
  assertFalse(gate.ready)
  gate.rendered=true; assertFalse(gate.ready)
  gate.updated=true; assertTrue(gate.ready)
 }
 @Test fun startDeadlineDoesNotTruncateAStartedClip() {
  assertFalse(liveStartAllowed(20,10,false))
  assertTrue(liveStartAllowed(20,10,true))
  assertTrue(liveStartAllowed(9,10,false))
 }
 @Test fun latePositionFromReplacedVersionIsNotOwned() {
  assertTrue(livePositionOwned(2,2,2))
  assertFalse(livePositionOwned(1,2,2))
  assertFalse(livePositionOwned(2,2,3))
 }
 @Test fun pausedGenerationCannotReappearWithOldTargetVersion() {
  assertFalse(liveMayAttach(7,7,false))
  assertFalse(liveMayAttach(8,7,false))
  assertTrue(liveMayAttach(8,7,true))
 }
}
