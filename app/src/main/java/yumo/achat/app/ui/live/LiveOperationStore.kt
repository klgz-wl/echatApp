package yumo.achat.app.ui.live

import yumo.achat.app.BuildConfig

import android.content.Context
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal interface LiveOperationStore {
 fun keys():Set<String>
 fun read(key:String):String?
 fun save(key:String,value:String)
 fun remove(key:String)
}
internal class MemoryLiveOperationStore:LiveOperationStore {
 private val data=mutableMapOf<String,String>()
 override fun keys()=data.keys.toSet()
 override fun read(key:String)=data[key]
 override fun save(key:String,value:String){data[key]=value}
 override fun remove(key:String){data.remove(key)}
}
internal class PreferencesLiveOperationStore(context:Context,namespace:String):LiveOperationStore {
 private val prefs=context.applicationContext.getSharedPreferences("live_operations",Context.MODE_PRIVATE)
 private val prefix=MessageDigest.getInstance("SHA-256").digest(namespace.toByteArray()).joinToString(""){"%02x".format(it)}
 override fun keys()=prefs.all.keys.filter{it.startsWith("$prefix:")}.map{it.removePrefix("$prefix:")}.toSet()
 override fun read(key:String)=prefs.getString("$prefix:$key",null)
 override fun save(key:String,value:String){check(prefs.edit().putString("$prefix:$key",value).commit()){"Live operation could not be saved"}}
 override fun remove(key:String){check(prefs.edit().remove("$prefix:$key").commit()){"Live operation could not be cleared"}}
}
internal fun liveTime(raw:String):Long {
 val normalized=raw.replace(Regex("\\.(\\d{3})\\d+"),".$1").replace(Regex("Z$"),"+0000").replace(Regex("([+-]\\d\\d):(\\d\\d)$"),"$1$2")
 return listOf("yyyy-MM-dd'T'HH:mm:ss.SSSZ","yyyy-MM-dd'T'HH:mm:ssZ").firstNotNullOfOrNull { pattern ->
  runCatching { SimpleDateFormat(pattern,Locale.US).apply{isLenient=false}.parse(normalized)?.time }.getOrNull()
 } ?: error("Invalid live time")
}
internal fun liveTimestamp(millis:Long)=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US).apply{timeZone=TimeZone.getTimeZone("UTC")}.format(java.util.Date(millis))
internal fun liveDeadline(elapsed:Long,server:String,expires:String)=elapsed+(liveTime(expires)-liveTime(server)).coerceAtLeast(0)

/** Resolve an already attempted gift with its original visit and exact body; never substitutes a new room. */
internal suspend fun recoverPendingLiveGifts(gateway:yumo.achat.core.live.LiveGateway,store:LiveOperationStore,analytics:LiveAnalytics=LiveAnalytics.None){
 for(key in store.keys().filter{it.endsWith(":gift")}){
  val pending=org.json.JSONObject(store.read(key)?:continue)
  val visit=yumo.achat.core.live.LiveParsers.string(pending,"visit")
  val body=pending.getJSONObject("body")
  val digest=runCatching{liveRequestId(body.getString("idempotency_key"))}.getOrNull()
  val properties=runCatching{liveOperationAnalyticsProperties(store,key.removeSuffix(":gift"))+buildMap<String,Any>{
   put("visit_id",visit);digest?.let{put("request_id",it)};put("gift_id",body.getString("gift_id"));put("is_retry",true)
   if(pending.has("price")){put("diamond_cost",pending.getLong("price"));put("price_source","catalog_quote")}
   body.optString("session_id").takeIf{it.isNotBlank()}?.let{put("live_session_id",it);put("room_mode","private")}
  }}.getOrDefault(emptyMap())
  var accepted=false
  try{
   val data=gateway.request("POST","/visual-live/visits/${java.net.URLEncoder.encode(visit,"UTF-8")}/gifts",body)
   yumo.achat.core.live.LiveParsers.string(data,"charge_id");yumo.achat.core.live.LiveParsers.string(data,"event_id")
   accepted=true
   Unit
   val receipt=org.json.JSONObject(pending.toString()).put("response",data)
   val prefix=key.removeSuffix(":gift")
   val receiptKey="$prefix:gift-receipt:${body.getString("idempotency_key")}"
   if(store.read(receiptKey)==null)store.save(receiptKey,receipt.toString())
   recordLiveGiftReceipt(store,receiptKey,analytics)
   store.remove(key)
  }catch(c:kotlinx.coroutines.CancellationException){throw c}catch(e:Exception){
   val insufficient=e is yumo.achat.core.live.LiveServiceException&&liveReliableRejection(e)&&(e.httpStatus==402||e.code=="INSUFFICIENT_BALANCE")&&e.httpStatus!=408&&e.httpStatus<500
   if(!accepted)Unit
   if(e is yumo.achat.core.live.LiveServiceException&&(e.httpStatus==402||e.code=="INSUFFICIENT_BALANCE")&&e.httpStatus!=408&&e.httpStatus<500)store.remove(key)else throw e
  }
 }
}

/** One durable close record owns the frozen facts, acknowledgment and remote terminal state. */
private fun frozenLiveClosure(store:LiveOperationStore,prefix:String,sessionId:String,entries:org.json.JSONArray):org.json.JSONObject = synchronized(store){
 val receiptKey="$prefix:closed:$sessionId:proof"
 store.read(receiptKey)?.let{raw->
  val receipt=org.json.JSONObject(raw)
  check(receipt.getString("session_id")==sessionId&&receipt.getBoolean("final_ack")&&receipt.getBoolean("ended"))
  store.save(receiptKey,raw)
  return@synchronized receipt
 }
 val key="$prefix:closure"
 val raw=store.read(key)
 val proof=raw?.let{org.json.JSONObject(it)}?:org.json.JSONObject().put("session_id",sessionId)
  .put("entries",org.json.JSONArray(entries.toString())).put("final_tail",entries.length()).put("final_ack",false).put("ended",false)
 check(proof.getString("session_id")==sessionId)
 check(proof.getInt("final_tail")==proof.getJSONArray("entries").length())
 // Recommit even a prior successful memory value before relying on its proof.
 store.save(key,proof.toString())
 proof
}
private fun markLiveClosure(store:LiveOperationStore,prefix:String,sessionId:String,field:String):org.json.JSONObject = synchronized(store){
 val receiptKey="$prefix:closed:$sessionId:proof"
 store.read(receiptKey)?.let{raw->
  val receipt=org.json.JSONObject(raw);check(receipt.getString("session_id")==sessionId&&receipt.getBoolean("final_ack")&&receipt.getBoolean("ended"));store.save(receiptKey,raw);return@synchronized receipt
 }
 val key="$prefix:closure";val proof=org.json.JSONObject(checkNotNull(store.read(key)))
 check(proof.getString("session_id")==sessionId)
 proof.put(field,true);store.save(key,proof.toString());proof
}
internal suspend fun finishLiveClosure(gateway:yumo.achat.core.live.LiveGateway,store:LiveOperationStore,prefix:String,sessionId:String,entries:org.json.JSONArray,analytics:LiveAnalytics=LiveAnalytics.None,analyticsProperties:Map<String,Any> = emptyMap()){
 val eventProperties=liveOperationAnalyticsProperties(store,prefix)+analyticsProperties+mapOf("live_session_id" to sessionId,"room_mode" to "private")
 var proof=frozenLiveClosure(store,prefix,sessionId,entries)
 var endError:Exception?=null
 if(!proof.getBoolean("ended")){
  var postError:Exception?=null
  try{
   val result=gateway.request("POST","/visual-live/private/sessions/${java.net.URLEncoder.encode(sessionId,"UTF-8")}/end",org.json.JSONObject())
   check(result.getString("status")=="ended")
  }catch(c:kotlinx.coroutines.CancellationException){throw c}catch(e:Exception){postError=e}
  try{
   val status=gateway.request("GET","/visual-live/private/sessions/${java.net.URLEncoder.encode(sessionId,"UTF-8")}")
   check(status.getString("id")==sessionId&&status.getString("status")=="ended")
   proof=markLiveClosure(store,prefix,sessionId,"ended")
  }catch(c:kotlinx.coroutines.CancellationException){throw c}catch(e:Exception){endError=postError?:e}
 }
 val endStatus=if(proof.getBoolean("ended"))"ended"else"unknown"
 if(endStatus=="ended")Unit
 Unit
 // Reporting starts only after the original stop request and exact terminal lookup were attempted.
 var reportError:Exception?=null
 if(!proof.getBoolean("final_ack")){
  try{
   sendLivePlaybackReport(gateway,sessionId,proof.getJSONArray("entries"),proof.getInt("final_tail"))
   proof=markLiveClosure(store,prefix,sessionId,"final_ack")
  }catch(c:kotlinx.coroutines.CancellationException){throw c}catch(e:Exception){reportError=e}
 }
 if(endError!=null)throw endError
 if(reportError!=null)throw reportError
 check(proof.getBoolean("final_ack")&&proof.getBoolean("ended"))
 // Retain an immutable session-scoped terminal receipt so a late duplicate worker never re-reports an ACKed tail.
 store.save("$prefix:closed:$sessionId:proof",proof.toString())
 synchronized(store){
  val current=store.read("$prefix:session")?:store.read("$prefix:report-session")?:store.read("$prefix:stopping")
  val working=store.read("$prefix:closure")?.let{org.json.JSONObject(it).getString("session_id")}
  if(working==null || (current!=null&&current!=sessionId)||working!=sessionId)return@synchronized
  // The combined terminal proof stays durable until every legacy working key was cleared.
  for(suffix in listOf("report","report-session","entries","session","stopping","confirm","confirm-state","confirm-context","intent","quote","instance"))store.remove("$prefix:$suffix")
  store.remove("$prefix:closure")
 }
}

/** Cold-start cleanup only; never navigates, reopens media, or creates a fresh confirmation. */
internal suspend fun recoverLiveOperations(gateway:yumo.achat.core.live.LiveGateway,store:LiveOperationStore,analytics:LiveAnalytics=LiveAnalytics.None) {
 store.keys().filter{it.contains(":gift-receipt:")}.forEach{recordLiveGiftReceipt(store,it,analytics)}
 recoverPendingLiveGifts(gateway,store,analytics)
 // Receipts survive closure cleanup, so retry these even after the session working keys disappeared.
 store.keys().filter{it.startsWith("room:")&&it.contains(":amount:")}.forEach{key->
  val prefix=key.substringBefore(":amount:");val id=key.substringAfter(":amount:")
  recordLivePrivateAmount(store,prefix,id,analytics,emptyMap())
 }
 fun encode(id:String)=java.net.URLEncoder.encode(id,"UTF-8").replace("+","%20")
 val prefixes=store.keys().filter{it.startsWith("room:")}.mapNotNull{key->
  listOf(":confirm",":session",":stopping",":report-session",":closure").firstOrNull{key.endsWith(it)}?.let{key.removeSuffix(it)}
 }.toSet()
 for(prefix in prefixes){
  val properties=liveOperationAnalyticsProperties(store,prefix)
  fun recordResult(status:String,extra:Map<String,Any> = emptyMap()){
   val identity=properties["request_id"]?:prefix
   Unit
   if(status in setOf("cancelled","expired","local_cancelled","closed","rejected","unknown"))
    Unit
  }
  suspend fun originalRequest(method:String,path:String,body:org.json.JSONObject):org.json.JSONObject = try {
   gateway.request(method,path,body)
  }catch(c:kotlinx.coroutines.CancellationException){throw c}catch(e:Exception){recordResult("unknown");throw e}
  var session=store.read("$prefix:closure")?.let{org.json.JSONObject(it).getString("session_id")}?:store.read("$prefix:session")?:store.read("$prefix:stopping")?:store.read("$prefix:report-session")
  if(session==null)store.read("$prefix:confirm")?.let{raw->
   val original=org.json.JSONObject(raw)
   if(releasePrivateUnavailable(store,prefix,original)){recordResult("rejected");return@let}
   val result=originalRequest("POST","/visual-live/private/intents",original)
   runCatching { val intent=yumo.achat.core.live.LiveParsers.intent(result)
    recordResult(intent.status,buildMap{if(result.has("shortfall"))put("shortfall",intent.shortfall);intent.session?.let{put("live_session_id",it.id);put("room_mode","private")}})
   }
   fun completed(data:org.json.JSONObject):String {
    val sessionData=data.getJSONObject("session");val id=sessionData.getString("id")
    // Parse the complete response before establishing the accepted original debit.
    runCatching {
     require(yumo.achat.core.live.LiveParsers.intent(data).status=="completed")
     val quote=store.read("$prefix:quote")?.let{org.json.JSONObject(it)}
     recordLivePrivateAmount(store,prefix,id,analytics,properties,original,quote,sessionData,data)
    }
    return id
   }
   when(result.getString("status")){
    "completed"->session=completed(result)
    "waiting_funds"->{
     val cancelled=originalRequest("POST","/visual-live/private/intents/${encode(result.getString("intent_id"))}/cancel",org.json.JSONObject())
     if(cancelled.getString("status")=="completed")session=completed(originalRequest("POST","/visual-live/private/intents",original))
     else {check(cancelled.getString("status") in setOf("cancelled","expired"));recordResult(cancelled.getString("status"))}
    }
    "cancelled","expired"->recordResult(result.getString("status"))
    else->error("Unknown private intent")
   }
   // Keep a completed session durable before clearing its original confirmation.
   session?.let{store.save("$prefix:session",it)}
   store.remove("$prefix:confirm")
  }
  session?.let{id->
   recordLivePrivateAmount(store,prefix,id,analytics,properties)
   val proof=store.read("$prefix:closure")?.let{org.json.JSONObject(it)}
   val entries=proof?.getJSONArray("entries")?:store.read("$prefix:entries")?.let{org.json.JSONArray(it)}?:store.read("$prefix:report")?.let{org.json.JSONObject(it).getJSONArray("entries")}?:org.json.JSONArray()
   finishLiveClosure(gateway,store,prefix,id,entries,analytics,properties)
  }
 }
}

/** Resends only genuine persisted facts, in server-sized batches, including missing gaps. */
internal suspend fun sendLivePlaybackReport(
 gateway:yumo.achat.core.live.LiveGateway,sessionId:String,entries:org.json.JSONArray,finalTail:Int?=null,
):org.json.JSONObject {
 val path="/visual-live/private/sessions/${java.net.URLEncoder.encode(sessionId,"UTF-8")}/playback"
 var response:org.json.JSONObject?=null
 var required=(0 until entries.length()).toList()
 repeat(BuildConfig.LIVE_FINAL_REPORT_MAX_ATTEMPTS){
  val batches=required.chunked(100).ifEmpty{listOf(emptyList())}
  for(indices in batches){val batch=org.json.JSONArray();indices.forEach{batch.put(entries.getJSONObject(it))};val body=org.json.JSONObject().put("entries",batch);finalTail?.let{body.put("last_started_seq",it)}
   val data=gateway.request("POST",path,body);check(data.getString("session_id")==sessionId)
   val accepted=data.getInt("accepted_through");check(accepted in 0..entries.length());check(data.getInt("next_expected_seq")==accepted+1);check(data.getInt("highest_received_seq")>=accepted);response=data
  }
  val data=requireNotNull(response);val missing=data.optJSONArray("missing_seq_ranges")?:org.json.JSONArray();val gaps=mutableSetOf<Int>()
  for(i in 0 until missing.length()){val range=missing.getJSONObject(i);val from=range.getInt("from");val to=range.getInt("to");check(from>0&&to>=from&&to<=entries.length());for(seq in from..to)gaps+=seq-1}
  val accepted=data.getInt("accepted_through");for(index in accepted until entries.length())gaps+=index
  if(gaps.isEmpty()&&(finalTail==null||(!data.getBoolean("unknown_tail")&&accepted==finalTail)))return data
  required=gaps.sorted()
 }
 error("Live playback facts require reconciliation")
}

/** Best-effort snapshot of existing operation identity; never modifies the business ledger. */
internal fun liveOperationAnalyticsProperties(store:LiveOperationStore,prefix:String):Map<String,Any> = try {
 buildMap {
  prefix.removePrefix("room:").substringBefore(':').takeIf{it.isNotBlank()}?.let{put("persona_id",it);put("anchor_id",it)}
  val body=store.read("$prefix:confirm")?.let{org.json.JSONObject(it)}
  val state=store.read("$prefix:confirm-state")?.let{org.json.JSONObject(it)}
  body?.let{putAll(originalLivePrivateContext(store,prefix,it))}
  (body?.optString("idempotency_key")?.takeIf{it.isNotBlank()}?:state?.optString("key")?.takeIf{it.isNotBlank()})?.let{put("request_id",liveRequestId(it))}
  body?.optString("visit_id")?.takeIf{it.isNotBlank()}?.let{put("visit_id",it)}
  store.read("$prefix:session")?.let{put("live_session_id",it);put("room_mode","private")}
  store.read("$prefix:quote")?.let{raw->val q=org.json.JSONObject(raw)
   for((field,key) in listOf("minute_price" to "minute_price","initial_minutes" to "initial_minutes","time_cost" to "time_cost","gift_cost" to "gift_cost","diamond_cost" to "total"))
    if(q.has(key)&&q.opt(key) is Number)put(field,q.getLong(key))
   put("price_source","server_quote")
  }
 }
}catch(_:Exception){emptyMap()}

/** Replays the immutable response, never a catalog price or the current wallet. */
internal fun recordLiveGiftReceipt(store:LiveOperationStore,key:String,analytics:LiveAnalytics) {
 runCatching {
  val receipt=org.json.JSONObject(store.read(key)?:return)
  if(receipt.optBoolean("analytics_delivered"))return
  val body=receipt.getJSONObject("body");val data=receipt.getJSONObject("response")
  val request=liveRequestId(body.getString("idempotency_key"))
  val frozen=receipt.optJSONObject("analytics_context")
  val context=buildMap<String,Any>{frozen?.keys()?.forEach{field->frozen.opt(field)?.let{if(it is String||it is Number||it is Boolean)put(field,it)}}}
  val snapshot=yumo.achat.core.wallet.WalletDebitSnapshot.fromJson(data)
  val properties=context+buildMap<String,Any>{
   put("gift_id",body.getString("gift_id"));put("request_id",request);put("charge_id",data.getString("charge_id"))
   put("debit_confirmed",snapshot!=null)
   snapshot?.let{putAll(it.properties());put("gift_cost",it.chargedAmount);put("cost_coin",it.chargedAmount)}
   data.optString("trigger_video_id").takeIf{it.isNotBlank()}?.let{put("trigger_video_id",it)}
  }
  if(analytics.eventAccepted("live_gift_send_success",properties,"gift_success:$request"))
   store.save(key,receipt.put("analytics_delivered",true).toString())
 }
}


internal fun liveScalarContext(value:org.json.JSONObject?):Map<String,Any> = buildMap {
 value?.keys()?.forEach{key->value.opt(key)?.let{if(it is String || it is Number || it is Boolean)put(key,it)}}
}

/** Context is local metadata, correlated to the exact original body; never sent over HTTP. */
internal fun originalLivePrivateContext(store:LiveOperationStore,prefix:String,body:org.json.JSONObject,
 initial:Map<String,Any>?=null):Map<String,Any> {
 val key="$prefix:confirm-context"
 val identity=body.getString("idempotency_key")
 val frozen=store.read(key)?.let{org.json.JSONObject(it)}
 if(frozen!=null && frozen.optString("key")==identity)return liveScalarContext(frozen.optJSONObject("context"))
 if(initial==null)return emptyMap()
 store.save(key,org.json.JSONObject().put("key",identity).put("context",org.json.JSONObject(initial)).toString())
 return initial.toMap()
}
