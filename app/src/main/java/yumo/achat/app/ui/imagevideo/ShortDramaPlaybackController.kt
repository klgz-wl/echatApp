package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import yumo.achat.core.backend.*

data class DramaUnlockIntent(val dramaId: String, val episodeId: String, val amount: Int, val idempotencyKey: String)
interface DramaUnlockStore {
    fun pending(dramaId: String, episodeId: String, amount: Int): DramaUnlockIntent
    fun clear(intent: DramaUnlockIntent)
}
enum class DramaPlaybackAction { None, VipRequired, UnlockRequired, TopUpRequired, Unavailable, Retry }

/** Owned by an account-scoped ViewModel. Grants and resolved URLs are memory-only. */
class ShortDramaPlaybackController(
    private val gateway: ShortDramaPlaybackGateway,
    private val scope: CoroutineScope,
    private val unlockStore: DramaUnlockStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    internal val analyticsSession = DramaPlaybackEventSession()
    internal var analytics:DramaAnalytics = DramaAnalytics(yumo.achat.core.analytics.NoOpEventTracker){null}
    internal var analyticsPage:String = "short_drama_player"
    internal var analyticsClock:()->Long = android.os.SystemClock::elapsedRealtime
    private var analyticsRetry=false
    private var lastVipResult: Pair<String, String>? = null
    private fun reportVipResult(result: String) {
        if (analyticsPage == "home") return
        val target = episode ?: return
        val fact = target.episodeId to result
        if (lastVipResult == fact) return
        lastVipResult = fact
        analytics.event("short_next_ep_check_vip", contentProperties(target.episodeId) +
            dramaEpisodeRights(target) + mapOf("next_episode_id" to target.episodeId,
                "check_result" to result, "source" to "short_vip_limit"))
    }
    private fun contentProperties(id:String?=episode?.episodeId):Map<String,Any> = buildMap {
        dramaId?.let{put("drama_id",it)};id?.let{put("episode_id",it)}
        put("entry_source",if(analyticsPage=="home")"home_short_drama"else analytics.entrySource)
        put("page_name",analyticsPage);put("page_variant",analyticsPage)
        put("source",if(analyticsPage=="home")"home"else analytics.source?:if(analytics.entrySource.startsWith("home_"))"home"else"short")
    }
    private fun finishViewing(reason:String) {
        try {
            val id=episode?.episodeId?:return
            analyticsSession.finish(id,replaySerial,analyticsClock())
        }catch(_:Exception){ /* View summaries never block playback teardown. */ }
    }
    private suspend fun <T> loadOutcome(stage:String,operation:String="load",id:String?=episode?.episodeId,block:suspend ()->T):T {
        val version=generation
        val props=contentProperties(id)+mapOf("stage" to stage,"operation" to operation,"is_retry" to analyticsRetry)
        try {
            val result=block()
            return result
        }catch(e:CancellationException){throw e}
        catch(e:Exception){throw e}
    }
    var detail by mutableStateOf<ShortDramaDetail?>(null); private set
    var episode by mutableStateOf<ShortDramaEpisode?>(null); private set
    var grant by mutableStateOf<DramaPlaybackGrant?>(null); private set
    var media by mutableStateOf<ResolvedDramaPreview?>(null); private set
    var subtitleMedia by mutableStateOf<ResolvedDramaPreview?>(null); private set
    var selectedSubtitleId by mutableStateOf<String?>(null); private set
    var completed by mutableStateOf(false); private set
    var seriesCompleted by mutableStateOf(false); private set
    var replaySerial by mutableStateOf(0L); private set
    var loading by mutableStateOf(false); private set
    var errorCode by mutableStateOf<String?>(null); private set
    var action by mutableStateOf(DramaPlaybackAction.None); private set
    var positionMs by mutableStateOf(0L); private set
    var durationMs by mutableStateOf(0L); private set
    var playing by mutableStateOf(true); private set
    var muted by mutableStateOf(false); private set
    var speed by mutableStateOf(1f); private set
    var unlockSuccessSerial by mutableStateOf(0L); private set
    private var visible = true
    private var closed = false
    private var generation = 0L
    private var work: Job? = null
    private var renewal: Job? = null
    private var subtitleJob: Job? = null
    private var subtitleVersion = 0L
    private var dramaId: String? = null
    private var pendingUnlock: DramaUnlockIntent? = null
    private var resumeAfterMediaError = false
    private var deferredPlay = false

    fun start(dramaId: String, preferredEpisodeId: String? = null, restartCompleted: Boolean = false) {
        if (closed) return
        if (this.dramaId == dramaId && (loading || detail != null)) {
            if (preferredEpisodeId != null && preferredEpisodeId != episode?.episodeId) selectEpisode(preferredEpisodeId)
            else if (restartCompleted && completed && !loading) {
                finishViewing("replay")
                completed = false; seriesCompleted = false; playing = true
                positionMs = 0; durationMs = 0; replaySerial++
                media = null; subtitleMedia = null
                launch { if (grant != null) refresh() else load(episode?.episodeId) }
            }
            return
        }
        finishViewing("drama_switch")
        this.dramaId = dramaId
        detail = null; episode = null
        switch { load(preferredEpisodeId) }
    }
    /** One explicit Home CTA authorizes only this episode and this quoted amount. */
    fun startConfirmedUnlock(dramaId: String, episodeId: String, confirmedAmount: Int) {
        if (closed || loading) return
        if(this.dramaId!=dramaId||episode?.episodeId!=episodeId)finishViewing("episode_switch")
        this.dramaId = dramaId
        switch {
            fresh(episodeId)
            val e = episode
            when {
                e == null -> action = DramaPlaybackAction.Unavailable
                e.canPlay -> playIfAllowed()
                accessAction(e.accessReason) == DramaPlaybackAction.VipRequired -> action = DramaPlaybackAction.VipRequired
                e.amount != confirmedAmount -> {
                    action = accessAction(e.accessReason)
                    errorCode = "PRICE_CHANGED"
                }
                confirmedAmount <= 0 -> action = DramaPlaybackAction.Unavailable
                accessAction(e.accessReason) != DramaPlaybackAction.UnlockRequired -> action = accessAction(e.accessReason)
                else -> {
                    val intent = unlockStore.pending(dramaId, episodeId, confirmedAmount)
                    pendingUnlock = intent
                    unlock(intent)
                }
            }
        }
    }
    private data class RechargeEpisode(val dramaId:String,val episodeId:String,val amount:Int)
    private var rechargeEpisode:RechargeEpisode?=null
    private var rechargeConfirmed=false

    /** Returns true only when this explicit episode purchase needs the Top Up route. */
    fun watchPaidEpisode(balance:Int,analyticsBalanceKnown:Boolean=true):Boolean {
        if(closed || loading || action !in setOf(DramaPlaybackAction.UnlockRequired,DramaPlaybackAction.TopUpRequired))return false
        val e=episode ?: return false
        val amount=e.amount?.takeIf {it>0} ?: return false
        if(accessAction(e.accessReason)==DramaPlaybackAction.VipRequired)return false
        analytics.walletBalance(balance,analyticsBalanceKnown)?.let { measured ->
            analytics.event("short_next_ep_check_coin",contentProperties()+dramaEpisodeRights(e)+mapOf("next_episode_id" to e.episodeId,"need_coin" to amount,"user_coin" to measured,"coin_balance_status" to if(measured>=amount)"sufficient" else "insufficient"))
        }
        if(balance<amount || action==DramaPlaybackAction.TopUpRequired) {
            rechargeEpisode=RechargeEpisode(requireNotNull(dramaId),e.episodeId,amount)
            action=DramaPlaybackAction.TopUpRequired
            return true
        }
        analytics.event("short_ep_pay_confirm_click",contentProperties()+mapOf("need_coin" to amount,"source" to "short_player_episode"))
        startConfirmedUnlock(requireNotNull(dramaId),e.episodeId,amount)
        return false
    }
    fun rechargeSucceeded() {
        if(closed || rechargeEpisode==null)return
        rechargeConfirmed=true
        continueAfterRecharge()
    }
    private fun continueAfterRecharge() {
        if(!rechargeConfirmed || loading || closed)return
        val target=rechargeEpisode ?: return
        rechargeConfirmed=false;rechargeEpisode=null
        if(dramaId==target.dramaId && episode?.episodeId==target.episodeId)
            startConfirmedUnlock(target.dramaId,target.episodeId,target.amount)
    }
    fun selectEpisode(id: String) {
        if (closed || episode?.episodeId == id) return
        finishViewing("episode_switch")
        episode = detail?.episodes?.firstOrNull { it.episodeId == id }
        playing = true
        switch { load(id) }
    }
    private fun switch(block: suspend () -> Unit) {
        rechargeEpisode=null;rechargeConfirmed=false;analyticsRetry=false
        lastVipResult = null
        generation++; work?.cancel(); renewal?.cancel(); subtitleJob?.cancel(); subtitleVersion++
        grant = null; media = null; subtitleMedia = null; selectedSubtitleId = null
        resumeAfterMediaError = false; deferredPlay = false
        completed = false; seriesCompleted = false
        pendingUnlock = null; positionMs = 0; durationMs = 0; loading = false
        launch(block)
    }
    private fun launch(block: suspend () -> Unit) {
        if (closed || loading) return
        val version = generation
        loading = true; errorCode = null; action = DramaPlaybackAction.None
        work = scope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (version == generation && !closed) fail(e) }
            finally { if (version == generation && !closed) { loading = false; analyticsRetry=false; scheduleRenewal(); continueAfterRecharge() } }
        }
    }
    private suspend fun fresh(id: String?) {
        val version = generation
        val result = loadOutcome("detail",id=id){HomeLoadDiagnostics.timed("full_detail") {gateway.shortDramaDetail(requireNotNull(dramaId))}}
        ensureCurrent(version)
        detail = result
        episode = result.episodes.firstOrNull { it.episodeId == id } ?: if (id == null) result.episodes.minByOrNull { it.episodeNumber } else null
        episode?.let { dramaVipCheckResult(it) }?.let(::reportVipResult)
    }
    private suspend fun load(id: String?) { fresh(id); playIfAllowed() }
    private suspend fun playIfAllowed() {
        val e = episode ?: run { action = DramaPlaybackAction.Unavailable; return }
        if (!e.canPlay) { action = accessAction(e.accessReason); return }
        if (!visible) { deferredPlay = true; return }
        deferredPlay = false
        if (grant != null) { refresh(); return }
        val version = generation
        val result = loadOutcome("authorization","authorize",e.episodeId){
            HomeLoadDiagnostics.timed("full_authorization") {gateway.playDramaEpisode(requireNotNull(dramaId),e.episodeId)}.also{ensureCurrent(version);validateExpiry(it.expiresAt)}
        }
        grant = result
        if (episode?.vip == true) reportVipResult("pass")
        resolve(result)
    }
    private suspend fun resolve(value: DramaPlaybackGrant) {
        val version = generation
        subtitleJob?.cancel()
        val subtitleSerial=++subtitleVersion
        subtitleMedia=null
        val track=value.subtitles.firstOrNull {it.trackId==selectedSubtitleId} ?: value.subtitles.firstOrNull()
        selectedSubtitleId=track?.trackId
        if(track==null)subtitleMedia=null
        val resolved = loadOutcome("media","resolve"){
            HomeLoadDiagnostics.timed("full_resolver") {gateway.resolveDramaMedia(value.mediaResolver)}.also{ensureCurrent(version);validateExpiry(it.expiresAt)}
        }
        media = resolved
        action = DramaPlaybackAction.None
        if (track != null && subtitleSerial==subtitleVersion && selectedSubtitleId==track.trackId) {
            try {
                val resolvedSubtitle = loadOutcome("subtitle","resolve"){gateway.resolveDramaSubtitle(track.resolverUrl).also{ensureCurrent(version);validateExpiry(it.expiresAt)}}
                ensureCurrent(version)
                if (subtitleSerial == subtitleVersion && selectedSubtitleId==track.trackId) { validateExpiry(resolvedSubtitle.expiresAt); subtitleMedia = resolvedSubtitle }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (version == generation && subtitleSerial == subtitleVersion) subtitleFailed() }
        }
    }
    private suspend fun refresh() {
        val version = generation
        val previous = requireNotNull(grant)
        val previousExpiry = listOfNotNull(previous.expiresAt, media?.expiresAt, subtitleMedia?.expiresAt).minOf { validateExpiry(it, allowExpired = true) }
        val result = loadOutcome("authorization","refresh"){
            gateway.refreshDramaGrant(previous.grant).also{value->
                ensureCurrent(version)
                val expiry=validateExpiry(value.expiresAt)
                if(expiry<=validateExpiry(previous.expiresAt,allowExpired=true)&&expiry-now()<=20_000)
                    throw HomeFeedServiceException("DRAMA_REFRESH_NOT_EXTENDED")
            }
        }
        grant = result
        if (episode?.vip == true) reportVipResult("pass")
        resolve(result)
        val effectiveExpiry = listOfNotNull(result.expiresAt, media?.expiresAt, subtitleMedia?.expiresAt).minOf { validateExpiry(it) }
        if (effectiveExpiry <= previousExpiry && effectiveExpiry - now() <= 20_000) {
            throw HomeFeedServiceException("DRAMA_REFRESH_NOT_EXTENDED")
        }
    }
    fun retry() {
        if (closed || loading) return
        val intent = pendingUnlock
        analyticsRetry=true
        launch {
            when { intent != null -> unlock(intent); grant != null -> refresh(); else -> load(episode?.episodeId) }
            if (resumeAfterMediaError && media != null && action == DramaPlaybackAction.None) {
                playing = true; resumeAfterMediaError = false
            }
        }
    }
    fun confirmUnlock() {
        if (closed || loading || action != DramaPlaybackAction.UnlockRequired) return
        val e = episode ?: return
        val amount = e.amount ?: return
        val intent = try { unlockStore.pending(requireNotNull(dramaId),e.episodeId,amount) }
        catch (e: Exception) { fail(e); return }
        pendingUnlock = intent
        launch { unlock(intent) }
    }
    private suspend fun unlock(intent: DramaUnlockIntent) {
        val version = generation
        val request=dramaRequestId(intent.idempotencyKey)
        val props=contentProperties(intent.episodeId)+(episode?.let { dramaEpisodeRights(it) } ?: emptyMap())+mapOf("drama_id" to intent.dramaId,"request_id" to request,"unlock_id" to request,"is_retry" to analyticsRetry)
        fun outcome(status:String,reason:String?=null,result:yumo.achat.core.backend.DramaUnlockResult?=null) {
            if(version!=generation || closed || status=="unknown") return
            val name=if(status=="success")"short_ep_unlock_success" else "short_ep_unlock_fail"
            analytics.event(name,props+buildMap<String,Any>{ if(status=="success") {
                result?.unlockId?.let { put("unlock_id",it) }
                result?.debit?.let { put("cost_coin",it.chargedAmount); putAll(it.properties()) }
            }; reason?.let {put("error_code",it);put("error_msg",it)} },"short_unlock:$request:$status")
        }
        val result = try { gateway.unlockDramaEpisodeResult(intent.dramaId,intent.episodeId,intent.amount,intent.idempotencyKey).also {
            if (!it.isUnlocked) throw HomeFeedServiceException("UNLOCK_NOT_CONFIRMED")
        } }
        catch(e:CancellationException){throw e}
        catch(e:Exception){
            val reason=dramaOutcomeReason(e)
            val reliable=e is HomeFeedServiceException&&(e.statusCode==0||e.statusCode in 200..299||(e.statusCode in 400..499&&e.statusCode !in setOf(408,429)))
            val denied=reason in setOf("price_changed","became_free","insufficient","conflict")||(e is HomeFeedServiceException&&e.code in setOf("VIP_REQUIRED","VIP_EXPIRED","EPISODE_UNAVAILABLE","NOT_FOUND","CONTENT_UNAVAILABLE"))
            if(version==generation && !closed && reliable && reason=="insufficient")analytics.walletRejected()
            outcome(if(reliable&&denied)"rejected"else"unknown",reason)
            if(e !is HomeFeedServiceException)throw e
            ensureCurrent(version)
            if (e.code == "PRICE_CHANGED" || e.code == "EPISODE_FREE") {
                unlockStore.clear(intent); pendingUnlock = null; fresh(intent.episodeId)
                if (e.code == "EPISODE_FREE" || episode?.canPlay == true) playIfAllowed()
                else { errorCode = e.code; action = accessAction(episode?.accessReason.orEmpty()) }
                return
            }
            throw e
        }
        ensureCurrent(version); outcome("success", result=result); unlockSuccessSerial++
        unlockStore.clear(intent); pendingUnlock = null
        fresh(intent.episodeId); playIfAllowed()
    }
    fun selectSubtitle(id: String?) {
        if (closed) return
        subtitleJob?.cancel(); val serial = ++subtitleVersion; val version = generation
        selectedSubtitleId = id; subtitleMedia = null
        if (errorCode == "DRAMA_SUBTITLE_ERROR") { errorCode = null; action = DramaPlaybackAction.None }
        scheduleRenewal()
        val track = grant?.subtitles?.firstOrNull { it.trackId == id } ?: return
        subtitleJob = scope.launch {
            try {
                val result = loadOutcome("subtitle","select"){gateway.resolveDramaSubtitle(track.resolverUrl).also{ensureCurrent(version);validateExpiry(it.expiresAt)}}
                ensureCurrent(version); if (serial == subtitleVersion) { validateExpiry(result.expiresAt); subtitleMedia = result }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (version == generation && serial == subtitleVersion) {
                    subtitleFailed()
                }
            } finally {
                if (version == generation && serial == subtitleVersion && !closed) scheduleRenewal()
            }
        }
    }
    fun setVisible(value: Boolean) {
        if (closed || visible == value) return
        visible = value; renewal?.cancel()
        if (!value) return
        if (loading) return
        if (action in setOf(DramaPlaybackAction.VipRequired, DramaPlaybackAction.TopUpRequired, DramaPlaybackAction.UnlockRequired) && episode != null) {
            media = null; subtitleMedia = null
            launch { load(episode?.episodeId) }
        } else if (grant != null && errorCode == null && playing && !completed) launch { refresh() }
        else if (grant == null && errorCode == null && deferredPlay && episode != null) launch { playIfAllowed() }
    }
    private fun scheduleRenewal() {
        renewal?.cancel()
        if (!visible || !playing || completed || closed || (errorCode != null && errorCode != "DRAMA_SUBTITLE_ERROR") || grant == null) return
        val version = generation
        val expires = listOfNotNull(grant?.expiresAt,media?.expiresAt,subtitleMedia?.expiresAt).mapNotNull { previewExpiryMillis(it) }.minOrNull() ?: return
        renewal = scope.launch {
            wait((expires - now() - 20_000).coerceAtLeast(1_000))
            if (visible && playing && !completed && !closed && version == generation && !loading) this@ShortDramaPlaybackController.launch { refresh() }
        }
    }
    private fun ensureCurrent(version: Long) { if (closed || version != generation) throw CancellationException() }
    private fun validateExpiry(value: String, allowExpired: Boolean = false): Long {
        val expiry = previewExpiryMillis(value)
            ?: throw HomeFeedServiceException("DRAMA_INVALID_EXPIRY")
        if (!allowExpired && expiry <= now()) throw HomeFeedServiceException("DRAMA_EXPIRED")
        return expiry
    }
    internal fun reportSubtitleError(){if(!closed){
        subtitleFailed()
    }}
    private fun subtitleFailed() {
        subtitleMedia = null; selectedSubtitleId = null
        errorCode = "DRAMA_SUBTITLE_ERROR"; action = DramaPlaybackAction.Retry
    }
    private fun fail(e: Exception) {
        media = null; subtitleMedia = null
        errorCode = (e as? HomeFeedServiceException)?.code ?: "HOME_NETWORK_ERROR"
        if (errorCode in setOf("GRANT_DENIED", "CONTENT_UNAVAILABLE", "MEDIA_UNAVAILABLE", "DRAMA_UNAVAILABLE", "EPISODE_UNAVAILABLE", "NOT_FOUND")) {
            grant = null; deferredPlay = false
        }
        if (errorCode in setOf("VIP_REQUIRED", "VIP_EXPIRED") && e is HomeFeedServiceException &&
            (e.statusCode == 0 || e.statusCode in 200..299 || (e.statusCode in 400..499 && e.statusCode !in setOf(408, 429)))) {
            reportVipResult("reject")
        }
        action = when (errorCode) {
            "INSUFFICIENT_BALANCE" -> {
                pendingUnlock?.let {rechargeEpisode=RechargeEpisode(it.dramaId,it.episodeId,it.amount)}
                DramaPlaybackAction.TopUpRequired
            }
            "VIP_REQUIRED", "VIP_EXPIRED" -> DramaPlaybackAction.VipRequired
            "EPISODE_LOCKED", "PURCHASE_REQUIRED", "UNLOCK_REQUIRED" -> if (episode?.amount != null) DramaPlaybackAction.UnlockRequired else DramaPlaybackAction.Unavailable
            "GRANT_DENIED", "CONTENT_UNAVAILABLE", "MEDIA_UNAVAILABLE", "DRAMA_UNAVAILABLE", "EPISODE_UNAVAILABLE", "NOT_FOUND" -> DramaPlaybackAction.Unavailable
            else -> DramaPlaybackAction.Retry
        }
    }
    private fun accessAction(reason: String) = when (reason.uppercase()) {
        "VIP_REQUIRED", "VIP_EXPIRED" -> DramaPlaybackAction.VipRequired
        "EPISODE_LOCKED", "PURCHASE_REQUIRED", "UNLOCK_REQUIRED" -> if (episode?.amount != null) DramaPlaybackAction.UnlockRequired else DramaPlaybackAction.Unavailable
        else -> DramaPlaybackAction.Unavailable
    }
    fun reportMediaError() {
        if (closed) return
        generation++; work?.cancel(); renewal?.cancel(); subtitleJob?.cancel(); subtitleVersion++
        loading = false; playing = false; resumeAfterMediaError = true
        fail(HomeFeedServiceException("DRAMA_MEDIA_ERROR"))
    }
    fun updatePosition(positionMs: Long, durationMs: Long) { this.positionMs = positionMs.coerceAtLeast(0); this.durationMs = durationMs.coerceAtLeast(0) }
    @JvmName("changePlaying")
    fun setPlaying(value: Boolean) {
        if (closed || completed || playing == value) return
        playing = value
        renewal?.cancel()
        if (value && visible && grant != null && !loading) {
            val expires = listOfNotNull(grant?.expiresAt, media?.expiresAt).mapNotNull { previewExpiryMillis(it) }.minOrNull() ?: 0L
            if (expires - now() <= 20_000) launch { refresh() } else scheduleRenewal()
        }
    }
    fun episodeEnded(episodeId: String, authorizationId: String, advance: Boolean = true) {
        if (closed || loading || completed || episode?.episodeId != episodeId || grant?.authorizationId != authorizationId) return
        renewal?.cancel()
        if (!advance) { completed = true; seriesCompleted = false; playing = false; return }
        val next = detail?.episodes?.sortedBy { it.episodeNumber }?.let { list ->
            val index=list.indexOfFirst { it.episodeId==episodeId }; if(index>=0) list.getOrNull(index+1) else null
        }
        if (next == null) { completed=true; seriesCompleted=true; playing=false; return }
        selectEpisode(next.episodeId)
    }
    @JvmName("changeMuted")
    fun setMuted(value: Boolean) { muted = value }
    @JvmName("changeSpeed")
    fun setSpeed(value: Float) { if (value.isFinite() && value in 0.25f..3f) speed = value }
    fun close() { finishViewing("exit");closed = true; lastVipResult = null
        generation++; work?.cancel(); renewal?.cancel(); subtitleJob?.cancel(); grant = null; media = null; subtitleMedia = null }
}

internal fun dramaOutcomeReason(error:Exception):String {
    val status=(error as? AchatBackendHttpException)?.statusCode
    if(status!=null&&status>=500)return "server"
    if(status==408)return "network"
    if(status==429)return "unavailable"
    return when((error as? HomeFeedServiceException)?.code){
    "PRICE_CHANGED"->"price_changed"
    "EPISODE_FREE"->"became_free"
    "INSUFFICIENT_BALANCE"->"insufficient"
    "IDEMPOTENCY_CONFLICT","CONFLICT"->"conflict"
    "HOME_NETWORK_ERROR"->"network"
    "DRAMA_MEDIA_ERROR","DRAMA_SUBTITLE_ERROR","VIP_REQUIRED","VIP_EXPIRED","GRANT_DENIED","CONTENT_UNAVAILABLE","MEDIA_UNAVAILABLE","DRAMA_UNAVAILABLE","EPISODE_UNAVAILABLE","NOT_FOUND","DRAMA_EXPIRED","DRAMA_INVALID_EXPIRY","DRAMA_REFRESH_NOT_EXTENDED"->"unavailable"
    else->"unknown"
}
}
