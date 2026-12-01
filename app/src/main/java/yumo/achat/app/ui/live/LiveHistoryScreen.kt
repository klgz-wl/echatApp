package yumo.achat.app.ui.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.net.URLEncoder
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.core.live.LiveGateway

internal data class LiveReplayItem(val id:String,val sessionId:String?,val startedAt:String?,val status:String?)
internal data class LiveReplayPage(val items:List<LiveReplayItem>,val cursor:String?,val hasMore:Boolean)
internal data class LiveReplaySegment(val seq:Long,val instanceId:String,val grant:String,val entryId:String,val assetId:String,val startedAt:String)
internal data class LiveReplayDetail(val sessionId:String,val status:String,val segments:List<LiveReplaySegment>,val partial:Boolean)
private fun JSONObject.historyString(key:String)=get(key).let{require(it is String&&it.isNotBlank());it}
private fun JSONObject.historyOptionalString(key:String):String?=if(!has(key)||isNull(key))null else get(key).let{require(it is String);it}
private fun JSONObject.historyLong(key:String):Long=get(key).let{require(it is Int||it is Long);(it as Number).toLong()}
private fun JSONObject.historyArray(key:String):JSONArray=if(!has(key))JSONArray()else getJSONArray(key)
internal fun parseLiveReplayPage(data:JSONObject):LiveReplayPage {
 val raw=if(data.isNull("next_cursor"))null else data.opt("next_cursor")
 val cursor=when(raw){null->null;is String->raw.takeIf{it.isNotEmpty()};is Int->raw.also{require(it>=0)}.toString();is Long->raw.also{require(it>=0)}.toString();else->error("Invalid replay cursor")}
 val more=if(data.has("has_more"))data.get("has_more").also{require(it is Boolean)} as Boolean else false
 require(!more||cursor!=null)
 val array=data.historyArray("items")
 val items=(0 until array.length()).map{index->val row=array.getJSONObject(index);val session=row.historyOptionalString("session_id")?.also{require(it.isNotBlank())};val id=row.historyOptionalString("id")?.takeIf{it.isNotBlank()}?:requireNotNull(session);LiveReplayItem(id,session,row.historyOptionalString("started_at"),row.historyOptionalString("replay_status")?:row.historyOptionalString("status"))}
 require(items.map{it.id}.distinct().size==items.size)
 return LiveReplayPage(items,cursor,more)
}
internal fun parseLiveReplayDetail(data:JSONObject,item:LiveReplayItem):LiveReplayDetail {
 val session=data.historyString("session_id");require(session==(item.sessionId?:item.id))
 val status=data.historyString("replay_status")
 val assets=data.historyArray("assets")
 val grants=mutableMapOf<String,String>()
 for(i in 0 until assets.length()){val a=assets.getJSONObject(i);val id=a.historyString("asset_version_id");require(id !in grants&&a.historyLong("duration_ms")>=0);grants[id]=a.historyString("media_grant")}
 val array=data.historyArray("entries")
 val sequences=mutableSetOf<Long>()
 val segments=(0 until array.length()).map{index->val e=array.getJSONObject(index);e.historyString("id");e.historyString("started_at");require(e.historyString("session_id")==session);val seq=e.historyLong("seq");require(seq>0&&sequences.add(seq));LiveReplaySegment(seq,e.historyString("play_instance_id"),requireNotNull(grants[e.historyString("asset_version_id")]),e.historyString("id"),e.historyString("asset_version_id"),e.historyString("started_at"))}.sortedBy{it.seq}
 val unknown=if(data.has("unknown_tail"))data.get("unknown_tail").also{require(it is Boolean)} as Boolean else false
 return LiveReplayDetail(session,status,segments,unknown||data.historyArray("missing_seq_ranges").length()>0)
}
private fun historyPath(value:String)=URLEncoder.encode(value,"UTF-8").replace("+","%20")

/** Read-only history: requests never create visits, playback instances, receipts, or purchases. */
@Composable
internal fun LiveHistoryScreen(gateway:LiveGateway,onBack:()->Unit,source:String="profile") {
 val analytics=LocalLiveAnalytics.current
 val scope=rememberCoroutineScope()
 var rows by remember(gateway){mutableStateOf<List<LiveReplayItem>>(emptyList())}
 var cursor by remember(gateway){mutableStateOf<String?>(null)}
 var cursorHistory by remember(gateway){mutableStateOf<Set<String>>(emptySet())}
 var hasMore by remember(gateway){mutableStateOf(false)}
 var loading by remember(gateway){mutableStateOf(false)}
 var failed by remember(gateway){mutableStateOf(false)}
 var failedRefresh by remember(gateway){mutableStateOf(true)}
 var selected by remember(gateway){mutableStateOf<LiveReplayItem?>(null)}
 var listJob by remember(gateway){mutableStateOf<Job?>(null)}
 var listSerial by remember(gateway){mutableLongStateOf(0)}
 fun load(refresh:Boolean){
  if(loading)return
  val serial=++listSerial
  loading=true;failed=false;failedRefresh=refresh
  listJob=scope.launch {
   try{
    val requestCursor=if(refresh)null else cursor
    val response=parseLiveReplayPage(gateway.request("GET","/visual-live/replays?limit=20"+(requestCursor?.let{"&cursor=${historyPath(it)}"}?:"")))
    if(serial!=listSerial)return@launch
    if(response.hasMore)require(response.cursor!=requestCursor&&(refresh||response.cursor !in cursorHistory))
    rows=(if(refresh)response.items else rows+response.items).distinctBy{it.id}
    cursor=response.cursor;hasMore=response.hasMore
    cursorHistory=(if(refresh)emptySet()else cursorHistory)+listOfNotNull(response.cursor)
    analytics.event("live_replay_list_result",mapOf("status" to "success","is_refresh" to refresh,"item_count" to response.items.size,"has_more" to response.hasMore))
   }catch(c:CancellationException){throw c}catch(_:Exception){if(serial==listSerial){failed=true;analytics.event("live_replay_list_result",mapOf("status" to "failed","is_refresh" to refresh))}}
   finally{if(serial==listSerial)loading=false}
  }
 }
 LaunchedEffect(gateway){load(true)}
 DisposableEffect(gateway){onDispose{listSerial++;listJob?.cancel()}}
 fun back(){if(selected!=null)selected=null else onBack()}
 BackHandler(onBack=::back)
 val chosen=selected
 if(chosen!=null){LiveReplayDetailScreen(gateway,chosen,onBack={selected=null},source=source);return}
 LiveHistoryPage(analytics,"live_history",source)
 Column(Modifier.fillMaxSize().background(AchatDeepNavy).statusBarsPadding().navigationBarsPadding()) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick=::back){Text(stringResource(R.string.live_history_back))};TextButton(onClick={load(true)},enabled=!loading){Text(stringResource(R.string.live_history_refresh))}}
  Text(stringResource(R.string.live_history_title),Modifier.padding(horizontal=20.dp,vertical=12.dp),color=Color.White,fontSize=24.sp)
  LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
   items(rows,key={it.id}){row->Surface(color=AchatSurface,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().clickable{selected=row}){Column(Modifier.padding(16.dp)){row.startedAt?.let{Text(it,color=Color.White)};row.status?.let{Text(it,color=AchatCyan)}}}}
   item {
    if(loading)CircularProgressIndicator(color=AchatCyan)
    if(failed){Text(stringResource(R.string.live_history_error),color=Color.White);TextButton(onClick={load(failedRefresh)}){Text(stringResource(R.string.live_history_retry))}}
    else if(!loading&&hasMore)TextButton(onClick={load(false)}){Text(stringResource(R.string.live_history_more))}
    else if(!loading&&rows.isEmpty())Text(stringResource(R.string.live_history_empty),color=Color.White)
   }
  }
 }
}

@Composable
private fun LiveReplayDetailScreen(gateway:LiveGateway,item:LiveReplayItem,onBack:()->Unit,source:String) {
 val analytics=LocalLiveAnalytics.current
 LiveHistoryPage(analytics,"record",source)
 val context=androidx.compose.ui.platform.LocalContext.current.applicationContext
 val scope=rememberCoroutineScope()
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 val preparer=remember(gateway,item.id){LiveMediaPreparer(File(context.cacheDir,"live-history/${java.util.UUID.randomUUID()}"))}
 var detail by remember(gateway,item.id){mutableStateOf<LiveReplayDetail?>(null)}
 var target by remember(gateway,item.id){mutableStateOf<LiveMediaTarget?>(null)}
 var loading by remember{mutableStateOf(false)}
 var detailError by remember{mutableStateOf(false)}
 var mediaError by remember{mutableStateOf(false)}
 var paused by remember{mutableStateOf(false)}
 var finished by remember{mutableStateOf(false)}
 var segmentIndex by remember{mutableIntStateOf(0)}
 var generation by remember{mutableLongStateOf(0)}
 var operation by remember{mutableStateOf<Job?>(null)}
 var foreground by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
 fun play(index:Int){
  operation?.cancel();preparer.cancelDownloads()
  target=null;mediaError=false;finished=false;paused=false
  val bound=detail?:return
  val segment=bound.segments.getOrNull(index)?:run{finished=true;loading=false;return}
  segmentIndex=index
  val version=++generation
  loading=true
  operation=scope.launch{
   try {
    val url = try {
     val media=gateway.request("GET","/visual-live/media/${historyPath(segment.grant)}")
     val resolved=media.historyString("url")
     val uri=java.net.URI(resolved)
     require(uri.scheme in setOf("http","https") && !uri.host.isNullOrBlank())
     if(version!=generation||!foreground)return@launch
     analytics.event("live_replay_media_result",mapOf("replay_id" to item.id,"seq" to segment.seq,"status" to "resolved","asset_version_id" to segment.assetId))
     resolved
    } catch(c:CancellationException){throw c}
    catch(e:Exception) {
     if(version==generation&&foreground)analytics.event("live_replay_media_result",mapOf("replay_id" to item.id,"seq" to segment.seq,"status" to "failed"))
     throw e
    }
    // History expiry metadata never supplies a client wall-clock cutoff.
    val local=preparer.prepare(url)
    if(version!=generation||!foreground)return@launch
    target=LiveMediaTarget(local,version)
   }catch(c:CancellationException){throw c}catch(_:Exception){if(version==generation&&foreground)mediaError=true}
   finally{if(version==generation)loading=false}
  }
 }
 fun refresh(){
  operation?.cancel();preparer.cancelDownloads();target=null
  val version=++generation
  loading=true;detailError=false;mediaError=false;paused=false;finished=false
  operation=scope.launch {
   try {
    val parsed=parseLiveReplayDetail(gateway.request("GET","/visual-live/replays/${historyPath(item.id)}"),item)
    if(version!=generation)return@launch
    val prior=detail?.segments.orEmpty().associateBy{it.seq}
    parsed.segments.forEach{segment->prior[segment.seq]?.let{old->require(old.instanceId==segment.instanceId&&old.entryId==segment.entryId&&old.assetId==segment.assetId&&old.startedAt==segment.startedAt)}}
    detail=parsed;segmentIndex=0;loading=false
    analytics.event("live_replay_detail_result",mapOf("replay_id" to item.id,"status" to "success","live_session_id" to parsed.sessionId,"replay_status" to parsed.status,"entry_count" to parsed.segments.size))
    if(parsed.segments.isNotEmpty()&&foreground)play(0)
   }catch(c:CancellationException){throw c}catch(_:Exception){if(version==generation&&foreground){detailError=true;analytics.event("live_replay_detail_result",mapOf("replay_id" to item.id,"status" to "failed"))}}
   finally{if(version==generation)loading=false}
  }
 }
 LaunchedEffect(gateway,item.id){refresh()}
 DisposableEffect(lifecycle,preparer) {
  val observer=LifecycleEventObserver{_,event->
   if(event==Lifecycle.Event.ON_PAUSE){foreground=false;generation++;target=null;operation?.cancel();preparer.cancelDownloads();loading=false;paused=true}
   if(event==Lifecycle.Event.ON_RESUME)foreground=true
  }
  lifecycle.addObserver(observer)
  onDispose{lifecycle.removeObserver(observer);generation++;operation?.cancel();preparer.close()}
 }
 BackHandler{generation++;target=null;operation?.cancel();onBack()}
 Column(Modifier.fillMaxSize().background(AchatDeepNavy).statusBarsPadding().navigationBarsPadding()) {
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick={generation++;target=null;operation?.cancel();onBack()}){Text(stringResource(R.string.live_history_back))};TextButton(onClick=::refresh,enabled=!loading){Text(stringResource(R.string.live_history_refresh))}}
  detail?.let{Text(it.status,Modifier.padding(horizontal=20.dp),color=AchatCyan);if(it.partial)Text(stringResource(R.string.live_history_partial),Modifier.padding(20.dp),color=Color.LightGray)}
  Box(Modifier.fillMaxWidth().weight(1f)) {
   NativeLiveMedia(target,false,onStarted={},onEnded={version->if(target?.version==version){detail?.segments?.getOrNull(segmentIndex)?.let { analytics.event("live_replay_playback",mapOf("replay_id" to item.id,"seq" to it.seq,"status" to "completed")) };target=null;play(segmentIndex+1)}},onFailed={version->if(target?.version==version){target=null;mediaError=true}},modifier=Modifier.fillMaxSize())
  }
  Column(Modifier.padding(20.dp)) {
   if(loading)CircularProgressIndicator(color=AchatCyan)
   when {
    detailError->{Text(stringResource(R.string.live_history_error),color=Color.White);TextButton(onClick=::refresh){Text(stringResource(R.string.live_history_retry))}}
    mediaError->{Text(stringResource(R.string.live_history_media_error),color=Color.White);TextButton(onClick={play(segmentIndex)}){Text(stringResource(R.string.live_history_retry))}}
    paused&&detail?.segments?.isNotEmpty()==true->TextButton(onClick={play(segmentIndex)}){Text(stringResource(R.string.live_history_continue))}
    finished->Text(stringResource(R.string.live_history_finished),color=Color.White)
    !loading&&detail?.segments?.isEmpty()==true->Text(stringResource(R.string.live_history_unready),color=Color.White)
   }
  }
 }
}

@Composable
private fun LiveHistoryPage(analytics:LiveAnalytics,page:String,source:String) {
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 LaunchedEffect(analytics,page,source,lifecycle) {
  lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
   analytics.event("page_view",mapOf("page_name" to if(page=="record")"live_history" else page,"page_variant" to page,"source" to source))
   kotlinx.coroutines.awaitCancellation()
  }
 }
}
