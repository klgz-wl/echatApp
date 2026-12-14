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
  var ended=false
  val instances=mutableMapOf<String,String>()
  override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject=when {
   path.endsWith("/visits")->enterFailure?.let{throw it}?:JSONObject().put("visit_id","visit").put("room_id","room").put("client_instance_id",body!!.getString("client_instance_id")).put("server_time","2026-11-27T00:00:00Z").put("routine_assets",JSONArray().put(asset()))
   path.endsWith("/heartbeat")->JSONObject().put("client_instance_id",body!!.getString("client_instance_id")).put("visit_status","active").put("server_time","2026-11-27T00:00:00Z")
   path.contains("/snapshot?")->JSONObject().put("next_seq",1).put("events",JSONArray()).put("routine_revision",0).put("routine_assets",JSONArray().put(asset()))
   path.contains("/action-queue?")->JSONObject().put("generation","123e4567-e89b-12d3-a456-426614174000").put("revision",0).put("prepare",JSONArray())
   path.contains("/gifts?scope=")->JSONObject().put("gifts",JSONArray().put(JSONObject().put("id",path.substringAfter("scope=")).put("name","Gift").put("price",5).put("scope",path.substringAfter("scope="))))
   path.endsWith("/messages")->JSONObject().put("message_id","message")
   path.endsWith("/gifts")->if(failGift)throw giftFailure else JSONObject().put("charge_id","charge").put("event_id","event")
   path.endsWith("/quotes")->JSONObject().put("quote_id","quote").put("revision",1).put("minute_price",5).put("initial_minutes",3).put("time_cost",15).put("gift_cost",0).put("total",15).put("expires_at","2030-01-01T00:00:00Z")
   path.endsWith("/intents")->JSONObject().put("status",if(waiting)"waiting_funds"else"completed").put("intent_id","intent").put("expires_at","2030-01-01T00:00:00Z").apply{if(!waiting)put("session",session())}
   path.endsWith("/cancel")->JSONObject().put("status","cancelled")
   path.endsWith("/play-instances")->JSONObject().put("play_instance_id",instances.getOrPut(body!!.getString("idempotency_key")){"instance-${instances.size}"}).put("asset_version_id","asset").put("issued_at","2026-11-27T00:00:00Z").put("media_grant","grant").put("valid_until","2026-11-27T00:03:00Z")
   path.contains("/media/")->JSONObject().put("url","https://media.example/private").put("expires_at","2026-11-27T00:03:00Z")
   path.endsWith("/playback")->JSONObject().put("session_id","session").put("accepted_through",body!!.getJSONArray("entries").length()).put("next_expected_seq",body.getJSONArray("entries").length()+1).put("highest_received_seq",body.getJSONArray("entries").length()).put("unknown_tail",!body.has("last_started_seq")).put("missing_seq_ranges",JSONArray())
   path.endsWith("/end")->JSONObject().put("status","ended").also{ended=true}
   path.endsWith("/private/sessions/session")->session().put("status",if(ended)"ended"else"active")
   else->error("Unexpected request")
  }
  fun session()=JSONObject().put("id","session").put("status","active").put("minute_price",5).put("initial_minutes",3).put("server_time","2026-11-27T00:00:00Z").put("paid_until","2026-11-27T00:03:00Z").put("routine_assets",JSONArray().put(asset()))
  fun asset()=JSONObject().put("asset_version_id","asset").put("duration_ms",8000).put("media_url","https://media.example/private-url")
 }
 @Test fun giftRetryKeepsDigestAndNeverReportsOriginalKeyOrComment()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api()
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"},{true}))
   room.enter();room.sendComment("secret comment");room.openGifts();room.sendGift("public");api.failGift=false;room.sendGift("public")
   val gifts=events.values.filter{it.first=="live_gift_result"}.map{it.second}
   assertEquals(listOf("unknown","accepted"),gifts.map{it["status"]})
   assertEquals(gifts.first()["request_id"],gifts.last()["request_id"])
   assertTrue(gifts.first()["request_id"].toString().matches(Regex("[0-9a-f]{64}")))
   assertTrue(events.values.none{it.second.values.any{v->v.toString().contains("secret comment")||v.toString().contains("https://")}})
   assertEquals(14L,events.values.single{it.first=="live_comment_result"}.second["text_length"])
   assertEquals("success",events.values.single{it.first=="live_room_enter_result"}.second["status"])
  }finally{scope.cancel()}
 }
 @Test fun transportFailureCannotPretendAuthoritativeDisabledOrInsufficient()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api().apply{enterFailure=LiveServiceException("LIVE_DISABLED",503)}
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"},{true}),source="home")
   room.enter()
   assertEquals("unknown",events.values.single{it.first=="live_room_enter_result"}.second["status"])
   api.enterFailure=null;room.retry();room.openGifts();api.giftFailure=LiveServiceException("INSUFFICIENT_BALANCE",503);room.sendGift("public")
   val gift=events.values.single{it.first=="live_gift_result"}.second
   assertEquals("unknown",gift["status"]);assertEquals("unknown",gift["fail_reason"])
   assertEquals("home",gift["source"])
  }finally{scope.cancel()}
 }
 @Test fun recoveryUnknownNetworkFailureKeepsOriginalGiftAndReportsSanitizedResult()=runBlocking {
  val events=Events();val store=MemoryLiveOperationStore()
  store.save("room:persona:client:gift",JSONObject().put("visit","visit").put("price",5).put("body",JSONObject().put("gift_id","public").put("idempotency_key","original-key")).toString())
  val api=Api().apply{giftFailure=IllegalStateException("https://sensitive.example/Bearer secret")}
  try{recoverPendingLiveGifts(api,store,LiveAnalytics(events,{"user"},{true}));fail()}catch(_:IllegalStateException){}
  val value=events.values.single().second
  assertEquals("unknown",value["status"]);assertTrue(store.keys().contains("room:persona:client:gift"))
  assertFalse(value.values.any{it.toString().contains("secret")||it.toString().contains("original-key")})
 }
 @Test fun recoveryCancellationAndLateClosureKeepOriginalRequestAndStableTerminalDedupe()=runBlocking {
  val events=Events();val store=MemoryLiveOperationStore();val api=Api().apply{waiting=true}
  val analytics=LiveAnalytics(events,{"user"},{true});val prefix="room:persona:client"
  store.save("$prefix:confirm",JSONObject().put("visit_id","visit").put("idempotency_key","original-key").toString())
  recoverLiveOperations(api,store,analytics)
  val cancel=events.values.single{it.first=="live_private_end_result"}.second
  assertEquals("cancelled",cancel["status"]);assertEquals(liveRequestId("original-key"),cancel["request_id"])
  store.save("$prefix:session","session");store.save("$prefix:confirm-state",JSONObject().put("key","original-key").toString())
  finishLiveClosure(api,store,prefix,"session",JSONArray(),analytics)
  finishLiveClosure(api,store,prefix,"session",JSONArray(),analytics)
  assertEquals(1,events.values.count{it.first=="live_private_end_result"&&it.second["status"]=="ended"})
  assertEquals(1,events.values.count{it.first=="live_private_result"&&it.second["status"]=="ended"})
  assertEquals(liveRequestId("original-key"),events.values.single{it.first=="live_private_end_result"&&it.second["status"]=="ended"}.second["request_id"])
 }
 @Test fun privateNativeFactsKeepInstanceDedupeThroughRetryAndOwnerRevocation()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val api=Api();var owner=true
   val room=LiveRoomController(api,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"},{owner}))
   room.enter();room.openQuote();room.confirmPrivate();delay(2050)
   val first=room.state.media!!.version
   assertTrue(events.values.none{it.first=="live_private_room_enter"})
   room.mediaStarted(first);room.mediaStarted(first);room.mediaFailed(first);room.retry()
   val retry=room.state.media!!.version
   room.mediaStarted(retry);room.mediaEnded(retry)
   val entered=events.values.single{it.first=="live_private_room_enter"}.second
   assertEquals("persona",entered["anchor_id"])
   assertEquals("session",entered["live_session_id"])
   assertFalse(entered.containsKey("prepay_coin"))
   assertFalse(entered.containsKey("balance_after"))
   val facts=events.values.filter{it.first=="live_playback"&&it.second["room_mode"]=="private"}
   assertEquals(listOf("started","failed","completed"),facts.map{it.second["status"]})
   assertEquals(1,facts.map{it.second["play_instance_id"]}.distinct().size)
   assertEquals(1,facts.map{it.second["request_id"]}.distinct().size)
   assertTrue(facts.all{it.second["request_id"].toString().matches(Regex("[0-9a-f]{64}"))})
   owner=false;room.state.media?.let{room.mediaStarted(it.version);room.mediaFailed(it.version)}
   assertEquals(3,events.values.count{it.first=="live_playback"&&it.second["room_mode"]=="private"})
  }finally{scope.cancel()}
 }
 @Test fun publicNativeStartedDedupesAndStaleCallbackDoesNotEmit()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val events=Events();val room=LiveRoomController(Api(),scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100},analytics=LiveAnalytics(events,{"user"},{true}))
   room.enter();val version=room.state.media!!.version
   assertTrue(events.values.none{it.first=="live_playback"})
   room.mediaStarted(version-1);room.mediaStarted(version);room.mediaStarted(version)
   assertEquals(1,events.values.count{it.first=="live_playback"&&it.second["status"]=="started"})
  }finally{scope.cancel()}
 }
}
