package yumo.achat.app.ui.imagevideo

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.UUID
import yumo.achat.app.R
import yumo.achat.app.ui.theme.*
import yumo.achat.core.backend.*

@Composable
internal fun DramaPlaybackVisibility(controller: ShortDramaPlaybackController, viewModel: ShortDramaPlayerViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val token = remember(controller) { UUID.randomUUID().toString() }
    DisposableEffect(controller, lifecycle, viewModel, token) {
        fun update() = viewModel.surface(controller, token, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer); update()
        onDispose { lifecycle.removeObserver(observer); viewModel.surface(controller, token, false) }
    }
}

@Composable
internal fun ShortDramaPlayerRoute(dramaId: String, userId: String, ownerKey: String,
    gateway: ShortDramaPlaybackGateway, viewModel: ShortDramaPlayerViewModel,
    onBack: () -> Unit, onSubscription: () -> Unit, onTopUp: () -> Unit, preferredEpisodeId: String? = null, requestId: String = "$dramaId|$preferredEpisodeId", balance: Int = 0) {
    val controller = viewModel.bind(ownerKey, userId, dramaId, gateway,LocalDramaAnalytics.current,analyticsPage="short_drama_player")
    DramaPlaybackVisibility(controller, viewModel)
    LaunchedEffect(controller, requestId) { viewModel.openRequest(controller,requestId,dramaId,preferredEpisodeId) }
    ShortDramaPlayerScreen(controller, onBack, onSubscription, onTopUp, balance=balance)
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShortDramaPlayerScreen(controller: ShortDramaPlaybackController, onBack: () -> Unit,
    onSubscription: () -> Unit, onTopUp: () -> Unit,
    videoContent: (@Composable (ShortDramaPlaybackController, Modifier, Long, Int) -> Unit)? = null,
    balance: Int = 0) {
    val analytics = LocalDramaAnalytics.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val eventProperties = buildMap<String, Any> {
        put("page", "short_drama_player")
        controller.detail?.dramaId?.let { put("drama_id", it) }
        controller.episode?.episodeId?.let { put("episode_id", it) }
        controller.episode?.let { put("episode_right_type", dramaEpisodeRightType(it)) }
    }
    val visiblePageSession = remember(controller) { DramaVisiblePageSession() }
    DisposableEffect(controller, lifecycle, analytics) {
        fun leave(reason: String) {
            val duration = visiblePageSession.leave(android.os.SystemClock.elapsedRealtime()) ?: return
            analytics.event("short_player_leave", buildMap<String,Any> {
                controller.detail?.dramaId?.let {put("drama_id",it)}
                controller.episode?.episodeId?.let {put("episode_id",it)}
                put("play_position",controller.positionMs / 1000.0)
                put("stay_duration",duration)
                put("end_reason",reason)
            })
        }
        val observer = LifecycleEventObserver { _, event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> visiblePageSession.resume(android.os.SystemClock.elapsedRealtime())
                Lifecycle.Event.ON_PAUSE -> leave("app_background")
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) visiblePageSession.resume(android.os.SystemClock.elapsedRealtime())
        onDispose {
            lifecycle.removeObserver(observer)
            leave("page_exit")
        }
    }
    LaunchedEffect(controller.episode?.episodeId,controller.action,controller.loading) {
        if(!controller.loading && controller.action == DramaPlaybackAction.VipRequired)
            analytics.event("short_next_ep_check_vip",eventProperties + mapOf("next_episode_id" to controller.episode?.episodeId.orEmpty(),"check_result" to "reject","source" to "short_vip_limit"))
    }
    val reportedUnlocks = remember(controller) { mutableSetOf<String>() }
    LaunchedEffect(controller, controller.detail?.dramaId, lifecycle) {
        if (controller.detail == null) return@LaunchedEffect
        var emitted = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!emitted) { withFrameNanos { }; analytics.event("short_drama_detail_expose", eventProperties); emitted = true }
            kotlinx.coroutines.awaitCancellation()
        }
    }
    LaunchedEffect(controller, controller.episode?.episodeId, controller.action, controller.loading, lifecycle) {
        if (!controller.loading && controller.action in setOf(DramaPlaybackAction.UnlockRequired, DramaPlaybackAction.TopUpRequired)) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                controller.episode?.episodeId?.let { id ->
                    if (reportedUnlocks.add(id)) analytics.event("short_drama_unlock_expose", eventProperties + mapOf("price" to (controller.episode?.amount ?: 0)))
                }
                kotlinx.coroutines.awaitCancellation()
            }
        }
    }
    fun commerceContext() { analytics.dramaId = controller.detail?.dramaId; analytics.episodeId = controller.episode?.episodeId }
    val subscribe = { commerceContext(); analytics.event("short_redirect_subscribe", eventProperties + mapOf("next_episode_id" to controller.episode?.episodeId.orEmpty(), "source" to "short_vip_limit")); onSubscription() }
    val topUp = { commerceContext(); analytics.event("short_redirect_coin_shop", eventProperties + mapOf("next_episode_id" to controller.episode?.episodeId.orEmpty(), "source" to "short_coin_limit")); onTopUp() }
    BackHandler(onBack = onBack)
    var episodesOpen by remember { mutableStateOf(false) }
    var commentsOpen by remember { mutableStateOf(false) }
    var dismissedCompletion by remember(controller,controller.seriesCompleted) { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    var subtitlesOpen by remember { mutableStateOf(false) }
    var detailsOpen by remember { mutableStateOf(false) }
    var unlockOffer by remember { mutableStateOf<ShortDramaEpisode?>(null) }
    var seekPosition by remember(controller.episode?.episodeId,controller.grant?.authorizationId,controller.media?.url,controller.replaySerial) { mutableLongStateOf(0L) }
    var seekSerial by remember(controller.episode?.episodeId,controller.grant?.authorizationId,controller.media?.url,controller.replaySerial) { mutableIntStateOf(0) }
    val subtitleWarning = controller.errorCode == "DRAMA_SUBTITLE_ERROR"
    val vipGate = !controller.loading && controller.action == DramaPlaybackAction.VipRequired
    val paidGate = !controller.loading && !vipGate && (controller.episode?.amount ?: 0)>0 &&
        controller.action in setOf(DramaPlaybackAction.UnlockRequired,DramaPlaybackAction.TopUpRequired)
    val captions=remember(controller,controller.episode?.episodeId,controller.grant?.authorizationId,
        controller.media?.url,controller.selectedSubtitleId,controller.subtitleMedia?.url,controller.replaySerial){DramaCaptionState()}
    var footerHeight by remember {mutableIntStateOf(0)}
    val density=LocalDensity.current
    val captionBottom=with(density){footerHeight.toDp()}+32.dp+WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val captionTop=88.dp+WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val detail = controller.detail
    val episode = controller.episode
    var localComments by rememberSaveable(controller) { mutableStateOf(arrayListOf<String>()) }
    var commentDraft by rememberSaveable(controller) { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!controller.loading && !subtitleWarning && (controller.action != DramaPlaybackAction.None || controller.errorCode != null)) {
            AsyncImage(detail?.posterUrl, detail?.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (controller.media != null && (controller.errorCode == null || subtitleWarning) && (controller.action == DramaPlaybackAction.None || subtitleWarning)) {
            if (videoContent == null) DramaVideoSurface(controller, Modifier.fillMaxSize(), seekPosition, seekSerial,captionState=captions)
            else videoContent(controller, Modifier.fillMaxSize(), seekPosition, seekSerial)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xBB04050D),Color.Transparent,Color(0x9904050D),Color(0xFF05060F)))))
        if (vipGate) DramaVipGate(subscribe)
        else if (paidGate) DramaPaidEpisodeGate(detail,requireNotNull(episode),controller.errorCode=="PRICE_CHANGED",
            onWatch={
                analytics.event("short_drama_unlock_click", eventProperties + mapOf("price" to (episode?.amount ?: 0), "balance" to balance))
                commerceContext(); if(controller.watchPaidEpisode(balance))topUp()
            },onClose=onBack)
        else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DramaGlassIcon(R.drawable.ic_drama_back, stringResource(R.string.drama_back_short), onBack)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.drama_episode_pill, episode?.episodeNumber ?: 1), color = AchatCyan, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.clip(CircleShape).background(Color(0xB20F172A))
                        .border(1.dp, AchatCyan.copy(alpha = .3f), CircleShape).padding(horizontal = 15.dp, vertical = 7.dp))
                Spacer(Modifier.weight(1f))
                DramaGlassIcon(R.drawable.ic_drama_comments, stringResource(R.string.drama_comments), { commentsOpen=true })
                Spacer(Modifier.width(8.dp))
                DramaGlassIcon(R.drawable.ic_drama_speed, stringResource(R.string.drama_speed), { speedOpen = true })
                Spacer(Modifier.width(8.dp))
                DramaAudioButton(controller.muted) { analytics.event("short_player_audio_toggle",eventProperties + mapOf("audio_status" to if(controller.muted) "on" else "off")); controller.setMuted(!controller.muted) }
                Spacer(Modifier.width(8.dp))
                DramaSubtitleButton(subtitlesOpen || controller.selectedSubtitleId != null,
                    controller.grant?.subtitles?.firstOrNull {it.trackId==controller.selectedSubtitleId}?.displayName
                        ?: stringResource(R.string.drama_subtitles)) { subtitlesOpen = true }
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                when {
                    controller.loading && controller.media == null -> CircularProgressIndicator(color = AchatCyan)
                    !subtitleWarning && (controller.action != DramaPlaybackAction.None || controller.errorCode != null) -> {
                        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xE6020617)).padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(when (controller.action) {
                                DramaPlaybackAction.VipRequired -> R.string.drama_vip_required
                                DramaPlaybackAction.UnlockRequired -> R.string.drama_locked
                                DramaPlaybackAction.TopUpRequired -> R.string.drama_insufficient_coins
                                DramaPlaybackAction.Unavailable -> R.string.drama_price_unavailable
                                else -> R.string.drama_play_failed
                            }), color = Color.White)
                            when (controller.action) {
                                DramaPlaybackAction.VipRequired -> TextButton(onClick = subscribe) { Text(stringResource(R.string.drama_subscribe)) }
                                DramaPlaybackAction.TopUpRequired -> TextButton(onClick = topUp) { Text(stringResource(R.string.drama_top_up)) }
                                DramaPlaybackAction.UnlockRequired -> TextButton(onClick = { unlockOffer = episode }, enabled = !controller.loading) {
                                    Text(stringResource(R.string.drama_unlock_price, episode?.amount ?: 0))
                                }
                                DramaPlaybackAction.Unavailable -> TextButton(onClick = controller::retry) { Text(stringResource(R.string.template_feed_retry)) }
                                else -> TextButton(onClick = controller::retry, enabled = !controller.loading) { Text(stringResource(R.string.drama_retry_playback)) }
                            }
                        }
                    }
                    controller.media != null && !controller.completed && !controller.playing ->
                        PlaybackTransportButton(controller.playing) {
                            controller.setPlaying(!controller.playing)
                        }
                }
            }
            Spacer(Modifier.weight(1f))
            if (subtitleWarning) TextButton(onClick = { subtitlesOpen = true }) {
                Text(stringResource(R.string.drama_subtitle_retry), color = AchatCyan)
            }
            Column(Modifier.fillMaxWidth().testTag("drama-player-footer").onSizeChanged{footerHeight=it.height}) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    detail?.tags?.firstOrNull()?.let {
                        Text(it, color = Color(0xFFF0ABFC), fontSize = 11.sp,
                            modifier = Modifier.clip(CircleShape).background(AchatPink.copy(alpha = .2f))
                                .border(1.dp, AchatPink.copy(alpha = .4f), CircleShape).padding(horizontal = 11.dp, vertical = 4.dp))
                    }
                    Text(detail?.title ?: stringResource(R.string.drama_details), color = Color.White, fontSize = 20.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xB20F172A))
                    .border(1.dp, Color.White.copy(alpha = .15f), RoundedCornerShape(12.dp)).clickable { analytics.event("short_player_ep_btn_click", eventProperties + mapOf("source" to "short_player_episode")); episodesOpen = true }.padding(9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_drama_episodes), null, tint = AchatCyan, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.drama_episodes), color = Color(0xFFE2E8F0), fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            DramaDescriptionLine(detail?.description.orEmpty(), detailsOpen) { detailsOpen = !detailsOpen }
            var dragging by remember(controller.episode?.episodeId) { mutableStateOf<Float?>(null) }
            val fraction = if (controller.durationMs > 0) (controller.positionMs.toFloat() / controller.durationMs).coerceIn(0f, 1f) else 0f
            PlaybackSeekControl(value=dragging ?: fraction,onValueChange={dragging=it},
                onValueChangeFinished={
                    seekPosition=((dragging ?: fraction)*controller.durationMs).toLong()
                    controller.updatePosition(seekPosition,controller.durationMs)
                    seekSerial++;dragging=null
                },enabled=controller.media!=null && controller.durationMs>0,
                modifier=Modifier.testTag("drama-seek-control"),trackTag="drama-seek-track")
            }
        }
        if(!vipGate && !paidGate && footerHeight>0) {
            Box(Modifier.fillMaxSize().padding(top=captionTop,bottom=captionBottom,start=20.dp,end=20.dp)) {
                if(controller.selectedSubtitleId!=null && controller.subtitleMedia!=null)DramaCaptionOverlay(captions,Modifier.fillMaxSize())
                // Keep native subtitle rendering below the transparent video touch target.
                Box(Modifier.fillMaxSize().testTag("drama-playback-touch")
                    .clickable(enabled=controller.media!=null && (controller.action==DramaPlaybackAction.None || subtitleWarning),
                        interactionSource=remember {MutableInteractionSource()},indication=null) {
                        controller.setPlaying(!controller.playing)
                    })
            }
        }
    }
    if (commentsOpen) ModalBottomSheet(onDismissRequest={commentsOpen=false},containerColor=DramaBackground,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        DramaCommentsPanel(localComments,commentDraft,onDraftChange={commentDraft=it.take(500)},onSend={
            val body=commentDraft.trim()
            if(body.isNotEmpty()) {localComments=ArrayList(listOf(body)+localComments);commentDraft=""}
        },onClose={commentsOpen=false})
    }
    if (controller.seriesCompleted && !dismissedCompletion) DramaCompletionDialog(detail?.title.orEmpty()) {dismissedCompletion=true}
    unlockOffer?.let { offer ->
        AlertDialog(onDismissRequest = { unlockOffer = null },
            title = { Text(stringResource(R.string.drama_confirm_unlock)) },
            text = { Text(stringResource(R.string.drama_confirm_unlock_body, offer.episodeNumber, offer.amount ?: 0)) },
            confirmButton = { TextButton(onClick = {
                unlockOffer = null
                if (controller.episode?.episodeId == offer.episodeId && controller.episode?.amount == offer.amount &&
                    controller.action == DramaPlaybackAction.UnlockRequired) controller.confirmUnlock()
            }, enabled = offer.amount != null && !controller.loading) { Text(stringResource(R.string.drama_confirm)) } },
            dismissButton = { TextButton(onClick = { unlockOffer = null }) { Text(stringResource(R.string.drama_cancel)) } })
    }
    LaunchedEffect(episodesOpen) { if(episodesOpen) { withFrameNanos { }; analytics.event("short_episode_select_view",eventProperties + mapOf("source" to "short_player_episode")) } }
    if (episodesOpen) DramaEpisodesSheet(detail,episode?.episodeId,
        playing=controller.playing && controller.media!=null,
        onSelect={id ->
            detail?.episodes?.firstOrNull {it.episodeId==id}?.let { analytics.event("short_episode_item_click",eventProperties + mapOf("episode_id" to id,"episode_right_type" to dramaEpisodeRightType(it),"source" to "short_player_episode")) }
            if (id != episode?.episodeId) {
                val ordered = detail?.episodes.orEmpty().sortedBy { it.episodeNumber }
                val from = ordered.indexOfFirst { it.episodeId == episode?.episodeId }
                val to = ordered.indexOfFirst { it.episodeId == id }
                val selectionType = dramaEpisodeSelectionType(from, to)
                analytics.event(if (selectionType == "next") "short_drama_manual_next" else "short_drama_episode_select",
                    eventProperties + mapOf("from_episode_id" to episode?.episodeId.orEmpty(), "to_episode_id" to id, "selection_type" to selectionType))
            }
            episodesOpen=false;controller.selectEpisode(id)
        },onDismiss={episodesOpen=false})
    if(speedOpen) PlaybackSpeedSheet(controller.speed,onSelect={
        analytics.event("short_drama_playback_speed_confirm", eventProperties + mapOf("speed" to it, "previous_speed" to controller.speed))
        controller.setSpeed(it);speedOpen=false
    },onDismiss={speedOpen=false})
    if (subtitlesOpen) ModalBottomSheet(onDismissRequest={subtitlesOpen=false},containerColor=DramaBackground) {
        DramaSheetHeader(stringResource(R.string.drama_subtitles)) {subtitlesOpen=false}
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            DramaOptionRow(stringResource(R.string.drama_subtitle_off),"",controller.selectedSubtitleId==null) {
                analytics.event("short_player_subtitle_click",eventProperties + mapOf("subtitle_language" to "none")); controller.selectSubtitle(null);subtitlesOpen=false
            }
            if(controller.grant?.subtitles.isNullOrEmpty())Text(stringResource(R.string.drama_subtitles_empty),color=AchatMuted)
            controller.grant?.subtitles.orEmpty().forEach { track ->
                DramaOptionRow(track.displayName.ifBlank {track.language},track.language.uppercase(java.util.Locale.ROOT),controller.selectedSubtitleId==track.trackId) {
                    analytics.event("short_drama_subtitle_language_confirm", eventProperties + mapOf(
                        "language" to track.language,
                        "previous_language" to (controller.grant?.subtitles?.firstOrNull { it.trackId == controller.selectedSubtitleId }?.language ?: "off")))
                    controller.selectSubtitle(track.trackId);subtitlesOpen=false
                }
            }
        }
    }

}

@Composable
private fun DramaCompletionDialog(title:String,onClose:()->Unit) {
    var rating by remember {mutableIntStateOf(0)}
    var feedback by remember {mutableStateOf("")}
    androidx.compose.ui.window.Dialog(onDismissRequest=onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.verticalGradient(listOf(DramaBackground,DramaGlass)))
            .border(1.dp,AchatCyan.copy(alpha=.5f),RoundedCornerShape(24.dp)).padding(24.dp),verticalArrangement=Arrangement.spacedBy(18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Box(Modifier.align(Alignment.End).size(28.dp).clickable(onClick=onClose),contentAlignment=Alignment.Center) {
                Image(painterResource(R.drawable.template_subscription_close),stringResource(R.string.drama_close),Modifier.size(16.dp))
            }
            Text(stringResource(R.string.drama_rating_title,title),color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                (1..5).forEach { value -> Icon(painterResource(R.drawable.ic_drama_rating_star),stringResource(R.string.drama_rating_stars,value),
                    tint=if(value<=rating)DramaGold else AchatMuted,modifier=Modifier.size(36.dp).clickable{rating=value}.padding(4.dp)) }
            }
            OutlinedTextField(value=feedback,onValueChange={feedback=it.take(1000)},placeholder={Text(stringResource(R.string.drama_rating_hint))},
                modifier=Modifier.fillMaxWidth().heightIn(min=120.dp),shape=RoundedCornerShape(16.dp))
            Button(onClick=onClose,modifier=Modifier.fillMaxWidth()) {Text(stringResource(R.string.drama_rating_send))}
        }
    }
}

@Composable
internal fun DramaSheetHeader(title:String,onClose:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,color=AchatCyan,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
        Box(Modifier.size(36.dp).clip(CircleShape).background(DramaGlass).clickable(onClick=onClose),contentAlignment=Alignment.Center) {
            Image(painterResource(R.drawable.template_subscription_close),stringResource(R.string.drama_close),Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun DramaOptionRow(title:String,badge:String,selected:Boolean,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if(selected)DramaGlass else Color(0xFF0F0C1E))
        .border(1.dp,if(selected)AchatCyan else Color.White.copy(alpha=.08f),RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,color=Color.White,fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal,modifier=Modifier.weight(1f))
        Text(badge,color=if(selected)AchatCyan else AchatMuted,fontSize=11.sp,modifier=Modifier.background(DramaGlass,RoundedCornerShape(6.dp)).padding(6.dp))
    }
}

@Composable
internal fun DramaGlassIcon(icon: Int, description: String, onClick: () -> Unit, tint: Color = Color.White) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0x990F172A))
        .border(1.dp, Color.White.copy(alpha = .1f), CircleShape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun DramaDescriptionLine(description: String, expanded: Boolean = false, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = if (expanded) Alignment.Bottom else Alignment.CenterVertically) {
        Text(description.ifBlank { stringResource(R.string.drama_description_unavailable) }, color = Color(0xFFCBD5E1), fontSize = 12.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 1,
            overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).then(Modifier.testTag("drama-description-line")))
        Text(stringResource(if (expanded) R.string.drama_less else R.string.drama_more), color = AchatCyan,
            fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable(onClick = onToggle).padding(start = 8.dp, top = 6.dp, bottom = 6.dp))
    }
}

@Composable
@OptIn(UnstableApi::class)
internal fun DramaVideoSurface(controller: ShortDramaPlaybackController, modifier: Modifier = Modifier,
    seekPosition: Long = 0, seekSerial: Int = 0, advanceOnEnd: Boolean = true, onFirstFrame:()->Unit={},captionState:DramaCaptionState?=null) {
    val analytics = LocalDramaAnalytics.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer); onDispose { lifecycle.removeObserver(observer) }
    }
    val media = controller.media ?: return
    val track = controller.grant?.subtitles?.firstOrNull { it.trackId == controller.selectedSubtitleId }
    val episodeId = controller.episode?.episodeId
    val authorizationId = controller.grant?.authorizationId
    val replaySerial = controller.replaySerial
    val subtitleUrl = controller.subtitleMedia?.url
    val expiry = listOfNotNull(media.expiresAt, controller.grant?.expiresAt, controller.subtitleMedia?.expiresAt)
        .mapNotNull(::previewExpiryMillis).minOrNull() ?: 0L
    var unexpired by remember(media.url, expiry) { mutableStateOf(expiry > System.currentTimeMillis()) }
    LaunchedEffect(media.url, expiry) {
        unexpired = expiry > System.currentTimeMillis()
        if (unexpired) { delay((expiry - System.currentTimeMillis()).coerceAtLeast(1)); unexpired = false }
    }
    val firstFrameCallback by rememberUpdatedState(onFirstFrame)
    var timeline by remember(episodeId,authorizationId,media.url,subtitleUrl,track?.trackId){mutableStateOf<DramaCaptionTimeline?>(null)}
    LaunchedEffect(episodeId,authorizationId,media.url,subtitleUrl,track?.trackId) {
        if(subtitleUrl!=null && track!=null) {
            try {
                val prepared=prepareDramaSubtitle(context,subtitleUrl)
                timeline=parseDramaCaptionTimeline(prepared.bytes)
                if(yumo.achat.app.BuildConfig.DEBUG)android.util.Log.d("DramaSubtitleSync",
                    "event=ready position_ms=${controller.positionMs} duration_ms=${controller.durationMs} first_cue_ms=${prepared.summary.firstCueMs} last_cue_end_ms=${prepared.summary.lastCueEndMs}")
            }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){
                if(controller.episode?.episodeId==episodeId && controller.grant?.authorizationId==authorizationId &&
                    controller.selectedSubtitleId==track.trackId && controller.subtitleMedia?.url==subtitleUrl)controller.reportSubtitleError()
            }
        }
    }
    val subtitlePending=track!=null && (subtitleUrl==null || timeline==null)
    val activeCaptions by rememberUpdatedState(captionState)
    val activeTimeline by rememberUpdatedState(timeline)
    val activeSubtitlePending by rememberUpdatedState(subtitlePending)
    val prepareStarted=remember(episodeId,authorizationId,media.url,replaySerial,advanceOnEnd){System.nanoTime()}
    val player=remember(episodeId,authorizationId,media.url,replaySerial,advanceOnEnd) {
        ExoPlayer.Builder(context).setMediaSourceFactory(TemplateVideoCache.mediaSourceFactory(context,cacheEnabled=false))
            .apply {if(!advanceOnEnd)setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500,10000,250,750).build())}.build().apply {
                setMediaItem(MediaItem.fromUri(media.url),controller.positionMs)
                repeatMode=Player.REPEAT_MODE_OFF;prepare()
            }
    }
    val localCaptions=remember(player,track?.trackId,subtitleUrl){DramaCaptionState()}
    val renderedCaptions=captionState ?: localCaptions
    LaunchedEffect(player,timeline,renderedCaptions,subtitlePending) {
        renderedCaptions.cues=emptyList()
        while(true) {
            val cues=if(subtitlePending)emptyList() else timeline?.at(player.currentPosition.coerceAtLeast(0),
                player.duration,player.playbackState==Player.STATE_ENDED || controller.completed).orEmpty()
            if(renderedCaptions.cues!=cues) {
                renderedCaptions.cues=cues
                if(yumo.achat.app.BuildConfig.DEBUG)android.util.Log.d("DramaSubtitleSync",
                    "event=cue count=${cues.size} position_ms=${player.currentPosition} duration_ms=${player.duration}")
            }
            delay(50)
        }
    }
    var hasFrame by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        fun properties() = buildMap<String, Any> {
            controller.detail?.dramaId?.let { put("drama_id", it) }
            episodeId?.let { put("episode_id", it) }
            controller.episode?.episodeNumber?.let { put("episode_index", it) }
            put("page", if (advanceOnEnd) "short_drama_player" else "home")
            put("play_type", if (advanceOnEnd) "full" else "home_entitled")
            episodeId?.let{put("play_session_id",controller.analyticsSession.identity(it,replaySerial))}
            put("source",if(!advanceOnEnd)"home"else analytics.source?:if(analytics.entrySource.startsWith("home_"))"home"else"short")
            if (!advanceOnEnd) put("entry_source", "home_short_drama")
        }
        var nativePlaying = false
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (episodeId == null || controller.episode?.episodeId != episodeId || controller.media?.url != media.url ||
                    controller.grant?.authorizationId != authorizationId || controller.replaySerial != replaySerial) return
                if(advanceOnEnd && nativePlaying != isPlaying && (isPlaying || player.playbackState == Player.STATE_READY && !player.playWhenReady)) analytics.event(if(isPlaying) "short_player_play" else "short_player_pause", properties() + mapOf("play_position" to player.currentPosition / 1000.0))
                nativePlaying = isPlaying
                controller.analyticsSession.playing(episodeId, replaySerial, isPlaying, android.os.SystemClock.elapsedRealtime())
                if(isPlaying)controller.analyticsSession.capture(mapOf("entry_source" to analytics.entrySource)+properties())
                if (isPlaying && controller.analyticsSession.started(episodeId, replaySerial)) {
                    analytics.event("short_drama_episode_play", properties())
                }
            }
            override fun onRenderedFirstFrame() { if(!hasFrame)HomeLoadDiagnostics.record("full_first_frame",prepareStarted);hasFrame = true;firstFrameCallback() }
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int) {
                activeCaptions?.cues=if(activeSubtitlePending)emptyList() else activeTimeline?.at(
                    newPosition.positionMs,player.duration,player.playbackState==Player.STATE_ENDED).orEmpty()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if(playbackState==Player.STATE_READY && controller.episode?.episodeId==episodeId && controller.grant?.authorizationId==authorizationId) {
                    controller.updatePosition(player.currentPosition,player.duration)
                }
                if(playbackState==Player.STATE_ENDED)activeCaptions?.cues=emptyList()
                if (playbackState == Player.STATE_ENDED && !controller.loading && !controller.completed && controller.media?.url == media.url && controller.replaySerial == replaySerial && episodeId != null && authorizationId != null && controller.episode?.episodeId == episodeId && controller.grant?.authorizationId == authorizationId)
                {
                    if (controller.analyticsSession.ended(episodeId, replaySerial)) {
                        if(advanceOnEnd) analytics.event("short_episode_finish",properties() + buildMap<String,Any> {
                            controller.episode?.let {put("episode_right_type",dramaEpisodeRightType(it))}
                            val ordered=controller.detail?.episodes.orEmpty().sortedBy {it.episodeNumber}
                            ordered.getOrNull(ordered.indexOfFirst {it.episodeId==episodeId}+1)?.let {put("next_episode_id",it.episodeId);put("next_episode_right_type",dramaEpisodeRightType(it))}
                        })
                        analytics.event("short_drama_episode_complete", properties() + mapOf("watch_duration_ms" to controller.analyticsSession.watchDurationMs(episodeId, replaySerial, android.os.SystemClock.elapsedRealtime())))
                        if (advanceOnEnd) controller.detail?.episodes?.sortedBy { it.episodeNumber }?.let { episodes ->
                            val index = episodes.indexOfFirst { it.episodeId == episodeId }
                            episodes.getOrNull(index + 1)?.takeIf { index >= 0 }?.let { next ->
                                analytics.event("short_drama_auto_next", properties() + mapOf("from_episode_id" to episodeId, "to_episode_id" to next.episodeId))
                            }
                        }
                    }
                    controller.episodeEnded(episodeId, authorizationId, advance = advanceOnEnd)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (controller.episode?.episodeId == episodeId && controller.media?.url == media.url && controller.grant?.authorizationId == authorizationId && controller.replaySerial == replaySerial) {
                    analytics.event("short_drama_playback_result",properties()+mapOf("status" to "failed","fail_reason" to "unavailable","stage" to "native"))
                    controller.reportMediaError()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            if (controller.episode?.episodeId == episodeId && controller.media?.url == media.url && controller.grant?.authorizationId == authorizationId && controller.replaySerial == replaySerial && player.playbackState == Player.STATE_READY)
                controller.updatePosition(player.currentPosition, player.duration)
            if (episodeId != null && controller.episode?.episodeId == episodeId && controller.replaySerial == replaySerial)
                controller.analyticsSession.playing(episodeId, replaySerial, false, android.os.SystemClock.elapsedRealtime())
            activeCaptions?.cues=emptyList()
            player.removeListener(listener); player.release()
        }
    }
    LaunchedEffect(player, controller.playing, controller.speed, controller.muted, resumed, unexpired,subtitlePending) {
        player.playWhenReady = controller.playing && resumed && unexpired && !subtitlePending; player.setPlaybackSpeed(controller.speed); player.volume = if (controller.muted) 0f else 1f
    }
    LaunchedEffect(player,controller.completed){if(controller.completed)activeCaptions?.cues=emptyList()}
    LaunchedEffect(player, seekSerial) { if (seekSerial > 0) player.seekTo(seekPosition) }
    LaunchedEffect(player) {
        while (true) {
            if (player.playbackState == Player.STATE_READY && controller.episode?.episodeId == episodeId && controller.media?.url == media.url && controller.grant?.authorizationId == authorizationId && controller.replaySerial == replaySerial)
                controller.updatePosition(player.currentPosition, player.duration)
            delay(250)
        }
    }
    Box(modifier) {
    AndroidView(factory = { PlayerView(it).apply {
        useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT); this.player = player
        subtitleView?.visibility=android.view.View.GONE
    } }, update = { it.player = player;it.subtitleView?.visibility=android.view.View.GONE }, modifier = Modifier.fillMaxSize().alpha(if (hasFrame) 1f else 0f).testTag(if (hasFrame) "drama-video-frame" else "drama-video-loading"))
        if(captionState==null) {
            Box(Modifier.fillMaxSize().padding(top=88.dp,bottom=180.dp,start=20.dp,end=20.dp)) {
                DramaCaptionOverlay(localCaptions,Modifier.fillMaxSize())
            }
        }
        if (!hasFrame || subtitlePending) CircularProgressIndicator(color=AchatCyan,modifier=Modifier.align(Alignment.Center).size(28.dp))
    }
}
