package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test

class FeedAnalyticsContractTest {
 @Test fun exposureRequiresHalfVisibleSupportedItem() {
  assertFalse(feedItemVisible("live_persona",49,100))
  assertTrue(feedItemVisible("live_persona",50,100))
  assertFalse(feedItemVisible("unknown",100,100))
  assertFalse(feedItemVisible("short_drama",0,0))
 }
 @Test fun feedErrorsUseControlledReasonsOnly() {
  assertEquals("network",feedFailureReason(java.io.IOException("secret URL")))
  assertEquals("invalid_response",feedFailureReason(IllegalArgumentException("private payload")))
 }
}
