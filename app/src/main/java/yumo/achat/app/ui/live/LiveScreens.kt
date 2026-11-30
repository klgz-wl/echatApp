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

internal data class LivePersonaUi(val id:String,val name:String,val avatarUrl:String?=null,val description:String?=null,val badge:String?=null)
internal data class LiveCategoryUi(val id:String,val name:String)
internal data class LiveGiftUi(val id:String,val name:String,val price:Long,val icon:String?=null,val privateOnly:Boolean=false,val available:Boolean=true)
internal data class LiveMessageUi(val id:String,val name:String,val text:String,val own:Boolean=false,val gift:Boolean=false)
internal data class LiveQuoteUi(val name:String,val avatarUrl:String?,val minutePrice:Long,val initialMinutes:Int,val total:Long,val rating:String?=null,val ratingCount:Long?=null)
internal data class LiveRoomUi(val name:String,val avatarUrl:String?=null,val audience:Long?=null,val privateRoom:Boolean=false,val ready:Boolean=false,val elapsedSeconds:Long=0,val muted:Boolean=false,val messages:List<LiveMessageUi> = emptyList(),val busy:Boolean=false,val error:String?=null,val commentSentSerial:Long=0,val lastSentComment:String?=null)
internal fun liveElapsedText(seconds:Long):String = "%02d:%02d".format(java.util.Locale.ROOT,seconds.coerceAtLeast(0)/60,seconds.coerceAtLeast(0)%60)
internal fun liveGiftEnabled(available:Boolean,busy:Boolean)=available && !busy

@Composable
internal fun LiveCatalogScreen(items:List<LivePersonaUi>,loading:Boolean,error:String?,hasMore:Boolean,categories:List<LiveCategoryUi>,selectedCategory:String?,onCategory:(String)->Unit,onRefresh:()->Unit,onMore:()->Unit,onOpen:(LivePersonaUi)->Unit,onBalance:()->Unit,onProfile:()->Unit,balance:Int,bottomBar:@Composable ()->Unit) {
 Column(Modifier.fillMaxSize().background(AchatDeepNavy).statusBarsPadding()
  .navigationBarsPadding().padding(horizontal=16.dp,vertical=8.dp)) {
  ZorvBrandHeader(balance,null,onProfile,{},onBalance,horizontalPadding=4.dp)
  if(categories.isNotEmpty()) androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
   items(categories,key={it.id}){ category -> FilterChip(selectedCategory==category.id,onClick={onCategory(category.id)},label={Text(category.name)}) }
  }
  Box(Modifier.weight(1f)) {
   if(items.isEmpty()) Column(Modifier.align(Alignment.Center).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
    if(loading) CircularProgressIndicator(color=AchatCyan)
    Text(error ?: stringResource(if(loading)R.string.live_loading else R.string.live_empty),color=Color.White)
    if(!loading) TextButton(onClick=onRefresh){Text(stringResource(if(error!=null)R.string.live_retry else R.string.live_refresh))}
   } else LazyVerticalGrid(columns=GridCells.Fixed(2),contentPadding=PaddingValues(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
    items(items,key={it.id}){ item ->
     Box(Modifier.fillMaxWidth().aspectRatio(.63f).clip(RoundedCornerShape(24.dp)).background(AchatSurface).border(1.dp,Color.White.copy(alpha=.08f),RoundedCornerShape(24.dp)).clickable{onOpen(item)}) {
      AsyncImage(item.avatarUrl,item.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
      Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,AchatDeepNavy))))
      item.badge?.takeIf{it.isNotBlank()}?.let { badge -> Text(badge,Modifier.align(Alignment.TopEnd).padding(10.dp).clip(CircleShape).background(AchatPink).padding(horizontal=10.dp,vertical=3.dp),color=Color.White,fontSize=10.sp,fontWeight=FontWeight.Bold) }
      Column(Modifier.align(Alignment.BottomStart).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
       Text(item.name,color=Color.White,fontSize=14.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
       item.description?.takeIf{it.isNotBlank()}?.let{Text(it,color=Color(0xFFCBD5E1),fontSize=10.sp,lineHeight=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
      }
     }
    }
    item(span={GridItemSpan(maxLineSpan)}) { Column {
     if(loading) CircularProgressIndicator(color=AchatCyan)
     error?.let {Text(it,color=Color.White)}
     if(hasMore || error!=null) TextButton(onClick=onMore,enabled=!loading){Text(stringResource(if(error!=null)R.string.live_retry else R.string.live_more))}
     TextButton(onClick=onRefresh,enabled=!loading){Text(stringResource(R.string.live_refresh))}
    } }
   }
  }
  bottomBar()
 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveGiftSheet(gifts:List<LiveGiftUi>,loading:Boolean,busy:Boolean,error:String?,onGift:(LiveGiftUi)->Unit,onClose:()->Unit,onRetry:()->Unit) {
 ModalBottomSheet(onDismissRequest=onClose,containerColor=AchatSurface) {
  Column(Modifier.fillMaxWidth().padding(horizontal=24.dp).navigationBarsPadding()) {
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.live_send_tip),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold);LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onClose)}
   if(loading) CircularProgressIndicator(color=AchatCyan)
   error?.let {Text(it,color=Color.White);TextButton(onClick=onRetry){Text(stringResource(R.string.live_retry))}}
   if(!loading&&error==null&&gifts.isEmpty()) Text(stringResource(R.string.live_gifts_empty),color=Color.LightGray)
   LazyColumn(Modifier.fillMaxWidth().heightIn(max=520.dp),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
    items(gifts,key={it.id}){ gift ->
     Surface(onClick={onGift(gift)},enabled=liveGiftEnabled(gift.available,busy),color=Color(0xFF292F3E),shape=RoundedCornerShape(12.dp)) {
      Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveQuoteSheet(quote:LiveQuoteUi?,loading:Boolean,busy:Boolean,error:String?,onStart:()->Unit,onClose:()->Unit,onRetry:()->Unit) {
 ModalBottomSheet(onDismissRequest=onClose,containerColor=AchatSurface) {
  Column(Modifier.fillMaxWidth().padding(24.dp).navigationBarsPadding(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(stringResource(R.string.live_quote_title),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold);LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onClose)}
   if(loading||busy) CircularProgressIndicator(color=AchatCyan)
   error?.let {Text(it,color=Color.White);TextButton(onClick=onRetry,enabled=!busy){Text(stringResource(R.string.live_retry))}}
   quote?.let {
    Row(verticalAlignment=Alignment.CenterVertically) {
     AsyncImage(it.avatarUrl,it.name,Modifier.size(52.dp).clip(CircleShape),contentScale=ContentScale.Crop)
     Column(Modifier.padding(start=12.dp)) {
      Text(it.name,color=Color.White,fontWeight=FontWeight.Bold,fontSize=18.sp)
      if(it.rating!=null&&it.ratingCount!=null)Text(stringResource(R.string.live_rating,it.rating,it.ratingCount),color=Color.LightGray,fontSize=12.sp)
     }
    }
    Button(onClick=onStart,enabled=!loading&&!busy&&error==null,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=AchatPink),shape=CircleShape){Text(stringResource(R.string.live_quote_start,it.minutePrice))}
    Text(stringResource(R.string.live_initial,it.initialMinutes,it.total),color=Color.LightGray,fontSize=12.sp)
    Text(stringResource(R.string.live_quote_explanation),color=Color.LightGray,fontSize=12.sp)
   }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveRechargeSheet(products:List<LiveRechargeProductUi>,selectedId:String?,loading:Boolean,busy:Boolean,error:String?,status:String?,onSelect:(String)->Unit,onBuy:()->Unit,onClose:()->Unit,onRetry:()->Unit,selectionLocked:Boolean=false,checkStatus:Boolean=false) {
 ModalBottomSheet(onDismissRequest=onClose,containerColor=AchatSurface) {
  Column(Modifier.fillMaxWidth().padding(24.dp).navigationBarsPadding(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
    Text(stringResource(R.string.live_recharge_title),color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Bold)
    LiveIcon(R.drawable.ic_drama_episode_close,R.string.live_close,onClose)
   }
   Text(stringResource(R.string.live_recharge_body),color=Color.LightGray,fontSize=12.sp)
   if(loading||busy)CircularProgressIndicator(color=AchatCyan)
   error?.let{Text(it,color=Color.White);TextButton(onClick=onRetry,enabled=!busy){Text(stringResource(R.string.live_retry))}}
   status?.let{Text(it,color=AchatCyan)}
   if(!loading&&error==null&&products.isEmpty())Text(stringResource(R.string.live_products_empty),color=Color.LightGray)
   LazyColumn(Modifier.heightIn(max=360.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
    items(products,key={it.id}){ product ->
     val selected=product.id==selectedId
     Surface(onClick={onSelect(product.id)},enabled=!busy&&!loading&&!selectionLocked,color=if(selected)AchatCyan.copy(alpha=.12f)else Color(0xFF111626),shape=RoundedCornerShape(16.dp),modifier=Modifier.border(1.dp,if(selected)AchatCyan else Color.White.copy(alpha=.12f),RoundedCornerShape(16.dp))) {
      Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
       Text(stringResource(R.string.live_price,product.credits),Modifier.weight(1f),color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold)
       if(product.bonus>0)Text(stringResource(R.string.live_bonus,product.bonus),color=AchatCyan,fontSize=11.sp)
       Text(product.priceText,color=if(selected)AchatCyan else Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold)
      }
     }
    }
   }
   LivePrimary(if(checkStatus)R.string.top_up_check_payment_status else R.string.live_buy,onBuy,Modifier.fillMaxWidth(),!busy&&(checkStatus||(!loading&&error==null&&products.any{it.id==selectedId})))
  }
 }
}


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
