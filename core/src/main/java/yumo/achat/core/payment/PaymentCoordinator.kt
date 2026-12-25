package yumo.achat.core.payment

import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.wallet.WalletRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

/** 生命周期只控制查询调度，交易记录独立于 Activity 与页面。 */
@Singleton
class PaymentCoordinator @Inject constructor(val engine: PaymentEngine, private val sessions: SessionCoordinator,
    private val wallet: WalletRepository, val configuration: PaymentConfiguration,
    private val billing: yumo.achat.core.billing.BillingManager) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = engine.state
    private val foreground = MutableStateFlow(false)
    init {
        scope.launch {
            state.map { snapshot -> snapshot.record?.takeIf {
                it.initialized?.channelType == "official" && it.productType == "diamond" &&
                    it.stage == PaymentStage.OFFICIAL_LAUNCHED && !it.officialResultUnconfirmed && !it.officialPurchasePending
            }?.let { Triple(snapshot.epoch, it.key, it.openedAt) } }.distinctUntilChanged().collectLatest { candidate ->
                val (epoch, key, openedAt) = candidate ?: return@collectLatest
                delay(((openedAt ?: 0L) + 120_000L - System.currentTimeMillis()).coerceAtLeast(0))
                if (sessions.current?.epoch == epoch) engine.officialResultUnconfirmed(key)
            }
        }
        scope.launch {
            combine(foreground, state) { active, snapshot -> snapshot.record?.takeIf {
                active && it.productType == "diamond" && it.initialized?.channelType == "official" &&
                    it.officialResultUnconfirmed && it.stage == PaymentStage.UNCERTAIN
            }?.let { snapshot.epoch to it.key } }.distinctUntilChanged().collectLatest { candidate ->
                val (epoch, key) = candidate ?: return@collectLatest
                if (sessions.current?.epoch != epoch) return@collectLatest
                try {
                    withTimeoutOrNull(15_000) {
                        if (billing.connect().isSuccess && sessions.current?.epoch == epoch)
                            billing.queryPurchases(yumo.achat.core.billing.BillingProductType.IN_APP)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep the original order checkable when Play is unavailable. */ }
                if (sessions.current?.epoch == epoch) withTimeoutOrNull(15_000) { engine.poll(key) }
            }
        }
        scope.launch {
            state.map { snapshot -> snapshot.record?.takeIf { it.thirdParty && it.unresolved }
                ?.let { Triple(snapshot.epoch, it.key, it.checkoutDeadline) } }.distinctUntilChanged().collectLatest { timer ->
                val (epoch, key, deadline) = timer ?: return@collectLatest
                if (deadline == null) return@collectLatest
                delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
                if (sessions.current?.epoch == epoch) engine.expireCheckout(key)
            }
        }
        scope.launch { sessions.state.map { it?.epoch }.distinctUntilChanged().collectLatest { engine.restore() } }
        scope.launch {
            foreground.collectLatest { active ->
                if (!active) return@collectLatest
                var observedKey: String? = null
                while (currentCoroutineContext().isActive) {
                    val snapshot = state.value
                    val record = snapshot.record
                    val pollable = shouldAutoPollPayment(record)
                    if (snapshot.epoch == sessions.current?.epoch && pollable && record?.orderId != null && record.unresolved &&
                        (record.openedAt != null || record.stage == PaymentStage.AWAITING_FULFILLMENT) && (record.key != observedKey || record.stage !in setOf(PaymentStage.CLOSED, PaymentStage.TIMED_OUT))) engine.poll(record.key)
                    val reconciliationOwner=sessions.current
                    if(kotlinx.coroutines.withTimeoutOrNull(3000){engine.pollReleasedOrders()}==true)refreshWallet(reconciliationOwner)
                    observedKey = record?.key
                    val current = state.value.record
                    val interval = configuration.interval(current?.initialized?.queryIntervalSeconds) * 1000L
                    val remaining = current?.deadline?.minus(System.currentTimeMillis())
                    delay(if (remaining != null && remaining > 0) minOf(interval, remaining) else interval)
                }
            }
        }
        scope.launch {
            state.map { it.epoch to it.record?.takeIf { record -> record.stage == PaymentStage.SUCCESS }?.key }
                .distinctUntilChanged().collectLatest { (epoch, key) ->
                    val owner = sessions.current
                    if (key != null && owner?.epoch == epoch) refreshWallet(owner)
                }
        }
    }
    fun foreground(active: Boolean) {
        if (!active) {
            foreground.value = false
            return
        }
        val returnedOrder = state.value.takeIf { !foreground.value }?.let { snapshot ->
            snapshot.record?.takeIf { it.initialized?.channelType == "official" && it.productType == "diamond" }
                ?.let { snapshot.epoch to it.key }
        }
        scope.launch {
            state.value.record?.let { engine.expireCheckout(it.key) }
            sessions.synchronize()
            foreground.value = true
            if (returnedOrder != null && foreground.value) {
                returnedOrder.first?.let { epoch ->
                    reconcileReturnedOfficialOrder(engine,epoch,returnedOrder.second){sessions.current?.epoch}
                }
            }
        }
    }
    /** Capture order identity at host pause, not whichever order is visible after resume. */
    fun officialCheckoutReturned(epoch: String, key: String) {
        scope.launch {
            reconcileReturnedOfficialOrder(engine,epoch,key){sessions.current?.epoch}
        }
    }

    suspend fun releaseUnconfirmedSelectionAwait(key: String, epoch: String) = engine.releaseUnconfirmedSelection(key, epoch)
    fun retry(key: String) { scope.launch { retryAwait(key) } }
    suspend fun retryAwait(key: String) {
        val snapshot = state.value
        val epoch = sessions.current?.epoch
        if (snapshot.record?.key == key && snapshot.record.officialResultUnconfirmed && snapshot.epoch == epoch) {
            try {
                withTimeoutOrNull(15_000) {
                    if (billing.connect().isSuccess && sessions.current?.epoch == epoch)
                        billing.queryPurchases(yumo.achat.core.billing.BillingProductType.IN_APP)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Preserve the unresolved order. */ }
            if (sessions.current?.epoch == epoch) withTimeoutOrNull(15_000) { engine.poll(key) }
        } else engine.retry(key)
    }
    /** Original-order status checks must never resume or open a checkout. */
    suspend fun checkAwait(key:String) {
        val snapshot=state.value
        val epoch=sessions.current?.epoch?:return
        val record=snapshot.record?.takeIf{snapshot.epoch==epoch&&it.key==key}?:return
        val originalOrder=record.orderId
        val originalSku=record.initialized?.sdkParams?.productId
        var ownedSnapshot:List<yumo.achat.core.billing.BillingPurchase>?=null
        if(record.initialized?.channelType=="official") {
            try { withTimeoutOrNull(15_000) {
                val connected=billing.connect()
                if(sessions.current?.epoch!=epoch)return@withTimeoutOrNull
                if(!connected.isSuccess){engine.officialPreparationDiagnostic(key,"BILLING_INITIALIZATION",connected.responseCode);return@withTimeoutOrNull}
                if(originalSku.isNullOrBlank()){engine.officialPreparationDiagnostic(key,"PRODUCT_QUERY",yumo.achat.core.billing.BillingResponseCode.ITEM_UNAVAILABLE);return@withTimeoutOrNull}
                val products=billing.queryProducts(listOf(originalSku),yumo.achat.core.billing.BillingProductType.IN_APP)
                if(sessions.current?.epoch!=epoch)return@withTimeoutOrNull
                val found=products.isSuccess&&products.data.orEmpty().any{it.id==originalSku&&it.productType==yumo.achat.core.billing.BillingProductType.IN_APP&&it.currencyCode.matches(Regex("[A-Z]{3}"))&&it.price.isNotBlank()}
                engine.officialPreparationDiagnostic(key,if(found)"PRODUCT_READY" else "PRODUCT_QUERY",products.responseCode)
                // Read-only: no consume or purchase recovery emission.
                val owned=billing.queryPurchases(yumo.achat.core.billing.BillingProductType.IN_APP,emitRecoveryEvents=false)
                if(sessions.current?.epoch!=epoch)return@withTimeoutOrNull
                if(owned.isSuccess)ownedSnapshot=owned.data
                else engine.officialPreparationDiagnostic(key,"OWNED_QUERY",owned.responseCode)
            } }
            catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){ /* Keep historical payment facts when a current probe cannot complete. */ }
        }
        if(sessions.current?.epoch!=epoch)return
        withTimeoutOrNull(15_000){engine.checkStatus(key,expectedEpoch=epoch)}
        if(sessions.current?.epoch!=epoch)return
        val checked=state.value.takeIf{it.epoch==epoch}?.record?:return
        // Only an original CLOSED order can be released, under this same purchase admission.
        if(checked.key==key&&checked.orderId==originalOrder&&checked.stage==PaymentStage.CLOSED&&
            !checked.locallyReleased&&checked.initialized?.channelType=="official"&&
            checked.initialized?.sdkParams?.productId==originalSku&&
            !originalSku.isNullOrBlank()&&closedOfficialReleaseEvidence(ownedSnapshot,originalSku)) {
            engine.releaseClosedOfficial(key,hasStorePurchase=false,querySucceeded=true,expectedEpoch=epoch)
        }
    }
    fun externalCheckoutReturned(key: String) { scope.launch { engine.externalCheckoutReturned(key) } }
    fun close(key: String) { scope.launch { engine.close(key) } }
    fun opened(key: String) { scope.launch { engine.opened(key) } }
    fun poll(key: String) { scope.launch { engine.poll(key) } }
    fun expireCheckout(key: String) { scope.launch { engine.expireCheckout(key) } }
    fun shown(key: String) { scope.launch { engine.shown(key) } }
    fun acknowledge(key: String) { scope.launch { engine.acknowledge(key) } }
    fun pageEvent(key: String, type: String, details: PaymentClientEventDetails? = null) {
        scope.launch { engine.pageEvent(key, type, details) }
    }
    suspend fun refreshWallet(owner: yumo.achat.core.auth.Session? = sessions.current) {
        if (owner == null || sessions.current?.epoch != owner.epoch || sessions.current?.userId != owner.userId) return
        // Payment completion must not await wallet network or borrow a later account.
        wallet.scheduleSync(owner)
    }
}

internal fun shouldAutoPollPayment(record: PaymentRecord?): Boolean {
    if (record == null || record.productType == "membership") return false
    if (record.stage == PaymentStage.AWAITING_FULFILLMENT) return true
    if (record.thirdParty) return record.initialized?.openMode != "external_browser"
    return record.stage in setOf(
        PaymentStage.OFFICIAL_LAUNCHED,
        PaymentStage.AWAITING_FULFILLMENT,
        PaymentStage.UNCERTAIN,
    ) && record.initialized?.channelType == "official"
}

/** A lifecycle return is not a billing result. Read the captured order without opening or retrying checkout. */
internal suspend fun reconcileReturnedOfficialOrder(engine:PaymentEngine,epoch:String,key:String,currentEpoch:()->String?) {
    if(currentEpoch()!=epoch)return
    val snapshot=engine.state.value
    val record=snapshot.record?.takeIf{snapshot.epoch==epoch&&it.key==key&&it.productType=="diamond"&&
        it.initialized?.channelType=="official"&&it.unresolved&&it.stage in setOf(
            PaymentStage.OFFICIAL_LAUNCHED,PaymentStage.UNCERTAIN,PaymentStage.AWAITING_FULFILLMENT)}?:return
    if(record.orderId.isNullOrBlank())return
    withTimeoutOrNull(15_000){engine.checkStatus(key,expectedEpoch=epoch)}
}
