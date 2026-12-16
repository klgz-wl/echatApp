package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LiveMediaPolicyTest {
 @org.junit.Test fun durationRequiresActualCurrentActiveNativeFact() {
  val facts=LiveNativeDurationFacts()
  org.junit.Assert.assertNull(facts.seconds(1))
  facts.record(1,8000,2,true)
  facts.record(2,8000,2,false)
  facts.record(2,0,2,true)
  org.junit.Assert.assertNull(facts.seconds(2))
  facts.record(2,4567,2,true)
  org.junit.Assert.assertEquals(4.567,facts.seconds(2)!!,0.0001)
  org.junit.Assert.assertNull(facts.seconds(3))
  facts.record(1,9999,2,true)
  org.junit.Assert.assertEquals(4.567,facts.seconds(2)!!,0.0001)
 }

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
