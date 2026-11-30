package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LivePresentationTest {
 @Test fun timerUsesTotalMinutesAndNeverNegative() {
  assertEquals("00:00", liveElapsedText(-1))
  assertEquals("59:59", liveElapsedText(3599))
  assertEquals("60:00", liveElapsedText(3600))
 }
 @Test fun unavailableAndBusyGiftsCannotSend() {
  assertFalse(liveGiftEnabled(false, false))
  assertFalse(liveGiftEnabled(true, true))
  assertTrue(liveGiftEnabled(true, false))
 }
}
