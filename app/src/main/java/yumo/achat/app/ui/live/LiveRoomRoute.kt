package yumo.achat.app.ui.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import yumo.achat.app.R
import yumo.achat.app.ui.report.*

@Composable
internal fun LiveRoomRoute(controller:LiveRoomController,onLeave:()->Unit,onRecharge:()->Unit,rechargeVisible:Boolean,rating:String?=null,ratingCount:Long?=null,availableBalance:Long?=null,source:String="live") {
    val state=controller.state
    val analytics=LocalLiveAnalytics.current
    fun context()=controller.analyticsProperties()+mapOf<String,Any>("page_name" to "live_room","page_variant" to "live_room","source" to source)
    fun reportEvent(name:String,properties:Map<String,Any> = emptyMap())=analytics.event(name,context()+mapOf("report_mode" to "local")+properties)
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var showReport by remember(controller){mutableStateOf(false)}
    var reporting by remember(controller){mutableStateOf(false)}
    var reportError by remember(controller){mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    var reportJob by remember(controller){mutableStateOf<Job?>(null)}
    val reportRepository=remember{LocalMediaReportRepository()}
    val context=LocalContext.current
    val reportSuccessText=stringResource(R.string.report_success)
    val requestErrorText=stringResource(R.string.live_request_error)
    DisposableEffect(controller,lifecycle) {
        val observer=LifecycleEventObserver {_,event->
            if(event==Lifecycle.Event.ON_PAUSE){showReport=false;reportJob?.cancel();controller.setForeground(false)}
            if(event==Lifecycle.Event.ON_RESUME)controller.setForeground(true)
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);reportJob?.cancel()}
    }
    LaunchedEffect(controller,state.visitId){withFrameNanos{};controller.rendered()}
    fun closeRoom(){controller.closeClicked();if(state.privateActive)controller.requestEnd()else onLeave()}
    BackHandler { when {
        state.privateUnavailableNotice->controller.dismissPrivateUnavailable()
        showReport->{showReport=false;reportJob?.cancel()}
        state.giftPanelVisible->controller.dismissGifts()
        state.phase in setOf(LiveRoomPhase.QUOTE,LiveRoomPhase.CONFIRMING,LiveRoomPhase.WAITING_FUNDS,LiveRoomPhase.SWITCHING)->controller.cancelPrivate()
        state.showEndConfirmation->controller.continueWatching()
        state.phase==LiveRoomPhase.ENDING->onLeave()
        else->closeRoom()
    } }
    LaunchedEffect(controller,state.requiresRecharge,rechargeVisible,lifecycle) {
        if(state.requiresRecharge && !rechargeVisible) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if(controller.state.requiresRecharge) {
                analytics.event("feature_click",context()+mapOf("action" to "live_recharge_open","is_insufficient" to true));onRecharge()
            }
            awaitCancellation()
        }
    }
    val visibleError=state.error?.let{stringResource(liveRoomErrorResource(it))}
    LiveRoomScreen(
        LiveRoomUi(state.name,state.avatarUrl,state.audience,state.privateActive,
            state.media!=null,state.elapsedSeconds,state.muted,
            state.messages.map{LiveMessageUi(it.id,it.name,it.text,own=it.own,gift=it.gift,giftIcon=it.giftIcon)},state.busy,visibleError,state.commentSentSerial,state.lastSentComment),
        onClose=::closeRoom,onMute=controller::toggleMute,onReport={if(!showReport){reportEvent("report_open");analytics.event("live_report_click",context()+mapOf("source" to "live_room"));showReport=true}},
        onTip={controller.openGifts(false)},
        onPrivate={controller.openQuote(availableBalance)},onActions={controller.openGifts(true)},
        onSend=controller::sendComment,onRetry=controller::retry,
        media={NativeLiveMedia(state.media,state.muted,controller::mediaStarted,controller::mediaEnded,controller::mediaFailed,Modifier.fillMaxSize(),blurSwitch=state.media?.blurSwitch==true,onPosition=controller::mediaPosition)},
    )
    if(state.giftPanelVisible&&!rechargeVisible)LiveGiftSheet(
        state.gifts.map{LiveGiftUi(it.id,it.name,it.price,it.icon,it.scope=="private")},state.busy,state.busy,visibleError,
        onGift={gift->analytics.event(if(gift.privateOnly&&!state.privateActive)"live_private_gift_click_normal_room"else if(state.privateActive)"live_private_gift_click"else"live_public_gift_click",context()+buildMap{put("gift_id",gift.id);put("gift_cost",gift.price);availableBalance?.let{put("user_coin",it)}});if(gift.privateOnly&&!state.privateActive){controller.dismissGifts();controller.openQuote(availableBalance)}else controller.sendGift(gift.id)},
        onExpose={gift->analytics.event("live_gift_expose",context()+mapOf("gift_id" to gift.id,"gift_cost" to gift.price,"tab_type" to if(gift.privateOnly)"private_gift"else"public_gift"))},
        onClose=controller::dismissGifts,onRetry={controller.openGifts(state.privateActive)},
    )
    if(state.phase in setOf(LiveRoomPhase.QUOTE,LiveRoomPhase.CONFIRMING)&&!rechargeVisible&&!state.requiresRecharge) {
        LiveQuoteSheet(state.quote?.let{LiveQuoteUi(state.name,state.avatarUrl,it.minutePrice,it.initialMinutes,it.total,rating,ratingCount)},
            state.quote==null,state.busy,visibleError,controller::confirmPrivate,
            onClose={if(state.phase==LiveRoomPhase.QUOTE)controller.dismissQuote()else controller.cancelPrivate()},onRetry=controller::retry)
    }
    if(state.phase in setOf(LiveRoomPhase.SWITCHING,LiveRoomPhase.ENDING,LiveRoomPhase.ENDED)&&!rechargeVisible)
        LiveWaitingDialog(state.phase in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED),visibleError,
            onClose={when(state.phase){LiveRoomPhase.SWITCHING->controller.cancelPrivate();LiveRoomPhase.ENDED->controller.completeEnd();else->onLeave()}},onRetry=controller::retry)
    if(state.showEndConfirmation&&!rechargeVisible)
        LiveEndConfirmation(state.name,state.avatarUrl,state.quote?.initialMinutes?:3,state.busy,visibleError,controller::confirmEnd,controller::continueWatching)
    if(state.privateUnavailableNotice)LivePrivateUnavailableDialog(controller::dismissPrivateUnavailable)
    if(showReport)LiveReportConfirmation(reporting,reportError,onConfirm={
        if(!reporting){reporting=true;reportError=null;reportEvent("report_submit");val reportContext=context();reportJob=scope.launch{
            try{reportRepository.submit(MediaReport(state.visitId.orEmpty()));analytics.event("report_result",reportContext+mapOf("report_mode" to "local","status" to "local_completed"));showReport=false;android.widget.Toast.makeText(context,reportSuccessText,android.widget.Toast.LENGTH_SHORT).show()}
            catch(c:CancellationException){throw c}catch(_:Exception){analytics.event("report_result",reportContext+mapOf("report_mode" to "local","status" to "failed"));reportError=requestErrorText}finally{reporting=false}
        }}
    },onClose={reportJob?.cancel();showReport=false;reporting=false})
}
