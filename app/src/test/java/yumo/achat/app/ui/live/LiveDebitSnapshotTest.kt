package yumo.achat.app.ui.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.wallet.WalletDebitSnapshot

class LiveDebitSnapshotTest {
 private class Events:EventTracker {
  val values=mutableListOf<Map<String,Any>>()
  override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){values+=parameters}
 }
 private fun receipt(data:JSONObject)=JSONObject().put("body",JSONObject().put("gift_id","gift").put("idempotency_key","original"))
  .put("price",999).put("response",data.put("charge_id","charge").put("event_id","event"))
 @Test fun giftOriginalSnapshotSurvivesReplayAndOwnerFenceWithZeroAfter() {
  val store=MemoryLiveOperationStore();val events=Events();var owned=false
  val analytics=LiveAnalytics(events,{"original-owner"},{owned})
  val key="room:p:gift-receipt:original"
  store.save(key,receipt(JSONObject().put("balance_before",7).put("charged_amount",7).put("balance_after",0)).toString())
  recordLiveGiftReceipt(store,key,analytics);assertTrue(events.values.isEmpty())
  owned=true;recordLiveGiftReceipt(store,key,analytics);recordLiveGiftReceipt(store,key,analytics)
  val fact=events.values.single()
  assertEquals(7L,fact["gift_cost"]);assertEquals(7L,fact["cost_coin"])
  assertEquals(7L,fact["balance_before"]);assertEquals(0L,fact["balance_after"])
  assertEquals(liveRequestId("original"),fact["request_id"])
  // A refund is its own transaction and never replaces/net-reduces the original debit.
  assertEquals(7L,JSONObject(store.read(key)!!).getJSONObject("response").getLong("charged_amount"))
 }
 @Test fun partialMissingAndMalformedSnapshotsNeverUseCatalogOrLegacyCost() {
  listOf(JSONObject(),JSONObject().put("balance_before",8),
   JSONObject().put("balance_before",8).put("charged_amount",7).put("balance_after",3),
   JSONObject().put("balance_before",8).put("charged_amount",7).put("balance_after","1")
  ).forEach { data ->
   val store=MemoryLiveOperationStore();val events=Events()
   store.save("receipt",receipt(data.put("gift_cost",999).put("cost_coin",999)).toString())
   recordLiveGiftReceipt(store,"receipt",LiveAnalytics(events,{"owner"}))
   val event=events.values.single();assertEquals(false,event["debit_confirmed"])
   assertFalse(event.containsKey("cost_coin"));assertFalse(event.containsKey("gift_cost"))
   assertFalse(event.containsKey("balance_after"))
  }
 }
 @Test fun legacyQuoteReceiptHasNoDebitAndV3RetainsOriginalTriple() {
  val old="""{"version":2,"session":"s","request":"r","prepay":999,"delivered":false}"""
  assertTrue(LivePrivateAmountFacts.restore(old,"s")!!.pending().isEmpty())
  val facts=LivePrivateAmountFacts("s","r",7,snapshot=WalletDebitSnapshot.fromFields(8,7,1))
  assertEquals(facts.pending(),LivePrivateAmountFacts.restore(facts.dump(),"s")!!.pending())
  assertTrue(LivePrivateAmountFacts("s","r",999).pending().isEmpty())
 }
 @Test fun completedIntentRequiresTopLevelTripleAndNeverSessionRenewalOrQuote() {
  val events=Events();val store=MemoryLiveOperationStore();val analytics=LiveAnalytics(events,{"owner"})
  val original=JSONObject().put("idempotency_key","key").put("quote_id","quote")
  val quote=JSONObject().put("total",999)
  val session=JSONObject().put("id","s").put("status","active").put("minute_price",5).put("initial_minutes",3)
   .put("server_time","2026-11-27T00:00:00Z").put("paid_until","2026-11-27T00:03:00Z").put("routine_assets",org.json.JSONArray())
   .put("balance_before",5).put("charged_amount",5).put("balance_after",0)
  assertNull(recordLivePrivateAmount(store,"room:p","s",analytics,emptyMap(),original,quote,session,JSONObject()))
  assertTrue(events.values.isEmpty())
  val data=JSONObject().put("balance_before",20).put("charged_amount",17).put("balance_after",3)
  recordLivePrivateAmount(store,"room:p","s",analytics,emptyMap(),original,quote,session,data)
  val charge=events.values.single();assertEquals(17L,charge["charge_coin"]);assertEquals(3L,charge["balance_after"])
  // Later session lookup may describe a request-triggered renewal, never the original entry.
  recordLivePrivateAmount(store,"room:p","s",analytics,emptyMap(),debitData=session)
  assertEquals(1,events.values.size)
  assertEquals(17L,LivePrivateAmountFacts.restore(store.read("room:p:amount:s")!!,"s")!!.snapshot!!.chargedAmount)
 }

 @Test fun pendingPrivateGiftColdRecoveryUsesOriginalContextAndLegacyOmitsUnknown()=kotlinx.coroutines.runBlocking {
  val original=mapOf<String,Any>("room_id" to "original-room","room_type" to "private","anchor_id" to "original-anchor","source" to "home_feed")
  listOf(true,false).forEach { hasContext ->
   val store=MemoryLiveOperationStore();val events=Events()
   val body=JSONObject().put("gift_id","gift").put("idempotency_key","original").put("session_id","original-session")
   val value=JSONObject().put("visit","original-visit").put("body",body).put("price",999)
   if(hasContext)value.put("analytics_context",JSONObject(original))
   store.save("room:original-anchor:gift",value.toString())
   val gateway=object:yumo.achat.core.live.LiveGateway {
    override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
     assertEquals("original-session",body!!.getString("session_id"))
     assertFalse(body.has("analytics_context"))
     return JSONObject().put("charge_id","charge").put("event_id","event")
      .put("balance_before",7).put("charged_amount",7).put("balance_after",0)
    }
   }
   recoverPendingLiveGifts(gateway,store,LiveAnalytics(events,{"original-owner"}))
   val event=events.values.single()
   if(hasContext)original.forEach{(key,value)->assertEquals(value,event[key])}
   else listOf("source","room_id","room_type","anchor_id").forEach{assertFalse(event.containsKey(it))}
  }
 }
 @Test fun privateConfirmationContextFreezesBeforeRequestThroughCancellationAndReplay() {
  val store=MemoryLiveOperationStore();val body=JSONObject().put("idempotency_key","original")
  val original=mapOf<String,Any>("source" to "home_feed","room_id" to "original-room","anchor_id" to "anchor","room_type" to "public")
  assertEquals(original,originalLivePrivateContext(store,"room:p",body,original))
  store.save("room:p:confirm",body.toString())
  assertFalse(body.has("analytics_context"))
  val changed=mapOf<String,Any>("source" to "live_home_feed","room_id" to "new-room")
  assertEquals(original,originalLivePrivateContext(store,"room:p",body,changed))
  assertEquals(original,originalLivePrivateContext(store,"room:p",JSONObject(store.read("room:p:confirm")!!)))
  assertTrue(originalLivePrivateContext(store,"room:legacy",body).isEmpty())
  assertTrue(originalLivePrivateContext(store,"room:p",JSONObject().put("idempotency_key","foreign")).isEmpty())
 }

}
