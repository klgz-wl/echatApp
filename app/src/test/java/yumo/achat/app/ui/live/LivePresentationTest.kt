package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LivePresentationTest {
 @Test fun roomErrorOnlyMapsKnownUnavailableReasons() {
  for(code in listOf("LIVE_DISABLED","LIVE_DRAINING","Live media unavailable"))
   assertEquals(yumo.achat.app.R.string.live_unavailable,liveRoomErrorResource(code))
  for(code in listOf("HTTP_503","LIVE_NETWORK_ERROR","https://example.invalid/private?token=secret"))
   assertEquals(yumo.achat.app.R.string.live_request_error,liveRoomErrorResource(code))
 }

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
