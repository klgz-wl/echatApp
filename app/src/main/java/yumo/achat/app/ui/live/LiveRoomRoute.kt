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
    SideEffect { controller.cacheWalletBalance(availableBalance) }
    val analytics=LocalLiveAnalytics.current
    fun context()=controller.analyticsProperties()+mapOf<String,Any>("page_name" to "live_room","page_variant" to "live_room","source" to source)
    fun reportEvent(name:String,properties:Map<String,Any> = emptyMap())=analytics.event(name,context()+properties)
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
        onDispose{controller.leaveFact("close");lifecycle.removeObserver(observer);reportJob?.cancel()}
    }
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
                Unit;onRecharge()
            }
            awaitCancellation()
        }
    }
    LaunchedEffect(controller,state.visitId,state.privateActive){if(state.visitId!=null){withFrameNanos{};controller.rendered()}}
    val visibleError=state.error?.let{stringResource(liveRoomErrorResource(it))}
    LiveRoomScreen(
        LiveRoomUi(state.name,state.avatarUrl,state.audience,state.privateActive,
            state.media!=null,state.elapsedSeconds,state.muted,
            state.messages.map{LiveMessageUi(it.id,it.name,it.text,own=it.own,gift=it.gift,giftIcon=it.giftIcon)},state.busy,visibleError,state.commentSentSerial,state.lastSentComment),
        onClose=::closeRoom,onMute=controller::toggleMute,onReport={if(!showReport){reportEvent("live_report_click",mapOf("source" to "live_room"));showReport=true}},
        onTip={controller.openGifts(false)},
        onPrivate={controller.openQuote(availableBalance)},onActions={controller.openGifts(true)},
        onSend=controller::sendComment,onRetry=controller::retry,
        media={NativeLiveMedia(state.media,state.muted,controller::mediaStarted,controller::mediaEnded,controller::mediaFailed,Modifier.fillMaxSize(),blurSwitch=state.media?.blurSwitch==true,onPosition=controller::mediaPosition,onDuration=controller::mediaDuration)},
    )
    if(state.giftPanelVisible&&!rechargeVisible)LiveGiftSheet(
        state.gifts.map{LiveGiftUi(it.id,it.name,it.price,it.icon,it.scope=="private")},state.busy,state.busy,visibleError,
        onGift={gift->controller.giftSelected(gift.id,availableBalance);if(gift.privateOnly&&!state.privateActive){controller.dismissGifts();controller.openQuote(availableBalance)}else controller.sendGift(gift.id)},
        onClose=controller::dismissGifts,onRetry={controller.openGifts(state.privateActive)},roomProperties=controller.analyticsProperties(),
    )
    if(state.phase in setOf(LiveRoomPhase.QUOTE,LiveRoomPhase.CONFIRMING)&&!rechargeVisible&&!state.requiresRecharge) {
        LiveQuoteSheet(state.quote?.let{LiveQuoteUi(state.name,state.avatarUrl,it.minutePrice,it.initialMinutes,it.total,rating,ratingCount)},
            state.quote==null,state.busy,visibleError,{controller.confirmPrivate(availableBalance)},
            onClose={if(state.phase==LiveRoomPhase.QUOTE)controller.dismissQuote()else controller.cancelPrivate()},onRetry=controller::retry)
    }
    if(state.phase in setOf(LiveRoomPhase.SWITCHING,LiveRoomPhase.ENDING,LiveRoomPhase.ENDED)&&!rechargeVisible)
        LiveWaitingDialog(state.phase in setOf(LiveRoomPhase.ENDING,LiveRoomPhase.ENDED),visibleError,
            onClose={when(state.phase){LiveRoomPhase.SWITCHING->controller.cancelPrivate();LiveRoomPhase.ENDED->controller.completeEnd();else->onLeave()}},onRetry=controller::retry)
    if(state.showEndConfirmation&&!rechargeVisible)
        LiveEndConfirmation(state.name,state.avatarUrl,state.quote?.initialMinutes?:3,state.busy,visibleError,controller::confirmEnd,controller::continueWatching)
    if(state.privateUnavailableNotice)LivePrivateUnavailableDialog(controller::dismissPrivateUnavailable)
    if(showReport)LiveReportConfirmation(reporting,reportError,onConfirm={
        if(!reporting){reporting=true;reportError=null;Unit;val reportContext=context();reportJob=scope.launch{
            try{reportRepository.submit(MediaReport(state.visitId.orEmpty()));Unit;showReport=false;android.widget.Toast.makeText(context,reportSuccessText,android.widget.Toast.LENGTH_SHORT).show()}
            catch(c:CancellationException){throw c}catch(_:Exception){Unit;reportError=requestErrorText}finally{reporting=false}
        }}
    },onClose={reportJob?.cancel();showReport=false;reporting=false})
}
