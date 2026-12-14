package yumo.achat.core.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadsheetBillingResultTest {
 @Test fun `transport unknown and already owned cannot assert terminal failure`() {
  listOf(null, BillingResponseCode.OK, BillingResponseCode.NETWORK_ERROR,
   BillingResponseCode.SERVICE_DISCONNECTED, BillingResponseCode.ERROR,
   BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.ITEM_ALREADY_OWNED).forEach {
   assertEquals("pending", spreadsheetBillingResult(it))
  }
 }
 @Test fun `explicit store cancellation and rejection retain their own outcomes`() {
  assertEquals("cancel", spreadsheetBillingResult(BillingResponseCode.CANCELLED))
  assertEquals("fail", spreadsheetBillingResult(BillingResponseCode.ITEM_UNAVAILABLE))
  assertEquals("fail", spreadsheetBillingResult(BillingResponseCode.DEVELOPER_ERROR))
 }
 @Test fun `pending purchase evidence dominates response code`() {
  assertEquals("pending", spreadsheetBillingResult(BillingResponseCode.CANCELLED, true))
 }
}
