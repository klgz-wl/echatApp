package yumo.achat.app.ui.imagevideo

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import yumo.achat.app.ui.live.LocalLiveAnalytics
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.core.backend.*

internal fun HomeFeedItem.generationTemplate(): SelectedGenerationTemplate? {
    if (kind != "video_template" && kind != "image_template") return null
    if (fastPrice == null && qualityPrice == null) return null
    val modality = if (kind == "image_template") "image" else "video"
    val media = if (fileUrl.isBlank()) TemplatePreviewMedia.Unavailable else if (modality == "image") {
        TemplatePreviewMedia.RemoteImage(previewUrl.ifBlank { fileUrl })
    } else TemplatePreviewMedia.RemoteVideo(fileUrl, previewUrl.ifBlank { coverUrl })
    if (!media.isUsableGenerationMedia()) return null
    return SelectedGenerationTemplate(resourceId, modality, if (fastPrice != null) "fast" else "quality", title,
        media, durationSeconds.takeIf { it > 0 } ?: 5, "", "home", fastPrice ?: qualityPrice ?: 0, vip, catalogContext)
}

internal fun HomeFeedItem.visualTemplate() = VisualTemplate(resourceId, null, null, title, fileUrl,
    previewUrl.ifBlank { coverUrl }, if (kind == "image_template") "image/*" else "video/*",
    0, 0, durationSeconds, 0, fastPrice, qualityPrice, vip)

@Composable
internal fun ZorvHomeFeed(
    gateway: HomeFeedGateway, balance: Int, isVip: Boolean?, playbackEnabled: Boolean,
    onSettings: () -> Unit, onSubscription: () -> Unit, onBalance: () -> Unit,
    onNavigation: (Int) -> Unit, onUse: (SelectedGenerationTemplate?) -> Unit,
    onExpose: (SelectedGenerationTemplate, Int) -> Unit, statusContent: @Composable () -> Unit = {},
    visible: Boolean = true, onOpenDrama: (String) -> Unit,
    playbackViewModel: ShortDramaPlayerViewModel? = null, ownerKey: String = "", userId: String = "",
    onPreviewSubscription: () -> Unit = onSubscription,
    onPreviewTopUp: () -> Unit = onBalance,
    onPreviewWatch: (String, String, Int, Boolean) -> Unit = { _, _, _, _ -> onPreviewTopUp() },
    feedViewModel: HomeFeedViewModel? = null,
    tracker: yumo.achat.core.analytics.EventTracker? = null,
    onOpenLive: (HomeFeedItem) -> Unit = {},
) {
    fun product(name: String, properties: Map<String, Any> = emptyMap()) {
        tracker?.trackProduct(name, mapOf("page_name" to "home", "page_variant" to "feed", "source" to "home_feed") + properties, userId)
    }
    fun cardProperties(entry: HomeFeedEntry) = mapOf<String, Any>("card_id" to entry.item.resourceId,
        "card_type" to when(entry.item.kind) { "live_persona" -> "live"; "short_drama" -> "short_drama"; else -> "video" }, "card_index" to entry.absoluteIndex + 1)
    fun cardClick(entry: HomeFeedEntry, target: String) { product("feed_card_click", cardProperties(entry) + mapOf("target_page" to target)) }
    val dramaAnalytics = LocalDramaAnalytics.current
    val liveAnalytics = LocalLiveAnalytics.current
    val scope = rememberCoroutineScope()
    val controller = feedViewModel?.bind(ownerKey, gateway, liveAnalytics) ?: remember(gateway, scope) { MixedHomeFeedController(gateway, scope, analytics = liveAnalytics) }
    DisposableEffect(controller) { controller.start(); onDispose { if (feedViewModel == null) controller.close() } }
    var savedHomePage by rememberSaveable(ownerKey) { mutableIntStateOf(0) }
    var completedPreviews by rememberSaveable(ownerKey) {mutableStateOf(arrayListOf<String>())}
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var foreground by remember(lifecycle) {mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    val warmup=remember(gateway,isVip,ownerKey,playbackViewModel) {DramaPreviewWarmupController(gateway,scope,fullPlaybackAvailable=playbackViewModel!=null && gateway is ShortDramaPlaybackGateway)}
    val videoBuffer=remember(gateway,isVip,ownerKey) {DramaPreviewBuffer(context)}
    val templateBuffer=remember(gateway,ownerKey){HomeTemplateVideoBuffer(context)}
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,_->foreground=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)}
        lifecycle.addObserver(observer);onDispose {lifecycle.removeObserver(observer)}
    }
    DisposableEffect(warmup){onDispose{warmup.close()}}
    DisposableEffect(videoBuffer){onDispose{videoBuffer.close()}}
    DisposableEffect(templateBuffer){onDispose{templateBuffer.close()}}
    val prepareEnabled=visible && foreground && playbackEnabled
    val hasEntries=controller.entries.isNotEmpty()
    LaunchedEffect(prepareEnabled,hasEntries,warmup,videoBuffer,templateBuffer) {
        if(!prepareEnabled || !hasEntries){warmup.clear();videoBuffer.update(emptyList(),0);templateBuffer.update(emptyList(),0,false)}
        if(!hasEntries)completedPreviews=arrayListOf()
    }
    var lastIndex by remember { mutableIntStateOf(1) }
    DisposableEffect(visible, foreground) {
        val started = android.os.SystemClock.elapsedRealtime()
        onDispose { if (visible && foreground) product("feed_leave", mapOf("stay_duration" to android.os.SystemClock.elapsedRealtime() - started, "last_card_index" to lastIndex, "leave_type" to if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) "app_background" else "jump_to_other_page")) }
    }
    LaunchedEffect(controller.error) { if(controller.error) product("feed_error", mapOf("error_code" to "feed_unavailable", "error_msg" to "Feed unavailable")) }
    if (!visible) return
    Column(Modifier.fillMaxSize().background(Color(0xFF070613)).statusBarsPadding().navigationBarsPadding()) {
        ZorvBrandHeader(balance, isVip, onSettings, onSubscription, onBalance)
        statusContent()
        if (controller.entries.isEmpty()) {
            HomeFeedPlaceholder(controller.loading || (!controller.error && !controller.exhausted), controller.error,
                if (controller.empty) controller::refresh else controller::retry, Modifier.weight(1f))
        } else {
            val pager = rememberPagerState(initialPage = savedHomePage.coerceIn(controller.entries.indices)) { controller.entries.size }
            LaunchedEffect(pager.settledPage) {
                val next = pager.settledPage
                if(next != savedHomePage) product("feed_card_slide", mapOf("from_card_index" to savedHomePage + 1, "to_card_index" to next + 1, "slide_direction" to if(next > savedHomePage) "up" else "down"))
                savedHomePage = next; lastIndex = next + 1
            }
            LaunchedEffect(controller) {
              lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                withFrameNanos { }; withFrameNanos { }
                product("feed_home_view", mapOf("load_duration" to (System.nanoTime() / 1_000_000 - controller.initialRequestStartedMillis).coerceAtLeast(0), "feed_init_count" to pager.layoutInfo.visiblePagesInfo.size))
                awaitCancellation()
              }
            }
            LaunchedEffect(pager, lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    snapshotFlow { pager.layoutInfo.let { layout -> layout.visiblePagesInfo.filter { page ->
                        layout.pageSize > 0 && (minOf(page.offset + layout.pageSize, layout.viewportEndOffset) - maxOf(page.offset, layout.viewportStartOffset)).coerceAtLeast(0).toLong() * 2 >= layout.pageSize
                    }.mapNotNull { controller.entries.getOrNull(it.index) } } }.collectLatest { visibleEntries ->
                        val exposedAt = android.os.SystemClock.elapsedRealtime()
                        delay(300)
                        visibleEntries.filter { it.item.kind in setOf("video_template", "short_drama", "live_persona") }.forEach { product("feed_card_expose", cardProperties(it) + mapOf("card_expose_duration" to android.os.SystemClock.elapsedRealtime() - exposedAt)) }
                    }
                }
            }
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            val expose by rememberUpdatedState(onExpose)
            val entries = controller.entries
            val page = pager.currentPage.coerceIn(entries.indices)
            val currentEntry=entries[page]
            var startupSettled by remember(currentEntry.key,prepareEnabled){mutableStateOf(currentEntry.item.kind !in setOf("short_drama","video_template"))}
            // A failed cold request must not permanently starve the next card.
            LaunchedEffect(currentEntry.key,prepareEnabled){if(prepareEnabled){delay(3000);startupSettled=true}}

            val currentGate=previewGate(currentEntry.key in completedPreviews,warmup.states[currentEntry.key]?.firstEpisode,isVip)
            val endGateVisible=currentGate in setOf(DramaPreviewGate.Subscribe,DramaPreviewGate.Unlock)
            LaunchedEffect(entries,page,prepareEnabled,warmup,startupSettled) {
                if(prepareEnabled)warmup.setWindow(entries,page,allowNextMedia=startupSettled) else warmup.clear()
            }
            val preparedStates=warmup.states.values.filter {(it.position==page || startupSettled) && it.firstEpisode!=null && !it.usesFullPlayback && it.media!=null && !it.expired}
            SideEffect {
                videoBuffer.update(if(prepareEnabled)preparedStates else emptyList(),page)
                templateBuffer.update(if(prepareEnabled)entries else emptyList(),page,startupSettled)
            }
            // Template bytes use their existing cache; authorized drama samples stay in bounded RAM.
            val nearby = listOf(page + 1).filter { startupSettled && it in entries.indices }
                .map { entries[it].item }.filter { it.kind == "video_template" || it.kind == "image_template" }
            TemplateMediaPreloader(emptyList(), (nearby.map {it.coverUrl}+warmup.states.values.map {it.entry.item.coverUrl}).filter {it.isNotBlank()}.distinct())
            val settled = entries.getOrNull(pager.settledPage)
            LaunchedEffect(lifecycle, controller, pager, visible, playbackEnabled) {
                if (!visible || !playbackEnabled) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    snapshotFlow { pager.layoutInfo }.collect { layout ->
                        layout.visiblePagesInfo.forEach { page ->
                            val entry = controller.entries.getOrNull(page.index) ?: return@forEach
                            val pixels = (minOf(page.offset + layout.pageSize, layout.viewportEndOffset) -
                                maxOf(page.offset, layout.viewportStartOffset)).coerceAtLeast(0)
                            if (feedItemVisible(entry.item.kind, pixels, layout.pageSize) ||
                                (entry.item.kind !in supportedFeedKinds && layout.pageSize > 0 && pixels.toLong()*2 >= layout.pageSize)) controller.displayed(entry.key)
                        }
                    }
                }
            }
            LaunchedEffect(settled?.key, lifecycle, controller) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    withFrameNanos { }
                    settled?.let {
                        if (yumo.achat.app.BuildConfig.DEBUG) {
                            val kind = it.item.kind.takeIf { value -> value in setOf("short_drama", "video_template", "image_template", "live_persona") } ?: "unknown"
                            android.util.Log.d("ZorvHomeFeed", "Displayed resource kind=$kind")
                        }
                        it.item.generationTemplate()?.let { template -> expose(template, pager.settledPage + 1) }
                    }
                    awaitCancellation()
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            VerticalPager(pager, key = { controller.entries[it].key }, pageSpacing = 16.dp,
                modifier = Modifier.fillMaxSize().testTag("zorv-home-pager").semantics {stateDescription=currentEntry.item.title}) { index ->
                val entry = controller.entries[index]
                val item = entry.item
                val active = index == pager.currentPage
                when (item.kind) {
                    "video_template", "image_template" -> CompositionLocalProvider(LocalHomeTemplatePlayback provides
                        if(active)HomeTemplatePlayback(templateBuffer,entry.key,index){startupSettled=true} else null) {
                        HomeFeaturedCard(item.visualTemplate(), active, playbackEnabled,
                            useEnabled = item.generationTemplate() != null) {cardClick(entry,"face_swap_page");onUse(item.generationTemplate())}
                    }
                    "short_drama" -> {
                        ShortDramaHomeCard(item,gateway,active,playbackEnabled,
                            onOpen={
                                cardClick(entry,"drama_player")
                                dramaAnalytics.entrySource="home_short_drama";dramaAnalytics.dramaId=item.resourceId
                                dramaAnalytics.event("feature_click", mapOf("action" to "short_drama_open","drama_id" to item.resourceId,"page" to "home","module" to "short_drama","position" to (index+1)))
                                dramaAnalytics.event("short_drama_home_entry_click", mapOf("drama_id" to item.resourceId, "page" to "home", "module" to "short_drama", "position" to (index+1)))
                                savedHomePage=index;onOpenDrama(item.resourceId)},onRefresh=controller::refresh,
                            isVip=isVip,onSubscribe=onPreviewSubscription,
                            playbackViewModel=playbackViewModel,ownerKey=ownerKey,userId=userId,
                            sharedWarmup=warmup,preparedEntry=entry,videoBuffer=videoBuffer,onStartupSettled={if(active)startupSettled=true},
                            onTopUp=onPreviewTopUp,
                            onWatchPaid={episode ->
                                cardClick(entry,"drama_player")
                                dramaAnalytics.event("feature_click", mapOf("action" to "short_drama_open","drama_id" to item.resourceId,"episode_id" to episode.episodeId,"page" to "home","module" to "short_drama","position" to (index+1)))
                                dramaAnalytics.event("short_drama_home_entry_click", mapOf("drama_id" to item.resourceId, "episode_id" to episode.episodeId, "entry_source" to "home_short_drama", "page" to "home", "module" to "short_drama", "position" to (index+1), "action" to "watch_paid"))
                                savedHomePage=index;onPreviewWatch(item.resourceId,episode.episodeId,requireNotNull(episode.amount),balance>=requireNotNull(episode.amount))},
                            completed=entry.key in completedPreviews,
                            onPreviewCompleted={completedPreviews=ArrayList((completedPreviews+entry.key).distinct())})
                    }
                    "live_persona" -> HomeLiveResourceCard(item, active, playbackEnabled) { cardClick(entry,"live_room"); savedHomePage=index; onOpenLive(item) }
                    else -> HomeOtherResourceCard(item, active, playbackEnabled)
                }
            }
            if (controller.error && !endGateVisible) TextButton(onClick = controller::retry, modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)) {
                Text(stringResource(R.string.home_mixed_retry), color = AchatPink)
            }
            if (controller.exhausted && !endGateVisible) TextButton(onClick = controller::refresh, modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)) {
                Text(stringResource(R.string.home_mixed_refresh), color = AchatCyan)
            }
            }
        }
        BottomNavigation(0, onNavigation, fullBleed = true)
    }
}

@Composable
private fun HomeOtherResourceCard(item: HomeFeedItem, active: Boolean, playbackEnabled: Boolean) {
    HomeFeedCardFrame {
        if (item.kind == "live_persona" && item.fileUrl.isNotBlank()) {
            TemplatePreviewImage(
                TemplatePreviewMedia.RemoteVideo(item.fileUrl, item.coverUrl),
                active && playbackEnabled,
                item.title,
                videoPlaybackEnabled = active,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(item.coverUrl, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC05060F)))))
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text(item.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.me_coming_soon), color = AchatMuted)
        }
    }
}

@Composable
private fun HomeFeedPlaceholder(loading: Boolean, failed: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    HomeFeedCardFrame(modifier) {
        Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) CircularProgressIndicator(color = AchatCyan)
            Text(stringResource(when { loading -> R.string.home_feed_loading; failed -> R.string.home_mixed_load_error; else -> R.string.home_feed_empty }),
                color = Color.White, fontWeight = FontWeight.Bold)
            if (!loading) TextButton(onClick = onRetry) { Text(stringResource(R.string.template_feed_retry), color = AchatCyan) }
        }
    }
}

internal fun previewExpiryMillis(raw: String): Long? = yumo.achat.core.payment.paymentTime(raw)

internal suspend fun resolveDramaPreviewWithRetry(
    gateway: HomeFeedGateway,
    resolverUrl: String,
    maxAttempts: Int = 3,
    waitBeforeRetry: suspend (Long) -> Unit = { delay(it) },
): ResolvedDramaPreview {
    require(maxAttempts > 0)
    var lastFailure: Exception? = null
    repeat(maxAttempts) { attempt ->
        try {
            return gateway.resolveDramaPreview(resolverUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            lastFailure = error
            val temporary = error is HomeFeedServiceException && error.code == "MEDIA_TEMPORARILY_UNAVAILABLE"
            if (!temporary || attempt == maxAttempts - 1) throw error
            waitBeforeRetry(1_000)
        }
    }
    throw checkNotNull(lastFailure)
}

@Composable
internal fun ShortDramaHomeCard(item: HomeFeedItem, gateway: HomeFeedGateway, active: Boolean,
    playbackEnabled: Boolean, onOpen: () -> Unit, onRefresh: () -> Unit,
    fallbackController: ShortDramaPlaybackController? = null, playbackViewModel: ShortDramaPlayerViewModel? = null,
    onPreviewExpired: () -> Unit = {}, isVip: Boolean? = null, onSubscribe: () -> Unit = onOpen,
    sharedWarmup:DramaPreviewWarmupController?=null,preparedEntry:HomeFeedEntry?=null,videoBuffer:DramaPreviewBuffer?=null,
    ownerKey:String="",userId:String="",
    onWatchPaid: ((ShortDramaEpisode)->Unit)?=null,
    onTopUp:()->Unit=onOpen,completed:Boolean?=null,onPreviewCompleted:()->Unit={},onStartupSettled:()->Unit={}) {
    var expandedDetails by remember { mutableStateOf(false) }
    var localFinished by remember(item.id,item.preview) { mutableStateOf(false) }
    val finished=completed ?: localFinished
    var progress by remember(item.id) { mutableFloatStateOf(0f) }
    val scope=rememberCoroutineScope()
    val localWarmup=remember(gateway,isVip,sharedWarmup,playbackViewModel,fallbackController) {if(sharedWarmup==null)DramaPreviewWarmupController(gateway,scope,fullPlaybackAvailable=gateway is ShortDramaPlaybackGateway && (playbackViewModel!=null || fallbackController!=null)) else null}
    val preparation=sharedWarmup ?: requireNotNull(localWarmup)
    val entry=preparedEntry ?: HomeFeedEntry(item,"local:${item.id}",0)
    DisposableEffect(localWarmup) {onDispose {localWarmup?.close()}}
    LaunchedEffect(entry,active,localWarmup) {
        if(localWarmup!=null){if(active)localWarmup.setWindow(listOf(entry),0) else localWarmup.clear()}
    }
    val state=preparation.states[entry.key]
    val metadata=state?.detail
    val firstEpisode=state?.firstEpisode
    val resolved=state?.media?.takeIf {state.expiresAtMs>System.currentTimeMillis()}
    val expired=state?.expired==true
    val failed=state?.mediaFailed==true
    val metadataFailed=state?.detailFailed==true
    val restricted=state?.restricted==true
    LaunchedEffect(expired,active){if(expired && active)onPreviewExpired()}
    val description = metadata?.description?.takeIf { it.isNotBlank() } ?: item.description
    LaunchedEffect(active,failed,expired,metadataFailed,finished,metadata,item.preview) {
        if(active && (failed || expired || metadataFailed || finished || (metadata!=null && firstEpisode==null) || (metadata!=null && firstEpisode?.canPlay!=true && item.preview==null)))onStartupSettled()
    }
    val formalGateway = gateway as? ShortDramaPlaybackGateway
    val fullController = if (active && playbackEnabled && firstEpisode?.canPlay == true) {
        if (playbackViewModel != null && formalGateway != null) playbackViewModel.bind(ownerKey,userId,item.resourceId,formalGateway,analytics=LocalDramaAnalytics.current,analyticsPage="home") else fallbackController
    } else null
    if (fullController != null) {
        if (playbackViewModel != null) DramaPlaybackVisibility(fullController,playbackViewModel)
        else DisposableEffect(fullController) {
            fullController.setVisible(true)
            onDispose { fullController.setVisible(false) }
        }
        LaunchedEffect(fullController,firstEpisode?.episodeId) { fullController.start(item.resourceId,firstEpisode?.episodeId) }
    }
    val currentEpisode = fullController?.episode ?: firstEpisode
    val analytics = LocalDramaAnalytics.current
    fun recordEntry() {
        analytics.entrySource = "home_short_drama"
        analytics.source = "home"
        analytics.dramaId = item.resourceId
        analytics.episodeId = currentEpisode?.episodeId
    }
    val subscribe = { recordEntry(); onSubscribe() }
    val rightsBlocked = fullController?.episode?.canPlay == false
    val gate = previewGate(finished || rightsBlocked,currentEpisode,isVip)
    val watchPaid = { recordEntry(); if(currentEpisode!=null && onWatchPaid!=null)onWatchPaid(currentEpisode) else onTopUp() }
    val actualProgress = when {
        fullController?.completed == true || (fullController == null && finished) -> 1f
        fullController != null && fullController.durationMs > 0 -> fullController.positionMs.toFloat()/fullController.durationMs
        else -> progress
    }
    var firstFrame by remember(resolved?.url,active) {mutableStateOf(false)}
    val showGate=(finished || rightsBlocked) && gate in setOf(DramaPreviewGate.Subscribe,DramaPreviewGate.Unlock)
    HomeFeedCardFrame {
      Box(Modifier.fillMaxSize().then(if(showGate)Modifier.blur(6.dp).clearAndSetSemantics {} else Modifier)) {
        val showPoster=rightsBlocked || (fullController==null && (item.preview==null || failed || expired || metadataFailed || finished ||
            (metadata!=null && firstEpisode==null)))
        if(showPoster) AsyncImage(item.coverUrl,item.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        if(fullController==null && !showPoster && !firstFrame) CircularProgressIndicator(color=AchatCyan,modifier=Modifier.align(Alignment.Center).size(28.dp))
        if (fullController != null) {
            if (fullController.media != null) DramaVideoSurface(fullController,Modifier.fillMaxSize(),advanceOnEnd=false,onFirstFrame=onStartupSettled)
            else if (fullController.loading) CircularProgressIndicator(color=AchatCyan,modifier=Modifier.align(Alignment.Center).size(28.dp))
            if (!rightsBlocked && fullController.errorCode != null) TextButton(onClick=fullController::retry,modifier=Modifier.align(Alignment.Center)) {
                Text(stringResource(R.string.drama_retry_playback),color=AchatCyan)
            }
        }
        if (fullController == null) resolved?.let { media ->
            if(active && firstEpisode!=null && !failed && !finished) DramaPreviewSurface(media.url,playbackEnabled,restricted,Modifier.fillMaxSize(),
                onProgress={progress=it},onFinished={localFinished=true;progress=1f;onPreviewCompleted()},onError={videoBuffer?.discard(entry.key);state.mediaFailed=true;state.media=null},
                buffer=videoBuffer,preloadKey=entry.key,onFirstFrame={firstFrame=true;onStartupSettled()})
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66070613), Color.Transparent, Color(0xFF070613)))))
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = .2f))
                .border(1.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(AchatPink, CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.home_short_badge), color = Color.White, fontSize = 12.sp)
            }
            TemplateVipBadge(firstEpisode?.vip == true)
        }
        if(metadataFailed) TextButton(onClick={preparation.retry(entry.key)},modifier=Modifier.align(Alignment.Center)) {
            Text(stringResource(R.string.drama_preview_rights_retry),color=AchatCyan)
        }
        if (fullController==null && (failed || expired)) TextButton(onClick = { if (expired) onRefresh() else preparation.retry(entry.key) }, modifier = Modifier.align(Alignment.Center)) {
            Text(stringResource(if (expired) R.string.drama_preview_expired else R.string.drama_preview_retry), color = AchatCyan)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            metadata?.tags?.firstOrNull()?.let { tag ->
                Text(tag, color = AchatPink, fontSize = 11.sp, modifier = Modifier.clip(CircleShape)
                    .background(AchatPink.copy(alpha = .2f)).border(1.dp, AchatPink.copy(alpha = .6f), CircleShape)
                    .padding(horizontal = 11.dp, vertical = 4.dp))
            }
            Text(item.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            DramaDescriptionLine(description, expandedDetails) { expandedDetails = !expandedDetails }
            Row(Modifier.fillMaxWidth().height(54.dp).clip(CircleShape).background(Color(0xE6171433))
                .border(1.dp, AchatCyan.copy(alpha = .5f), CircleShape).clickable(role = Role.Button, onClick = {when(gate){DramaPreviewGate.Subscribe->subscribe();DramaPreviewGate.Unlock->watchPaid();else->{recordEntry();onOpen()}}})
                .padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Image(painterResource(R.drawable.ic_home_watch_drama), null, Modifier.size(20.dp))
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.drama_watch_full), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                HomeCtaArrow()
            }
            Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(Color.White.copy(alpha = .1f))) {
                Box(Modifier.fillMaxWidth(actualProgress.coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(AchatCyan, Color(0xFFB026FF)))))
            }
        }
      }
      if(showGate) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.16f))
            .clickable(interactionSource=remember {MutableInteractionSource()},indication=null) {}.clearAndSetSemantics {})
        HomeDramaGateButton(gate,Modifier.align(Alignment.Center).offset(y=(-80).dp)) {
            if(gate==DramaPreviewGate.Subscribe)subscribe() else watchPaid()
        }
      } else if((finished || rightsBlocked) && gate==DramaPreviewGate.Unavailable) {
        TextButton(onClick={recordEntry();onOpen()},modifier=Modifier.align(Alignment.Center)) {
            Text(stringResource(R.string.drama_price_unavailable),color=Color.White)
        }
      }

    }
}

@Composable
private fun HomeDramaGateButton(gate:DramaPreviewGate,modifier:Modifier,onClick:()->Unit) {
    val shape=CircleShape
    Box(modifier.padding(horizontal=12.dp).fillMaxWidth().heightIn(min=56.dp)
        .shadow(18.dp,shape,ambientColor=DramaGateStart.copy(alpha=.5f),spotColor=DramaGateStart.copy(alpha=.5f))
        .clip(shape).background(Brush.horizontalGradient(listOf(DramaGateStart,DramaGateMiddle,DramaGateEnd)))
        .border(1.dp,DramaGateBorder,shape).clickable(role=Role.Button,onClick=onClick)
        .padding(horizontal=12.dp,vertical=12.dp),contentAlignment=Alignment.Center) {
        Text(stringResource(if(gate==DramaPreviewGate.Subscribe)R.string.drama_preview_subscribe else R.string.drama_preview_unlock),
            color=Color.White,fontSize=16.sp,lineHeight=24.sp,fontWeight=FontWeight.ExtraBold,textAlign=TextAlign.Center,maxLines=2)
    }
}

@Composable
private fun HomeLiveResourceCard(item: HomeFeedItem, active: Boolean, playbackEnabled: Boolean, onOpen: () -> Unit) {
    HomeFeedCardFrame {
        if (item.fileUrl.isNotBlank()) TemplatePreviewImage(TemplatePreviewMedia.RemoteVideo(item.fileUrl,item.coverUrl),
            active && playbackEnabled,item.title,modifier=Modifier.fillMaxSize(),videoPlaybackEnabled=active)
        else AsyncImage(item.coverUrl,item.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,Color(0xFF070613)))))
        Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            yumo.achat.app.ui.live.LiveCardBadge()
            TemplateVipBadge(item.vip)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(horizontal=20.dp,vertical=40.dp).fillMaxWidth().height(54.dp)
            .clip(CircleShape).background(Color(0xE6221C45)).border(1.dp,AchatCyan.copy(alpha=.5f),CircleShape)
            .clickable(enabled=item.resourceId.isNotBlank(),role=Role.Button,onClick=onOpen).padding(horizontal=20.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            Image(painterResource(R.drawable.ic_nav_live),null,Modifier.size(20.dp))
            Text(stringResource(R.string.home_use_template),color=Color.White,fontWeight=FontWeight.Bold)
            HomeCtaArrow()
        }
    }
}
