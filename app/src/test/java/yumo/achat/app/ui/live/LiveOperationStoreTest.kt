package yumo.achat.app.ui.live
import org.junit.Assert.*
import org.junit.Test
class LiveOperationStoreTest {
 @Test fun unknownOperationRetainsFrozenBodyAndKey() {
  val store=MemoryLiveOperationStore()
  store.save("gift", "{\"idempotency_key\":\"first\",\"gift_id\":\"a\"}")
  assertEquals("first",org.json.JSONObject(store.read("gift")!!).getString("idempotency_key"))
  store.remove("gift");assertNull(store.read("gift"))
 }
 @Test fun authorizationDeadlineUsesMonotonicTime() {
  assertEquals(7000L, liveDeadline(1000, "2026-11-27T00:00:00Z", "2026-11-27T00:00:06Z"))
  assertEquals(1000L, liveDeadline(1000, "2026-11-27T00:00:00Z", "2026-11-26T23:59:59Z"))
 }
}

class LiveRecoveryTest {
 @Test fun recoveryCancelsOriginalWaitingIntentWithoutFreshKey() = kotlinx.coroutines.runBlocking {
  val store=MemoryLiveOperationStore();val original=org.json.JSONObject().put("idempotency_key","original").put("quote_id","frozen");store.save("room:p:confirm",original.toString())
  val calls=mutableListOf<String>()
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject {
    calls+=path
    return if(path.endsWith("/playback"))playbackAck("paid",0,false) else if(path.endsWith("/cancel"))org.json.JSONObject().put("status","cancelled") else {assertEquals("original",body!!.getString("idempotency_key"));org.json.JSONObject().put("intent_id","old").put("status","waiting_funds")}
   }
  }
  recoverLiveOperations(gateway,store)
  assertEquals(listOf("/visual-live/private/intents","/visual-live/private/intents/old/cancel"),calls)
  assertNull(store.read("room:p:confirm"))
 }
 @Test fun recoveryEndsSessionWhenCancelRacesWithCompletion() = kotlinx.coroutines.runBlocking {
  val store=MemoryLiveOperationStore();store.save("room:p:confirm",org.json.JSONObject().put("idempotency_key","original").toString())
  var confirms=0;var ended=false
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject = when {
    path.endsWith("/playback")->playbackAck("paid",0,false)
    path.endsWith("/cancel")->org.json.JSONObject().put("status","completed")
    method=="GET"&&path.contains("/private/sessions/")->org.json.JSONObject().put("id","paid").put("status","ended")
    path.endsWith("/end")-> {ended=true;org.json.JSONObject().put("status","ended")}
    else->{confirms++;if(confirms==1)org.json.JSONObject().put("intent_id","old").put("status","waiting_funds") else org.json.JSONObject().put("status","completed").put("session",org.json.JSONObject().put("id","paid"))}
   }
  }
  recoverLiveOperations(gateway,store);assertTrue(ended);assertEquals(2,confirms);assertNull(store.read("room:p:confirm"))
 }
}

private fun playbackAck(id:String,count:Int,unknown:Boolean)=org.json.JSONObject().put("session_id",id).put("accepted_through",count).put("next_expected_seq",count+1).put("highest_received_seq",count).put("unknown_tail",unknown).put("missing_seq_ranges",org.json.JSONArray())
class LiveReportTest {
 @Test fun largeRealFactSetUsesBatchesOfAtMost100()=kotlinx.coroutines.runBlocking {
  val entries=org.json.JSONArray();repeat(205){entries.put(org.json.JSONObject().put("seq",it+1).put("play_instance_id","i$it").put("started_at","2026-11-27T00:00:00Z"))}
  val sizes=mutableListOf<Int>();var accepted=0
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject {
    val batch=body!!.getJSONArray("entries");sizes+=batch.length();accepted+=batch.length()
    return playbackAck("s",accepted,accepted<205)
   }
  }
  sendLivePlaybackReport(gateway,"s",entries,205)
  assertEquals(listOf(100,100,5),sizes)
 }
 @Test fun serverMissingGapResendsOriginalFactOnly()=kotlinx.coroutines.runBlocking {
  val entries=org.json.JSONArray().put(org.json.JSONObject().put("seq",1).put("play_instance_id","original"))
  var count=0
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject {
    count++;assertEquals("original",body!!.getJSONArray("entries").getJSONObject(0).getString("play_instance_id"))
    return if(count==1)playbackAck("s",0,true).put("missing_seq_ranges",org.json.JSONArray().put(org.json.JSONObject().put("from",1).put("to",1))) else playbackAck("s",1,false)
   }
  }
  sendLivePlaybackReport(gateway,"s",entries,1);assertEquals(2,count)
 }
}

class LiveGiftRecoveryTest {
 @Test fun pendingGiftReconciliationUsesOriginalVisitAndFrozenPrice()=kotlinx.coroutines.runBlocking {
  val store=MemoryLiveOperationStore()
  val body=org.json.JSONObject().put("gift_id","gift-a").put("idempotency_key","original-key").put("session_id","old-session")
  store.save("room:p:gift",org.json.JSONObject().put("visit","old-visit").put("session","old-session").put("name","Original").put("price",5).put("body",body).toString())
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject {
    assertEquals("/visual-live/visits/old-visit/gifts",path)
    assertEquals("original-key",body!!.getString("idempotency_key"));assertEquals("old-session",body.getString("session_id"))
    return org.json.JSONObject().put("charge_id","charge").put("event_id","event")
   }
  }
  recoverPendingLiveGifts(gateway,store)
  assertNull(store.read("room:p:gift"))
  val receipt=org.json.JSONObject(store.read("room:p:gift-receipt:original-key")!!)
  assertEquals(5L,receipt.getLong("price"));assertEquals("Original",receipt.getString("name"))
 }
 @Test fun unknownGiftRecoveryPreservesOriginalPendingRequest()=kotlinx.coroutines.runBlocking {
  val store=MemoryLiveOperationStore();val raw=org.json.JSONObject().put("visit","old").put("body",org.json.JSONObject().put("gift_id","a").put("idempotency_key","k")).toString();store.save("room:p:gift",raw)
  val gateway=object:yumo.achat.core.live.LiveGateway {
   override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject=throw yumo.achat.core.live.LiveServiceException("HTTP_503",503)
  }
  try{recoverPendingLiveGifts(gateway,store);fail("Expected unknown result")}catch(_:yumo.achat.core.live.LiveServiceException){}
  assertEquals(raw,store.read("room:p:gift"))
 }
}
