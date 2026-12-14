package yumo.achat.app.ui.imagevideo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.*
import yumo.achat.app.ui.live.LivePagingGate
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.core.backend.*

@Composable
private fun <T> rememberDramaPage(owner: Any, key: String, identity: (T)->String, source:String="short",
    fetch: suspend (Int)->DramaPage<T>): DramaPageController<T> {
    val scope=rememberCoroutineScope()
    val analytics=LocalDramaAnalytics.current
    val currentFetch by rememberUpdatedState(fetch)
    val page=remember(owner,key) { DramaPageController(scope,identity,onResult={properties ->
        analytics.event("short_drama_load_result",properties + mapOf("module" to when {key=="hot"->"top10";key.contains("history")->"history";else->"all"},"source" to source,
            "page_name" to if(key=="complete-history")"short_history" else "short",
            "page_variant" to when {key=="complete-history"->"short_history";key.startsWith("all:")->"short_all";else->"short_home"}))
    }) { currentFetch(it) } }
    DisposableEffect(page) { page.reload(); onDispose { page.close() } }
    return page
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun ShortDramaDiscoveryScreen(gateway: ShortDramaDiscoveryGateway, balance: Int, isVip: Boolean?,
    onSettings: ()->Unit, onSubscription: ()->Unit, onBalance: ()->Unit, onNavigation: (Int)->Unit,
    onHistory: ()->Unit, onOpen: (String,String?)->Unit, detailGateway: HomeFeedGateway) {
    val analytics = LocalDramaAnalytics.current
    var destination by rememberSaveable { mutableStateOf("home") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("hot") }
    var tag by rememberSaveable { mutableStateOf("") }
    val hot=rememberDramaPage(gateway,"hot",ShortDramaSummary::dramaId) { gateway.shortDramas(1,10,"hot","") }
    val homeAll=rememberDramaPage(gateway,"home-all",ShortDramaSummary::dramaId) { gateway.shortDramas(it,20,"hot","") }
    val all=if(destination=="all") rememberDramaPage(gateway,"all:$sort:$tag",ShortDramaSummary::dramaId) { gateway.shortDramas(it,20,sort,tag) } else homeAll
    val history=rememberDramaPage(gateway,"history",DramaHistoryEntry::dramaId) { gateway.shortDramaHistory(it,20) }
    BackHandler(destination!="home") { destination="home" }
    val exposureGate = remember(destination) { DramaExposureGate() }
    val pageProperties = mapOf<String, Any>("page" to "short_$destination","page_name" to "short","page_variant" to "short_$destination","source" to "short")
    var bannerReady by remember(gateway) { mutableStateOf(false) }
    var pageReported by remember(destination) { mutableStateOf(false) }
    val pageStarted = remember(destination) { android.os.SystemClock.elapsedRealtime() }
    val pageReady = when(destination) { "rank" -> !hot.loading && !hot.failed; "all" -> !all.loading && !all.failed; else -> bannerReady && !hot.loading && !homeAll.loading && !history.loading && !hot.failed && !homeAll.failed && !history.failed }
    LaunchedEffect(destination, pageReady) {
        if(pageReady && !pageReported) {
            withFrameNanos { }
            analytics.event(when(destination) {"rank"->"short_top10_view";"all"->"short_all_view";else->"short_home_view"}, pageProperties + mapOf("load_duration" to (android.os.SystemClock.elapsedRealtime()-pageStarted), "show_type" to if(expanded) "full" else "partial"))
            pageReported = true
        }
    }
    val openAll = { analytics.event("short_drama_section_click",pageProperties + mapOf("module" to "all", "action" to "open_all")); destination="all" }
    fun openDrama(id: String, episode: String?, source: String, event: String, properties: Map<String, Any>) {
        analytics.entrySource = source
        analytics.dramaId = id
        analytics.episodeId = episode
        analytics.event("feature_click",pageProperties + properties + mapOf("action" to "short_drama_open","drama_id" to id,"entry_source" to source))
        analytics.event(event, pageProperties + properties + mapOf("drama_id" to id, "entry_source" to source))
        onOpen(id, episode)
    }
    val allListState=key(sort,tag){rememberLazyListState()}
    DramaAutoPaging(all,allListState,destination=="all") { layout ->
        layout.visibleItemsInfo.mapNotNull { (it.key as? String)?.takeIf { key->key.startsWith("all") && key.drop(3).toIntOrNull()!=null }?.drop(3)?.toIntOrNull() }.maxOrNull()?.let{it*3+2} ?: -1
    }
    val refreshLifecycle=LocalLifecycleOwner.current.lifecycle
    val pullState=rememberPullRefreshState(all.refreshing,onRefresh={if(!all.loading && destination=="all" && refreshLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))all.reload()})
    val sectionState=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize().background(DramaBackground).statusBarsPadding().navigationBarsPadding().testTag("short-discovery").dramaExposure(exposureGate,"page","short_drama_page_expose",pageProperties)) {
        if(destination=="home") ZorvBrandHeader(balance,isVip,{analytics.event("short_home_setting_click",pageProperties + mapOf("source" to "short_home_setting")); onSettings()},{
            analytics.entrySource="short_header";analytics.source="short";analytics.dramaId=null;analytics.episodeId=null;onSubscription()
        },onBalance)
        else Box(Modifier.padding(horizontal=16.dp,vertical=8.dp)) {
            MeDetailHeader(stringResource(if(destination=="rank") R.string.drama_top_ten else R.string.drama_all),{destination="home"},R.string.drama_back_short)
        }
        Box(Modifier.weight(1f).then(if(destination=="all")Modifier.pullRefresh(pullState) else Modifier)) { sectionState.SaveableStateProvider(destination) {
            val listState=if(destination=="all")allListState else rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().testTag("drama-discovery-list"),state=listState,contentPadding=PaddingValues(horizontal=20.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            if(destination=="home") {
                item { DramaBanner(gateway,detailGateway,onOpen,onSubscription,isVip,exposureGate,onReady={bannerReady=true}) }
                item { DramaSectionHeader(stringResource(R.string.drama_continue),{ analytics.event("short_drama_section_click",pageProperties + mapOf("module" to "history", "action" to "open_history")); onHistory() }) }
                if(history.loading || history.failed || history.items.isEmpty()) item { DramaPageStatus(history) }
                if(history.items.isNotEmpty()) item {
                    LazyRow(modifier=Modifier.dramaExposure(exposureGate,"history","short_drama_history_expose",pageProperties + mapOf("module" to "history", "item_count" to history.items.take(6).size)),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        items(history.items.take(6),key={it.dramaId}) { entry -> HistoryCard(entry,Modifier.width(255.dp).dramaExposure(exposureGate,"history:${entry.dramaId}","short_drama_card_expose",pageProperties + mapOf("module" to "history","drama_id" to entry.dramaId,"drama_name" to entry.title,"position" to (history.items.indexOf(entry)+1)))) {openDrama(entry.dramaId,entry.lastEpisodeId,"short_history","short_drama_history_click",mapOf("drama_name" to entry.title,"module" to "history", "position" to (history.items.indexOf(entry)+1), "episode_id" to entry.lastEpisodeId.orEmpty()))} }
                    }
                }
            }
            if(destination!="all") {
                if(destination=="home") item { DramaSectionHeader(stringResource(R.string.drama_top_ten),{ analytics.event("short_drama_section_click",pageProperties + mapOf("module" to "top10", "action" to "open_top10")); destination="rank"}) }
                if(hot.loading || hot.failed || hot.items.isEmpty()) item { DramaPageStatus(hot) }
                val ranked=if(destination=="home")hot.items.take(2) else visibleRanking(hot.items,expanded)
                ranked.chunked(2).forEachIndexed { rowIndex,row -> item(key="rank$rowIndex") {
                    Row(modifier=Modifier.dramaExposure(exposureGate,"top10","short_drama_top10_expose",pageProperties + mapOf("module" to "top10", "item_count" to ranked.size)),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        row.forEachIndexed { i,d -> DramaPoster(d,Modifier.weight(1f).dramaExposure(exposureGate,"top10:${d.dramaId}","short_drama_card_expose",pageProperties + mapOf("module" to "top10","drama_id" to d.dramaId,"drama_name" to d.title,"rank" to (rowIndex*2+i+1),"position" to (rowIndex*2+i+1))),rank=rowIndex*2+i+1) {openDrama(d.dramaId,d.firstEpisodeId.takeIf(String::isNotBlank),"short_top10","short_drama_top10_click",mapOf("drama_name" to d.title,"module" to "top10","rank" to (rowIndex*2+i+1)))} }
                        if(row.size==1) Spacer(Modifier.weight(1f))
                    }
                } }
                if(destination=="rank" && hot.items.size>4 && !expanded) item {
                    OutlinedButton(onClick={analytics.event("short_drama_section_click",pageProperties + mapOf("module" to "top10", "action" to "expand"));expanded=true},modifier=Modifier.fillMaxWidth().testTag("expand-top-ten")) {
                        Text(stringResource(R.string.drama_expand_top_ten),color=AchatCyan)
                    }
                }
                item(key="all-section") { DramaSectionHeader(stringResource(R.string.drama_all),openAll) }
            }
            if(destination=="all") item {
                val realTags=all.items.flatMap { it.tags }.distinct().sorted()
                LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected=sort=="hot" && tag.isEmpty(),onClick={analytics.event("short_drama_filter_click",pageProperties + mapOf("filter_type" to "sort", "filter_value" to "hot"));sort="hot";tag=""},label={Text(stringResource(R.string.drama_all_series))}) }
                    item { FilterChip(selected=sort=="latest" && tag.isEmpty(),onClick={analytics.event("short_drama_filter_click",pageProperties + mapOf("filter_type" to "sort", "filter_value" to "latest"));sort="latest";tag=""},label={Text(stringResource(R.string.drama_new))}) }
                    items((realTags+listOfNotNull(tag.takeIf(String::isNotEmpty))).distinct(),key={it}) { value ->
                        FilterChip(selected=tag==value,onClick={analytics.event("short_drama_filter_click",pageProperties + mapOf("filter_type" to "tag", "filter_value" to value));tag=value},label={Text(value)})
                    }
                }
            }
            if((destination!="all" || all.items.isEmpty()) && (all.loading || all.failed || all.items.isEmpty())) item { DramaPageStatus(all) }
            val displayed=if(destination=="home")all.items.take(3) else all.items
            displayed.chunked(3).forEachIndexed { index,row -> item(key="all$index") {
                Row(modifier=Modifier.dramaExposure(exposureGate,"all:$sort:$tag","short_drama_all_expose",pageProperties + mapOf("module" to "all", "sort" to sort, "tag" to tag, "item_count" to displayed.size)),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { column,d -> DramaPoster(d,Modifier.weight(1f).dramaExposure(exposureGate,"all:$sort:$tag:${d.dramaId}","short_drama_card_expose",pageProperties + mapOf("module" to "all","drama_id" to d.dramaId,"drama_name" to d.title,"position" to (index*3+column+1),"sort" to sort,"tag" to tag))) {openDrama(d.dramaId,d.firstEpisodeId.takeIf(String::isNotBlank),"short_all","short_drama_all_click",mapOf("drama_name" to d.title,"module" to "all", "position" to (index*3+column+1),"sort" to sort,"tag" to tag))} }
                    repeat(3-row.size) {Spacer(Modifier.weight(1f))}
                }
            } }
            if(destination=="all" && all.items.isNotEmpty() && (all.loading || all.failed)) item { DramaPageStatus(all) }
            if(destination!="home" && destination!="all" && all.hasMore && !all.loading && !all.failed) item {
                TextButton(onClick=all::more,modifier=Modifier.fillMaxWidth()) {Text(stringResource(R.string.drama_load_more),color=AchatCyan)}
            }
            if(destination!="all") item { TextButton(onClick={hot.reload(); all.reload(); history.reload()},modifier=Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_mixed_refresh),color=AchatCyan)
            } }
        }
        }
        if(destination=="all")PullRefreshIndicator(all.refreshing,pullState,Modifier.align(Alignment.TopCenter))
        }
        BottomNavigation(4,onNavigation,fullBleed=true)
    }
}

@OptIn(ExperimentalMaterialApi::class)
@Composable
internal fun DramaHistoryScreen(gateway: ShortDramaDiscoveryGateway,onBack: ()->Unit,onOpen: (String,String?)->Unit,source:String="short") {
    val analytics=LocalDramaAnalytics.current
    val exposureGate=remember(gateway){DramaExposureGate()}
    val pageProperties=mapOf<String,Any>("page_name" to "short_history","page_variant" to "short_history","source" to source,"module" to "history")
    DramaDiscoveryPage("short_history","short_history",source)
    BackHandler(onBack=onBack)
    val page=rememberDramaPage(gateway,"complete-history",DramaHistoryEntry::dramaId,source=source) { gateway.shortDramaHistory(it,20) }
    val listState=rememberLazyListState()
    DramaAutoPaging(page,listState,true) {it.visibleItemsInfo.lastOrNull()?.index ?: -1}
    val refreshLifecycle=LocalLifecycleOwner.current.lifecycle
    val pullState=rememberPullRefreshState(page.refreshing,onRefresh={if(!page.loading && refreshLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))page.reload()})
    Column(Modifier.fillMaxSize().background(DramaBackground).statusBarsPadding().navigationBarsPadding().padding(16.dp).testTag("drama-history")) {
        MeDetailHeader(stringResource(R.string.me_watch_history),onBack)
        Box(Modifier.weight(1f).pullRefresh(pullState)) {
        LazyColumn(Modifier.fillMaxSize().testTag("drama-history-list"),state=listState,verticalArrangement=Arrangement.spacedBy(16.dp),contentPadding=PaddingValues(vertical=16.dp)) {
            if(page.items.isEmpty())item { DramaPageStatus(page) }
            items(page.items,key={it.dramaId}) { entry -> HistoryCard(entry,Modifier.fillMaxWidth().dramaExposure(exposureGate,"history:${entry.dramaId}","short_drama_card_expose",pageProperties + mapOf("drama_id" to entry.dramaId,"drama_name" to entry.title,"position" to (page.items.indexOf(entry)+1)))) {
                analytics.entrySource="short_history";analytics.dramaId=entry.dramaId;analytics.episodeId=entry.lastEpisodeId
                analytics.event("feature_click",pageProperties + mapOf("action" to "short_drama_open","drama_id" to entry.dramaId,"drama_name" to entry.title,"episode_id" to entry.lastEpisodeId.orEmpty(),"position" to (page.items.indexOf(entry)+1),"entry_source" to "short_history"))
                analytics.event("short_drama_history_click",pageProperties + mapOf("drama_id" to entry.dramaId,"drama_name" to entry.title,"episode_id" to entry.lastEpisodeId.orEmpty(),"position" to (page.items.indexOf(entry)+1),"entry_source" to "short_history"))
                onOpen(entry.dramaId,entry.lastEpisodeId)
            } }
            if(page.items.isNotEmpty() && (page.loading || page.failed))item { DramaPageStatus(page) }
        }
        PullRefreshIndicator(page.refreshing,pullState,Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun <T> DramaPageStatus(page: DramaPageController<T>) {
    if(page.loading && !page.refreshing) Box(Modifier.fillMaxWidth().padding(12.dp),contentAlignment=Alignment.Center) {CircularProgressIndicator(color=AchatCyan)}
    else if(page.failed) Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        Text(stringResource(R.string.drama_discovery_failed),color=AchatMuted)
        TextButton(onClick=page::more) {Text(stringResource(R.string.template_feed_retry),color=AchatCyan)}
    } else if(page.items.isEmpty() && !page.loading) Column(Modifier.fillMaxWidth().heightIn(min=180.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Text(stringResource(R.string.drama_discovery_empty),color=AchatMuted,modifier=Modifier.padding(12.dp))
        TextButton(onClick=page::reload){Text(stringResource(R.string.live_refresh),color=AchatCyan)}
    }
}

@Composable
private fun DramaDiscoveryPage(page:String,variant:String,source:String) {
 val analytics=LocalDramaAnalytics.current
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 LaunchedEffect(analytics,page,variant,source,lifecycle) {
  lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
   analytics.event("page_view",mapOf("page_name" to page,"page_variant" to variant,"source" to source))
   kotlinx.coroutines.awaitCancellation()
  }
 }
}

@Composable
private fun <T> DramaAutoPaging(page:DramaPageController<T>,state:LazyListState,active:Boolean,lastVisible:(androidx.compose.foundation.lazy.LazyListLayoutInfo)->Int) {
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 val gate=remember(page){LivePagingGate()}
 val latestVisible by rememberUpdatedState(lastVisible)
 LaunchedEffect(page,state,active,page.items.size,page.tailIdentity,page.refreshRevision,page.loading,page.failed,page.hasMore,lifecycle) {
  if(!active)return@LaunchedEffect
  lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
   snapshotFlow{latestVisible(state.layoutInfo)}.collect{last ->
    if(gate.claim(page.refreshRevision,page.items.size,page.tailIdentity,last,page.loading,page.failed,page.hasMore,true))page.more()
   }
  }
 }
}
