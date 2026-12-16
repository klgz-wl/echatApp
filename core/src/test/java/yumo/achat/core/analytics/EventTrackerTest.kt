package yumo.achat.core.analytics
import org.junit.Assert.*
import org.junit.Test
class EventTrackerTest {
    @Test fun `布尔数值规范一致且拒绝非有限金额和复杂对象`() {
        val result = analyticsParameters(mapOf("is_success" to true, "count" to 3, "amount" to 1.5, "invalid" to Double.NaN,
            "nested" to mapOf("token" to "secret"), "bad-key" to "bad", "description" to "x".repeat(120)))
        assertEquals(1L, result["is_success"]); assertEquals(3L, result["count"]); assertEquals(1.5, result["amount"])
        assertFalse(result.containsKey("invalid")); assertFalse(result.containsKey("nested")); assertFalse(result.containsKey("bad-key"))
        assertEquals(100, (result["description"] as String).length)
    }

 @Test fun canonicalPaymentRetainsOriginalCurrencyAndAppendsStates(){
  val tracker=RecordingTracker()
  val values=paymentProperties("success","google_play","SERVICE","live_room","coins","order","fulfilled",amount=2.99,currency="EUR")
  tracker.spreadsheetPaymentResult(false,"pending",values,"owner","order")
  tracker.spreadsheetPaymentResult(false,"success",values,"owner","order")
  tracker.spreadsheetPaymentResult(false,"success",values,"owner","order")
  assertEquals(listOf("pending","success"),tracker.events.map{it.values["pay_result"]})
  assertTrue(tracker.events.all{it.name=="coin_pay_result"&&it.user=="owner"&&it.values["pay_id"]=="order"})
  assertEquals(2.99,tracker.events.last().values["price"]);assertEquals("EUR",tracker.events.last().values["currency"])
 }
 @Test fun sinkFailureNeverChangesPaymentResult(){
  val tracker=object:EventTracker{override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){error("down")}}
  tracker.spreadsheetPaymentResult(true,"success",emptyMap(),"owner","order")
 }
}
