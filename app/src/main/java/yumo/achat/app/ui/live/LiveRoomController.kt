package yumo.achat.app.ui.live

import yumo.achat.app.BuildConfig

import android.os.SystemClock
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import yumo.achat.core.live.LiveNotificationGateway
import yumo.achat.core.live.LiveGateway
import yumo.achat.core.live.LiveServiceException
import yumo.achat.core.live.LiveParsers
import java.net.URLEncoder
import java.util.UUID

internal enum class LiveRoomPhase { LOADING, PUBLIC, QUOTE, CONFIRMING, WAITING_FUNDS, SWITCHING, PRIVATE, ENDING, ENDED, ERROR }
internal data class LiveMediaTarget(val url:String,val version:Long,val instanceId:String?=null,val deadline:Long=Long.MAX_VALUE,val assetId:String="",val startDeadline:Long=Long.MAX_VALUE,val blurSwitch:Boolean=false,val startPositionMillis:Long=0,val clipSource:String="routine",val giftId:String?=null,val durationMillis:Long?=null)
internal data class LiveChatMessage(val id:String,val name:String,val text:String,val gift:Boolean=false,val giftId:String?=null,val giftScope:String?=null,val giftIcon:String?=null,val own:Boolean=false,val messageId:String?=null)
internal data class LiveGiftRow(val id:String,val name:String,val price:Long,val scope:String,val icon:String?)
internal data class LiveQuoteState(val id:String,val minutePrice:Long,val initialMinutes:Int,val total:Long,val expiresAt:String)
internal data class LiveRoomState(
 val name:String="",val avatarUrl:String?=null,val visitId:String?=null,val sessionId:String?=null,val audience:Long=0,
 val phase:LiveRoomPhase=LiveRoomPhase.LOADING,val privateActive:Boolean=false,val media:LiveMediaTarget?=null,
 val messages:List<LiveChatMessage> = emptyList(),val gifts:List<LiveGiftRow> = emptyList(),val quote:LiveQuoteState?=null,
 val commentSentSerial:Long=0,val lastSentComment:String?=null,
 val giftSuccessSerial:Long=0,val error:String?=null,val busy:Boolean=false,val muted:Boolean=false,val elapsedSeconds:Long=0,
 val requiresRecharge:Boolean=false,val showEndConfirmation:Boolean=false,val giftPanelVisible:Boolean=false,val privateUnavailableNotice:Boolean=false,
 val audienceKnown:Boolean=false,
)
internal class LiveRoomController(
 private val gateway:LiveGateway,private val scope:CoroutineScope,private val store:LiveOperationStore,
 private val personaId:String,name:String,avatarUrl:String?,private val elapsedMillis:()->Long=SystemClock::elapsedRealtime,private val mediaPreparer:LiveMediaPreparer?=null,private val notificationGateway:LiveNotificationGateway?=null,private val streamUrl:String?=null,private val analytics:LiveAnalytics=LiveAnalytics.None,private val source:String="live",private val walletChanged:()->Unit={},
) {
 var state by mutableStateOf(LiveRoomState(name=name,avatarUrl=avatarUrl));private set
 var needsLeaveRetry by mutableStateOf(false);private set
 private var leaveCompensationJob:Job?=null
 private var privateMode=0L
 private var privateCloseJob:Deferred<Unit>?=null
 private val reportJobs=mutableListOf<Job>()
 private var privateUnavailableKnown=false
 private val clientId=UUID.randomUUID().toString()
 private val visitKey=UUID.randomUUID().toString()
 private val visitTimezone=java.util.TimeZone.getDefault().id
 private var pendingHeartbeat:JSONObject?=null
 private var live=true;private var foreground=true;private var visitAttempted=false;private var job:Job?=null
 private var heartbeatSeq=1L;private var cursor=0L;private var version=0L;private var routineIndex=0;private var publicBookmark=0;private var rechargeGiftScope:String?=null
 private var routineRevision=0L;private var queueRevision=-1L;private val startedRoutineVersions=mutableSetOf<Long>();private var routines=JSONArray();private var publicRoutines=JSONArray();private var activeSince=0L
 private var roomId:String?=null;private var serverMillis=0L;private var serverElapsed=0L;private var sessionDeadline=Long.MAX_VALUE
 private val routineDownloads=mutableMapOf<String,Deferred<String>>();private var expiredTarget:LiveMediaTarget?=null;private val positions=mutableMapOf<Long,Long>();private var currentInstanceBody:JSONObject?=null;private var currentPrivateGrant:String?=null;private var quoteRaw:JSONObject?=null;private var confirmBody:JSONObject?=null;private var confirmationAttempted=false;private var privatePageAuthorized=false;private var intentId:String?=null
 private val lock=Mutex();private var started=mutableSetOf<String>();private var startedEntries=JSONArray()
 private var mediaJob:Job?=null;private var requestJob:Job?=null
 private val opPrefix="room:$personaId:$clientId"
 internal val ledgerPrefix:String get()=opPrefix
 private var queueGeneration:String?=null
 private val preparedActions=mutableMapOf<String,Pair<JSONObject,String>>()
 private var currentAction:JSONObject?=null
 private var lastHeartbeat=0L
 private var notificationJob:Job?=null
 private var heartbeatJob:Job?=null
 private var pollingJob:Job?=null
 private var tickerJob:Job?=null
 private val heartbeatLock=Mutex()
 private val pendingGiftEvents=mutableMapOf<String,JSONObject>()
 private val requestedGifts=mutableSetOf<String>()
 private var privateRequestId:String?=null
 private var rechargeContext:LiveRechargeContext?=null
 private var openedRechargeContext:LiveRechargeContext?=null
 private val rechargeReturns=mutableSetOf<String>()
 private val walletChanges=mutableSetOf<String>()
 private fun walletMutation(key:String){if(walletChanges.add(key))runCatching{walletChanged()}}
 private var cachedWalletBalance:Long?=null
 // Temporary product policy: latest known room cache, never a computed original ending balance.
 fun cacheWalletBalance(value:Long?){if(live&&value!=null&&value>=0)cachedWalletBalance=value}
 private fun observeBalance(scene:String,need:Long,wallet:Long?) {
  cacheWalletBalance(wallet)
  val context=LiveRechargeContext(scene,need,wallet?.takeIf{it>=0})
  rechargeContext=context
  context.check()?.let{roomEvent("live_balance_check",it)}
 }
 fun rechargeProperties():Map<String,Any> = analyticsProperties() + (rechargeContext?.redirect() ?: emptyMap())
 fun rechargeOpened(){if(valid()&&state.requiresRecharge&&rechargeContext!=null){openedRechargeContext=rechargeContext;roomEvent("live_redirect_coin_shop",openedRechargeContext!!.redirect())}}
 fun rechargeReturned(orderKey:String,addedCoin:Long?=null){
  val context=openedRechargeContext?:return
  if(!valid()||!rechargeReturns.add(orderKey))return
  roomEvent("live_coin_buy_back",buildMap<String,Any>{put("scene_type",context.scene);addedCoin?.takeIf{it>=0}?.let{put("added_coin",it)}},"live_recharge_return:$visitKey:$orderKey")
  openedRechargeContext=null
 }
 private val playbackEvents=mutableSetOf<String>()
 private val privateEnterEvents=mutableSetOf<String>()
 private var amountFacts:LivePrivateAmountFacts?=null
 private val runoutEvents=mutableSetOf<String>()
 private val acceptedGiftEvents=mutableMapOf<String,Pair<String,String>>()
 private val giftEventMetadata=mutableMapOf<String,JSONObject>()
 private fun runout(session:String,reason:String){
  if(session!=state.sessionId||!liveBalanceRunout(reason)||!runoutEvents.add(session))return
  roomEvent("live_private_room_balance_runout",buildMap<String,Any>{
   put("stay_duration",(elapsedMillis()-activeSince).coerceAtLeast(0))
   cachedWalletBalance?.let{put("last_balance",it)}
  },"private_runout:$session")
 }
 internal fun giftVideo(event:String,selected:JSONObject):String? {
  val accepted=acceptedGiftEvents[event]?:return null
  val payload=giftEventMetadata[event]?:selected
  if(payload.optString("gift_id")!=accepted.first||payload.optString("charge_id")!=accepted.second)return null
  val asset=payload.optString("asset_version_id").takeIf{it.isNotBlank()}?:return null
  if(asset!=selected.optString("asset_version_id"))return null

  return accepted.first
 }
 internal fun analyticsProperties():Map<String,Any> = buildMap {
  put("anchor_id",personaId);put("source",if(source=="home")"home_feed"else"live_home_feed");put("room_type",if(state.privateActive)"private"else"public");roomId?.let{put("room_id",it)}
  state.visitId?.let{put("visit_id",it)};state.sessionId?.let{put("live_session_id",it)}
 }
 private fun roomEvent(name:String,properties:Map<String,Any>,onceKey:String?=null,context:Map<String,Any> = analyticsProperties()) {
  try{analytics.event(name,context+properties,onceKey)}catch(_:Exception){}
 }
 private fun feature(action:String) { when(action) {
  "gifts_open" -> roomEvent("live_gift_btn_click",emptyMap())
  "private_actions_open" -> roomEvent("live_private_gift_btn_click",emptyMap())
 } }
 private val roomRequestedAt=elapsedMillis()
 private val renderedModes=mutableSetOf<String>()
 private var stayStarted:Long?=null
 fun rendered(){
  if(!valid()||state.visitId==null)return
  val mode=if(state.privateActive)"private" else "public"
  if(!renderedModes.add(mode))return
  if(stayStarted==null)stayStarted=elapsedMillis()
  roomEvent("live_room_view",mapOf("load_duration" to (elapsedMillis()-roomRequestedAt).coerceAtLeast(0)))
  roomEvent("live_room_anchor_expose",buildMap<String,Any>{put("anchor_name",state.name);if(state.audienceKnown)put("online_count",state.audience)})
 }
 fun leaveFact(type:String){val start=stayStarted?:return;stayStarted=null;roomEvent("live_leave",mapOf("stay_duration" to (elapsedMillis()-start).coerceAtLeast(0),"leave_type" to type))}
 fun closeClicked(){roomEvent("live_close_room_click",mapOf("stay_duration" to (stayStarted?.let{elapsedMillis()-it}?:0L).coerceAtLeast(0)))}
 fun giftSelected(id:String,availableBalance:Long?=null){if(!valid()||state.busy)return;val gift=state.gifts.firstOrNull{it.id==id}?:return
  val event=if(gift.scope=="private") {if(state.privateActive)"live_private_gift_click"else"live_private_gift_click_normal_room"}else"live_public_gift_click"
  roomEvent(event,mapOf("gift_id" to id,"gift_cost" to gift.price) + (availableBalance?.takeIf{it>=0}?.let{mapOf("user_coin" to it)} ?: emptyMap()))
  if(gift.scope!="private"||state.privateActive)observeBalance(if(state.privateActive)"private_gift"else"public_gift",gift.price,availableBalance)
 }
 private fun quoteProperties():Map<String,Any> = quoteRaw?.let{q->buildMap {
  for((target,key) in listOf("minute_price" to "minute_price","initial_minutes" to "initial_minutes","time_cost" to "time_cost","gift_cost" to "gift_cost","diamond_cost" to "total"))
   if(q.has(key)&&q.opt(key) is Number)put(target,q.getLong(key))
  put("price_source","server_quote")
 }}?:emptyMap()
 private fun privateResult(status:String,request:String?=privateRequestId,extra:Map<String,Any> = emptyMap()) {
  request?:return;Unit
 }
 private fun playbackEvent(target:LiveMediaTarget,status:String) {
  if(!valid())return
  val private=state.privateActive
  val identity=if(private)"${target.instanceId}:$status" else "${target.version}:$status"
  if(!playbackEvents.add(identity))return
  val clip=target.clipSource
  if(status=="started" && clip=="routine") roomEvent("live_normal_video_play",mapOf("play_position" to target.startPositionMillis/1000.0),"live_native:${state.visitId}:${state.sessionId}:$identity")
  if(clip=="gift") {
   val giftId=target.giftId
   if(status=="started"&&giftId!=null)roomEvent("live_gift_video_play",mapOf("gift_id" to giftId,"video_id" to target.assetId,"trigger_video_id" to target.assetId,"video_trigger_type" to if(private)"private_gift"else"public_gift"),"live_native:${state.visitId}:${state.sessionId}:$identity")
   if(status=="completed")roomEvent("live_gift_video_complete",mapOf<String,Any>("video_id" to target.assetId) + (nativeDurations.seconds(target.version)?.let{mapOf("video_duration" to it)}?:emptyMap()),"live_native:${state.visitId}:${state.sessionId}:$identity")
  }
 }
 private fun requestFailure(e:Exception):String=when {
  e is LiveServiceException&&liveReliableRejection(e)&&(e.httpStatus==402||e.code=="INSUFFICIENT_BALANCE")->"insufficient"
  e is LiveServiceException&&liveReliableRejection(e)&&e.httpStatus==409->"conflict"
  e is LiveServiceException&&e.httpStatus in 400..499&&e.httpStatus !in setOf(408,429)->"unavailable"
  else->"unknown"
 }
 private fun path(value:String)=URLEncoder.encode(value,"UTF-8").replace("+","%20")
 private suspend fun req(method:String,route:String,body:JSONObject?=null)=gateway.request(method,route,body)
 private fun audienceCount(data:JSONObject):Long? = (data.optJSONObject("audience")?.opt("display_count") as? Number)?.toString()?.toLongOrNull()?.takeIf{it>=0}
 private fun valid()=live&&foreground
 private fun privatePublication(session:String,mode:Long)=valid()&&privatePageAuthorized&&privateMode==mode&&state.privateActive&&state.phase==LiveRoomPhase.PRIVATE&&state.sessionId==session
 private fun clock(data:JSONObject){data.optString("server_time").takeIf{it.isNotBlank()}?.let{serverMillis=liveTime(it);serverElapsed=elapsedMillis()}}
 private fun serverNow()=serverMillis+(elapsedMillis()-serverElapsed)
 private fun runAction(block:suspend ()->Unit){if(state.busy||!valid()||state.phase in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED))return;requestJob=scope.launch{state=state.copy(busy=true,error=null);try{lock.withLock{block()}}catch(c:CancellationException){throw c}catch(e:Exception){if(live)state=state.copy(error=e.message?:"Live request failed")}finally{if(live)state=state.copy(busy=false)}}}
 fun enter(){if(job!=null)return;state=state.copy(phase=LiveRoomPhase.LOADING,error=null);job=scope.launch{
  try{
   // Recover only original persisted operations; never start a historical room automatically.
   recoverPending()
   visitAttempted=true;val data=req("POST","/visual-live/personas/${path(personaId)}/visits",JSONObject().put("idempotency_key",visitKey).put("client_instance_id",clientId).put("timezone",visitTimezone))
   if(!valid()) {data.optString("visit_id").takeIf{it.isNotBlank()}?.let{req("POST","/visual-live/visits/${path(it)}/leave",JSONObject())};return@launch}
   require(data.getString("client_instance_id")==clientId)
   roomId=data.getString("room_id");clock(data);val visit=data.getString("visit_id");require(visit.isNotBlank())
   routineRevision=if(data.has("routine_revision"))LiveParsers.number(data,"routine_revision")else 0;publicRoutines=data.optJSONArray("routine_assets")?:JSONArray();routines=publicRoutines
   val audience=audienceCount(data)
   state=state.copy(visitId=visit,audience=audience?:0,audienceKnown=audience!=null,phase=LiveRoomPhase.PUBLIC)
   Unit
   heartbeat();startHeartbeat();startNotifications();startPolling()
   lock.withLock{snapshot();refreshQueue();nextRoutine()}
  }catch(c:CancellationException){throw c}catch(e:Exception){
   if(state.visitId==null){
    val status=if(e is LiveServiceException&&liveReliableRejection(e)&&e.code in setOf("LIVE_DISABLED","LIVE_DRAINING"))"rejected"else"unknown"
    Unit
   }
   if(live)state=state.copy(phase=LiveRoomPhase.ERROR,error=e.message?:"Unable to enter live room")
  }
 }}
 private fun startPolling(){
  tickerJob?.cancel();pollingJob?.cancel()
  tickerJob=scope.launch{while(live){delay(1000);if(!foreground)continue
   if(state.privateActive)state=state.copy(elapsedSeconds=((elapsedMillis()-activeSince)/1000).coerceAtLeast(0))
   if(state.media?.deadline?.let{elapsedMillis()>=it}==true){expiredTarget=state.media;state=state.copy(media=null)}
  }}
  pollingJob=scope.launch{while(live){delay(BuildConfig.LIVE_HEARTBEAT_MS.toLong());if(!foreground)continue
   try{lock.withLock{snapshot();if(state.sessionId!=null)syncSession();else if(confirmBody!=null&&privatePageAuthorized)confirmOriginal();if(!state.privateActive)refreshQueue()}}
   catch(c:CancellationException){throw c}catch(e:Exception){if(valid())state=state.copy(error=e.message?:"Live sync failed")}
  }}
 }
 private fun startHeartbeat(){heartbeatJob?.cancel();heartbeatJob=scope.launch{while(live){delay(BuildConfig.LIVE_HEARTBEAT_MS.toLong());if(!foreground)continue;try{heartbeat()}catch(c:CancellationException){throw c}catch(e:Exception){if(valid())state=state.copy(error=e.message?:"Live heartbeat failed")}}}}
 private fun startNotifications(){
  notificationJob?.cancel()
  val notifications=notificationGateway?:return
  val stream=streamUrl?:return
  notificationJob=scope.launch {
   try{notifications.notificationSignals(stream).collect {
    if(valid())lock.withLock{
     val visit=state.visitId?:return@withLock
     val delivery=req("POST","/visual-live/visits/${path(visit)}/delivery/refresh",JSONObject().put("client_instance_id",clientId)).getJSONObject("delivery")
     require(delivery.getString("mode")=="user_notify")
     // Notification is only a prompt to reconcile authoritative HTTP state.
     snapshot()
     if(state.sessionId!=null)syncSession()else refreshQueue()
    }
   }}catch(c:CancellationException){throw c}catch(e:Exception){if(valid())state=state.copy(error=e.message?:"Live notification connection unavailable")}
  }
 }
 private suspend fun heartbeat()=heartbeatLock.withLock{
  val visit=state.visitId?:return@withLock
  val body=pendingHeartbeat?:JSONObject().put("client_instance_id",clientId).put("visit_seq",heartbeatSeq).apply{state.sessionId?.let{put("session_id",it)}}
  pendingHeartbeat=body
  val data=req("POST","/visual-live/visits/${path(visit)}/heartbeat",body)
  require(LiveParsers.string(data,"client_instance_id")==clientId&&LiveParsers.string(data,"visit_status")=="active")
  heartbeatSeq++;pendingHeartbeat=null;clock(data)
 }
 private suspend fun snapshot(){val visit=state.visitId?:return
  do { val previous=cursor;val data=req("GET","/visual-live/visits/${path(visit)}/snapshot?after_seq=$cursor");clock(data)
   val revision=LiveParsers.number(data,"routine_revision")
   val assets=data.getJSONArray("routine_assets")
   if(revision>=routineRevision){
    val changed=revision!=routineRevision||assets.toString()!=publicRoutines.toString()
    routineRevision=revision;publicRoutines=assets
    if(!state.privateActive&&changed){
     routines=assets
     val target=state.media
     val allowed=(0 until assets.length()).map{LiveParsers.string(assets.getJSONObject(it),"asset_version_id")}.toSet()
     if(target!=null&&target.instanceId==null&&target.assetId !in allowed){state=state.copy(media=null);routineIndex=0;if(assets.length()>0)nextRoutine()}
    }
   }
   val events=data.getJSONArray("events");val next=data.getLong("next_seq")-1;require(next>=previous);val messages=state.messages.toMutableList()
   for(i in 0 until events.length()){val e=events.getJSONObject(i);require(e.getString("room_id")==roomId&&e.getInt("payload_version")==1);require(e.getLong("seq")>previous&&e.getLong("seq")<=next);val payload=e.optJSONObject("payload")?:continue;val session=payload.optString("session_id");if(state.privateActive&&session!=state.sessionId)continue;if(!state.privateActive&&session.isNotBlank())continue
    val kind=e.optString("kind");if(kind in setOf("gift_play","public_action"))giftEventMetadata[e.getString("event_id")]=payload;if(kind=="private_ended"&&session==state.sessionId){runout(session,payload.optString("reason"));requestPrivateStop();return}
    if(kind=="gift_play"&&e.optString("audience")=="owner"&&session==state.sessionId){val event=e.getString("event_id");pendingGiftEvents[event]=payload;if(event in requestedGifts)playGift(event,payload)}
    val eventId=e.getString("event_id");val messageId=payload.optString("message_id").takeIf{it.isNotBlank()}
    if(messages.any{it.id==eventId||(messageId!=null&&it.messageId==messageId)})continue
    if(state.privateActive)continue
    val text=payload.optString("text").ifBlank{payload.optString("gift_name")};if(text.isNotBlank()){val id=e.getString("event_id");if(messages.none{it.id==id})messages+=LiveChatMessage(id,payload.optString(if(kind=="gift_notice")"sender_display_name" else "name").trim().ifBlank{payload.optString("nickname").trim()},text,messageId=messageId,gift=kind=="gift_notice",giftId=payload.optString("gift_id").takeIf{kind=="gift_notice"&&it.isNotBlank()},giftScope=if(kind=="gift_notice")if(session.isBlank())"public"else"private" else null,giftIcon=if(kind=="gift_notice")giftIcons[(if(session.isBlank())"public"else"private") to payload.optString("gift_id")]else null)}
   };cursor=next;val audience=audienceCount(data);state=state.copy(messages=messages.takeLast(100),audience=audience?:state.audience,audienceKnown=if(data.has("audience"))audience!=null else state.audienceKnown)
  }while(events.length()==100)
 }
 private val giftIcons=mutableMapOf<Pair<String,String>,String?>()
 private fun rememberGiftIcons(rows:List<LiveGiftRow>) {
  rows.forEach { giftIcons[it.scope to it.id]=it.icon?.takeIf(String::isNotBlank) }
  state=state.copy(messages=state.messages.map { message ->
   if(message.gift && message.giftIcon==null) message.copy(giftIcon=giftIcons[message.giftScope to message.giftId]) else message
  })
 }
 private val publicFacts=mutableMapOf<String,JSONObject>()
 private val publicFactSuccess=mutableSetOf<String>()
 private var pendingBoundary:JSONObject?=null
 private var abandonedBoundary=false
 private var queueUnresolved=false
 private suspend fun refreshQueue(){
  val visit=state.visitId?:return
  val data=req("GET","/visual-live/visits/${path(visit)}/action-queue?client_instance_id=${path(clientId)}")
  val generation=LiveParsers.string(data,"generation");UUID.fromString(generation);val revision=LiveParsers.number(data,"revision");if(queueGeneration==generation&&revision<queueRevision)return
  if(queueGeneration!=generation){
   queueGeneration=generation;queueRevision=-1;preparedActions.clear();pendingBoundary=null;abandonedBoundary=false
   publicFacts.clear();publicFactSuccess.clear()
   if(currentAction!=null){currentAction=null;state=state.copy(media=null)}
  }
  queueRevision=revision
  val serverInstance=data.optJSONObject("current_instance")
  queueUnresolved=serverInstance!=null&&serverInstance.optString("play_instance_id")!=currentAction?.optString("play_instance_id")&&pendingBoundary==null
  // Reconcile actual pending receipts before preparing more items.
  for((identity,body) in publicFacts.toMap()){
   if(identity in publicFactSuccess)continue
   try{req("POST","/visual-live/visits/${path(visit)}/action-queue/progress",body);publicFactSuccess+=identity}
   catch(e:LiveServiceException){if(e.code in setOf("STALE_INSTANCE","INVALID_TRANSITION"))publicFactSuccess+=identity else throw e}
  }
  if(pendingBoundary!=null&&abandonedBoundary){
   val decision=req("POST","/visual-live/visits/${path(visit)}/action-queue/next",pendingBoundary)
   if(decision.getString("decision")=="action"){
    // This local opportunity was explicitly abandoned before any player was attached.
    publicProgressFor(decision.getJSONObject("instance"),"not_started")
   }
   pendingBoundary=null;abandonedBoundary=false
  }
  val prepare=data.optJSONArray("prepare")?:JSONArray()
  val currentEvents=(0 until prepare.length()).map{prepare.getJSONObject(it).getString("event_id")}.toSet()
  preparedActions.keys.retainAll(currentEvents)
  for(i in 0 until prepare.length()){
   val item=prepare.getJSONObject(i);val event=item.getString("event_id")
   val old=preparedActions[event]
   if(old?.first?.optString("prepare_token")==item.getString("prepare_token")&&mediaPreparer?.exists(old.second)==true&&elapsedMillis()<old.first.optLong("local_deadline"))continue
   val preparer=mediaPreparer?:continue
   if(old!=null&&!preparer.exists(old.second))req("POST","/visual-live/visits/${path(visit)}/action-queue/ready",JSONObject().put("client_instance_id",clientId).put("generation",generation).put("event_id",event).put("prepare_token",old.first.getString("prepare_token")).put("status","unready"))
   preparer.pin(preparedActions.values.map{it.second}+listOfNotNull(state.media?.url))
   try{
    val media=req("GET","/visual-live/media/${path(item.getString("grant_id"))}")
    val deadline=liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),media.getString("expires_at"))
    require(elapsedMillis()<deadline)
    val local=preparer.prepare(media.getString("url"))
    require(elapsedMillis()<deadline)
    item.put("local_deadline",deadline);preparedActions[event]=item to local
    req("POST","/visual-live/visits/${path(visit)}/action-queue/ready",JSONObject().put("client_instance_id",clientId).put("generation",generation).put("event_id",event).put("prepare_token",item.getString("prepare_token")).put("status","ready"))
   }catch(c:CancellationException){throw c}catch(_:Exception){preparedActions.remove(event)
    req("POST","/visual-live/visits/${path(visit)}/action-queue/ready",JSONObject().put("client_instance_id",clientId).put("generation",generation).put("event_id",event).put("prepare_token",item.getString("prepare_token")).put("status","failed"))
   }
  }
 }
 private suspend fun nextAtBoundary(){
  val visit=state.visitId?:return
  val generation=queueGeneration
  if(generation!=null&&!queueUnresolved&&pendingBoundary==null){
   val body=JSONObject().put("client_instance_id",clientId).put("generation",generation).put("boundary_key",UUID.randomUUID().toString())
   currentAction?.let{body.put("finished_instance_id",it.getString("play_instance_id"))}
   pendingBoundary=body
   val data=try{withTimeoutOrNull(BuildConfig.LIVE_BOUNDARY_WAIT_MS.toLong()){req("POST","/visual-live/visits/${path(visit)}/action-queue/next",body)}}catch(c:CancellationException){throw c}catch(_:Exception){null}
   if(data==null){abandonedBoundary=true}else{
    pendingBoundary=null
    if(data.getString("generation")==generation&&data.getString("decision")=="action"){
     val instance=data.getJSONObject("instance");val cached=preparedActions[instance.getString("event_id")]
     if(cached!=null&&instance.getString("status")=="authorized"&&cached.first.getString("asset_version_id")==instance.getString("asset_version_id")&&mediaPreparer?.exists(cached.second)==true&&elapsedMillis()<cached.first.getLong("local_deadline")&&serverNow()<liveTime(instance.getString("expires_at"))){
      currentAction=instance
      state=state.copy(media=LiveMediaTarget(cached.second,++version,instance.getString("play_instance_id"),assetId=instance.getString("asset_version_id"),startDeadline=minOf(cached.first.getLong("local_deadline"),liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),instance.getString("expires_at"))),clipSource=if(giftVideo(instance.getString("event_id"),instance)!=null)"gift"else"action",giftId=giftVideo(instance.getString("event_id"),instance),durationMillis=cached.first.optLong("duration_ms").takeIf{it>0}))
      return
     }else publicProgressFor(instance,"not_started")
    }
   }
  }
  currentAction=null;nextRoutine()
 }
 private suspend fun publicProgressFor(instance:JSONObject,status:String){
  val identity="${instance.getString("play_instance_id")}:$status"
  if(identity in publicFactSuccess)return
  val body=publicFacts.getOrPut(identity){JSONObject().put("client_instance_id",clientId).put("generation",queueGeneration).put("play_instance_id",instance.getString("play_instance_id")).put("start_token",instance.getString("start_token")).put("receipt_key",UUID.randomUUID().toString()).put("status",status)}
  req("POST","/visual-live/visits/${path(state.visitId!!)}/action-queue/progress",body)
  publicFactSuccess+=identity
 }
 private suspend fun publicProgress(status:String){currentAction?.let{publicProgressFor(it,status)}}
 private suspend fun playGift(event:String,payload:JSONObject){val mode=privateMode;val session=state.sessionId?:return;if(event !in requestedGifts||!privatePublication(session,mode))return;val key="$opPrefix:gift-instance:$event";val body=store.read(key)?.let(::JSONObject)?:JSONObject().put("asset_version_id",payload.getString("asset_version_id")).put("source","gift").put("client_instance_id",clientId).put("authorization_event_id",payload.getString("authorization_event_id")).put("idempotency_key",UUID.randomUUID().toString());store.save(key,body.toString());val instance=req("POST","/visual-live/private/sessions/${path(session)}/play-instances",body);require(LiveParsers.string(instance,"asset_version_id")==body.getString("asset_version_id"));LiveParsers.timestamp(LiveParsers.string(instance,"issued_at"));val media=req("GET","/visual-live/media/${path(instance.getString("media_grant"))}");val deadline=minOf(sessionDeadline,liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),instance.getString("valid_until")),liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),media.getString("expires_at")));val url=mediaPreparer?.prepare(media.getString("url"))?:return;if(!privatePublication(session,mode)||elapsedMillis()>=deadline)return;currentInstanceBody=body;currentPrivateGrant=instance.getString("media_grant");requestedGifts.remove(event);state=state.copy(media=LiveMediaTarget(url,++version,instance.getString("play_instance_id"),deadline,payload.getString("asset_version_id"),blurSwitch=true,clipSource="gift",giftId=giftVideo(event,payload),durationMillis=payload.optLong("duration_ms").takeIf{it>0}))
 }
 fun openGifts(private:Boolean=false,userInitiated:Boolean=true){if(userInitiated&&valid()&&!state.busy&&state.phase !in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED))feature(if(private)"private_actions_open"else"gifts_open");state=state.copy(giftPanelVisible=true);runAction{val scopeName=if(private)"private" else "public";val data=req("GET","/visual-live/personas/${path(personaId)}/gifts?scope=$scopeName");val rows=parseGifts(data,scopeName).toMutableList();if(!private){try{rows+=parseGifts(req("GET","/visual-live/personas/${path(personaId)}/gifts?scope=private"),"private")}catch(c:CancellationException){throw c}catch(_:Exception){}}
 rememberGiftIcons(rows);state=state.copy(gifts=rows)}}
 private fun parseGifts(data:JSONObject,scopeName:String):List<LiveGiftRow> =LiveParsers.gifts(data,scopeName).map{LiveGiftRow(it.id,it.name,it.price,it.scope,it.icon)}
 private var quoteBalance:Long?=null
 /** Restore only the original quote. Pending intents never borrow a new quote or price. */
 private fun showOriginalPrivateQuote():Boolean {
  val raw=quoteRaw ?: runCatching{store.read("$opPrefix:quote")?.let(::JSONObject)}.getOrNull()
  val parsed=raw?.let{runCatching{LiveParsers.quote(it)}.getOrNull()}
  val quote=parsed?.let{LiveQuoteState(it.quoteId,it.minutePrice,it.initialMinutes,it.total,it.expiresAt)} ?: state.quote
  privatePageAuthorized=false
  quoteRaw=raw
  state=state.copy(quote=quote,phase=if(quote!=null)LiveRoomPhase.QUOTE else LiveRoomPhase.PUBLIC,
   requiresRecharge=false,giftPanelVisible=false,error=if(quote==null)"Live quote unavailable"else null)
  return quote!=null
 }
 fun openQuote(availableBalance:Long?=null){
  if(valid()&&!state.busy&&state.phase !in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED))feature("private_open")
  if(privateUnavailableKnown&&valid()){
   state=state.copy(privateUnavailableNotice=true,giftPanelVisible=false,gifts=emptyList(),quote=null,error=null)
   return
  }
  if(confirmBody!=null && valid() && !state.busy){quoteBalance=availableBalance?.takeIf{it>=0};showOriginalPrivateQuote();return}
  runAction{
  // A new private operation cannot overwrite a prior session's final facts or unresolved gift.
  check(state.sessionId==null&&!state.privateActive)
  recoverLiveOperations(gateway,store,analytics)
  confirmBody=null;confirmationAttempted=false;intentId=null;privatePageAuthorized=false;privateRequestId=null
  store.remove("$opPrefix:confirm-state")
  val data=try{req("POST","/visual-live/private/quotes",JSONObject().put("persona_id",personaId)).also{LiveParsers.quote(it);require(it.getInt("initial_minutes")==3)}}
  catch(c:CancellationException){throw c}catch(e:Exception){if(valid())Unit;throw e}
  currentCoroutineContext().ensureActive();if(!valid())return@runAction
  val quote=LiveParsers.quote(data)
  quoteRaw=data
  quoteBalance=availableBalance?.takeIf{it>=0}
  state=state.copy(quote=LiveQuoteState(quote.quoteId,quote.minutePrice,quote.initialMinutes,quote.total,quote.expiresAt),phase=LiveRoomPhase.QUOTE,requiresRecharge=false)
 }}
 fun dismissQuote(){roomEvent("live_private_pop_cancel",mapOf("anchor_name" to state.name));privatePageAuthorized=false;state=state.copy(phase=LiveRoomPhase.PUBLIC,quote=null,requiresRecharge=false)}
 fun confirmPrivate(availableBalance:Long?=quoteBalance){if(!valid()||state.busy||state.phase!=LiveRoomPhase.QUOTE)return;roomEvent("live_private_pop_confirm",buildMap<String,Any>{put("anchor_name",state.name);state.quote?.let{put("fee_3min",it.total)}})
  val need=state.quote?.total ?: return
  observeBalance("enter_private_room",need,availableBalance)
  if(availableBalance!=null&&availableBalance>=0&&availableBalance<need){privatePageAuthorized=false;state=state.copy(requiresRecharge=true);return}
  privatePageAuthorized=true;runAction{if(confirmBody==null){
  require(store.keys().none{it.endsWith(":gift")||it.endsWith(":report-session")||it.endsWith(":stopping")||it.endsWith(":session")}){"Previous live operation is still unresolved"}
val q=quoteRaw?:return@runAction;require(serverNow()<liveTime(q.getString("expires_at")));val body=JSONObject().put("quote_id",q.getString("quote_id")).put("visit_id",state.visitId).put("client_instance_id",clientId).put("confirmed",true).put("idempotency_key",UUID.randomUUID().toString());confirmBody=body};privateRequestId=confirmBody?.getString("idempotency_key")?.let(::liveRequestId);heartbeat();state=state.copy(phase=LiveRoomPhase.CONFIRMING);confirmOriginal()}}
 private fun adoptPrivateUnavailable(body:JSONObject):Boolean {
  if(intentId!=null||state.sessionId!=null||!releasePrivateUnavailable(store,opPrefix,body))return false
  val showNotice=valid()&&privatePageAuthorized&&confirmBody?.getString("idempotency_key")==body.getString("idempotency_key")
  confirmationAttempted=false;confirmBody=null;quoteRaw=null;privatePageAuthorized=false
  privateUnavailableKnown=true
  state=state.copy(phase=LiveRoomPhase.PUBLIC,quote=null,gifts=emptyList(),giftPanelVisible=false,
   requiresRecharge=false,error=null,privateUnavailableNotice=showNotice)
  return true
 }
 fun dismissPrivateUnavailable(){state=state.copy(privateUnavailableNotice=false)}
 private suspend fun confirmOriginal(){val mode=privateMode;val body=confirmBody?:return
  if(adoptPrivateUnavailable(body))return
  privateRequestId=liveRequestId(body.getString("idempotency_key"))
  val acceptedQuote=quoteRaw ?: store.read("$opPrefix:quote")?.let(::JSONObject)
  val firstAttempt=!confirmationAttempted&&intentId==null&&state.sessionId==null&&
   store.read("$opPrefix:confirm")==null&&store.read("$opPrefix:confirm-state")==null
  val chargeContext=originalLivePrivateContext(store,opPrefix,body,analyticsProperties().takeIf{firstAttempt})
  quoteRaw?.let{store.save("$opPrefix:quote",it.toString())}
  store.save("$opPrefix:confirm",body.toString())
  store.save("$opPrefix:confirm-state",JSONObject().put("key",body.getString("idempotency_key")).put("status","attempted").toString())
  confirmationAttempted=true
  val data=try{req("POST","/visual-live/private/intents",body)}catch(c:CancellationException){throw c}catch(e:Exception){
   if(e is LiveServiceException&&firstPrivateUnavailable(e,firstAttempt)){
    savePrivateUnavailable(store,opPrefix,body)
    privateResult("rejected")
    if(adoptPrivateUnavailable(body))return
   }
   store.save("$opPrefix:confirm-state",JSONObject().put("key",body.getString("idempotency_key")).put("status","unknown").toString())
   privateResult("unknown")
   if(e is LiveServiceException&&(e.httpStatus==402||e.code=="INSUFFICIENT_BALANCE")&&e.httpStatus!=408&&e.httpStatus<500){
    if(valid()&&privatePageAuthorized&&mode==privateMode)state=state.copy(phase=LiveRoomPhase.WAITING_FUNDS,requiresRecharge=true,error=null)
    return
   }
   throw e
  }
  val acceptedIntent=LiveParsers.intent(data)
  privateResult(acceptedIntent.status,extra=buildMap{if(data.has("shortfall"))put("shortfall",acceptedIntent.shortfall);acceptedIntent.session?.let{put("live_session_id",it.id);put("room_mode","private")}})
  intentId=data.getString("intent_id");store.save("$opPrefix:intent",intentId!!)
  when(data.getString("status")){"waiting_funds"->state=state.copy(phase=LiveRoomPhase.WAITING_FUNDS,requiresRecharge=privatePageAuthorized);"completed"->{val session=data.getJSONObject("session");recordPrivateAmount(session,body,acceptedQuote,chargeContext,data);if(mode!=privateMode||!privatePageAuthorized||!valid()){finishLiveClosure(gateway,store,opPrefix,session.getString("id"),JSONArray(),analytics,analyticsProperties());return};applySession(session);confirmBody=null;store.remove("$opPrefix:confirm");state=state.copy(quote=null,requiresRecharge=false);if(!state.privateActive){state=state.copy(phase=LiveRoomPhase.SWITCHING);delay(2000);if(valid()&&privatePageAuthorized&&privateMode==mode&&state.sessionId==session.getString("id")){publicModeReset();publicBookmark=routineIndex;activeSince=elapsedMillis();startedEntries=JSONArray();started.clear();routines=session.getJSONArray("routine_assets");routineIndex=0;state=state.copy(privateActive=true,phase=LiveRoomPhase.PRIVATE,messages=emptyList(),media=null,elapsedSeconds=0);nextRoutine()}}};"cancelled","expired"->{confirmBody=null;state=state.copy(phase=LiveRoomPhase.PUBLIC,requiresRecharge=false);store.remove("$opPrefix:confirm")};else->error("Invalid intent status")}
 }
 private fun publicModeReset(){privateMode++}
 private fun applySession(data:JSONObject){val parsed=LiveParsers.session(data);require(parsed.status=="active");clock(data);val id=data.getString("id");require(state.sessionId==null||state.sessionId==id);
  recordPrivateAmount(data)
  sessionDeadline=liveDeadline(elapsedMillis(),data.getString("server_time"),data.getString("paid_until"));store.save("$opPrefix:session",id);state=state.copy(sessionId=id)}
 private fun recordPrivateAmount(data:JSONObject, original:JSONObject?=null, quote:JSONObject?=null,
  context:Map<String,Any> = analyticsProperties(), debitData:JSONObject?=null) {
  walletMutation("private:${data.getString("id")}")
  amountFacts=recordLivePrivateAmount(store,opPrefix,data.getString("id"),analytics,context,
   original,quote,data.takeIf{original!=null},debitData)
 }
 private suspend fun syncSession(){val mode=privateMode;val id=state.sessionId?:return;if(!privatePublication(id,mode))return;val data=req("GET","/visual-live/private/sessions/${path(id)}");if(!privatePublication(id,mode))return;require(data.getString("id")==id);if(data.getString("status")!="active"){runout(id,data.optString("reason"));requestPrivateStop();return};applySession(data)
  val target=(state.media?:expiredTarget)?.takeIf{it.instanceId!=null}?:return
  val original=currentInstanceBody?:return
  val instance=req("POST","/visual-live/private/sessions/${path(id)}/play-instances",original)
  require(instance.getString("play_instance_id")==target.instanceId)
  val media=req("GET","/visual-live/media/${path(instance.getString("media_grant"))}")
  val renewed=minOf(sessionDeadline,liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),instance.getString("valid_until")),liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),media.getString("expires_at")))
  if(privatePublication(id,mode)&&renewed>elapsedMillis()){
   if(state.media?.version==target.version)state=state.copy(media=target.copy(deadline=renewed))
   else if(expiredTarget?.version==target.version){
    val local=if(mediaPreparer?.exists(target.url)==true)target.url else mediaPreparer?.prepare(LiveParsers.https(LiveParsers.string(media,"url")))?:LiveParsers.https(LiveParsers.string(media,"url"))
    if(privatePublication(id,mode)&&renewed>elapsedMillis()){
     state=state.copy(media=target.copy(url=local,version=++version,deadline=renewed,startPositionMillis=positions[target.version]?:target.startPositionMillis),error=null)
     expiredTarget=null
    }
   }
  }
 }
 fun rechargeSettled(){if(!valid())return;state=state.copy(requiresRecharge=false);val source=rechargeGiftScope;rechargeGiftScope=null
 if(source!=null&&(source!="private"||state.privateActive)){openGifts(source=="private",false);return}
 if(confirmBody!=null || (state.sessionId==null && quoteRaw!=null)){quoteBalance=null;showOriginalPrivateQuote();return}
 if(state.sessionId!=null)runAction{syncSession()}
 }
 fun sendGift(id:String){
  val gift=state.gifts.firstOrNull{it.id==id}?:return
  val giftScene=if(state.privateActive)"private_gift"else"public_gift"
  if(rechargeContext?.scene!=giftScene || rechargeContext?.need!=gift.price)rechargeContext=LiveRechargeContext(giftScene,gift.price,null)
  if(gift.scope=="private"&&!state.privateActive){openQuote();return}
  runAction{
   val mode=privateMode;val originSession=state.sessionId
   val key="$opPrefix:gift"
   require(store.keys().none{it.endsWith(":gift")&&it!=key}){"Previous live gift is still unresolved"}
   val saved=store.read(key)?.let(::JSONObject)
   if(saved!=null){
    require(saved.getString("visit")==state.visitId&&saved.optString("session")==state.sessionId.orEmpty()){"Previous live gift is still unresolved"}
    require(saved.getJSONObject("body").getString("gift_id")==id){"Retry the original unresolved gift first"}
   }
   val body=saved?.getJSONObject("body")?:JSONObject().put("gift_id",id).put("idempotency_key",UUID.randomUUID().toString()).apply{state.sessionId?.let{put("session_id",it)}}
   val pending=saved?:JSONObject().put("visit",state.visitId).put("session",state.sessionId.orEmpty()).put("body",body).put("name",gift.name).put("price",gift.price).put("icon",gift.icon?:JSONObject.NULL).put("analytics_context",JSONObject(analyticsProperties()))
   store.save(key,pending.toString())
   val eventContext=liveScalarContext(pending.optJSONObject("analytics_context"))
   val digest=liveRequestId(body.getString("idempotency_key"))
   val giftProperties=mapOf<String,Any>("request_id" to digest,"gift_id" to id,"diamond_cost" to pending.getLong("price"),"price_source" to "catalog_quote","is_retry" to (saved!=null))
   roomEvent("live_gift_send_click",mapOf("gift_id" to id,"gift_cost" to gift.price),context=eventContext)
   var receiptAccepted=false
   try{
    val data=req("POST","/visual-live/visits/${path(state.visitId!!)}/gifts",body)
    LiveParsers.string(data,"charge_id");LiveParsers.string(data,"event_id")
    receiptAccepted=true
    walletMutation("gift:${body.getString("idempotency_key")}")
    acceptedGiftEvents[data.getString("event_id")]=body.getString("gift_id") to data.getString("charge_id")
    val receiptKey="$opPrefix:gift-receipt:${body.getString("idempotency_key")}"
    if(store.read(receiptKey)==null)store.save(receiptKey,JSONObject(pending.toString()).put("response",data).put("analytics_context",JSONObject(eventContext)).toString())
    recordLiveGiftReceipt(store,receiptKey,analytics)
    store.remove(key)
    if(!valid()||privateMode!=mode||state.sessionId!=originSession)return@runAction
    giftIcons[gift.scope to body.getString("gift_id")]=pending.optString("icon").takeIf{it.isNotBlank()&&it!="null"}
    state=state.copy(gifts=emptyList(),giftPanelVisible=false,giftSuccessSerial=state.giftSuccessSerial+1)
    if(state.privateActive){
     val eventId=data.getString("event_id")
     requestedGifts+=eventId
     val message=LiveChatMessage(eventId,"",pending.getString("name"),gift=true,giftId=body.getString("gift_id"),giftScope=gift.scope,giftIcon=giftIcons[gift.scope to body.getString("gift_id")],own=true)
     state=state.copy(messages=(state.messages.filterNot{it.id==eventId}+message).takeLast(100))
    }
    snapshot()
   }catch(c:CancellationException){throw c}catch(e:Exception){
    if(!receiptAccepted&&requestFailure(e)!="unknown")roomEvent("live_gift_send_fail",mapOf("gift_id" to id,"error_code" to requestFailure(e),"error_msg" to "gift_rejected"),context=eventContext)
    if(e is LiveServiceException&&(e.httpStatus==402||e.code=="INSUFFICIENT_BALANCE")&&e.httpStatus!=408&&e.httpStatus<500){store.remove(key);rechargeGiftScope=gift.scope;state=state.copy(requiresRecharge=true,gifts=emptyList(),giftPanelVisible=false)}
    throw e
   }
  }
 }
 fun sendComment(text:String){if(text.isBlank())return;runAction{
  val key="$opPrefix:message:${state.visitId}:${state.sessionId.orEmpty()}"
  val body=store.read(key)?.let(::JSONObject)?:JSONObject().put("text",text.trim()).put("idempotency_key",UUID.randomUUID().toString()).apply{state.sessionId?.let{put("session_id",it)}}
  store.save(key,body.toString())
  val digest=liveRequestId(body.getString("idempotency_key"));val eventContext=analyticsProperties()
  val props=mapOf<String,Any>("request_id" to digest,"danmaku_len" to body.getString("text").length.toLong())
  val data=try{req("POST","/visual-live/visits/${path(state.visitId!!)}/messages",body).also{require(it.getString("message_id").isNotBlank())}}
   catch(c:CancellationException){throw c}catch(e:Exception){if(requestFailure(e)!="unknown")roomEvent(if(state.privateActive)"live_private_danmaku_send"else"live_danmaku_send",props+mapOf("send_result" to "fail"),context=eventContext);throw e}
  roomEvent(if(state.privateActive)"live_private_danmaku_send"else"live_danmaku_send",props+mapOf("send_result" to "success"),"live_comment:$digest:success",eventContext)
  val messageId=data.getString("message_id");val eventId=data.optString("event_id").takeIf{it.isNotBlank()}?:messageId
  val ownMessage=LiveChatMessage(eventId,"",body.getString("text"),own=true,messageId=messageId)
  val messages=state.messages.filterNot{it.id==eventId||it.messageId==messageId}+ownMessage
  store.remove(key);state=state.copy(messages=messages.takeLast(100),commentSentSerial=state.commentSentSerial+1,lastSentComment=body.getString("text"));snapshot()
 }}
 private fun routineCacheKey(asset:JSONObject)="$routineRevision:${LiveParsers.string(asset,"asset_version_id")}"
 private fun preparePublicWindow(){
  val preparer=mediaPreparer?:return
  if(!valid()||state.privateActive||routines.length()==0)return
  val desired=(0 until minOf(3,routines.length())).map{routines.getJSONObject((routineIndex+it)%routines.length())}
  val keys=desired.map(::routineCacheKey).toSet()
  for((key,download) in routineDownloads.toMap())if(key !in keys){if(!download.isCompleted)download.cancel();routineDownloads.remove(key)}
  for(asset in desired){val key=routineCacheKey(asset);if(key in routineDownloads)continue
   val url=LiveParsers.https(LiveParsers.string(asset,"media_url"))
   routineDownloads[key]=scope.async{preparer.prepare(url)}
  }
 }
 private suspend fun preparedPublic(asset:JSONObject):String {
  val preparer=mediaPreparer?:return LiveParsers.https(LiveParsers.string(asset,"media_url"))
  preparePublicWindow()
  val key=routineCacheKey(asset)
  val existing=routineDownloads[key]
  if(existing!=null){
   try{val local=existing.await();if(preparer.exists(local))return local}catch(c:CancellationException){throw c}catch(_:Exception){}
   routineDownloads.remove(key)
  }
  return preparer.prepare(LiveParsers.https(LiveParsers.string(asset,"media_url")))
 }
 private suspend fun nextRoutine(){val mode=privateMode;val originSession=state.sessionId;val wasPrivate=state.privateActive;val preparedRevision=routineRevision;if(!valid()||routines.length()==0){state=state.copy(media=null,error="Live media unavailable");return};val asset=routines.getJSONObject(routineIndex%routines.length());var url=asset.optString("media_url");var instance:String?=null;var deadline=Long.MAX_VALUE
  if(state.privateActive){val id=state.sessionId?:return;val key="$opPrefix:instance";val body=store.read(key)?.let(::JSONObject)?:JSONObject().put("asset_version_id",asset.getString("asset_version_id")).put("source","routine").put("client_instance_id",clientId).put("idempotency_key",UUID.randomUUID().toString());store.save(key,body.toString());val data=req("POST","/visual-live/private/sessions/${path(id)}/play-instances",body);require(LiveParsers.string(data,"asset_version_id")==body.getString("asset_version_id"));LiveParsers.timestamp(LiveParsers.string(data,"issued_at"));instance=LiveParsers.string(data,"play_instance_id");val media=req("GET","/visual-live/media/${path(data.getString("media_grant"))}");url=media.getString("url");deadline=minOf(sessionDeadline,liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),data.getString("valid_until")),liveDeadline(elapsedMillis(),liveTimestamp(serverNow()),media.getString("expires_at")));}
  require(java.net.URI(url).scheme=="https");if(!valid())return;mediaPreparer?.pin(preparedActions.values.map{it.second}+listOfNotNull(state.media?.url));val preparedUrl=if(state.privateActive)mediaPreparer?.prepare(url)?:url else preparedPublic(asset)
  if(!valid()||privateMode!=mode||state.sessionId!=originSession||state.privateActive!=wasPrivate||elapsedMillis()>=deadline)return
  if(wasPrivate&&(originSession==null||!privatePublication(originSession,mode)))return
  if(!wasPrivate&&state.phase in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED))return
  if(wasPrivate){currentInstanceBody=store.read("$opPrefix:instance")?.let(::JSONObject)}
  if(!state.privateActive&&preparedRevision!=routineRevision){nextRoutine();return}
  state=state.copy(media=LiveMediaTarget(preparedUrl,++version,instance,deadline,asset.getString("asset_version_id")),error=null)
 }
 fun mediaPosition(version:Long,positionMillis:Long){if(state.media?.version==version||expiredTarget?.version==version)positions[version]=positionMillis.coerceAtLeast(0)}
 fun mediaStarted(version:Long){
  val target=state.media?.takeIf{it.version==version}?:return
  val instance=target.instanceId
  if(instance==null){if(!state.privateActive&&valid()&&startedRoutineVersions.add(version)){playbackEvent(target,"started");routineIndex++;preparePublicWindow()};return}
  if(!state.privateActive){
   if(elapsedMillis()>=target.startDeadline){state=state.copy(media=null);scope.launch{lock.withLock{publicProgress("not_started")}}}
   else {playbackEvent(target,"started");scope.launch{lock.withLock{publicProgress("started")}}}
   return
  }
  if(!valid()||state.phase!=LiveRoomPhase.PRIVATE||elapsedMillis()>=target.deadline||instance in started)return
  state.sessionId?.let { session ->
   if(privateEnterEvents.add(session))roomEvent("live_private_room_enter",buildMap<String,Any>{amountFacts?.takeIf{it.sessionId==session && it.snapshot!=null}?.let{facts->put("request_id",facts.requestId);put("consume_id",facts.consumeId);put("prepay_coin",facts.prepay);put("cost_coin",facts.prepay);putAll(facts.snapshot!!.properties());put("debit_confirmed",true)}},"private_enter:$visitKey:$session")
  }
  playbackEvent(target,"started")
  // This callback is the native fact boundary. Commit synchronously before any end can freeze the tail.
  val entry=JSONObject().put("seq",startedEntries.length()+1).put("play_instance_id",instance).put("started_at",liveTimestamp(serverNow()))
  val candidate=JSONArray(startedEntries.toString()).put(entry)
  try{store.save("$opPrefix:entries",candidate.toString())}catch(_:Exception){startedEntries=candidate;state=state.copy(media=null,phase=LiveRoomPhase.ENDING,error="Live playback facts could not be saved");return}
  startedEntries=candidate;started+=instance
  if(currentInstanceBody?.optString("source")=="routine")routineIndex++
  val session=state.sessionId
  reportJobs+=scope.launch{lock.withLock{
   if(!valid()||state.phase!=LiveRoomPhase.PRIVATE||state.sessionId!=session)return@withLock
   try{report(false)}catch(c:CancellationException){throw c}catch(e:Exception){state=state.copy(error=e.message)}
  }}
 }
 private val nativeDurations=LiveNativeDurationFacts()
 fun mediaDuration(version:Long,millis:Long){
  nativeDurations.record(version,millis,state.media?.version,valid())
 }
 fun mediaEnded(version:Long){if(state.media?.version!=version||!valid())return
  state.media?.let{playbackEvent(it,"completed")}
  scope.launch{lock.withLock{if(state.media?.version!=version||!valid())return@withLock
   try{if(state.privateActive){store.remove("$opPrefix:instance");currentInstanceBody=null;nextRoutine()}else nextAtBoundary()}
   catch(c:CancellationException){throw c}catch(e:Exception){state=state.copy(error=e.message?:"Live playback failed")}
  }}
 }
 fun mediaFailed(version:Long){val target=state.media?.takeIf{it.version==version}?:return
 playbackEvent(target,"failed")
 val action=currentAction
 if(state.privateActive&&elapsedMillis()>=target.deadline)expiredTarget=target.copy(startPositionMillis=positions[version]?:target.startPositionMillis)
 state=state.copy(media=null,error="Live media could not be played")
 if(action!=null)scope.launch{lock.withLock{try{publicProgressFor(action,if("${action.getString("play_instance_id")}:started" in publicFacts)"failed" else "not_started")}catch(_:Exception){}}}
 }
 private suspend fun report(final:Boolean){
  val id=state.sessionId?:return
  store.save("$opPrefix:report-session",id)
  val body=JSONObject().put("entries",startedEntries)
  if(final)body.put("last_started_seq",startedEntries.length())
  store.save("$opPrefix:report",body.toString())
  sendLivePlaybackReport(gateway,id,startedEntries,if(final)startedEntries.length() else null)
  // Preserve facts across process death even after an ordinary acknowledgment.
  // Final facts are retained by finishLiveClosure until both ACK and remote end are durably confirmed.
 }
 fun toggleMute(){state=state.copy(muted=!state.muted);roomEvent("live_mute_click",mapOf("mute_status" to if(state.muted)"on"else"off"))}
 fun requestEnd(){if(valid())feature("private_end_open");state=state.copy(showEndConfirmation=true)}
 fun continueWatching(){state=state.copy(showEndConfirmation=false)}
 private fun beginPrivateStop(){
  if(state.phase!=LiveRoomPhase.ENDING)privateMode++
  privatePageAuthorized=false;expiredTarget=null
  state=state.copy(media=null,phase=LiveRoomPhase.ENDING,showEndConfirmation=false,busy=false,giftPanelVisible=false,gifts=emptyList(),requiresRecharge=false)
  heartbeatJob?.cancel();pollingJob?.cancel();notificationJob?.cancel();requestJob?.cancel();mediaJob?.cancel()
  reportJobs.forEach{it.cancel()};reportJobs.clear();mediaPreparer?.cancelDownloads()
 }
 private fun requestPrivateStop():Deferred<Unit>{
  privateCloseJob?.takeIf{it.isActive}?.let{return it}
  beginPrivateStop()
  val id=state.sessionId;val mode=privateMode;val facts=JSONArray(startedEntries.toString())
  val eventContext=analyticsProperties();val request=privateRequestId
  val closing=scope.async{
   if(id!=null){try{store.save("$opPrefix:stopping",id);finishLiveClosure(gateway,store,opPrefix,id,facts,analytics,eventContext+buildMap<String,Any>{request?.let{put("request_id",it)}})}
    catch(c:CancellationException){throw c}catch(e:Exception){throw e}}
   if(privateMode==mode&&state.sessionId==id){
    confirmationAttempted=false;confirmBody=null
    state=state.copy(privateActive=false,sessionId=null,messages=emptyList(),elapsedSeconds=0,phase=LiveRoomPhase.ENDED)
    routines=publicRoutines;routineIndex=publicBookmark
    if(valid())scope.launch{delay(2000);if(privateMode==mode&&state.phase==LiveRoomPhase.ENDED)completeEnd()}
   }
  }
  privateCloseJob=closing
  closing.invokeOnCompletion{error->if(error!=null&&error !is CancellationException&&live&&privateMode==mode)state=state.copy(error=error.message)}
  return closing
 }
 fun confirmEnd(){if(live)requestPrivateStop()}
 private suspend fun stopPrivate(){requestPrivateStop().await()}
 fun completeEnd(){if(!valid())return;state=state.copy(phase=LiveRoomPhase.PUBLIC,busy=false);startHeartbeat();startNotifications();startPolling();scope.launch{lock.withLock{if(valid()&&state.phase==LiveRoomPhase.PUBLIC){try{heartbeat();nextRoutine()}catch(c:CancellationException){throw c}catch(e:Exception){state=state.copy(error=e.message)}}}}}
 fun retry(){if(state.phase==LiveRoomPhase.ENDING){confirmEnd();return};if(state.visitId==null){job=null;enter()}else runAction{
  val recoveringEntry=state.phase==LiveRoomPhase.ERROR
  if(confirmBody!=null)confirmOriginal()else{heartbeat();snapshot();if(state.privateActive)syncSession();nextRoutine()}
  if(recoveringEntry){
   state=state.copy(phase=if(state.privateActive)LiveRoomPhase.PRIVATE else LiveRoomPhase.PUBLIC)
   startHeartbeat();startNotifications();startPolling()
  }
 }}
 fun setForeground(value:Boolean){if(foreground==value)return;if(!value)leaveFact("app_background")else if(state.visitId!=null)stayStarted=elapsedMillis();foreground=value
  if(!value){privatePageAuthorized=false;routineDownloads.values.forEach{if(!it.isCompleted)it.cancel()};routineDownloads.entries.removeAll{!it.value.isCompleted};mediaPreparer?.cancelDownloads();notificationJob?.cancel();mediaJob?.cancel();requestJob?.cancel();state=state.copy(media=null,showEndConfirmation=false)
   if(state.sessionId!=null)requestPrivateStop()
   else if(confirmationAttempted){pollingJob?.cancel();scope.launch{try{cancelPrivateOperation()}catch(c:CancellationException){throw c}catch(e:Exception){if(live)state=state.copy(error=e.message)}}}
  }else if(live&&state.visitId!=null){startNotifications();scope.launch{try{lock.withLock{heartbeat();if(state.sessionId!=null)syncSession();snapshot();if(!state.privateActive)refreshQueue();nextRoutine()}}catch(e:Exception){if(live)state=state.copy(error=e.message)}}}
 }
 fun dismissRecharge(){rechargeDismissed()}
 fun rechargeDismissed(){openedRechargeContext=null;if(state.phase==LiveRoomPhase.WAITING_FUNDS){cancelPrivate();return};state=state.copy(requiresRecharge=false);val original=rechargeGiftScope;rechargeGiftScope=null;if(original!=null&&valid()&&(original!="private"||state.privateActive))openGifts(original=="private",false)}
 fun dismissGifts(){state=state.copy(gifts=emptyList(),giftPanelVisible=false)}
 fun cancelPrivate(){openedRechargeContext=null;privatePageAuthorized=false;if(!live)return;requestJob?.cancel();state=state.copy(media=null,requiresRecharge=false,quote=null);if(state.sessionId!=null){requestPrivateStop();return};pollingJob?.cancel();scope.launch{try{cancelPrivateOperation();if(valid())lock.withLock{nextRoutine()}}catch(c:CancellationException){throw c}catch(e:Exception){if(live)state=state.copy(error=e.message)}}}
 private suspend fun cancelPrivateOperation(){
  if(state.sessionId!=null){stopPrivate();return}
  val original=confirmBody?:store.read("$opPrefix:confirm")?.let(::JSONObject)
  val request=original?.getString("idempotency_key")?.let(::liveRequestId)?:privateRequestId
  val context=original?.let{originalLivePrivateContext(store,opPrefix,it)} ?: emptyMap()
  val acceptedQuote=quoteRaw ?: store.read("$opPrefix:quote")?.let(::JSONObject)
  fun result(status:String){if(request!=null){
   Unit
   Unit
  }}
  try {
   if(confirmationAttempted&&original!=null){
    if(adoptPrivateUnavailable(original))return
    val data=req("POST","/visual-live/private/intents",original)
    privateRequestId=request
    runCatching {val parsed=LiveParsers.intent(data)
     privateResult(parsed.status,extra=buildMap{parsed.session?.let{put("live_session_id",it.id);put("room_mode","private")};if(data.has("shortfall"))put("shortfall",parsed.shortfall)})
    }
    when(data.getString("status")){
     "completed"->{LiveParsers.intent(data);recordPrivateAmount(data.getJSONObject("session"),original,acceptedQuote,context,data);applySession(data.getJSONObject("session"));stopPrivate()}
     "waiting_funds"->{
      val id=data.getString("intent_id")
      val cancelled=req("POST","/visual-live/private/intents/${path(id)}/cancel",JSONObject())
      if(cancelled.getString("status")=="completed"){
       val accepted=req("POST","/visual-live/private/intents",original)
       require(LiveParsers.intent(accepted).status=="completed")
       recordPrivateAmount(accepted.getJSONObject("session"),original,acceptedQuote,context,accepted)
       applySession(accepted.getJSONObject("session"));stopPrivate()
      }else{require(cancelled.getString("status") in setOf("cancelled","expired"));result(cancelled.getString("status"))}
     }
     "cancelled","expired"->result(data.getString("status"))
    }
   }else result("local_cancelled")
  }catch(c:CancellationException){throw c}catch(e:Exception){result("unknown");throw e}
  confirmBody=null;confirmationAttempted=false;store.remove("$opPrefix:confirm");state=state.copy(phase=LiveRoomPhase.PUBLIC,privateActive=false,requiresRecharge=false,quote=null)
 }
 fun close(){openedRechargeContext=null;
  if(!live)return
  privatePageAuthorized=false;expiredTarget=null;live=false
  pollingJob?.cancel();tickerJob?.cancel();routineDownloads.values.forEach{it.cancel()};routineDownloads.clear()
  mediaPreparer?.close();heartbeatJob?.cancel();notificationJob?.cancel();job?.cancel();mediaJob?.cancel();requestJob?.cancel()
  state=state.copy(media=null,showEndConfirmation=false)
  needsLeaveRetry=true;retryClose()
 }
 fun retryClose(){
  if(live||!needsLeaveRetry||leaveCompensationJob?.isActive==true)return
  leaveCompensationJob=scope.launch{repeat(BuildConfig.LIVE_FINAL_REPORT_MAX_ATTEMPTS){attempt->
   try{
    cancelPrivateOperation()
    lock.withLock{
    var visit=state.visitId
    if(visit==null&&visitAttempted){
     val original=req("POST","/visual-live/personas/${path(personaId)}/visits",JSONObject().put("idempotency_key",visitKey).put("client_instance_id",clientId).put("timezone",visitTimezone))
     require(LiveParsers.string(original,"client_instance_id")==clientId)
     visit=LiveParsers.string(original,"visit_id");state=state.copy(visitId=visit)
    }
    if(visit!=null){try{val result=req("POST","/visual-live/visits/${path(visit)}/leave",JSONObject());require(LiveParsers.string(result,"status")=="closed");Unit}
     catch(c:CancellationException){throw c}catch(e:Exception){Unit;throw e}}
   };needsLeaveRetry=false;return@launch}
   catch(c:CancellationException){throw c}
   catch(_:Exception){if(attempt+1<BuildConfig.LIVE_FINAL_REPORT_MAX_ATTEMPTS)delay(minOf(30_000L,1000L shl attempt))}
  }}
 }
 private suspend fun recoverPending(){recoverLiveOperations(gateway,store,analytics)}
}

internal fun liveReliableRejection(error:LiveServiceException):Boolean = error.httpStatus in 0..499 && error.httpStatus !in setOf(408,429)
