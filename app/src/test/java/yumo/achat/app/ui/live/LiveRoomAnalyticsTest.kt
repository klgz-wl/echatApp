package yumo.achat.app.ui.live

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.live.LiveGateway
import yumo.achat.core.live.LiveServiceException

class LiveRoomAnalyticsTest {
 private class Events:EventTracker {
  val values=mutableListOf<Pair<String,Map<String,Any>>>()
  private val once=mutableSetOf<String>()
  override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){if(onceKey==null||once.add(onceKey))values+=name to parameters}
 }
 private class Api:LiveGateway {
  var failGift=true
  var giftFailure:Exception=LiveServiceException("HTTP_503",503)
  var enterFailure:Exception?=null
  var waiting=false
  var intentFailure:Exception?=null
  var ended=false
  var paidUntil="2026-11-27T00:03:00Z"
  var endReason=""
  var onlineCount:Long?=null
  var snapshotEvents=JSONArray()
  var snapshotReads=0
  val instances=mutableMapOf<String,String>()
  override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject=when {
   path.endsWith("/visits")->enterFailure?.let{throw it}?:JSONObject().put("visit_id","visit").put("room_id","room").put("client_instance_id",body!!.getString("client_instance_id")).put("server_time","2026-11-27T00:00:00Z").put("routine_assets",JSONArray().put(asset())).apply{onlineCount?.let{put("audience",JSONObject().put("display_count",it))}}
   path.endsWith("/heartbeat")->JSONObject().put("client_instance_id",body!!.getString("client_instance_id")).put("visit_status","active").put("server_time","2026-11-27T00:00:00Z")
   path.contains("/snapshot?")->JSONObject().also{snapshotReads++}.put("next_seq",snapshotEvents.length()+1).put("events",JSONArray((0 until snapshotEvents.length()).filter{snapshotEvents.getJSONObject(it).getLong("seq")>path.substringAfter("after_seq=").toLong()}.map{snapshotEvents.getJSONObject(it)})).put("routine_revision",0).put("routine_assets",JSONArray().put(asset()))
   path.contains("/action-queue?")->JSONObject().put("generation","123e4567-e89b-12d3-a456-426614174000").put("revision",0).put("prepare",JSONArray())
   path.contains("/gifts?scope=")->JSONObject().put("gifts",JSONArray().put(JSONObject().put("id",path.substringAfter("scope=")).put("name","Gift").put("price",5).put("scope",path.substringAfter("scope="))))
   path.endsWith("/messages")->JSONObject().put("message_id","message")
   path.endsWith("/gifts")->if(failGift)throw giftFailure else JSONObject().put("charge_id","charge").put("event_id","event")
   path.endsWith("/quotes")->JSONObject().put("quote_id","quote").put("revision",1).put("minute_price",5).put("initial_minutes",3).put("time_cost",15).put("gift_cost",0).put("total",15).put("expires_at","2030-01-01T00:00:00Z")
   path.endsWith("/intents")->intentFailure?.let{throw it}?:JSONObject().put("status",if(waiting)"waiting_funds"else"completed").put("intent_id","intent").put("expires_at","2030-01-01T00:00:00Z").apply{if(!waiting){put("session",session());put("balance_before",15);put("charged_amount",15);put("balance_after",0)}}
   path.endsWith("/cancel")->JSONObject().put("status","cancelled")
   path.endsWith("/play-instances")->JSONObject().put("play_instance_id",instances.getOrPut(body!!.getString("idempotency_key")){"instance-${instances.size}"}).put("asset_version_id","asset").put("issued_at","2026-11-27T00:00:00Z").put("media_grant","grant").put("valid_until","2026-11-27T00:03:00Z")
   path.contains("/media/")->JSONObject().put("url","https://media.example/private").put("expires_at","2026-11-27T00:03:00Z")
   path.endsWith("/playback")->JSONObject().put("session_id","session").put("accepted_through",body!!.getJSONArray("entries").length()).put("next_expected_seq",body.getJSONArray("entries").length()+1).put("highest_received_seq",body.getJSONArray("entries").length()).put("unknown_tail",!body.has("last_started_seq")).put("missing_seq_ranges",JSONArray())
   path.endsWith("/end")->JSONObject().put("status","ended").also{ended=true}
   path.endsWith("/private/sessions/session")->session().put("status",if(ended)"ended"else"active")
   else->error("Unexpected request")
  }
  fun session()=JSONObject().put("id","session").put("status","active").put("minute_price",5).put("initial_minutes",3).put("server_time","2026-11-27T00:00:00Z").put("paid_until",paidUntil).put("reason",endReason).put("routine_assets",JSONArray().put(asset()))
  fun asset()=JSONObject().put("asset_version_id","asset").put("duration_ms",8000).put("media_url","https://media.example/private-url")
 }
 @Test fun transportUnknownDoesNotFabricateFailureAndCommentIsSanitized()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api()
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   room.enter();room.rendered();room.rendered();room.sendComment("secret comment");room.openGifts();room.sendGift("public")
   assertEquals(1,events.values.count{it.first=="live_room_view"})
   assertEquals(14L,events.values.single{it.first=="live_danmaku_send"}.second["danmaku_len"])
   assertTrue(events.values.none{it.first=="live_gift_send_fail"||it.first=="live_gift_send_success"})
   assertTrue(events.values.none{it.second.values.any{v->v.toString().contains("secret comment")||v.toString().contains("https://")}})
  }finally{scope.cancel()}
 }
 @Test fun publicPlaybackRequiresCurrentNativeCallbackAndDedupes()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();var owner=true
   val room=LiveRoomController(Api(),scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"},{owner}))
   room.enter();val version=room.state.media!!.version
   assertTrue(events.values.none{it.first=="live_normal_video_play"})
   room.mediaStarted(version-1);room.mediaStarted(version);room.mediaStarted(version)
   assertEquals(1,events.values.count{it.first=="live_normal_video_play"})
   owner=false;room.toggleMute()
   assertTrue(events.values.none{it.first=="live_mute_click"})
  }finally{scope.cancel()}
 }
 @Test fun privateEntryRequiresRealNativeStartAndKeepsHomeOrigin()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events()
   val room=LiveRoomController(Api(),scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}),source="home")
   room.enter();room.rendered()
   assertEquals("home_feed",events.values.single{it.first=="live_room_view"}.second["source"])
   room.openQuote(100);room.confirmPrivate()
   withTimeout(4000){while(!room.state.privateActive || room.state.media==null)delay(10)}
   assertTrue(events.values.none{it.first=="live_private_room_enter"})
   val upfront=events.values.single{it.first=="live_private_room_period_charge"}.second
   assertEquals(0L,upfront["minute_index"]);assertEquals(15L,upfront["charge_coin"])
   val version=room.state.media!!.version
   room.mediaStarted(version-1);room.mediaStarted(version);room.mediaStarted(version)
   val entered=events.values.single{it.first=="live_private_room_enter"}.second
   assertEquals("private",entered["room_type"])
   assertEquals(15L,entered["prepay_coin"]);assertEquals(15L,entered["cost_coin"])
   assertEquals(upfront["consume_id"],entered["consume_id"])
   assertEquals(1,events.values.count{it.first=="live_private_room_period_charge"})
   assertTrue(entered["consume_id"].toString().matches(Regex("[0-9a-f]{64}")))
   assertEquals(1,events.values.count{it.first=="live_private_room_enter"})
   assertEquals(0L,entered["balance_after"])
  }finally{scope.cancel()}
 }
 private suspend fun enterPrivate(room:LiveRoomController,wallet:Long?=100) {
  room.enter();room.openQuote(wallet);room.confirmPrivate(wallet)
  withTimeout(4000){while(!room.state.privateActive||room.state.media==null)delay(10)}
  room.mediaStarted(room.state.media!!.version)
 }
 @Test fun authorizationExtensionsNeverRepeatOriginalUpfrontChargeAndRunoutMatchesSession()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val api=Api();val events=Events()
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   enterPrivate(room)
   api.paidUntil="2026-11-27T00:05:00Z";room.retry();room.retry()
   api.paidUntil="2026-11-27T00:04:00Z";room.retry()
   val charges=events.values.filter{it.first=="live_private_room_period_charge"}.map{it.second}
   assertEquals(listOf(0L),charges.map{it["minute_index"]})
   assertEquals(listOf(15L),charges.map{it["cost_coin"]})
   assertEquals(1,charges.map{it["consume_id"]}.toSet().size)
   assertTrue(charges.all{it["balance_after"]==0L})
   assertTrue(charges.all{it["live_session_id"]=="session"&&it["charge_result"]=="success"})
   fun ended(seq:Int,session:String)=JSONObject().put("seq",seq).put("event_id","end-$seq").put("room_id","room").put("payload_version",1).put("kind","private_ended").put("payload",JSONObject().put("session_id",session).put("reason","balance_insufficient"))
   api.snapshotEvents=JSONArray().put(ended(1,"foreign"));room.retry()
   assertTrue(events.values.none{it.first=="live_private_room_balance_runout"});assertTrue(room.state.privateActive)
   api.snapshotEvents.put(ended(2,"session"));room.retry()
   val runout=events.values.single{it.first=="live_private_room_balance_runout"}.second
   assertEquals("session",runout["live_session_id"]);assertEquals(100L,runout["last_balance"])
  }finally{scope.cancel()}
 }
 @Test fun waitingAndUnknownOriginalIntentNeverEmitCharge()=runBlocking {
  listOf(false,true).forEach{unknown->
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
   try {
    val api=Api().apply{waiting=true;if(unknown)intentFailure=LiveServiceException("HTTP_503",503)}
    val events=Events()
    val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
    room.enter();room.openQuote(100);room.confirmPrivate()
    assertTrue(events.values.none{it.first=="live_private_room_period_charge"||it.first=="live_private_room_enter"})
   }finally{scope.cancel()}
  }
 }
 @Test fun failedAmountStorageNeverBlocksNativePrivatePlayback()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backing=MemoryLiveOperationStore()
   val store=object:LiveOperationStore by backing {override fun save(key:String,value:String){if(key.contains(":amount:"))error("disk unavailable");backing.save(key,value)}}
   val api=Api();val events=Events()
   val room=LiveRoomController(api,scope,store,"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   enterPrivate(room)
   assertTrue(room.state.privateActive);assertNotNull(room.state.media)
   assertEquals(1,events.values.count{it.first=="live_private_room_enter"})
   api.paidUntil="2026-11-27T00:04:00Z";room.retry()
   assertTrue(room.state.privateActive);assertNotNull(room.state.media)
  }finally{scope.cancel()}
 }
 @Test fun acceptedGiftMetadataMustMatchSelectedAssetAndOriginalReceipt()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val api=Api().apply{failGift=false};val events=Events()
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   room.enter()
   val payload=JSONObject().put("gift_id","public").put("charge_id","charge").put("asset_version_id","asset-A")
   api.snapshotEvents.put(JSONObject().put("seq",1).put("event_id","event").put("room_id","room").put("payload_version",1).put("kind","public_action").put("payload",payload))
   room.openGifts();room.sendGift("public")
   assertNull(room.giftVideo("event",JSONObject().put("asset_version_id","asset-B")))
   assertEquals("public",room.giftVideo("event",JSONObject().put("asset_version_id","asset-A")))
   assertNull(room.giftVideo("other-event",payload))
   payload.put("charge_id","foreign-charge")
   assertNull(room.giftVideo("event",JSONObject().put("asset_version_id","asset-A")))
   assertTrue(events.values.none{it.first=="live_gift_video_play"})
  }finally{scope.cancel()}
 }
 @Test fun acceptedGiftReceiptReportsSuccessWithoutInventingDebit()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api().apply{failGift=false}
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   room.enter();room.openGifts();room.sendGift("public")
   val success=events.values.single{it.first=="live_gift_send_success"}.second
   assertEquals("public",success["gift_id"])
   assertEquals("charge",success["charge_id"])
   assertTrue(success["request_id"].toString().matches(Regex("[0-9a-f]{64}")))
   assertFalse(success.containsKey("cost_coin"));assertFalse(success.containsKey("gift_cost"))
   assertTrue(events.values.all{yumo.achat.core.analytics.SpreadsheetEventCatalog.accepts(it.first)})
  }finally{scope.cancel()}
 }
 @Test fun giftRechargeKeepsOriginalSceneAndReportsOnlyOpenedFulfilledReturnOnce()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api().apply{giftFailure=LiveServiceException("INSUFFICIENT_BALANCE",402)}
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   room.enter();room.openGifts();room.giftSelected("public",2);room.sendGift("public")
   assertTrue(room.state.requiresRecharge)
   val check=events.values.single{it.first=="live_balance_check"}.second
   assertEquals("public_gift",check["scene_type"]);assertEquals(2L,check["user_coin"])
   room.rechargeReturned("not-opened")
   assertTrue(events.values.none{it.first=="live_coin_buy_back"})
   room.rechargeOpened()
   val redirect=events.values.single{it.first=="live_redirect_coin_shop"}.second
   assertEquals(3L,redirect["gap_coin"]);assertEquals("room",redirect["room_id"])
   room.rechargeReturned("original-order");room.rechargeReturned("original-order")
   val back=events.values.single{it.first=="live_coin_buy_back"}.second
   assertEquals("public_gift",back["scene_type"]);assertFalse(back.containsKey("added_coin"))
  }finally{scope.cancel()}
 }
 @Test fun privateEntryQuoteChecksKnownBalanceAndBackgroundCannotCountReturn()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events()
   val room=LiveRoomController(Api(),scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
   room.enter();room.openQuote(4)
   assertFalse(room.state.requiresRecharge)
   assertTrue(events.values.none{it.first=="live_balance_check"})
   room.confirmPrivate(4)
   assertTrue(room.state.requiresRecharge)
   assertEquals("enter_private_room",events.values.single{it.first=="live_balance_check"}.second["scene_type"])
   room.rechargeOpened();room.setForeground(false);room.rechargeReturned("order")
   assertTrue(events.values.none{it.first=="live_coin_buy_back"})
   room.setForeground(true);room.rechargeReturned("order")
   assertEquals(1,events.values.count{it.first=="live_coin_buy_back"})
  }finally{scope.cancel()}
 }
 @Test fun recoveryRetainsUncertainBusinessReceiptWithoutCustomAnalytics()=runBlocking {
  val events=Events();val store=MemoryLiveOperationStore()
  store.save("room:persona:client:gift",JSONObject().put("visit","visit").put("price",5).put("body",JSONObject().put("gift_id","public").put("idempotency_key","original-key")).toString())
  val api=Api().apply{giftFailure=IllegalStateException("secret")}
  try{recoverPendingLiveGifts(api,store,LiveAnalytics(events,{"user"}));fail()}catch(_:IllegalStateException){}
  assertTrue(store.keys().contains("room:persona:client:gift"));assertTrue(events.values.isEmpty())
 }
 @Test fun runoutUsesLatestKnownRoomCachePreservesZeroAndOmitsUnknown()=runBlocking {
  for(balance in listOf<Long?>(7L,0L,null)) {
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
   try {
    val api=Api();val events=Events()
    val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
    enterPrivate(room,null)
    room.cacheWalletBalance(balance);room.cacheWalletBalance(null);room.cacheWalletBalance(-1)
    fun ended(seq:Int,session:String)=JSONObject().put("seq",seq).put("event_id","cached-end-$seq").put("room_id","room").put("payload_version",1).put("kind","private_ended").put("payload",JSONObject().put("session_id",session).put("reason","balance_insufficient"))
    api.snapshotEvents=JSONArray().put(ended(1,"foreign"));room.retry()
    assertTrue(events.values.none{it.first=="live_private_room_balance_runout"})
    api.snapshotEvents.put(ended(2,"session"));room.retry();room.retry()
    val reports=events.values.filter{it.first=="live_private_room_balance_runout"}
    assertEquals(1,reports.size)
    if(balance==null)assertFalse(reports.single().second.containsKey("last_balance"))else assertEquals(balance,reports.single().second["last_balance"])
    room.close()
   }finally{scope.cancel()}
  }
 }
 @Test fun anchorExposureOmitsUnknownOnlineCountAndPreservesActualZero()=runBlocking {
  for(count in listOf<Long?>(null,0L,27L)) {
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
   try {
    val api=Api().apply{onlineCount=count};val events=Events()
    val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"}))
    room.enter();room.rendered()
    val properties=events.values.single{it.first=="live_room_anchor_expose"}.second
    if(count==null)assertFalse(properties.containsKey("online_count"))else assertEquals(count,properties["online_count"])
    room.close()
   }finally{scope.cancel()}
  }
 }
 @Test fun confirmedPrivateDebitInvalidatesWalletBeforeNativeEntryAndDoesNotRepeatOnSessionRefresh()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();var wallet:Long?=3600;var changes=0
   val analytics=LiveAnalytics(events,{"user"},knownWallet={wallet})
   val room=LiveRoomController(Api(),scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=analytics,walletChanged={wallet=null;changes++})
   enterPrivate(room,3600)
   assertEquals(1,changes);assertNull(wallet)
   room.rendered()
   assertFalse(events.values.last{it.first=="live_room_view"}.second.containsKey("user_coin"))
   wallet=3525
   analytics.event("live_private_gift_click",mapOf("user_coin" to 3600L,"gift_id" to "gift"))
   assertEquals(3525L,events.values.last().second["user_coin"])
   room.retry();room.retry();assertEquals(1,changes)
   room.close()
  }finally{scope.cancel()}
 }
}
