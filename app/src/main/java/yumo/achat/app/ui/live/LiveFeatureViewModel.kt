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
    var error by mutableStateOf<String?>(null);private set
    var hasMore by mutableStateOf(false);private set
    var room by mutableStateOf<LiveRoomController?>(null);private set
    var selectedPersona by mutableStateOf<LivePersona?>(null);private set
    var reloadRevision by mutableLongStateOf(0);private set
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
    fun bind(ownerKey:String,userId:String,api:LiveGateway,notifications:LiveNotificationGateway?=null) {
        if(owner==ownerKey)return
        release();owner=ownerKey;gateway=api;this.notifications=notifications
        store=PreferencesLiveOperationStore(getApplication(),"${BuildConfig.APPLICATION_ID}|${BuildConfig.ACHAT_API_BASE_URL}|$userId")
        val ledger=store!!
        recoveryJob=viewModelScope.launch { try { recoverLiveOperations(api,ledger) } catch(c:CancellationException){throw c} catch(_:Exception){ /* Retain original operations for retry. */ } }
    }
    fun refresh(){load(true)}
    fun more(){if(hasMore)load(false)}
    fun retry(){load(failedRefresh)}
    private fun load(refresh:Boolean){
        if(loading)return
        val api=gateway?:return;val boundOwner=owner;val serial=++generation;val target=if(refresh)1 else page+1
        failedRefresh=refresh;loading=true;error=null
        loadJob=viewModelScope.launch {
            try {
                val result=LiveParsers.personas(api.request("GET",LivePaths.personas(target,BuildConfig.VISUAL_PAGE_SIZE)),target,BuildConfig.VISUAL_PAGE_SIZE)
                if(owner!=boundOwner||generation!=serial)return@launch
                personas=(if(refresh)result.items else personas+result.items).distinctBy{it.id}
                page=target;hasMore=result.hasMore
            }catch(c:CancellationException){throw c}
            catch(_:Exception){if(owner==boundOwner&&generation==serial)error="LIVE_CATALOG_UNAVAILABLE"}
            finally{if(owner==boundOwner&&generation==serial)loading=false}
        }
    }
    fun open(persona:LivePersona){
        if(persona.id.isBlank()||room!=null)return
        retryClosures()
        val api=gateway?:return;val ledger=store?:return
        selectedPersona=persona
        val directory=File(getApplication<Application>().cacheDir,"live/${java.util.UUID.randomUUID()}")
        val preparer=LiveMediaPreparer(directory)
        val next=LiveRoomController(api,viewModelScope,ledger,persona.id,persona.name,persona.avatarUrl,mediaPreparer=preparer,notificationGateway=notifications,streamUrl=BuildConfig.CORE_STREAM_URL)
        room=next
        viewModelScope.launch { recoveryJob?.join();if(room===next) next.enter() }
    }
    fun leave(){closeCurrent();room=null;selectedPersona=null;reloadRevision++}
    fun release(){generation++;recoveryJob?.cancel();loadJob?.cancel();closeCurrent();closingControllers.clear();room=null;selectedPersona=null;personas=emptyList();page=0;loading=false;error=null;hasMore=false;owner=null;gateway=null;store=null}
    override fun onCleared(){release()}
}
