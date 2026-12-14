package yumo.achat.app.ui.imagevideo

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import coil.request.ImageRequest
import coil.size.Scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.core.backend.*

private val DiscoveryMagenta=Color(0xFFE024C3)
private val DiscoveryCyan=Color(0xFF00F2FE)

@Composable
internal fun DramaSectionHeader(title:String,onMore:()->Unit) {
    val first=title.substringBefore(' ')
    val emphasis=if(title.startsWith("Top 10"))"Top 10" else first
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color=DiscoveryMagenta)){append(emphasis)}
            withStyle(SpanStyle(color=Color.White)){append(title.removePrefix(emphasis))}
        },fontWeight=FontWeight.ExtraBold,fontSize=18.sp,modifier=Modifier.weight(1f))
        TextButton(onClick=onMore,contentPadding=PaddingValues(start=8.dp),modifier=Modifier.testTag("drama-more-$title")) {
            Text(stringResource(R.string.drama_discovery_more),color=DiscoveryCyan,fontSize=16.sp)
        }
    }
}

@Composable
internal fun DramaPoster(drama:ShortDramaSummary,modifier:Modifier,rank:Int?=null,onClick:()->Unit) {
    val shape=RoundedCornerShape(16.dp)
    val gold=Color(0xFFF5C84B)
    val accent=if(rank==1)gold else if(rank!=null)DiscoveryCyan else Color(0xFFA855F7)
    Box(modifier.aspectRatio(if(rank==null).65f else .67f)
        .shadow(if(rank!=null)8.dp else 0.dp,shape,clip=false,ambientColor=accent.copy(alpha=.25f),spotColor=accent.copy(alpha=.25f))
        .clip(shape).background(DramaGlass).border(1.dp,accent.copy(alpha=if(rank!=null).4f else .2f),shape)
        .clickable(enabled=drama.firstEpisodeId.isNotBlank(),role=Role.Button,onClick=onClick).testTag("drama-card-${drama.dramaId}")) {
        AsyncImage(drama.posterUrl,drama.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,Color(0xEE000000)))))
        if(rank!=null) {
            Row(Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(bottomEnd=12.dp))
                .background(Brush.horizontalGradient(if(rank==1)listOf(Color(0xFFFF4F68),Color(0xFFF5B42C)) else listOf(Color(0xFF168CE5),DiscoveryCyan)))
                .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Image(painterResource(R.drawable.subscription_small_crown),null,Modifier.size(10.dp))
                Text(stringResource(R.string.drama_rank_top,rank),color=Color.White,fontWeight=FontWeight.Bold,fontSize=10.sp)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(24.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFFFFE175),Color(0xFFE08B1A),Color(0xFF8C2A05))))
                .border(1.dp,Color(0xBFFFEB96),CircleShape),contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.ic_short_rank_fire),null,Modifier.size(10.5.dp,11.45.dp))
            }
            Text(drama.title,color=if(rank==1)Color(0xFFFBCFE8) else Color(0xFFFEF08A),fontWeight=FontWeight.ExtraBold,
                fontSize=11.sp,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,
                modifier=Modifier.align(Alignment.BottomCenter).padding(horizontal=8.dp,vertical=10.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha=.8f))
                    .border(1.dp,Color.White.copy(alpha=.1f),RoundedCornerShape(12.dp)).padding(horizontal=9.dp,vertical=7.dp))
        } else Text(drama.title,color=Color(0xFFF9A8D4),fontWeight=FontWeight.ExtraBold,fontSize=10.sp,maxLines=2,
            textAlign=TextAlign.Center,overflow=TextOverflow.Ellipsis,modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp))
    }
}

@Composable
internal fun HistoryCard(entry:DramaHistoryEntry,modifier:Modifier,onClick:()->Unit) {
    Box(modifier.height(150.dp).clip(RoundedCornerShape(16.dp)).background(DramaGlass)
        .border(1.dp,Color(0xFFA855F7).copy(alpha=.2f),RoundedCornerShape(16.dp))
        .clickable(enabled=entry.available && entry.lastEpisodeId.isNotBlank(),role=Role.Button,onClick=onClick)) {
        AsyncImage(entry.posterUrl,entry.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xF0000000)))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.Bottom) {
                Text(entry.title.ifBlank {stringResource(R.string.drama_details)},color=Color.White,fontWeight=FontWeight.Bold,fontSize=12.sp,maxLines=1,
                    overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f))
                if(entry.available) Text(stringResource(R.string.drama_episode_pill,entry.episodeNumber),color=DiscoveryCyan,fontSize=11.sp,
                    modifier=Modifier.padding(start=8.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha=.7f))
                        .border(1.dp,DiscoveryCyan.copy(alpha=.4f),RoundedCornerShape(6.dp)).padding(horizontal=9.dp,vertical=3.dp))
            }
            if(entry.episodeTitle.isNotBlank())Text(entry.episodeTitle,color=Color(0xFFCBD5E1),fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(!entry.available)Text(stringResource(when(entry.unavailableReason.uppercase()) {
                "CONTENT_UNAVAILABLE","DRAMA_UNAVAILABLE","NOT_FOUND"->R.string.drama_history_gone
                "EPISODE_UNAVAILABLE"->R.string.drama_history_episode_gone
                else->R.string.drama_history_rights
            }),color=Color(0xFF94A3B8),fontSize=10.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DramaBanner(gateway:ShortDramaDiscoveryGateway,details:HomeFeedGateway,onOpen:(String,String?)->Unit,onSubscription:()->Unit,isVip:Boolean?, exposureGate:DramaExposureGate = remember { DramaExposureGate() }, onReady: () -> Unit = {}) {
    val analytics = LocalDramaAnalytics.current
    val scope=rememberCoroutineScope()
    val posters=remember(gateway,details){DramaBannerLoader(scope,details::shortDramaDetail)}
    DisposableEffect(posters){onDispose{posters.close()}}
    var ads by remember(gateway){mutableStateOf<List<ShortDramaAd>>(emptyList())}
    var failed by remember(gateway){mutableStateOf(false)}
    var loading by remember(gateway){mutableStateOf(true)}
    var revision by remember{mutableIntStateOf(0)}
    var info by remember(gateway){mutableStateOf<ShortDramaAd?>(null)}
    LaunchedEffect(gateway,revision) {
        val retry=failed
        val properties=mapOf<String,Any>("stage" to "banner","module" to "banner","operation" to if(revision==0)"initial" else "refresh","is_retry" to retry,"source" to "short")
        loading=true;failed=false
        try {
            val response=gateway.shortDramaAds().take(6)
            currentCoroutineContext().ensureActive()
            ads=response
            analytics.event("short_drama_load_result",properties + mapOf("is_success" to true,"item_count" to ads.size))
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            currentCoroutineContext().ensureActive()
            failed=true
            analytics.event("short_drama_load_result",properties + mapOf("is_success" to false,"fail_reason" to dramaDiscoveryFailureReason(e)))
        }finally{loading=false}
    }
    if(loading){Box(Modifier.fillMaxWidth().height(457.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(color=DiscoveryCyan)};return}
    if(failed){TextButton(onClick={revision++}){Text(stringResource(R.string.drama_banner_retry),color=DiscoveryCyan)};return}
    if(ads.isEmpty()){LaunchedEffect(gateway,revision){withFrameNanos { };onReady()};return}
    LaunchedEffect(posters,ads){posters.load(ads.map {it.dramaId})}
    val looping=ads.size>1
    val initialPage=if(looping) (Int.MAX_VALUE/2/ads.size)*ads.size else 0
    val pager=rememberPagerState(initialPage=initialPage) {if(looping)Int.MAX_VALUE else ads.size}
    val context=LocalContext.current
    val density=LocalDensity.current
    val configuration=LocalConfiguration.current
    val posterWidth=with(density){(configuration.screenWidthDp.dp-80.dp).roundToPx()}.coerceAtLeast(1)
    val posterHeight=with(density){220.dp.roundToPx()}
    val imageReadiness=remember(posters){mutableStateMapOf<Int,Boolean>()}
    LaunchedEffect(imageReadiness[pager.settledPage]) { if(imageReadiness[pager.settledPage]==true) {withFrameNanos { };onReady()} }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle){mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver{_,_->resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)};lifecycle.addObserver(observer);onDispose{lifecycle.removeObserver(observer)}}
    LaunchedEffect(pager,resumed,ads,info,posters,imageReadiness) {
        if(resumed && info==null && ads.size>1) {
            snapshotFlow {
                val poster=posters.states[ads[pager.settledPage%ads.size].dramaId]
                Triple(pager.settledPage,dragged,imageReadiness[pager.settledPage]==true || poster?.failed==true)
            }
                .collectLatest { settled ->
                    if(settled.second || !settled.third)return@collectLatest
                    delay(2000)
                    if(!pager.isScrollInProgress && !dragged) pager.animateScrollToPage(settled.first+1,
                        animationSpec=tween(450,easing=FastOutSlowInEasing))
                }
        }
    }
    val positionLabel=stringResource(R.string.drama_episode_progress,pager.settledPage%ads.size+1,ads.size)
    HorizontalPager(pager,modifier=Modifier.fillMaxWidth().heightIn(min=457.dp).testTag("drama-banner-pager").semantics {stateDescription=positionLabel},beyondViewportPageCount=1,key={"$it-${ads[it%ads.size].adId}"}) { virtualIndex ->
        val ad=ads[virtualIndex%ads.size]
        DisposableEffect(virtualIndex){onDispose{imageReadiness.remove(virtualIndex)}}
        val state=posters.states[ad.dramaId]
        val poster=state?.detail?.posterUrl.orEmpty()
        val posterTitle=state?.detail?.title.orEmpty()
        val posterRequest=remember(context,poster,posterWidth,posterHeight,state?.revision) {
            ImageRequest.Builder(context).data(poster).size(posterWidth,posterHeight).scale(Scale.FIT).build()
        }
        val shape=RoundedCornerShape(24.dp)
        Box(Modifier.fillMaxWidth().heightIn(min=457.dp).shadow(12.dp,shape,clip=false,ambientColor=Color(0xFF8B5CF6).copy(alpha=.18f),spotColor=Color(0xFF8B5CF6).copy(alpha=.18f))
            .clip(shape).background(Brush.verticalGradient(listOf(Color(0xE6191136),Color(0xF2100C22),Color(0xFF090714))))
            .border(1.dp,Color(0xFFA855F7).copy(alpha=.3f),shape)
            .dramaExposure(exposureGate,"banner:${ad.adId}","short_drama_banner_expose", mapOf("page" to "short_home","module" to "banner","banner_id" to ad.adId,"drama_id" to ad.dramaId,"position" to (virtualIndex%ads.size+1)),enabled = pager.settledPage == virtualIndex && !pager.isScrollInProgress && imageReadiness[virtualIndex] == true)) {
            Column(Modifier.fillMaxWidth().heightIn(min=457.dp).padding(horizontal=20.dp).padding(top=8.dp,bottom=18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                    when {
                        state==null || state.loading -> CircularProgressIndicator(color=DiscoveryCyan,modifier=Modifier.size(24.dp))
                        state.failed -> TextButton(onClick={posters.retry(ad.dramaId)}) {
                            Text(stringResource(R.string.drama_banner_image_retry),color=DiscoveryCyan,fontSize=11.sp,textAlign=TextAlign.Center)
                        }
                        else -> key(state.revision) {
                            AsyncImage(posterRequest,posterTitle,Modifier.fillMaxSize()
                                .testTag(if(imageReadiness[virtualIndex]==true)"drama-banner-poster-ready" else "drama-banner-poster-loading"),
                                contentScale=ContentScale.Fit,onLoading={imageReadiness[virtualIndex]=false},onSuccess={imageReadiness[virtualIndex]=true},onError={state.failed=true})
                        }
                    }
                }
                val breakAt=ad.title.indexOf('\n').takeIf {it>=0} ?: ad.title.indexOf(". ").takeIf {it>=0}?.plus(1) ?: ad.title.length
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(color=Color.White)){append(ad.title.take(breakAt))}
                    withStyle(SpanStyle(color=Color(0xFFF472B6))){append(ad.title.drop(breakAt))}
                },fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.ExtraBold,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)
                Text(ad.copy,color=Color(0xFFCBD5E1).copy(alpha=.8f),fontSize=12.sp,lineHeight=19.sp,maxLines=3,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,
                    modifier=Modifier.widthIn(max=240.dp).padding(top=8.dp,bottom=12.dp))
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().heightIn(min=50.dp).clip(RoundedCornerShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFAB28D6),DiscoveryMagenta,Color(0xFF7928CA))))
                    .border(1.dp,Color(0xFFF9A8D4).copy(alpha=.4f),RoundedCornerShape(16.dp))
                    .clickable(role=Role.Button){
                        analytics.entrySource="short_banner";analytics.source="short";analytics.dramaId=ad.dramaId;analytics.episodeId=null
                        analytics.event("feature_click",mapOf("action" to if(isVip==true)"short_drama_open" else "short_drama_subscribe","page_name" to "short","page_variant" to "short_home","source" to "short","module" to "banner","banner_id" to ad.adId,"drama_id" to ad.dramaId,"position" to (virtualIndex%ads.size+1),"entry_source" to "short_banner"))
                        analytics.event("short_drama_banner_click",mapOf("page" to "short_home","module" to "banner","banner_id" to ad.adId,"drama_id" to ad.dramaId,"position" to (virtualIndex%ads.size+1),"entry_source" to "short_banner","action" to if(isVip==true)"play" else "subscribe"))
                        if(isVip==true)onOpen(ad.dramaId,null) else onSubscription()
                    }
                    .padding(horizontal=16.dp,vertical=15.dp),contentAlignment=Alignment.Center) {
                    Text(stringResource(if(isVip==true)R.string.drama_banner_play_now else R.string.drama_banner_upgrade),color=Color.White,fontSize=14.sp,fontWeight=FontWeight.ExtraBold,textAlign=TextAlign.Center)
                }
                Row(Modifier.padding(top=20.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                    ads.indices.forEach {i->Box(Modifier.size(if(i==pager.currentPage%ads.size)24.dp else 6.dp,if(i==pager.currentPage%ads.size)4.dp else 6.dp)
                        .background(if(i==pager.currentPage%ads.size)DiscoveryCyan else Color.White.copy(alpha=.3f),CircleShape))}
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(28.dp)
                .testTag("drama-banner-info-${ad.adId}").clip(CircleShape).background(Color(0x990F172A),CircleShape).border(1.dp,Color(0x80334155),CircleShape)
                .clickable(role=Role.Button){info=ad},contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.ic_short_banner_info),stringResource(R.string.drama_banner_details),Modifier.size(14.dp))
            }
        }
    }
    info?.let {ad -> AlertDialog(onDismissRequest={info=null},containerColor=DramaGlass,title={Text(ad.title,color=Color.White)},
        text={Text(ad.description.ifBlank{ad.copy},color=Color(0xFFCBD5E1))},confirmButton={TextButton(onClick={info=null}){Text(stringResource(R.string.drama_close),color=DiscoveryCyan)}}) }
}
