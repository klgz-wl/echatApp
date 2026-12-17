package yumo.achat.app.ui.live

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import yumo.achat.app.BuildConfig
import yumo.achat.core.live.*
import java.io.File

/** Feature state survives configuration changes, never restores paid navigation after process death. */
internal class LiveFeatureViewModel(application:Application):AndroidViewModel(application) {
    var personas by mutableStateOf<List<LivePersona>>(emptyList());private set
    var loading by mutableStateOf(false);private set
    var refreshing by mutableStateOf(false);private set
    var refreshRevision by mutableLongStateOf(0);private set
    var error by mutableStateOf<String?>(null);private set
    var hasMore by mutableStateOf(false);private set
    var room by mutableStateOf<LiveRoomController?>(null);private set
    var selectedPersona by mutableStateOf<LivePersona?>(null);private set
    var reloadRevision by mutableLongStateOf(0);private set
    var walletRevision by mutableLongStateOf(0);private set
    private var walletUser:String?=null
    private var owner:String?=null
    private var gateway:LiveGateway?=null
    private var store:LiveOperationStore?=null
    private var loadJob:Job?=null
    private var recoveryJob:Job?=null
    private var notifications:LiveNotificationGateway?=null
    private val closingControllers=mutableListOf<LiveRoomController>()
    fun retryClosures(){closingControllers.removeAll{!it.needsLeaveRetry};closingControllers.forEach{it.retryClose()}}
    private fun closeCurrent(){room?.let{it.close();if(it.needsLeaveRetry)closingControllers+=it}}
    private var generation=0L
    private var page=0
    private var failedRefresh=true
    private var analytics:LiveAnalytics=LiveAnalytics.None
    private var failedOperation="initial"
    fun bind(ownerKey:String,userId:String,api:LiveGateway,notifications:LiveNotificationGateway?=null,analytics:LiveAnalytics=LiveAnalytics.None) {
        if(owner==ownerKey)return
        release();owner=ownerKey;walletUser=userId;gateway=api;this.notifications=notifications;this.analytics=analytics.withOwner { owner == ownerKey }
        store=PreferencesLiveOperationStore(getApplication(),"${BuildConfig.APPLICATION_ID}|${BuildConfig.ACHAT_API_BASE_URL}|$userId")
        val ledger=store!!
        val boundAnalytics=this.analytics
        recoveryJob=viewModelScope.launch { try { recoverLiveOperations(api,ledger,analytics=boundAnalytics) } catch(c:CancellationException){throw c} catch(_:Exception){ /* Retain original operations for retry. */ } }
    }
    fun refresh(){load(true)}
    fun more(){if(hasMore && error==null)load(false)}
    fun retry(){load(failedRefresh,true)}
    private fun load(refresh:Boolean,isRetry:Boolean=false){
        if(loading)return
        val api=gateway?:return;val boundOwner=owner;val serial=++generation;val target=if(refresh)1 else page+1
        val operation=if(isRetry)failedOperation else if(page==0)"initial" else if(refresh)"refresh" else "load_more"
        failedOperation=operation
        val events=analytics
        failedRefresh=refresh;refreshing=refresh && operation!="initial";loading=true;error=null
        loadJob=viewModelScope.launch {
            try {
                val result=LiveParsers.personas(api.request("GET",LivePaths.personas(target,BuildConfig.VISUAL_PAGE_SIZE)),target,BuildConfig.VISUAL_PAGE_SIZE)
                if(owner!=boundOwner||generation!=serial)return@launch
                personas=(if(refresh)result.items else personas+result.items).distinctBy{it.id}
                page=target;hasMore=result.hasMore
                if(refresh)refreshRevision++
                events.event("list_load_result",mapOf("source" to "live","operation" to operation,"page" to target,
                    "is_retry" to isRetry,"is_success" to true,"item_count" to result.items.size,"total_loaded" to personas.size,"has_more" to hasMore))
            }catch(c:CancellationException){throw c}
            catch(_:Exception){if(owner==boundOwner&&generation==serial){error="LIVE_CATALOG_UNAVAILABLE";events.event("list_load_result",mapOf("source" to "live","operation" to operation,"page" to target,"is_retry" to isRetry,"is_success" to false,"stage" to "fetch","fail_reason" to "unavailable"))}}
            finally{if(owner==boundOwner&&generation==serial){loading=false;refreshing=false}}
        }
    }
    fun open(persona:LivePersona,source:String="live"){
        if(persona.id.isBlank()||room!=null)return
        retryClosures()
        val api=gateway?:return;val ledger=store?:return
        selectedPersona=persona
        val directory=File(getApplication<Application>().cacheDir,"live/${java.util.UUID.randomUUID()}")
        val preparer=LiveMediaPreparer(directory)
        val walletOwner=owner
        val walletAccount=walletUser
        val next=LiveRoomController(api,viewModelScope,ledger,persona.id,persona.name,persona.avatarUrl,mediaPreparer=preparer,notificationGateway=notifications,streamUrl=BuildConfig.CORE_STREAM_URL,analytics=analytics,source=source,walletChanged={
            if(owner==walletOwner && walletAccount!=null){
                runCatching {yumo.achat.app.analytics.SpreadsheetIdentity.get(getApplication()).invalidateWallet(walletAccount)}
                walletRevision++
            }
        })
        room=next
        viewModelScope.launch { recoveryJob?.join();if(room===next) next.enter() }
    }
    fun leave(){closeCurrent();room=null;selectedPersona=null;reloadRevision++}
    fun release(){generation++;recoveryJob?.cancel();loadJob?.cancel();closeCurrent();closingControllers.clear();room=null;selectedPersona=null;personas=emptyList();page=0;loading=false;refreshing=false;refreshRevision=0;error=null;hasMore=false;owner=null;gateway=null;store=null}
    override fun onCleared(){release()}
}
