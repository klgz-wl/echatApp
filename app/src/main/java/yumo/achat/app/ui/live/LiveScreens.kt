package yumo.achat.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import android.os.SystemClock
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.app.ui.imagevideo.ZorvBrandHeader

internal data class LivePersonaUi(val id:String,val name:String,val avatarUrl:String?=null,val description:String?=null,val badge:String?=null,val previewVideoUrl:String?=null)
internal data class LiveCategoryUi(val id:String,val name:String)
internal data class LiveGiftUi(val id:String,val name:String,val price:Long,val icon:String?=null,val privateOnly:Boolean=false,val available:Boolean=true)
internal data class LiveMessageUi(val id:String,val name:String,val text:String,val own:Boolean=false,val gift:Boolean=false,val giftIcon:String?=null)
internal data class LiveQuoteUi(val name:String,val avatarUrl:String?,val minutePrice:Long,val initialMinutes:Int,val total:Long,val rating:String?=null,val ratingCount:Long?=null,val activities:List<String> = emptyList())
internal data class LiveRoomUi(val name:String,val avatarUrl:String?=null,val audience:Long?=null,val privateRoom:Boolean=false,val ready:Boolean=false,val elapsedSeconds:Long=0,val muted:Boolean=false,val messages:List<LiveMessageUi> = emptyList(),val busy:Boolean=false,val error:String?=null,val commentSentSerial:Long=0,val lastSentComment:String?=null)
internal fun liveElapsedText(seconds:Long):String = "%02d:%02d".format(java.util.Locale.ROOT,seconds.coerceAtLeast(0)/60,seconds.coerceAtLeast(0)%60)
internal fun liveGiftEnabled(available:Boolean,busy:Boolean)=available && !busy

@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun LiveCatalogScreen(items:List<LivePersonaUi>,loading:Boolean,error:String?,hasMore:Boolean,categories:List<LiveCategoryUi>,selectedCategory:String?,onCategory:(String)->Unit,onRefresh:()->Unit,onMore:()->Unit,onOpen:(LivePersonaUi)->Unit,onBalance:()->Unit,onProfile:()->Unit,balance:Int,bottomBar:@Composable ()->Unit,
    refreshing:Boolean=false,onRetry:()->Unit=onRefresh,active:Boolean=true,refreshRevision:Long=0) {
 val analytics=LocalLiveAnalytics.current
 val exposure=remember {LiveCardExposure()}
 val cardCoordinates=remember {mutableMapOf<String,LayoutCoordinates>()}
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 var lastCardIndex by remember {mutableStateOf(0)}
 val requestClock=remember {SystemClock.elapsedRealtime()}
 var loadStart by remember {mutableStateOf(requestClock)}
 var homeRendered by remember {mutableStateOf(false)}
 var homeStayStart by remember {mutableStateOf<Long?>(null)}
 fun endHomeStay(type:String){val start=homeStayStart?:return;homeStayStart=null;analytics.event("live_home_leave",mapOf("stay_duration" to (SystemClock.elapsedRealtime()-start).coerceAtLeast(0),"last_card_index" to lastCardIndex,"leave_type" to type))}
 fun expose(id:String,index:Int,coordinates:LayoutCoordinates){
  if(!active||!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)||!coordinates.isAttached)return
  val clipped=coordinates.boundsInWindow()
  if(exposure.claim(id,clipped.width.toDouble()*clipped.height,coordinates.size.width.toDouble()*coordinates.size.height))
   analytics.event("live_card_expose",mapOf("card_id" to id,"card_index" to index,"card_source" to "operation"))
  if(clipped.width>0&&clipped.height>0)lastCardIndex=index
 }
 LaunchedEffect(active){if(!active)exposure.endVisit()}
 LaunchedEffect(active,error){if(active&&error!=null)analytics.event("live_home_error",mapOf("error_code" to "live_catalog_load_failed","error_msg" to "catalog_load_failed"))}

 val gridState=rememberLazyGridState()
 LaunchedEffect(active,lifecycle,items,gridState){if(active)lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
  snapshotFlow{gridState.layoutInfo}.collect{items.forEachIndexed{index,item->cardCoordinates[item.id]?.let{expose(item.id,index+1,it)}}}
 }}
 LaunchedEffect(loading){if(loading&&!homeRendered)loadStart=SystemClock.elapsedRealtime()}
 LaunchedEffect(active,loading,error,items){if(active&&!loading&&error==null&&!homeRendered)lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){withFrameNanos{};if(!homeRendered){homeRendered=true;analytics.event("live_home_view",mapOf("source" to "bottom_tab_live","load_duration" to (SystemClock.elapsedRealtime()-loadStart).coerceAtLeast(0)))}}}
 DisposableEffect(active,lifecycle){
  if(active&&lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))homeStayStart=SystemClock.elapsedRealtime()
  val observer=LifecycleEventObserver{_,event->if(active){if(event==Lifecycle.Event.ON_RESUME)homeStayStart=SystemClock.elapsedRealtime();if(event==Lifecycle.Event.ON_PAUSE)endHomeStay("app_background")}}
  lifecycle.addObserver(observer)
  onDispose{endHomeStay("jump_to_other_page");lifecycle.removeObserver(observer)}
 }
 LaunchedEffect(active){if(!active)homeRendered=false}
 var previewIds by remember { mutableStateOf(emptySet<String>()) }
 var failedPreviews by remember(refreshRevision) { mutableStateOf(emptySet<String>()) }
 val previewUrls=items.mapNotNull{item->item.previewVideoUrl?.let{item.id to it}}.toMap()
 LaunchedEffect(gridState,active,lifecycle,previewUrls,failedPreviews) {
  previewIds=emptySet()
  if(active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
   try {
    snapshotFlow {
     val layout=gridState.layoutInfo
     val candidates=layout.visibleItemsInfo.mapNotNull { info ->
      val id=info.key as? String ?: return@mapNotNull null
      val url=previewUrls[id] ?: return@mapNotNull null
      if("$id:$url" in failedPreviews)return@mapNotNull null
      val height=(minOf(info.offset.y+info.size.height,layout.viewportEndOffset)-maxOf(info.offset.y,layout.viewportStartOffset)).coerceAtLeast(0)
      val width=(minOf(info.offset.x+info.size.width,layout.viewportSize.width)-maxOf(info.offset.x,0)).coerceAtLeast(0)
      val area=info.size.width.toDouble()*info.size.height
      LivePreviewCandidate(id,if(area>0)(height.toDouble()*width/area).toFloat() else 0f,info.index)
     }
     livePreviewIds(candidates,true,gridState.isScrollInProgress)
    }.collect {previewIds=it}
   } finally {previewIds=emptySet()}
  }
 }
 val paging=remember {LivePagingGate()}
 val moreCallback by rememberUpdatedState(onMore)
 val pullState=rememberPullRefreshState(refreshing=loading && refreshing,onRefresh={
    if(!loading && active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))onRefresh()
 })
 LaunchedEffect(gridState,items.size,items.lastOrNull()?.id,refreshRevision,loading,refreshing,error,hasMore,active,lifecycle) {
    if(!active)return@LaunchedEffect
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
        snapshotFlow {gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1}.collect {last ->
            if(paging.claim(refreshRevision,items.size,items.lastOrNull()?.id.orEmpty(),last,loading || refreshing,error!=null,hasMore,active))moreCallback()
        }
    }
 }
 Column(Modifier.fillMaxSize().background(AchatDeepNavy).statusBarsPadding()
  .navigationBarsPadding().padding(horizontal=16.dp,vertical=8.dp)) {
  ZorvBrandHeader(balance,null,{analytics.event("live_setting_click",mapOf("source" to "live_home"));onProfile()},{},onBalance,horizontalPadding=4.dp)
  if(categories.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
   items(categories,key={it.id}){ category -> FilterChip(selectedCategory==category.id,onClick={onCategory(category.id)},label={Text(category.name)}) }
  }
  BoxWithConstraints(Modifier.weight(1f).pullRefresh(pullState,enabled=active).testTag("live-refresh-container")) {
   val emptyHeight=maxHeight
   LazyVerticalGrid(state=gridState,columns=GridCells.Fixed(2),modifier=Modifier.fillMaxSize().testTag("live-catalog-scroll"),
       contentPadding=PaddingValues(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
    if(items.isEmpty()) item(key="empty",span={GridItemSpan(maxLineSpan)}) {
     Column(Modifier.fillMaxWidth().heightIn(min=(emptyHeight-32.dp).coerceAtLeast(0.dp)).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
      if(loading && !refreshing) CircularProgressIndicator(color=AchatCyan)
      Text(error ?: stringResource(if(loading)R.string.live_loading else R.string.live_empty),color=Color.White)
      if(!loading) TextButton(onClick=if(error!=null)onRetry else onRefresh){Text(stringResource(if(error!=null)R.string.live_retry else R.string.live_refresh))}
     }
    }
    items(items,key={it.id}){ item ->
     Box(Modifier.fillMaxWidth().aspectRatio(.63f).clip(RoundedCornerShape(24.dp)).background(AchatSurface).border(1.dp,Color.White.copy(alpha=.08f),RoundedCornerShape(24.dp)).onGloballyPositioned{coordinates->cardCoordinates[item.id]=coordinates;expose(item.id,items.indexOf(item)+1,coordinates)}.clickable{analytics.event("live_card_click",mapOf("card_id" to item.id,"card_index" to items.indexOf(item)+1,"anchor_id" to item.id,"source" to "live_home_feed"));onOpen(item)}) {
      AsyncImage(item.avatarUrl,item.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
      if(active && item.id in previewIds) item.previewVideoUrl?.let {url ->
       LiveCatalogPreview(url,onFailed={failedPreviews=failedPreviews+"${item.id}:$url"},modifier=Modifier.fillMaxSize())
      }
      Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,AchatDeepNavy))))
      LiveCardBadge(Modifier.align(Alignment.TopStart).padding(16.dp))
      item.badge?.takeIf{it.isNotBlank()}?.let { badge -> Text(badge,Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(AchatPink).padding(horizontal=10.dp,vertical=3.dp),color=Color.White,fontSize=10.sp,fontWeight=FontWeight.Bold) }
      Column(Modifier.align(Alignment.BottomStart).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
       Text(item.name,color=Color.White,fontSize=14.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
       item.description?.takeIf{it.isNotBlank()}?.let{Text(it,color=Color(0xFFCBD5E1),fontSize=10.sp,lineHeight=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
      }
     }
    }
    if(items.isNotEmpty()) item(key="paging",span={GridItemSpan(maxLineSpan)}) {
     Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
      if(loading && !refreshing) CircularProgressIndicator(color=AchatCyan,modifier=Modifier.testTag("live-pagination-loading"))
      error?.let {Text(it,color=Color.White);TextButton(onClick=onRetry,enabled=!loading){Text(stringResource(R.string.live_retry))}}
     }
    }
   }
   PullRefreshIndicator(loading && refreshing,pullState,Modifier.align(Alignment.TopCenter).testTag("live-pull-refresh"),backgroundColor=AchatSurface,contentColor=AchatCyan)
  }
  bottomBar()
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveGiftSheet(gifts:List<LiveGiftUi>,loading:Boolean,busy:Boolean,error:String?,onGift:(LiveGiftUi)->Unit,onClose:()->Unit,onRetry:()->Unit,roomProperties:Map<String,Any> = emptyMap()) {
 val analytics=LocalLiveAnalytics.current
 val exposed=remember {LiveCardExposure()}
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 ModalBottomSheet(onDismissRequest=onClose,containerColor=AchatSurface) {
  Column(Modifier.fillMaxWidth().padding(horizontal=24.dp).navigationBarsPadding()) {
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.live_send_tip),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold);LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onClose)}
   if(loading) CircularProgressIndicator(color=AchatCyan)
   error?.let {Text(it,color=Color.White);TextButton(onClick=onRetry){Text(stringResource(R.string.live_retry))}}
   if(!loading&&error==null&&gifts.isEmpty()) Text(stringResource(R.string.live_gifts_empty),color=Color.LightGray)
   LazyColumn(Modifier.fillMaxWidth().heightIn(max=520.dp),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
    items(gifts,key={it.id}){ gift ->
     Surface(onClick={onGift(gift)},enabled=liveGiftEnabled(gift.available,busy),color=Color(0xFF292F3E),shape=RoundedCornerShape(12.dp)) {
      Row(Modifier.fillMaxWidth().onGloballyPositioned{c->
       val b=c.boundsInWindow()
       if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&exposed.claim(gift.id,b.width.toDouble()*b.height,c.size.width.toDouble()*c.size.height))analytics.event("live_gift_expose",roomProperties+mapOf("tab_type" to if(gift.privateOnly)"private_gift"else"public_gift","gift_id" to gift.id,"gift_cost" to gift.price))
      }.padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
       gift.icon?.let {AsyncImage(it,null,Modifier.size(24.dp),contentScale=ContentScale.Fit)}
       Text(gift.name,Modifier.weight(1f),color=Color.White,fontSize=13.sp)
       if(gift.privateOnly) Text(stringResource(R.string.live_private),color=AchatCyan,fontSize=10.sp)
       Text(stringResource(R.string.live_price,gift.price),color=AchatCyan,fontSize=12.sp)
      }
     }
    }
   }
   if(busy) Text(stringResource(R.string.live_sending),color=AchatCyan)
  }
 }
}

@Composable
internal fun LiveEndConfirmation(name:String,avatarUrl:String?,initialMinutes:Int,busy:Boolean,error:String?,onEnd:()->Unit,onContinue:()->Unit) {
 Dialog(onDismissRequest=onContinue) {
  Surface(shape=RoundedCornerShape(24.dp),color=AchatSurface,modifier=Modifier.border(1.dp,AchatCyan.copy(alpha=.4f),RoundedCornerShape(24.dp))) {
   Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)) {
    Box(Modifier.fillMaxWidth()){LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onContinue,Modifier.align(Alignment.TopEnd));AsyncImage(avatarUrl,name,Modifier.align(Alignment.Center).size(80.dp).clip(CircleShape).border(2.dp,AchatCyan,CircleShape),contentScale=ContentScale.Crop)}
    Text(stringResource(R.string.live_end_title),color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Bold)
    Text(stringResource(R.string.live_end_body,initialMinutes),color=Color.LightGray)
    error?.let{Text(it,color=Color.White)}
    LivePrimary(R.string.live_end_confirm,onEnd,Modifier.fillMaxWidth(),!busy)
    OutlinedButton(onClick=onContinue,modifier=Modifier.fillMaxWidth()){Text(stringResource(R.string.live_continue),color=Color.White)}
    if(busy)CircularProgressIndicator(color=AchatCyan)
   }
  }
 }
}

@Composable
internal fun LiveWaitingDialog(ended:Boolean,error:String?,onClose:()->Unit,onRetry:()->Unit) {
 Dialog(onDismissRequest=onClose) {
  Surface(shape=RoundedCornerShape(24.dp),color=AchatSurface,modifier=Modifier.border(1.dp,AchatCyan.copy(alpha=.4f),RoundedCornerShape(24.dp))) {
   Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(24.dp)) {
    Box(Modifier.fillMaxWidth()){LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onClose,Modifier.align(Alignment.TopEnd))}
    Text(stringResource(if(ended)R.string.live_ended_title else R.string.live_wait_title),color=Color.LightGray)
    Text(stringResource(if(ended)R.string.live_ended_body else R.string.live_wait_body),color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold)
    if(error==null) CircularProgressIndicator(Modifier.size(80.dp),color=AchatCyan,strokeWidth=4.dp)
    else {Text(error,color=Color.White);TextButton(onClick=onRetry){Text(stringResource(R.string.live_retry))}}
    Spacer(Modifier.height(16.dp))
   }
  }
 }
}

@Composable
internal fun LiveReportConfirmation(busy:Boolean,error:String?,onConfirm:()->Unit,onClose:()->Unit) {
 AlertDialog(onDismissRequest=onClose,title={Text(stringResource(R.string.live_report_title))},text={Column{Text(stringResource(R.string.live_report_body));error?.let{Text(it)};if(busy)CircularProgressIndicator()}},confirmButton={TextButton(onClick=onConfirm,enabled=!busy){Text(stringResource(R.string.live_report_confirm))}},dismissButton={TextButton(onClick=onClose){Text(stringResource(R.string.live_cancel))}},containerColor=AchatSurface,titleContentColor=Color.White,textContentColor=Color.White)
}

@Composable
private fun LivePrimary(label:Int,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true) {
 Button(onClick=onClick,enabled=enabled,modifier=modifier.heightIn(min=48.dp),shape=CircleShape,colors=ButtonDefaults.buttonColors(containerColor=AchatPink)){Text(stringResource(label),maxLines=1,overflow=TextOverflow.Ellipsis,color=Color.White,fontWeight=FontWeight.Bold)}
}
@Composable
private fun LiveIcon(icon:Int,label:Int,onClick:()->Unit,modifier:Modifier=Modifier) {
 IconButton(onClick=onClick,modifier=modifier.size(40.dp).clip(CircleShape).background(AchatSurface.copy(alpha=.65f))){Icon(painterResource(icon),stringResource(label),Modifier.size(20.dp),tint=Color.White)}
}

internal data class LiveRechargeProductUi(val id:String,val credits:Long,val bonus:Long=0,val priceText:String)

@Composable
internal fun LivePrivateUnavailableDialog(onClose:()->Unit) {
 Dialog(onDismissRequest=onClose) {
  Surface(shape=RoundedCornerShape(24.dp),color=AchatSurface,
   modifier=Modifier.border(1.dp,AchatCyan.copy(alpha=.4f),RoundedCornerShape(24.dp))) {
   Column(Modifier.fillMaxWidth().padding(16.dp)) {
    IconButton(onClick=onClose,modifier=Modifier.align(Alignment.End).size(48.dp)) {
     Icon(painterResource(R.drawable.ic_drama_episode_close),stringResource(R.string.live_close),tint=Color.White)
    }
    Text(stringResource(R.string.live_private_unavailable),color=Color.White,
     modifier=Modifier.padding(horizontal=8.dp).padding(bottom=24.dp))
   }
  }
 }
}

@Composable
internal fun LiveCardBadge(modifier: Modifier = Modifier) {
 Row(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .2f))
  .border(1.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(12.dp))
  .padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
  Box(Modifier.size(6.dp).background(Color(0xFFFF304B), CircleShape))
  Spacer(Modifier.width(4.dp))
  Text(stringResource(R.string.live_menu), color = Color.White, fontSize = 12.sp)
 }
}
