package yumo.achat.app.ui.live

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.live.LiveGateway
import yumo.achat.core.live.LiveServiceException

class LiveRoomFlowTest {
 private class Backend:LiveGateway {
  val calls=mutableListOf<Pair<String,JSONObject?>>()
  var blockIntent:CompletableDeferred<Unit>?=null
  var intentFailure:LiveServiceException?=null
  var insufficient=false
  var waiting=false
  var quoteExpires="2030-01-01T00:00:00Z"
  var heartbeatFailures=0
  var reportFails=false
  var visitFailure=false
  var blockVisit:CompletableDeferred<Unit>?=null
  var giftUnknown=false
  var secondPublic=false
  var ended=false
  var ignoreGiftCancellation=false
  var blockNextSession:CompletableDeferred<Unit>?=null
  var blockNextMedia:CompletableDeferred<Unit>?=null
  var commentEvents=JSONArray()
  var messageFailure=false
  var snapshotFailure=false
  var blockGift:CompletableDeferred<Unit>?=null
  override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
   calls+=path to body?.let{JSONObject(it.toString())}
   return when {
    path.endsWith("/visits")->{blockVisit?.await();if(visitFailure)throw LiveServiceException("LIVE_DISABLED",409);JSONObject().put("visit_id","visit").put("room_id","room").put("client_instance_id",body!!.getString("client_instance_id")).put("server_time","2026-11-27T00:00:00Z").put("routine_assets",JSONArray().put(asset(false)))
    }
    path.endsWith("/heartbeat")-> {if(heartbeatFailures>0){heartbeatFailures--;throw LiveServiceException("LIVE_NETWORK_ERROR")};JSONObject().put("client_instance_id",body!!.getString("client_instance_id")).put("visit_status","active").put("server_time","2026-11-27T00:00:00Z")}
    path.contains("/snapshot?")->{if(snapshotFailure)error("snapshot offline");JSONObject().put("next_seq",commentEvents.length()+1).put("events",JSONArray((0 until commentEvents.length()).map{commentEvents.getJSONObject(it)}.filter{it.getLong("seq")>path.substringAfter("after_seq=").toLong()})).put("routine_revision",0).put("routine_assets",JSONArray().put(asset(false)))}
    path.endsWith("/messages")->{if(messageFailure)error("send offline");snapshotFailure=true;JSONObject().put("message_id","sent-1")}
    path.contains("/action-queue?")->JSONObject().put("generation","123e4567-e89b-12d3-a456-426614174000").put("revision",0).put("prepare",JSONArray())
    path.contains("/gifts?scope=")->{val scope=path.substringAfter("scope=");JSONObject().put("gifts",JSONArray().put(JSONObject().put("id",scope).put("name",scope).put("price",5).put("scope",scope).put("icon","https://media.example/$scope.png")).apply{if(secondPublic&&scope=="public")put(JSONObject().put("id","public-b").put("name","B").put("price",99).put("scope","public"))})}
    path.endsWith("/quotes")->JSONObject().put("quote_id","quote").put("revision",1).put("minute_price",5).put("initial_minutes",3).put("time_cost",15).put("gift_cost",0).put("total",15).put("expires_at",quoteExpires)
    path.endsWith("/intents")->{blockIntent?.await();intentFailure?.let{throw it};if(waiting)JSONObject().put("status","waiting_funds").put("intent_id","intent").put("expires_at","2030-01-01T00:00:00Z") else JSONObject().put("status","completed").put("intent_id","intent").put("expires_at","2030-01-01T00:00:00Z").put("session",session())}
    path.endsWith("/gifts")->{if(ignoreGiftCancellation)withContext(NonCancellable){blockGift?.await()}else blockGift?.await();if(giftUnknown)throw LiveServiceException("HTTP_503",503);if(insufficient)throw LiveServiceException("INSUFFICIENT_BALANCE",402);JSONObject().put("charge_id","charge").put("event_id","event")}
    path.endsWith("/play-instances")->JSONObject().put("play_instance_id","instance").put("asset_version_id","asset").put("issued_at","2026-11-27T00:00:00Z").put("media_grant","grant").put("valid_until","2026-11-27T00:03:00Z")
    path.contains("/media/")->{val media=JSONObject().put("url","https://media.example/video.mp4").put("expires_at","2026-11-27T00:03:00Z");val gate=blockNextMedia;blockNextMedia=null;if(gate!=null)withContext(NonCancellable){gate.await()};media}
    path.endsWith("/playback")-> {if(reportFails)throw LiveServiceException("HTTP_503",503);JSONObject().put("session_id","session").put("accepted_through",body!!.getJSONArray("entries").length()).put("next_expected_seq",body.getJSONArray("entries").length()+1).put("highest_received_seq",body.getJSONArray("entries").length()).put("unknown_tail",!body.has("last_started_seq")).put("missing_seq_ranges",JSONArray())}
    path.endsWith("/cancel")->JSONObject().put("status","cancelled")
    path.endsWith("/end")->{ended=true;JSONObject().put("status","ended")}
    path.endsWith("/private/sessions/session")->{val snapshot=session().put("status",if(ended)"ended"else"active");val gate=blockNextSession;blockNextSession=null;if(gate!=null)withContext(NonCancellable){gate.await()};snapshot}
    else->error("Unexpected path $path")
   }
  }
  private fun asset(private:Boolean)=JSONObject().put("asset_version_id","asset").put("duration_ms",8000).apply{if(!private)put("media_url","https://media.example/video.mp4")}
  private fun session()=JSONObject().put("id","session").put("status","active").put("minute_price",5).put("initial_minutes",3).put("server_time","2026-11-27T00:00:00Z").put("paid_until","2026-11-27T00:03:00Z").put("routine_assets",JSONArray().put(asset(true)))
 }
 private fun controller(backend:Backend,scope:CoroutineScope)=LiveRoomController(backend,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={100L})
 @Test fun retryAfterFirstHeartbeatFailureRestoresPublicRoomAndPolling()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{heartbeatFailures=1};val room=controller(backend,scope)
   room.enter();delay(20)
   assertEquals(LiveRoomPhase.ERROR,room.state.phase);assertNotNull(room.state.visitId)
   room.retry();delay(20)
   assertEquals(LiveRoomPhase.PUBLIC,room.state.phase);assertNull(room.state.error)
   assertNotNull(room.state.media)
   val heartbeats=backend.calls.count{it.first.endsWith("/heartbeat")}
   delay(yumo.achat.app.BuildConfig.LIVE_HEARTBEAT_MS.toLong()+100)
   assertTrue(backend.calls.count{it.first.endsWith("/heartbeat")}>heartbeats)
   assertEquals(1,backend.calls.count{it.first.endsWith("/visits")})
  }finally{scope.cancel()}
 }
 @Test fun rejectedEntryRetryResetsFailureBeforeWaitingForResponse()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{visitFailure=true};val room=controller(backend,scope)
   room.enter();delay(20)
   assertEquals("LIVE_DISABLED",room.state.error)
   assertEquals(LiveRoomPhase.ERROR,room.state.phase)
   backend.visitFailure=false;backend.blockVisit=CompletableDeferred()
   room.retry();yield()
   assertEquals(LiveRoomPhase.LOADING,room.state.phase)
   assertNull(room.state.error)
   backend.blockVisit!!.complete(Unit);delay(20)
   assertEquals(LiveRoomPhase.PUBLIC,room.state.phase)
   assertNotNull(room.state.media);assertNull(room.state.error)
   val requests=backend.calls.filter{it.first.endsWith("/visits")}.map{it.second!!.getString("idempotency_key")}
   assertEquals(1,requests.distinct().size)
  }finally{scope.cancel()}
 }
 @Test fun privateGiftReceiptShowsOwnGiftEvenWhenSnapshotFails()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope)
   room.enter();room.openQuote();room.confirmPrivate();delay(2100)
   assertTrue(room.state.privateActive)
   room.openGifts(true)
   backend.giftUnknown=true;room.sendGift("private");delay(20)
   assertTrue(room.state.messages.isEmpty())
   backend.giftUnknown=false;backend.snapshotFailure=true
   room.sendGift("private");delay(20)
   val gift=room.state.messages.single()
   assertTrue(gift.own);assertTrue(gift.gift)
   assertEquals("private",gift.text)
   assertEquals("https://media.example/private.png",gift.giftIcon)
   assertEquals("private",gift.giftScope)
   assertFalse(room.state.giftPanelVisible)
   backend.snapshotFailure=false
   fun notice(id:String,seq:Int)=JSONObject().put("event_id",id).put("room_id","room").put("seq",seq).put("payload_version",1).put("kind","gift_notice").put("payload",JSONObject().put("session_id","session").put("gift_id","private").put("gift_name","private").put("sender_display_name","Other"))
   backend.commentEvents=JSONArray().put(notice("event",1)).put(notice("other",2))
   room.retry();delay(20)
   assertNull(room.state.error)
   assertEquals(listOf(gift),room.state.messages)
  }finally{scope.cancel()}
 }
 @Test fun privateRoomOnlyShowsAcceptedOwnCommentsAndDeduplicatesEcho()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend()
   fun event(id:String,seq:Int,session:String="",messageId:String=id)=JSONObject().put("event_id",id).put("room_id","room").put("seq",seq).put("payload_version",1).put("kind","comment").put("payload",JSONObject().put("message_id",messageId).put("session_id",session).put("name","Other").put("text","Hello"))
   backend.commentEvents=JSONArray().put(event("public",1))
   val room=controller(backend,scope);room.enter();delay(20)
   assertEquals(1,room.state.messages.size)
   room.openQuote();delay(20);room.confirmPrivate();delay(2100)
   assertTrue(room.state.privateActive)
   assertTrue(room.state.messages.isEmpty())
   backend.messageFailure=true;room.sendComment("Mine");delay(20)
   assertTrue(room.state.messages.isEmpty())
   backend.messageFailure=false;room.sendComment("Mine");delay(20)
   assertEquals(listOf("Mine"),room.state.messages.map{it.text})
   backend.snapshotFailure=false
   backend.commentEvents.put(event("other",2,"session")).put(event("echo",3,"session","sent-1"))
   room.retry();delay(50)
   assertEquals(listOf("Mine"),room.state.messages.map{it.text})
  }finally{scope.cancel()}
 }
 @Test fun commentsUseProtocolSenderNameAndGiftsUseSenderDisplayName()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend()
   backend.commentEvents=JSONArray().put(JSONObject().put("event_id","e1").put("room_id","room").put("seq",1).put("payload_version",1).put("kind","comment").put("payload",JSONObject().put("name","Alice").put("text","Hello")))
    .put(JSONObject().put("event_id","e2").put("room_id","room").put("seq",2).put("payload_version",1).put("kind","gift_notice").put("payload",JSONObject().put("sender_display_name","Bob").put("gift_name","Rose")))
   val room=controller(backend,scope);room.enter();delay(20)
   assertEquals(listOf("Alice","Bob"),room.state.messages.map{it.name})
   assertFalse(room.state.messages.first().gift)
   assertTrue(room.state.messages.last().gift)
   assertEquals("Rose",room.state.messages.last().text)
  }finally{scope.cancel()}
 }
 @Test fun purchasedGiftKeepsCatalogImageAfterGiftSheetCloses()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();room.openGifts();delay(20)
   backend.commentEvents=JSONArray().put(JSONObject().put("event_id","gift-notice").put("room_id","room").put("seq",1).put("payload_version",1).put("kind","gift_notice").put("payload",JSONObject().put("gift_id","public").put("gift_name","Rose").put("sender_display_name","Bob")))
   room.sendGift("public");delay(20)
   assertTrue(room.state.gifts.isEmpty())
   assertEquals("https://media.example/public.png",room.state.messages.single().giftIcon)
   assertEquals("Rose",room.state.messages.single().text)
  }finally{scope.cancel()}
 }
 @Test fun loadingCatalogFillsMissingGiftImageWithoutChangingText()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend()
   backend.commentEvents=JSONArray().put(JSONObject().put("event_id","gift-notice").put("room_id","room").put("seq",1).put("payload_version",1).put("kind","gift_notice").put("payload",JSONObject().put("gift_id","public").put("gift_name","Rose").put("sender_display_name","Bob")))
   val room=controller(backend,scope);room.enter();delay(20)
   assertNull(room.state.messages.single().giftIcon)
   room.openGifts();delay(20)
   assertEquals("https://media.example/public.png",room.state.messages.single().giftIcon)
   assertEquals("Bob",room.state.messages.single().name)
  }finally{scope.cancel()}
 }
 @Test fun insufficientKnownBalanceRequiresPopupConfirmationBeforeRecharge()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();room.openQuote(0);delay(20)
   assertFalse(room.state.requiresRecharge);assertNotNull(room.state.quote)
   assertEquals(LiveRoomPhase.QUOTE,room.state.phase)
   room.confirmPrivate()
   assertTrue(room.state.requiresRecharge)
   assertFalse(backend.calls.any{it.first.endsWith("/intents")})
   room.rechargeSettled()
   assertFalse(room.state.requiresRecharge);assertEquals(LiveRoomPhase.QUOTE,room.state.phase)
   assertFalse(backend.calls.any{it.first.endsWith("/intents")})
   room.dismissQuote();assertEquals(LiveRoomPhase.PUBLIC,room.state.phase)
  }finally{scope.cancel()}
 }
 @Test fun rechargeReturnDiscardsOldInsufficientWalletUntilFreshConfirmation() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{waiting=true};val room=controller(backend,scope)
   room.enter();room.openQuote(0);room.confirmPrivate()
   assertTrue(room.state.requiresRecharge);assertFalse(backend.calls.any{it.first.endsWith("/intents")})
   room.rechargeSettled()
   assertEquals(LiveRoomPhase.QUOTE,room.state.phase)
   assertFalse(backend.calls.any{it.first.endsWith("/intents")})
   room.confirmPrivate() // No refreshed wallet yet: let the original backend decide.
   assertEquals(1,backend.calls.count{it.first.endsWith("/intents")})
  }finally{scope.cancel()}
 }
 @Test fun insufficientServerResponseOpensRechargeWithoutIntermediateError()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();room.openQuote();
   backend.intentFailure=LiveServiceException("INSUFFICIENT_BALANCE",402)
   room.confirmPrivate();delay(20)
   assertTrue(room.state.requiresRecharge);assertNull(room.state.error)
   assertEquals(LiveRoomPhase.WAITING_FUNDS,room.state.phase)
  }finally{scope.cancel()}
 }
 @Test fun acceptedCommentSignalsBeforeSnapshotAndFailureDoesNotSignal()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();delay(20)
   backend.messageFailure=true;room.sendComment("Hello");delay(20)
   assertEquals(0L,room.state.commentSentSerial)
   backend.messageFailure=false;room.sendComment("Hello");delay(20)
   assertEquals(1L,room.state.commentSentSerial)
   assertEquals("Hello",room.state.lastSentComment)
   assertNotNull(room.state.error) // Snapshot failed after the comment was accepted.
  }finally{scope.cancel()}
 }
 @Test fun differentControllersForSamePersonaNeverShareTheVisitLedgerPrefix(){
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val store=MemoryLiveOperationStore()
   val first=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   val second=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   assertNotEquals(first.ledgerPrefix,second.ledgerPrefix)
  }finally{scope.cancel()}
 }
 @Test fun lateActiveSessionAndMediaResponsesCannotReviveAnEndedPrivateRoom()=runBlocking {
  for(stage in listOf("session","media")){
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
   try {
    val backend=Backend();val room=controller(backend,scope)
    room.enter();room.openQuote();room.confirmPrivate();delay(2100)
    val gate=CompletableDeferred<Unit>()
    if(stage=="session")backend.blockNextSession=gate else backend.blockNextMedia=gate
    room.rechargeSettled();assertTrue(room.state.busy)
    room.confirmEnd()
    assertTrue(backend.calls.any{it.first.endsWith("/end")})
    assertEquals(LiveRoomPhase.ENDED,room.state.phase)
    gate.complete(Unit);yield()
    assertFalse(room.state.privateActive);assertNull(room.state.sessionId);assertNull(room.state.media)
    assertEquals(LiveRoomPhase.ENDED,room.state.phase)
   }finally{scope.cancel()}
  }
 }
 @Test fun heldPrivateRequestCannotDelayEndAndItsLateResponseCannotRepublishMedia()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope)
   room.enter();room.openQuote();room.confirmPrivate();delay(2100)
   room.openGifts(true);backend.blockGift=CompletableDeferred();backend.ignoreGiftCancellation=true;room.sendGift("private")
   room.confirmEnd()
   assertTrue(backend.calls.any{it.first.endsWith("/end")})
   assertNull(room.state.media)
   val closingPhase=room.state.phase
   backend.blockGift!!.complete(Unit);yield()
   assertFalse(room.state.privateActive);assertNull(room.state.sessionId);assertNull(room.state.media)
   assertEquals(closingPhase,room.state.phase)
  }finally{scope.cancel()}
 }
 @Test fun nativeDeadlineFailureRetainsOriginalTargetAndPlaybackPositionForRealRenewal()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();var elapsed=100L;val room=LiveRoomController(backend,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={elapsed})
   room.enter();room.openQuote();room.confirmPrivate();delay(2100)
   val target=room.state.media!!;room.mediaPosition(target.version,3500)
   elapsed=target.deadline;room.mediaFailed(target.version)
   assertNull(room.state.media)
   room.rechargeSettled()
   val renewed=room.state.media!!
   assertEquals(target.instanceId,renewed.instanceId);assertEquals(3500L,renewed.startPositionMillis);assertTrue(renewed.version>target.version)
  }finally{scope.cancel()}
 }
 @Test fun firstNativeStartedFactIsCommittedBeforeQueuedEndCanFreezeTail()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val store=MemoryLiveOperationStore();val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();room.openQuote();room.confirmPrivate();delay(2100)
   room.openGifts(true);backend.blockGift=CompletableDeferred();room.sendGift("private")
   room.mediaStarted(room.state.media!!.version)
   val facts=store.keys().single{it.endsWith(":entries")}
   assertEquals(1,JSONArray(store.read(facts)!!).length())
   room.confirmEnd();yield()
   assertEquals(1,backend.calls.last{it.first.endsWith("/playback")}.second!!.getInt("last_started_seq"))
  }finally{scope.cancel()}
 }
 @Test fun firstExplicitUnconfiguredRejectionRestoresPublicWithoutRechargeOrRetry() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{intentFailure=LiveServiceException("LIVE_UNCONFIGURED",409)}
   val store=MemoryLiveOperationStore()
   val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();room.openQuote();room.confirmPrivate()
   assertEquals(LiveRoomPhase.PUBLIC,room.state.phase)
   assertTrue(room.state.privateUnavailableNotice)
   assertNull(room.state.quote);assertNull(room.state.error)
   assertFalse(room.state.requiresRecharge);assertFalse(room.state.privateActive)
   assertNull(store.read("${room.ledgerPrefix}:confirm"))
   room.dismissPrivateUnavailable();assertFalse(room.state.privateUnavailableNotice)
   room.openQuote();assertTrue(room.state.privateUnavailableNotice)
   room.dismissPrivateUnavailable()
   room.openGifts(false);room.sendGift("private")
   assertTrue(room.state.privateUnavailableNotice);assertFalse(room.state.giftPanelVisible)
   assertEquals(1,backend.calls.count{it.first.endsWith("/quotes")})
   assertEquals(1,backend.calls.count{it.first.endsWith("/intents")})
  }finally{scope.cancel()}
 }
 @Test fun leavingDuringPendingConfirmationNeverDisplaysLateUnconfiguredNotice() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val gate=CompletableDeferred<Unit>()
   val backend=Backend().apply{blockIntent=gate;intentFailure=LiveServiceException("LIVE_UNCONFIGURED",409)}
   val store=MemoryLiveOperationStore()
   val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();room.openQuote();room.confirmPrivate();assertTrue(room.state.busy)
   room.close();gate.complete(Unit)
   assertFalse(room.state.privateUnavailableNotice)
   assertFalse(room.state.privateActive);assertNull(room.state.media)
   assertNotNull(store.read("${room.ledgerPrefix}:confirm"))
   assertFalse(store.keys().any{it.contains(":private-rejection:")})
  }finally{scope.cancel()}
 }
 @Test fun otherStatusOrCodeCannotShowDisabledPrivateDialog() {
  for((status,code) in listOf(200 to "LIVE_UNCONFIGURED",400 to "LIVE_UNCONFIGURED",403 to "LIVE_UNCONFIGURED",422 to "LIVE_UNCONFIGURED",500 to "LIVE_UNCONFIGURED",409 to "OTHER_CONFLICT")) {
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
   try {
    val backend=Backend().apply{intentFailure=LiveServiceException(code,status)}
    val store=MemoryLiveOperationStore()
    val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
    room.enter();room.openQuote();room.confirmPrivate()
    assertFalse("$status/$code",room.state.privateUnavailableNotice)
    assertNotNull(store.read("${room.ledgerPrefix}:confirm"))
   }finally{scope.cancel()}
  }
 }
 @Test fun failedRejectionCommitMustBeRecommittedBeforeNoticeAndDoesNotResend() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{intentFailure=LiveServiceException("LIVE_UNCONFIGURED",409)}
   val memory=MemoryLiveOperationStore()
   var failed=false;var commits=0
   val store=object:LiveOperationStore by memory {
    override fun save(key:String,value:String){
     memory.save(key,value)
     if(key.contains(":private-rejection:")){commits++;if(!failed){failed=true;error("Disk commit failed")}}
    }
   }
   val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();room.openQuote();room.confirmPrivate()
   assertFalse(room.state.privateUnavailableNotice);assertNotNull(store.read("${room.ledgerPrefix}:confirm"))
   room.retry()
   assertTrue(room.state.privateUnavailableNotice);assertTrue(commits>=2)
   assertNull(store.read("${room.ledgerPrefix}:confirm"))
   assertEquals(1,backend.calls.count{it.first.endsWith("/intents")})
  }finally{scope.cancel()}
 }
 @Test fun unconfiguredAfterUnknownConfirmationDoesNotDiscardOriginalRequest() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{intentFailure=LiveServiceException("HTTP_503",503)}
   val store=MemoryLiveOperationStore()
   val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();room.openQuote();room.confirmPrivate()
   val original=store.read("${room.ledgerPrefix}:confirm")
   backend.intentFailure=LiveServiceException("LIVE_UNCONFIGURED",409);room.retry()
   assertEquals(original,store.read("${room.ledgerPrefix}:confirm"))
   assertNotEquals(LiveRoomPhase.PUBLIC,room.state.phase)
  }finally{scope.cancel()}
 }
 @Test fun unknownHeartbeatRetryRetainsOriginalSequenceAndBody() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{heartbeatFailures=1};val room=controller(backend,scope)
   room.enter();room.retry()
   val heartbeats=backend.calls.filter{it.first.endsWith("/heartbeat")}.map{it.second!!}
   assertEquals(2,heartbeats.size)
   assertEquals(heartbeats[0].toString(),heartbeats[1].toString())
   assertEquals(1L,heartbeats[1].getLong("visit_seq"))
  }finally{scope.cancel()}
 }
 @Test fun clickingAnotherGiftCannotReplayUnknownOriginalGift() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{secondPublic=true;giftUnknown=true};val room=controller(backend,scope)
   room.enter();room.openGifts(false);room.sendGift("public");room.sendGift("public-b")
   assertEquals(1,backend.calls.count{it.first.endsWith("/gifts")})
   assertNotNull(room.state.error)
  }finally{scope.cancel()}
 }
 @Test fun unresolvedPreviousFinalFactsPreventNewPrivateQuote() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val store=MemoryLiveOperationStore();val room=LiveRoomController(backend,scope,store,"persona","Name",null,elapsedMillis={100L})
   room.enter();backend.reportFails=true
   store.save("room:persona:report-session","old-session")
   val frozen=JSONObject().put("entries",JSONArray()).put("last_started_seq",0).toString()
   store.save("room:persona:report",frozen)
   room.openQuote()
   assertFalse(backend.calls.any{it.first.endsWith("/quotes")})
   assertEquals(frozen,store.read("room:persona:report"))
   assertEquals("old-session",store.read("room:persona:report-session"))
  }finally{scope.cancel()}
 }
 @Test fun publicGiftReceiptClosesPanelAndUsesCorrectScope() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();room.openGifts(false)
   assertTrue(room.state.giftPanelVisible);assertEquals(listOf("public","private"),room.state.gifts.map{it.scope})
   room.sendGift("public")
   assertFalse(room.state.giftPanelVisible);assertEquals(1L,room.state.giftSuccessSerial)
   val request=backend.calls.single{it.first.endsWith("/gifts")}.second!!
   assertFalse(request.has("session_id"));assertEquals("public",request.getString("gift_id"))
  }finally{scope.cancel()}
 }
 @Test fun insufficientGiftRechargeReturnsToPanelWithoutSendingAgain() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{insufficient=true};val room=controller(backend,scope);room.enter();room.openGifts(false);room.sendGift("public")
   assertTrue(room.state.requiresRecharge);assertFalse(room.state.giftPanelVisible)
   room.rechargeDismissed()
   assertFalse(room.state.requiresRecharge);assertTrue(room.state.giftPanelVisible)
   assertEquals(1,backend.calls.count{it.first.endsWith("/gifts")})
  }finally{scope.cancel()}
 }
 @Test fun waitingRechargeWaitsForFreshConfirmAndReusesOriginalFrozenKey() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{waiting=true};val room=controller(backend,scope)
   room.enter();room.openQuote();room.confirmPrivate()
   val original=backend.calls.single{it.first.endsWith("/intents")}.second!!
   room.rechargeSettled();room.rechargeSettled()
   assertEquals(1,backend.calls.count{it.first.endsWith("/intents")})
   assertEquals(LiveRoomPhase.QUOTE,room.state.phase);assertFalse(room.state.requiresRecharge)
   room.dismissQuote();room.openQuote(100)
   assertEquals(1,backend.calls.count{it.first.endsWith("/quotes")})
   room.confirmPrivate(100)
   val confirmations=backend.calls.filter{it.first.endsWith("/intents")}.map{it.second!!}
   assertEquals(2,confirmations.size)
   assertTrue(confirmations.all{it.getString("idempotency_key")==original.getString("idempotency_key")&&it.getString("quote_id")==original.getString("quote_id")})
   assertFalse(backend.calls.any{it.first.endsWith("/resume")})
  }finally{scope.cancel()}
 }
 @Test fun expiredPendingQuoteStillRequiresFreshConfirmAndReusesOriginalRequest() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   var elapsed=100L;val backend=Backend().apply{waiting=true;quoteExpires="2026-11-27T00:00:01Z"}
   val room=LiveRoomController(backend,scope,MemoryLiveOperationStore(),"persona","Name",null,elapsedMillis={elapsed})
   room.enter();room.openQuote();room.confirmPrivate()
   val original=backend.calls.single{it.first.endsWith("/intents")}.second!!.getString("idempotency_key")
   elapsed+=5000;room.rechargeSettled();room.openQuote(100)
   assertEquals(1,backend.calls.count{it.first.endsWith("/quotes")})
   assertEquals(1,backend.calls.count{it.first.endsWith("/intents")})
   room.confirmPrivate(100)
   assertEquals(listOf(original,original),backend.calls.filter{it.first.endsWith("/intents")}.map{it.second!!.getString("idempotency_key")})
  }finally{scope.cancel()}
 }
 @Test fun dismissingWaitingRechargeCancelsOriginalIntentAndRevokesAutomaticEntry() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend().apply{waiting=true};val room=controller(backend,scope);room.enter();room.openQuote();room.confirmPrivate()
   assertTrue(room.state.requiresRecharge)
   room.rechargeDismissed()
   assertFalse(room.state.requiresRecharge)
   assertTrue(backend.calls.any{it.first.endsWith("/intent/cancel")})
   backend.waiting=false;room.rechargeSettled()
   assertFalse(room.state.privateActive)
   assertFalse(backend.calls.any{it.first.endsWith("/play-instances")})
  }finally{scope.cancel()}
 }
 @Test fun privateGiftHasSessionAndBusyGiftCannotPreventConfirmedEnd()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  try {
   val backend=Backend();val room=controller(backend,scope);room.enter();room.openQuote();room.confirmPrivate();delay(2100)
   assertTrue(room.state.privateActive)
   room.openGifts(true)
   assertEquals(listOf("private"),room.state.gifts.map{it.scope})
   backend.blockGift=CompletableDeferred();room.sendGift("private");assertTrue(room.state.busy)
   room.confirmEnd();yield()
   assertTrue(backend.calls.any{it.first.endsWith("/end")})
   val gift=backend.calls.single{it.first.endsWith("/gifts")}.second!!
   assertEquals("session",gift.getString("session_id"))
   assertNull(room.state.media)
  }finally{scope.cancel()}
 }
}
