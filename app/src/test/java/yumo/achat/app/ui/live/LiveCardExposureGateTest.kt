package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LiveCardExposureGateTest {
 @Test fun `half area must remain visible for 300ms and only emits once`() {
  val gate=LiveCardExposureGate()
  assertTrue(gate.sample(mapOf("a" to .5),0).isEmpty())
  assertTrue(gate.sample(mapOf("a" to .5),299).isEmpty())
  assertEquals(mapOf("a" to 300L),gate.sample(mapOf("a" to .5),300))
  assertTrue(gate.sample(mapOf("a" to 1.0),600).isEmpty())
 }
 @Test fun `occlusion resets continuous dwell and background starts a new visit`() {
  val gate=LiveCardExposureGate()
  gate.sample(mapOf("a" to 1.0),0)
  gate.sample(mapOf("a" to .49),250)
  assertTrue(gate.sample(mapOf("a" to 1.0),300).isEmpty())
  assertTrue(gate.sample(mapOf("a" to 1.0),599).isEmpty())
  assertEquals(mapOf("a" to 300L),gate.sample(mapOf("a" to 1.0),600))
  gate.reset()
  assertTrue(gate.sample(mapOf("a" to 1.0),1000).isEmpty())
 }
}
