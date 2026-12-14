package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LiveVisibleIntervalTest {
 @Test fun `background followed by disposal emits once and next visit excludes background`() {
  val interval=LiveVisibleInterval()
  interval.resume(100)
  assertEquals(200L,interval.leave(300))
  assertNull(interval.leave(400))
  interval.resume(10_000)
  assertEquals(50L,interval.leave(10_050))
 }
 @Test fun `duplicate resume does not discard dwell and inactive disposal emits nothing`() {
  val interval=LiveVisibleInterval()
  assertNull(interval.leave(100))
  interval.resume(200)
  interval.resume(300)
  assertEquals(200L,interval.leave(400))
  assertNull(interval.leave(500))
 }
}
