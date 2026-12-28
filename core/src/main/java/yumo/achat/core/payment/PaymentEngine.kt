package yumo.achat.core.payment

import yumo.achat.core.analytics.*
import yumo.achat.core.auth.Session
import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.network.ServiceFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class PaymentBusinessOrder(
    val orderId: String,
    val obfuscatedAccountId: String? = null,
    val obfuscatedProfileId: String? = null,
    val status: String = "pending",
)
enum class PaymentProductKind { Recharge, Membership, Unknown }

fun interface PaymentOrderFactory {
    suspend fun create(productId: String, requestId: String, session: Session): PaymentBusinessOrder
    val creationSource: String get() = "payment_service"
    suspend fun productKind(productId: String, session: Session): PaymentProductKind = PaymentProductKind.Recharge
    suspend fun createBusiness(productId: String, requestId: String, trigger: String, session: Session): PaymentBusinessOrder =
        create(productId, requestId, session)
}
data class PaymentClientEventDetails(
    val page: String = "recharge_paywall",
    val url: String? = null,
    val errorMessage: String? = null,
    val htmlExcerpt: String? = null,
)
fun interface PaymentEventSink { fun record(record: PaymentRecord, type: String, now: Long, error: String?, details: PaymentClientEventDetails?) }
data class PaymentViewState(val epoch: String? = null, val record: PaymentRecord? = null,
    val checkoutVisible: Boolean = false, val busy: Boolean = false, val storageFailed: Boolean = false,
    val recoveryLookupFailed: Boolean = false, val recoveryLookupError: String? = null,
    val checkoutPreparing: Boolean = false)

/** 所有入口、查单、关闭和成功确认串行处理；持久记录先于任何付款动作。 */
@Singleton
class PaymentEngine @Inject constructor(private val storage: PaymentStorage, private val repository: PaymentRepository,
    private val orders: PaymentOrderFactory, private val sessions: SessionCoordinator, private val events: PaymentEventSink,
    private val clock: PaymentClock, private val config: PaymentConfiguration, private val tracker: EventTracker = NoOpEventTracker,
    private val officialClosureProbe: OfficialClosureProbe = OfficialClosureProbe { null }) {
    private val lock = Mutex()
    private var records = emptyList<PaymentRecord>()
    private var loaded = false
    private val dismissals = java.util.concurrent.ConcurrentHashMap<String, PaymentStage>()
    // Foreground entry authority is deliberately not restored from storage.
    private val continuationPresentations = java.util.concurrent.ConcurrentHashMap<String, () -> Boolean>()
    private val mutable = MutableStateFlow(PaymentViewState())
    val state = mutable.asStateFlow()
    // 一次性提示不持久化、不重放；只携带所属会话，不把技术错误传给界面。
    private val failures = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val failureEvents = failures.asSharedFlow()
    private fun notifyFailure(session: Session) {
        if (sessions.current?.epoch == session.epoch) failures.tryEmit(session.epoch)
    }
    private fun owner(session: Session) { if (sessions.current?.epoch != session.epoch) throw ServiceFailure.Superseded }
    private fun safeError(failure: Exception, fallback: String) = if (failure is java.io.IOException) "network_error" else fallback
    private suspend fun load() {
        if (loaded) return
        val saved = storage.read()
        // 旧版本把初始化 403 留作未决重试；保留记录，仅停止恢复已明确被拒绝的旧单。
        val migrated = saved.map { record ->
            if (record.stage == PaymentStage.INITIALIZING && record.initialized == null &&
                record.orderId != null && record.error == "payment_order_forbidden") record.copy(stage = PaymentStage.ACCESS_DENIED)
            else if (record.stage == PaymentStage.TIMED_OUT && record.initialized?.channelType == "official") {
                record.copy(stage = PaymentStage.UNCERTAIN,
                    officialResultUnconfirmed = !record.officialPurchasePending,
                    error = if (record.officialPurchasePending) null else "payment_unconfirmed")
            }
            else record
        }
        if (migrated != saved) storage.write(migrated)
        records = migrated
        loaded = true
    }
    private suspend fun save(record: PaymentRecord, session: Session, visible: Boolean = mutable.value.checkoutVisible, publish: Boolean = true) {
        var saved = dismissedRecord(record)
        var updated = records.filterNot { it.key == record.key } + saved
        storage.write(updated)
        records = updated
        owner(session)
        // Close/expiry may arrive while the storage commit is suspended.
        val afterCommit = dismissedRecord(saved)
        if (afterCommit != saved) {
            saved = afterCommit
            updated = records.filterNot { it.key == saved.key } + saved
            storage.write(updated)
            records = updated
            owner(session)
        }
        val display = dismissedRecord(saved)
        if (publish && !display.selectionReleased) mutable.value = PaymentViewState(session.epoch, display,
            visible && !(display.thirdParty && (display.expired(clock.now()) || display.stage in setOf(PaymentStage.CLOSED, PaymentStage.TIMED_OUT))))
    }
    private fun dismissedRecord(record: PaymentRecord): PaymentRecord {
        if (!record.thirdParty || !record.unresolved || record.stage == PaymentStage.AWAITING_FULFILLMENT) return record
        val stage = if (record.expired(clock.now())) PaymentStage.TIMED_OUT else dismissals[record.key] ?: return record
        return record.copy(stage = stage, error = if (stage == PaymentStage.TIMED_OUT) "timeout" else record.error,
            checkoutExitReason = if (stage == PaymentStage.TIMED_OUT) "timeout" else "user_cancel")
    }
    private fun current(key: String, session: Session) = records.firstOrNull { it.key == key && it.userId == session.userId && it.productType == "diamond" }
    private fun event(record: PaymentRecord, name: String, error: String? = null, details: PaymentClientEventDetails? = null) =
        events.record(record, name, clock.now(), error, details)
    private suspend fun ensureRechargeScope(session: Session): Boolean {
        val kinds = mutableMapOf<String, PaymentProductKind>()
        var unknown = false
        val updated = records.map { record ->
            if (record.userId != session.userId || record.productType != null ||
                (record.orderId == null && !record.unresolved && !(record.stage == PaymentStage.SUCCESS && !record.successAcknowledged))) return@map record
            val kind = kinds[record.productId] ?: try { orders.productKind(record.productId, session) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (superseded: ServiceFailure.Superseded) { throw superseded }
            catch (_: Exception) { PaymentProductKind.Unknown }
            owner(session)
            kinds[record.productId] = kind
            when (kind) {
                PaymentProductKind.Membership -> record.copy(productType = "membership")
                PaymentProductKind.Recharge -> record.copy(productType = "diamond")
                PaymentProductKind.Unknown -> {
                    if (record.unresolved || (record.stage == PaymentStage.SUCCESS && !record.successAcknowledged)) unknown = true
                    record
                }
            }
        }
        if (updated != records) {
            storage.write(updated)
            records = updated
            owner(session)
            if (mutable.value.record?.key in updated.filter { it.productType == "membership" }.map { it.key }) {
                mutable.value = PaymentViewState(epoch = session.epoch)
            }
        }
        return !unknown
    }

    private suspend fun guarded(action: suspend (Session) -> Unit) = lock.withLock {
        val session = sessions.current ?: return@withLock
        try {
            load()
            if (!ensureRechargeScope(session)) {
                mutable.value = PaymentViewState(epoch = session.epoch, recoveryLookupFailed = true, recoveryLookupError = "recovery_lookup_failed")
                return@withLock
            }
            action(session)
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: ServiceFailure.Superseded) { mutable.value = PaymentViewState() }
        catch (_: Exception) {
            if (sessions.current?.epoch == session.epoch) mutable.value = mutable.value.copy(epoch = session.epoch, busy = false, checkoutVisible = false, checkoutPreparing = false, storageFailed = true)
            notifyFailure(session)
        }
    }
    suspend fun restore() {
        // 账号变化立即清空显示；等待旧请求退出后才读取所属账号记录。
        mutable.value = PaymentViewState()
        guarded { session ->
            // Cold restoration must not rebind an unknown checkout to the new purchase UI.
            val detached = records.map { record ->
                if (record.userId != session.userId) record
                else {
                    // A persisted create is no longer an executing create after cold start.
                    // Normalize before release classification so the first restore is sufficient.
                    val restored = if (record.productType == "diamond" && record.stage == PaymentStage.CREATING)
                        record.copy(stage = PaymentStage.UNCERTAIN, error = "order_unknown") else record
                    if (restored.canReleaseUnconfirmedSelection()) restored.copy(selectionReleased = true)
                    else restored
                }
            }
            if (detached != records) {
                storage.write(detached)
                records = detached
                owner(session)
            }
            val saved = records.lastOrNull { it.userId == session.userId && !it.selectionReleased && (it.productType != "membership" && ((it.stage == PaymentStage.SUCCESS && !it.successAcknowledged) || it.unresolved)) }
            if (saved != null) {
                val restored = when (saved.stage) {
                    PaymentStage.CREATING -> saved.copy(stage = PaymentStage.UNCERTAIN, error = "order_unknown")
                    PaymentStage.OFFICIAL_READY -> saved.copy(officialLaunchRequiresUserAction = true)
                    else -> saved
                }
                val recovered = if (restored.thirdParty && restored.unresolved && restored.stage != PaymentStage.AWAITING_FULFILLMENT && restored.expired(clock.now()))
                    restored.copy(stage = PaymentStage.TIMED_OUT, error = "timeout") else restored
                save(recovered.copy(source = "restored"), session, false)
            } else mutable.value = PaymentViewState(session.epoch)
        }
    }
    private fun validateRecoveryIdentity(remote:RecoveredPaymentOrder,session:Session) {
        records.filter {it.orderId==remote.orderId}.forEach {local ->
            val localSku=local.initialized?.takeIf {it.channelType=="official"}?.sdkParams?.productId
                ?: local.officialFallbackProductId
            if(local.userId!=session.userId || local.productId!=remote.productId ||
                local.obfuscatedAccountId?.takeIf(String::isNotBlank)?.let {it!=remote.obfuscatedAccountId}==true ||
                local.obfuscatedProfileId?.takeIf(String::isNotBlank)?.let {it!=remote.obfuscatedProfileId}==true ||
                (remote.paymentMethod=="google_play" && !localSku.isNullOrBlank() && localSku!=remote.providerProductId) ||
                // A released order can only be skipped if its frozen business quote still matches.
                // Active Google checkout display quotes may legitimately differ from the server business quote.
                (local.locallyReleased && local.quoteSource=="server_snapshot" && (local.quotePrice?.let{it!=remote.amount}==true ||
                    local.quoteCurrency?.let{it!=remote.currency}==true)) ||
                (local.stage==PaymentStage.SUCCESS&&!local.selectionReleased))throw PaymentFailure.InvalidResponse
        }
    }
    private fun officialSku(record:PaymentRecord):String? =
        record.initialized?.takeIf{it.channelType=="official"}?.sdkParams?.productId?.takeIf(String::isNotBlank)
            ?: record.officialFallbackProductId?.takeIf(String::isNotBlank)

    private fun closureIdentityMatches(left:PaymentRecord,right:PaymentRecord):Boolean {
        if(left.userId!=right.userId || left.orderId!=right.orderId || left.productId!=right.productId ||
            officialSku(left)!=officialSku(right))return false
        if(left.quoteSource=="server_snapshot"&&right.quoteSource=="server_snapshot"){
            if(left.quotePrice!=null&&right.quotePrice!=null&&left.quotePrice!=right.quotePrice)return false
            if(left.quoteCurrency!=null&&right.quoteCurrency!=null&&left.quoteCurrency!=right.quoteCurrency)return false
        }
        if(left.obfuscatedAccountId!=null&&right.obfuscatedAccountId!=null&&left.obfuscatedAccountId!=right.obfuscatedAccountId)return false
        if(left.obfuscatedProfileId!=null&&right.obfuscatedProfileId!=null&&left.obfuscatedProfileId!=right.obfuscatedProfileId)return false
        return true
    }

    /** Called only by buy, while the outer purchase admission and this engine lock are held. */
    private enum class ClosureAdmission { Ready, Blocked, PaidOrderHandled }
    private suspend fun releaseHistoricalClosures(session:Session):ClosureAdmission {
        val historical=storage.priorOfficialClosures(session.userId).filter {
            it.userId==session.userId && it.stage==PaymentStage.CLOSED && it.initialized?.channelType=="official" && it.productType!="membership"
        }
        owner(session)
        val candidates=records.filter{it.userId==session.userId&&it.productType=="diamond"&&it.stage==PaymentStage.CLOSED&&
            it.initialized?.channelType=="official"&&!it.locallyReleased&&!it.selectionReleased}.toMutableList()
        for(prior in historical){
            val sameOrder=records.filter{it.orderId==prior.orderId}
            if(sameOrder.any{!closureIdentityMatches(it,prior)})return ClosureAdmission.Blocked
            // Existing active/unknown state always wins. Old CLOSED is never proof that a later launch was cancelled.
            if(sameOrder.isNotEmpty())continue
            val duplicate=candidates.firstOrNull{it.orderId==prior.orderId}
            if(duplicate!=null){if(!closureIdentityMatches(duplicate,prior))return ClosureAdmission.Blocked;continue}
            if(prior.orderId.isNullOrBlank()||prior.productId.isBlank()||officialSku(prior).isNullOrBlank()||
                prior.quotePrice?.let{it.isFinite()&&it>=0}!=true||prior.quoteCurrency?.matches(Regex("[A-Z]{3}"))!=true)return ClosureAdmission.Blocked
            val kind=orders.productKind(prior.productId,session);owner(session)
            if(kind!=PaymentProductKind.Recharge)return ClosureAdmission.Blocked
            candidates+=prior.copy(key=UUID.randomUUID().toString(),officialCheckoutReleased=false,productType="diamond",source="restored")
        }
        if(candidates.isEmpty())return ClosureAdmission.Ready
        for(candidate in candidates){
            val orderId=candidate.orderId?:return ClosureAdmission.Blocked
            try{candidate.initialized?.validate(orderId)?:return ClosureAdmission.Blocked}catch(_:PaymentFailure.InvalidResponse){return ClosureAdmission.Blocked}
        }
        val purchases=officialClosureProbe.purchases()
        owner(session)
        for(candidate in candidates){
            val sku=officialSku(candidate)?:return ClosureAdmission.Blocked
            if(!closedOfficialReleaseEvidence(purchases,sku))return ClosureAdmission.Blocked
        }
        // Verify every exact old order before writing any release or creating a new order.
        for(candidate in candidates){
            val orderId=candidate.orderId?:return ClosureAdmission.Blocked
            val status=repository.status(orderId,session);owner(session)
            if(status.orderId!=orderId)return ClosureAdmission.Blocked
            if(status.status=="paid"){
                query(candidate.copy(officialCheckoutReleased=false),session,closing=false,knownStatus=status)
                return ClosureAdmission.PaidOrderHandled
            }
            if(status.status!="pending")return ClosureAdmission.Blocked
        }
        val released=candidates.map{it.copy(officialCheckoutReleased=true,error=null,officialResultUnconfirmed=false,officialPurchasePending=false,officialLaunchRequiresUserAction=false)}
        val updated=records.filterNot{existing->released.any{it.key==existing.key}}+released
        storage.write(updated)
        records=updated
        owner(session)
        return ClosureAdmission.Ready
    }

    suspend fun buy(productId: String, source: String, product: yumo.achat.core.wallet.CoinProduct? = null,
        expectedEpoch:String? = sessions.current?.epoch, preference: String? = null, quote: PaymentOptions? = null,
        isPresentationValid: () -> Boolean = { true }) = guarded { session ->
        // Capture at the call boundary, before waiting for this engine's mutex.
        if(expectedEpoch==null || session.epoch!=expectedEpoch)return@guarded
        if (config.baseUrl.isBlank()) {
            mutable.value = PaymentViewState(session.epoch, PaymentRecord(UUID.randomUUID().toString(), session.userId, productId, source, stage = PaymentStage.FAILED, error = "unavailable"))
            notifyFailure(session)
            return@guarded
        }
        // Existing active or unknown creation always retains its original key/product before optional legacy lookup.
        val activeOld=records.lastOrNull{it.userId==session.userId&&it.unresolved&&!it.selectionReleased&&
            !(it.productId!=productId&&it.canReleaseUnconfirmedSelection(mutable.value.record?.key==it.key&&mutable.value.checkoutVisible))&&
            !(it.stage==PaymentStage.CLOSED&&it.initialized?.channelType=="official"&&it.productId!=productId)}
        if(activeOld!=null){
            if(activeOld.stage==PaymentStage.OFFICIAL_READY&&activeOld.productId!=productId)
                save(activeOld.copy(officialLaunchRequiresUserAction=true),session,false)
            else if(activeOld.recoveryRequired)save(activeOld,session,false)else resume(activeOld.copy(source=source),session)
            return@guarded
        }
        val detached=records.map { record ->
            if(record.userId==session.userId && record.productId!=productId && record.canReleaseUnconfirmedSelection(mutable.value.record?.key==record.key&&mutable.value.checkoutVisible))
                record.copy(selectionReleased=true) else record
        }
        if(detached!=records){storage.write(detached);records=detached;owner(session)}
        // Clear the foreground identity before creating an independently keyed new payment.
        mutable.value=PaymentViewState(session.epoch,busy=true)
        when(releaseHistoricalClosures(session)) {
            ClosureAdmission.PaidOrderHandled -> return@guarded
            ClosureAdmission.Blocked -> {
                mutable.value=PaymentViewState(epoch=session.epoch,record=records.lastOrNull{it.userId==session.userId&&it.unresolved&&!it.selectionReleased},
                    recoveryLookupFailed=true,recoveryLookupError="recovery_lookup_failed")
                notifyFailure(session)
                return@guarded
            }
            ClosureAdmission.Ready -> Unit
        }
        val old = records.lastOrNull { it.userId == session.userId && it.unresolved && !it.selectionReleased }
        if (old != null) {
            if (old.recoveryRequired) save(old, session, false) else resume(old.copy(source = source), session)
            return@guarded
        }
        mutable.value = PaymentViewState(session.epoch, busy = true)
        val recovered = try {
            repository.recover(productId, session).also { owner(session) }
                ?.validate(session.userId)
                ?.also { validateRecoveryIdentity(it,session) }
                ?.let { remote ->
                    val kind = orders.productKind(remote.productId, session)
                    owner(session)
                    when (kind) {
                        PaymentProductKind.Membership -> null
                        PaymentProductKind.Recharge -> remote
                        PaymentProductKind.Unknown -> throw PaymentFailure.InvalidResponse
                    }
                }
                ?.takeUnless { remote ->
                    records.any { it.userId == session.userId && it.orderId == remote.orderId && it.selectionReleased }
                }
                ?.takeUnless { remote -> remote.status == "pending" && records.any { it.userId == session.userId && it.orderId == remote.orderId && it.locallyReleased } }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            owner(session)
            val issue = when {
                failure is PaymentFailure.RecoveryRequiresReview ||
                    (failure is PaymentFailure.Http && failure.status == 409 && failure.reason == "PAYMENT_RECOVERY_REQUIRES_REVIEW") -> "payment_review_required"
                failure is java.io.IOException -> "network_error"
                else -> "recovery_lookup_failed"
            }
            // A failed lookup is not a lost create: leave durable intents untouched so every retry looks up again.
            mutable.value = PaymentViewState(session.epoch, recoveryLookupFailed = true, recoveryLookupError = issue)
            notifyFailure(session)
            return@guarded
        }
        if (recovered != null) {
            val official = recovered.paymentMethod == "google_play"
            val previous=records.lastOrNull {it.userId==session.userId && it.orderId==recovered.orderId}
            val snapshot=previous ?: PaymentRecord(UUID.randomUUID().toString(),session.userId,recovered.productId,"restored",
                orderId=recovered.orderId,quotePrice=recovered.amount,quoteCurrency=recovered.currency,quoteSource="server_snapshot")
            val record = snapshot.copy(
                stage = if (recovered.status == "paid") PaymentStage.AWAITING_FULFILLMENT else PaymentStage.UNCERTAIN,
                initialized = if (official) previous?.initialized?.takeIf {it.channelType=="official"}
                    ?: InitializedPayment(recovered.orderId,"official","google_play","sdk",PaymentSdkParams(recovered.providerProductId)) else null,
                obfuscatedAccountId = recovered.obfuscatedAccountId, obfuscatedProfileId = recovered.obfuscatedProfileId,
                officialFallbackProductId = recovered.providerProductId ?: previous?.officialFallbackProductId,
                recoveryRequired = true, recoveredPaymentMethod = recovered.paymentMethod, recoveredTrigger = recovered.trigger,
                productType = "diamond", error=null,retryAction=null,openedAt=null,deadline=null,officialCheckoutReleased=false)
            save(record, session, false)
            return@guarded
        }
        val selectedKind = try { orders.productKind(productId, session) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { PaymentProductKind.Unknown }
        owner(session)
        if (selectedKind != PaymentProductKind.Recharge) {
            mutable.value = PaymentViewState(epoch = session.epoch, recoveryLookupFailed = true, recoveryLookupError = "recovery_lookup_failed")
            return@guarded
        }
        val record = PaymentRecord(UUID.randomUUID().toString(), session.userId, productId, source,
            quotePrice = product?.displayPrice, quoteCurrency = product?.currency,
            officialFallbackProductId = product?.googleProductId?.takeIf { it.isNotBlank() },
            orderCreationSource = if (preference != null) "payment_service" else orders.creationSource,
            orderCreationTrigger = source, productType = "diamond", paymentPreference = preference,
            quoteId = quote?.quoteId, rewardQuote = quote?.products?.singleOrNull { it.productId == productId })
        continuationPresentations[record.key] = isPresentationValid
        save(record, session, false)
        create(record, session)
    }
    private suspend fun create(intent: PaymentRecord, session: Session) {
        var record = intent
        mutable.value = mutable.value.copy(busy = true)
        try {
            if (!canReplayOrderCreation(record.orderCreationSource, record.orderCreateStarted)) {
                save(record.copy(stage = PaymentStage.UNCERTAIN, error = "order_unknown"), session, false)
                notifyFailure(session)
                return
            }
            val source = orderCreationSource(record.orderCreationSource) ?: throw PaymentFailure.InvalidResponse
            if (source == OrderCreationSource.Business) {
                record = record.copy(orderCreateStarted = true)
                save(record, session, false)
            }
            val order = if (record.paymentPreference != null) {
                repository.createOrderWithChoice(record.productId, record.key, record.orderCreationTrigger ?: record.source,
                    record.paymentPreference, record.quoteId, session)
            } else if (source == OrderCreationSource.Business) {
                orders.createBusiness(record.productId, record.key, record.orderCreationTrigger ?: record.source, session)
            } else orders.create(record.productId, record.key, session)
            if (order.orderId.isBlank()) throw PaymentFailure.InvalidResponse
            record = record.copy(
                orderId = order.orderId,
                stage = PaymentStage.INITIALIZING,
                obfuscatedAccountId = order.obfuscatedAccountId,
                obfuscatedProfileId = order.obfuscatedProfileId,
                error = null,
            )
            save(record, session, false)
            if (order.status != "pending") { query(record, session, false); return }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            owner(session)
            val invalidRequest = definiteInvalidPaymentCreate(failure, record.orderId != null)
            val rejected = invalidRequest || record.orderId == null && (failure as? PaymentFailure.Http)?.let {
                it.status == 409 && it.reason in setOf("PAYMENT_PRODUCT_UNAVAILABLE", "PAYMENT_QUOTE_REFRESH_REQUIRED")
            } == true
            save(record.copy(stage = if (rejected) PaymentStage.FAILED else PaymentStage.UNCERTAIN,
                error = if (invalidRequest) "invalid_order_request" else if (rejected && (failure as? PaymentFailure.Http)?.reason == "PAYMENT_QUOTE_REFRESH_REQUIRED") "quote_refresh_required"
                    else if (rejected) "product_unavailable" else safeError(failure, "order_unknown")), session, false)
            notifyFailure(session)
            return
        }
        initialize(record, session)
    }
    private suspend fun initialize(record: PaymentRecord, session: Session) {
        val orderId = record.orderId ?: return
        mutable.value = PaymentViewState(session.epoch, record, busy = true)
        try {
            val init = repository.initialize(orderId, session).validate(orderId)
            owner(session)
            if (init.channelType == "third_party" && (paymentTime(init.expiresAt) ?: 0) <= clock.now()) {
                val expired = record.copy(
                    initialized = init,
                    stage = PaymentStage.TIMED_OUT,
                    error = "timeout",
                )
                save(expired, session, false)
                event(expired, "link_error", "expired_link")
                notifyFailure(session)
                return
            }
            val ready = record.copy(initialized = init, stage = if (init.channelType == "official") PaymentStage.OFFICIAL_READY else PaymentStage.CHECKOUT,
                deadline = if (init.channelType == "third_party") minOf(paymentTime(init.expiresAt)!!,
                    clock.now() + config.duration(init.maxQuerySeconds) * 1000L) else record.deadline, error = null)
            save(ready, session, init.channelType == "third_party")
            if (ready.thirdParty) event(ready, "link_ok")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            owner(session)
            if ((failure as? PaymentFailure.Http)?.reason == "PAYMENT_PAID_AWAITING_FULFILLMENT") {
                val blocked = record.copy(stage=if (record.initialized?.channelType=="official") PaymentStage.OFFICIAL_READY else PaymentStage.INITIALIZING,
                    officialLaunchRequiresUserAction=true,error="linked_original_paid")
                save(blocked,session,false)
                val original = record.fallbackFromOrderId?.let { sourceId -> records.firstOrNull { it.userId==session.userId && it.orderId==sourceId } }
                query(original ?: blocked,session,false,publish=original==null,preserveUnlaunchedState=true)
                return
            }
            val quoteRefresh = (failure as? PaymentFailure.Http)?.let { it.status == 409 && it.reason == "PAYMENT_QUOTE_REFRESH_REQUIRED" } == true
            val error = if (quoteRefresh) "quote_refresh_required" else safeError(failure, when ((failure as? PaymentFailure.Http)?.status) {
                401 -> "payment_auth_failed"
                403 -> "payment_order_forbidden"
                503 -> if (failure.reason == "PAYMENT_CHANNEL_UNAVAILABLE") "payment_channel_unavailable" else "initialize_failed"
                else -> "initialize_failed"
            })
            val stage = when {
                quoteRefresh -> PaymentStage.FAILED
                (failure as? PaymentFailure.Http)?.status == 403 -> PaymentStage.ACCESS_DENIED
                else -> PaymentStage.INITIALIZING
            }
            save(record.copy(stage = stage, error = error), session, false)
            notifyFailure(session)
            event(record, "link_error", error)
            if (!quoteRefresh && record.paymentPreference == "third_party" && (failure as? PaymentFailure.Http)?.status !in setOf(401, 403))
                continueOfficial(record.copy(stage=stage,error=error), "unknown_error", session)
            if ((failure as? PaymentFailure.Http)?.cannotInitialize == true) query(record.copy(error = error), session, false,
                publish = mutable.value.record?.key == record.key, preserveUnlaunchedState = true)
        }
    }
    private suspend fun resume(record: PaymentRecord, session: Session) {
        if (record.stage == PaymentStage.ACCESS_DENIED) { notifyFailure(session); return }
        mutable.value = PaymentViewState(session.epoch, record, busy = true,
            checkoutPreparing = record.thirdParty && record.stage != PaymentStage.AWAITING_FULFILLMENT)
        dismissals.remove(record.key)
        try { when {
            record.stage == PaymentStage.AWAITING_FULFILLMENT -> query(record, session, closing = false)
            record.orderId == null -> {
                // Recover the frozen original request, then require explicit continuation once its quote is known.
                // A history/status retry must not give an old operation a new automatic checkout permission.
                val recovering=record.copy(officialLaunchRequiresUserAction=true)
                save(recovering,session,false)
                create(recovering,session)
            }
            record.initialized == null -> initialize(record, session)
            record.stage == PaymentStage.OFFICIAL_READY -> save(record.copy(officialLaunchRequiresUserAction=false), session, false)
            !record.thirdParty -> if (record.stage == PaymentStage.CLOSED) {
                val status=try{repository.status(record.orderId,session)}
                catch(cancelled:CancellationException){throw cancelled}
                catch(failure:Exception){
                    owner(session)
                    save(record.copy(stage=PaymentStage.UNCERTAIN,officialResultUnconfirmed=true,
                        error=safeError(failure,"verification_failed")),session,false)
                    return
                }
                owner(session)
                if(status.orderId!=record.orderId){
                    save(record.copy(stage=PaymentStage.UNCERTAIN,officialResultUnconfirmed=true,error="verification_failed"),session,false)
                    return
                }
                if(status.status=="pending")save(record.copy(stage=PaymentStage.OFFICIAL_READY,error=null,officialLaunchRequiresUserAction=false),session,false)
                else query(record,session,closing=false,knownStatus=status)
            } else {
                query(record, session, closing = false)
            }
            else -> {
                val checked = query(record.copy(stage = PaymentStage.CHECKOUT), session, closing = false, preparingCheckout = true)
                val urlValid = (paymentTime(checked.initialized?.expiresAt) ?: 0) > clock.now()
                if (checked.stage == PaymentStage.CHECKOUT && checked.error == null && !checked.expired(clock.now()) && urlValid) save(checked, session, true)
            }
        } } finally {
            val snapshot=mutable.value
            if (sessions.current?.epoch==session.epoch && snapshot.record?.key==record.key && snapshot.checkoutPreparing)
                mutable.value=snapshot.copy(record=current(record.key,session) ?: record,busy=false,checkoutPreparing=false)
        }
    }
    suspend fun retry(key: String) = guarded { session ->
        current(key, session)?.let { saved ->
            if (saved.selectionReleased) {
                if (saved.unresolved && saved.orderId != null) query(saved, session, closing = false, publish = false)
                return@guarded
            }
            if (saved.paymentPreference == "third_party" && saved.fallbackLaunchClaimed &&
                saved.checkoutExitReason in setOf("checkout_failed", "page_error", "unknown_error")) {
                continueOfficial(saved, saved.checkoutExitReason!!, session, explicit=true)
                return@guarded
            }
            val record = if (saved.recoveryRequired) saved.copy(recoveryRequired = false,
                openedAt = if (saved.initialized?.channelType == "official") clock.now() else saved.openedAt) else saved
            save(record, session, false, publish = !record.thirdParty)
            resume(record, session)
        }
    }
    suspend fun opened(key: String) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.selectionReleased || !record.thirdParty || !record.unresolved) return@guarded
        if (record.stage == PaymentStage.AWAITING_FULFILLMENT) return@guarded
        val now = clock.now()
        if ((paymentTime(record.initialized?.expiresAt) ?: 0) <= now || record.expired(now)) {
            save(record.copy(stage = PaymentStage.TIMED_OUT, error = "timeout"), session, false)
            event(record, "link_error", "expired_link")
            notifyFailure(session)
            return@guarded
        }
        if (record.openedAt != null) {
            save(record.copy(stage = PaymentStage.CHECKOUT), session, true)
            return@guarded
        }
        val opened = record.copy(openedAt = now, deadline = record.checkoutDeadline ?:
            now + config.duration(record.initialized?.maxQuerySeconds) * 1000L, stage = PaymentStage.CHECKOUT)
        save(opened, session, true)
        val values = paymentValues(opened, "initiated", "checkout_open")
        tracker.track("initiate_pay", values + paymentRechargeProperties(values, session.userId), session.userId)
        event(opened, "page_opened")
    }
    suspend fun pageEvent(key: String, type: String, details: PaymentClientEventDetails? = null) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.selectionReleased || !record.thirdParty || !record.unresolved) return@guarded
        if (type in setOf("page_loaded", "page_load_error")) event(record, type, details?.errorMessage, details)
        if (type == "page_load_error") {
            val failed = record.copy(error = if (record.paymentPreference == "third_party") "checkout_load_error" else "network_error")
            save(failed, session, record.paymentPreference != "third_party" && mutable.value.checkoutVisible)
            continueOfficial(failed, "page_error", session)
            notifyFailure(session)
        } else if (type == "page_loaded" && record.stage == PaymentStage.CHECKOUT && record.error == "network_error" && !record.expired(clock.now())) {
            save(record.copy(error = null), session)
        }
    }
    /** Explicit original-order lookup; unlike automatic polling, CLOSED and READY are checkable without opening SDK. */
    suspend fun checkStatus(key:String,expectedEpoch:String?=sessions.current?.epoch) = guarded { session ->
        if(expectedEpoch==null||session.epoch!=expectedEpoch)return@guarded
        val record=current(key,session)?.takeIf{!it.orderId.isNullOrBlank()}?:return@guarded
        val checked=when {
            record.initialized?.channelType!="official" -> record
            record.stage==PaymentStage.OFFICIAL_READY -> record.copy(officialResultUnconfirmed=false,officialLaunchRequiresUserAction=true)
            record.stage in setOf(PaymentStage.CLOSED,PaymentStage.UNCERTAIN) -> record.copy(officialResultUnconfirmed=true)
            else -> record
        }
        query(checked,session,closing=false,publish=mutable.value.record==null || mutable.value.record?.key==key,preserveUnlaunchedState=true)
    }
    /** Browser return only releases the browser presentation; it cannot invent an exit reason. */
    suspend fun externalCheckoutReturned(key: String) = guarded { session ->
        val record = current(key, session)?.takeIf { it.thirdParty && it.initialized?.openMode == "external_browser" } ?: return@guarded
        if (record.selectionReleased || !record.unresolved) return@guarded
        save(record, session, false)
        if (record.orderId != null) query(record, session, closing=false)
    }
    suspend fun poll(key: String) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.orderId != null && record.unresolved &&
            (record.thirdParty || shouldAutoPollPayment(record))
        ) query(record, session, closing = false)
    }
    private suspend fun query(record: PaymentRecord, session: Session, closing: Boolean, publish: Boolean = true, knownStatus:PaymentOrderStatus?=null, preserveUnlaunchedState:Boolean=false, preparingCheckout:Boolean=false): PaymentRecord {
        if (record.productType != "diamond" || (record.selectionReleased && !record.unresolved && !record.needsContinuationReconciliation)) return record
        val present = publish && !record.selectionReleased
        val visible = present && mutable.value.checkoutVisible
        if (present) mutable.value = PaymentViewState(session.epoch, record, visible, busy = closing || preparingCheckout,
            checkoutPreparing = preparingCheckout)
        var next = record
        try {
            val response = knownStatus ?: if (closing) repository.close(record.orderId!!, session) else repository.status(record.orderId!!, session)
            owner(session)
            if (response.orderId != record.orderId) throw PaymentFailure.InvalidResponse
            next = when {
                response.successful -> record.copy(stage = PaymentStage.SUCCESS, error = null)
                record.locallyReleased && response.status != "paid" -> record
                record.stage == PaymentStage.AWAITING_FULFILLMENT -> record.copy(error = null, retryAction = null)
                response.terminalFailure -> record.copy(stage = PaymentStage.FAILED,
                    error = response.safeFailureReason ?: if (response.status == "expired") "timeout" else "payment_failed", retryAction = response.safeRetryAction,
                    checkoutExitReason = if (record.paymentPreference == "third_party" &&
                        (response.status == "expired" || response.safeFailureReason in setOf("timeout", "payment_expired"))) "timeout" else record.checkoutExitReason)
                response.status == "paid" -> record.copy(stage = PaymentStage.AWAITING_FULFILLMENT, error = null, retryAction = null)
                response.status == "pending" -> record.copy(
                    stage = when {
                        preserveUnlaunchedState && record.stage == PaymentStage.INITIALIZING &&
                            record.initialized == null && !record.officialSdkLaunchAccepted && record.openedAt == null -> record.stage
                        preserveUnlaunchedState && record.initialized?.channelType=="official" &&
                            record.stage in setOf(PaymentStage.CLOSED,PaymentStage.OFFICIAL_READY) -> record.stage
                        record.thirdParty -> PaymentStage.CHECKOUT
                        record.officialResultUnconfirmed -> PaymentStage.UNCERTAIN
                        else -> PaymentStage.OFFICIAL_LAUNCHED
                    },
                    officialLaunchRequiresUserAction=record.officialLaunchRequiresUserAction ||
                        (preserveUnlaunchedState && record.stage==PaymentStage.OFFICIAL_READY),
                    error = if (preserveUnlaunchedState && record.stage == PaymentStage.INITIALIZING && record.initialized == null)
                        record.error else if (record.officialResultUnconfirmed) "payment_unconfirmed" else response.safeFailureReason,
                    retryAction = response.safeRetryAction,
                )
                else -> record.copy(stage = PaymentStage.UNCERTAIN, error = "verification_failed")
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            owner(session)
            next = if (record.locallyReleased || record.stage == PaymentStage.AWAITING_FULFILLMENT) record
            else if ((failure as? PaymentFailure.Http)?.status == 403)
                record.copy(stage = PaymentStage.ACCESS_DENIED, error = "payment_order_forbidden")
            else if (preserveUnlaunchedState && record.stage == PaymentStage.INITIALIZING && record.initialized == null &&
                !record.officialSdkLaunchAccepted && record.openedAt == null)
                record.copy(error = safeError(failure, record.error ?: "initialize_failed"))
            else if (preserveUnlaunchedState && record.initialized?.channelType == "official" &&
                record.stage == PaymentStage.OFFICIAL_READY && record.officialLaunchRequiresUserAction &&
                !record.officialSdkLaunchAccepted && !record.officialPurchasePending && record.openedAt == null)
                record // A failed status lookup cannot manufacture checkout-launch evidence.
            else record.copy(stage = if (record.thirdParty) record.stage else PaymentStage.UNCERTAIN,
                error = safeError(failure, "verification_failed"))
        }
        if (next.stage == PaymentStage.SUCCESS) {
            save(next, session, false, present)
            event(next, if (closing) "paid_on_close" else "paid_while_open")
            tracker.purchaseSuccessOnIo(paymentValues(next, "success", "fulfilled"), next.userId,
                next.orderId?.let { "payment:$it:fulfilled:purchase_success" })
            return next
        }
        val awaiting = next.stage == PaymentStage.AWAITING_FULFILLMENT
        val timeout = next.thirdParty && next.unresolved && next.expired(clock.now())
        if (closing && timeout) {
            if (!awaiting && record.stage != PaymentStage.TIMED_OUT) {
                event(record, "poll_timeout")
                if (record.thirdParty) event(record, "timeout_cancel")
            }
            if (!awaiting) next = next.copy(stage = PaymentStage.TIMED_OUT, error = "timeout")
        } else if (closing) {
            event(record, "user_cancel")
            if (next.unresolved && !awaiting) next = next.copy(stage = PaymentStage.CLOSED)
        } else if (timeout) {
            if (!awaiting && record.stage != PaymentStage.TIMED_OUT) {
                event(record, "poll_timeout")
                if (record.thirdParty) event(record, "timeout_cancel")
            }
            if (!awaiting) next = next.copy(stage = PaymentStage.TIMED_OUT, error = "timeout")
        }
        val dismissal = dismissals[record.key] ?: record.stage.takeIf { it in setOf(PaymentStage.CLOSED, PaymentStage.TIMED_OUT) }
        if (next.unresolved && !awaiting && dismissal != null) next = next.copy(stage = dismissal,
            error = if (dismissal == PaymentStage.TIMED_OUT) "timeout" else next.error)
        if (timeout && next.checkoutExitReason == null) next = next.copy(checkoutExitReason = "timeout")
        val reopening = preparingCheckout && next.stage == PaymentStage.CHECKOUT && next.error == null &&
            !next.expired(clock.now()) && (paymentTime(next.initialized?.expiresAt) ?: 0L) > clock.now()
        save(next, session, visible && !closing && !timeout && dismissal == null && next.unresolved, present && !reopening)
        if (next.checkoutExitReason == "timeout" && record.checkoutExitReason != "timeout") suppressContinuation(next, session)
        if (present && !closing && !timeout && !preserveUnlaunchedState && next.stage == PaymentStage.FAILED)
            continueOfficial(next, "checkout_failed", session)
        if (present && next.stage == PaymentStage.FAILED && record.stage != PaymentStage.FAILED) notifyFailure(session)
        return next
    }
    suspend fun close(key: String) {
        dismissVisible(key, PaymentStage.CLOSED)
        guarded { session ->
            val record = current(key, session) ?: return@guarded
            if (record.selectionReleased) return@guarded
            if (record.thirdParty && record.unresolved && record.orderId != null) {
                val closed = if (record.stage == PaymentStage.AWAITING_FULFILLMENT) record else
                    record.copy(stage = if (record.expired(clock.now())) PaymentStage.TIMED_OUT else PaymentStage.CLOSED)
                val suppressed = closed.copy(checkoutExitReason = if (closed.expired(clock.now())) "timeout" else "user_cancel")
                save(suppressed, session, false)
                suppressContinuation(suppressed, session)
                query(suppressed, session, closing = true)
            } else mutable.value = mutable.value.copy(checkoutVisible = false)
            presentWaitingSuccess(session)
        }
    }
    private fun dismissVisible(key: String, stage: PaymentStage) {
        val session = sessions.current ?: return
        mutable.update { snapshot ->
            if (snapshot.epoch != session.epoch || sessions.current?.epoch != session.epoch) return@update snapshot
            val record = snapshot.record?.takeIf { it.key == key && it.userId == session.userId && it.thirdParty && it.unresolved }
                ?: return@update snapshot
            val dismissedStage = if (record.expired(clock.now())) PaymentStage.TIMED_OUT else stage
            dismissals[key] = dismissedStage
            snapshot.copy(record = if (record.stage == PaymentStage.AWAITING_FULFILLMENT) record else record.copy(stage = dismissedStage,
                error = if (dismissedStage == PaymentStage.TIMED_OUT) "timeout" else record.error), checkoutVisible = false, busy = false)
        }
    }
    suspend fun expireCheckout(key: String) {
        val record = mutable.value.record?.takeIf { it.key == key && it.thirdParty && it.unresolved && it.expired(clock.now()) } ?: return
        dismissVisible(key, PaymentStage.TIMED_OUT)
        guarded { session ->
            val latest = current(record.key, session) ?: return@guarded
            if (!latest.thirdParty || !latest.unresolved || !latest.expired(clock.now())) return@guarded
            save(if (latest.stage == PaymentStage.AWAITING_FULFILLMENT) latest else
                latest.copy(stage = PaymentStage.TIMED_OUT, error = "timeout", checkoutExitReason = "timeout"), session, false)
            current(latest.key, session)?.let { suppressContinuation(it, session) }
            if (latest.stage !in setOf(PaymentStage.TIMED_OUT, PaymentStage.AWAITING_FULFILLMENT)) { event(latest, "poll_timeout"); event(latest, "timeout_cancel") }
        }
    }
    suspend fun options(productIds: List<String>): PaymentOptions? {
        val session = sessions.current ?: return null
        return try { repository.options(productIds, session).also { owner(session) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { null }
    }
    private suspend fun suppressContinuation(record: PaymentRecord, session: Session) {
        if (record.paymentPreference != "third_party" || record.orderId == null || record.checkoutExitReason !in setOf("user_cancel", "timeout")) return
        try { repository.fallback(record.orderId, record.fallbackRequestId ?: record.key, record.checkoutExitReason!!, session); owner(session) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* The persisted local suppression always wins over late callbacks. */ }
    }
    suspend fun manualOfficialContinuation(key: String, expectedEpoch: String, isPresentationValid: () -> Boolean) = guarded { session ->
        if (session.epoch != expectedEpoch || !isPresentationValid()) return@guarded
        val record = current(key, session)?.takeIf { mutable.value.record?.key == key } ?: return@guarded
        continuationPresentations[key] = isPresentationValid
        continueOfficial(record, "manual_official", session, explicit=true, manual=true)
    }
    private suspend fun continueOfficial(candidate: PaymentRecord, reason: String, session: Session, explicit: Boolean = false, manual: Boolean = false) {
        val record = dismissedRecord(records.firstOrNull { it.key == candidate.key } ?: candidate)
        val eligible = if (manual) record.paymentPreference == "third_party" && record.orderId != null &&
            !record.selectionReleased && !record.officialPurchasePending && !record.officialSdkLaunchAccepted &&
            record.stage !in setOf(PaymentStage.SUCCESS, PaymentStage.AWAITING_FULFILLMENT, PaymentStage.ACCESS_DENIED)
            else (if (explicit) record.copy(fallbackLaunchClaimed=false) else record).canAutomaticallyContinue(reason)
        if (!eligible ||
            mutable.value.record?.key != record.key || (!explicit && continuationPresentations[record.key]?.invoke() != true)) return
        val requestId = if (manual) UUID.randomUUID().toString() else record.fallbackRequestId ?: UUID.randomUUID().toString()
        // Claim before networking: process death and repeated callbacks may reconcile, never auto-launch twice.
        val claimed = record.copy(checkoutExitReason = if (manual) record.checkoutExitReason else reason, fallbackRequestId = requestId, fallbackLaunchClaimed = true)
        save(claimed, session, false)
        val response = try { repository.fallback(record.orderId!!, requestId, reason, session) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if ((failure as? PaymentFailure.Http)?.reason == "PAYMENT_PAID_AWAITING_FULFILLMENT") {
                val checked=query(claimed,session,closing=false,preserveUnlaunchedState=true)
                if (checked.stage !in setOf(PaymentStage.SUCCESS,PaymentStage.AWAITING_FULFILLMENT))
                    save(checked.copy(error="linked_original_paid"),session,false)
            }
            return
        }
        owner(session)
        val latest = dismissedRecord(records.first { it.key == record.key })
        if ((!manual && latest.checkoutExitReason in setOf("user_cancel", "timeout")) || latest.stage in setOf(PaymentStage.SUCCESS, PaymentStage.AWAITING_FULFILLMENT)) return
        when (response.action) {
            "paid_awaiting_fulfillment" -> save(latest.copy(stage=PaymentStage.AWAITING_FULFILLMENT,error=null), session, false)
            "official" -> {
                val init = response.initialization?.validate(response.orderId) ?: return
                if (init.channelType != "official") return
                save(latest.copy(selectionReleased=true), session, false, publish=false)
                val official = PaymentRecord(requestId, session.userId, record.productId, record.source,
                    orderId=response.orderId, initialized=init, stage=PaymentStage.OFFICIAL_READY,
                    quotePrice=record.quotePrice, quoteCurrency=record.quoteCurrency,
                    obfuscatedAccountId=session.userId, obfuscatedProfileId=response.orderId,
                    productType="diamond", paymentPreference="official", rewardQuote=record.rewardQuote,
                    fallbackFromOrderId=record.orderId,
                    officialLaunchRequiresUserAction=continuationPresentations[record.key]?.invoke() != true)
                save(official, session, false)
            }
        }
    }
    private suspend fun presentWaitingSuccess(session: Session) {
        if (mutable.value.checkoutVisible || mutable.value.record?.stage == PaymentStage.SUCCESS || mutable.value.record?.unresolved == true) return
        records.firstOrNull { it.userId == session.userId && !it.selectionReleased && it.productType != "membership" && it.stage == PaymentStage.SUCCESS && !it.successAcknowledged }?.let {
            // 延迟通知只补展示结果，不重放旧订单的来源导航。
            save(it.copy(source = "restored"), session, false)
        }
    }
    /** Rechecked by Play preparation immediately before SDK launch as well as at claim. */
    fun officialLaunchEvidenceAllows(key: String): Boolean {
        val session = sessions.current ?: return false
        val record = records.firstOrNull { it.key == key && it.userId == session.userId } ?: return false
        return record.fallbackFromOrderId?.let { originalId -> records.none {
            it.userId == session.userId && it.orderId == originalId &&
                it.stage in setOf(PaymentStage.SUCCESS, PaymentStage.AWAITING_FULFILLMENT)
        } } ?: true
    }
    suspend fun claimOfficial(key: String): PaymentRecord? {
        var result: PaymentRecord? = null
        guarded { session ->
            val record = current(key, session)?.takeIf { !it.selectionReleased && it.stage == PaymentStage.OFFICIAL_READY && !it.officialLaunchRequiresUserAction } ?: return@guarded
            val originalPaid = record.fallbackFromOrderId?.let { originalId -> records.any {
                it.userId == session.userId && it.orderId == originalId &&
                    it.stage in setOf(PaymentStage.SUCCESS, PaymentStage.AWAITING_FULFILLMENT)
            } } == true
            if (originalPaid) {
                save(record.copy(officialLaunchRequiresUserAction=true, error="linked_original_paid"), session, false)
                return@guarded
            }
            val now = clock.now()
            val launched = record.copy(
                stage = PaymentStage.OFFICIAL_LAUNCHED,
                officialPreparationStage = null, officialPreparationCode = null, error = null,
                openedAt = record.openedAt ?: now,
                deadline = record.deadline ?: now + config.maxSeconds * 1000L,
            )
            save(launched, session, false)
            result = launched
        }
        return result
    }
    /** Strong preparation evidence for this original order, never proof that an accepted checkout was cancelled. */
    suspend fun officialPreparationNotLaunched(key:String,stage:String,code:Int?) = guarded { session ->
        val record=current(key,session)?:return@guarded
        if(record.initialized?.channelType!="official" || record.officialSdkLaunchAccepted || record.officialPurchasePending ||
            record.locallyReleased || record.stage !in setOf(PaymentStage.OFFICIAL_READY,PaymentStage.OFFICIAL_LAUNCHED,PaymentStage.UNCERTAIN))return@guarded
        if(stage !in setOf("NO_ATTEMPT","BILLING_INITIALIZATION","PRODUCT_QUERY","ORDER_CREATION","PURCHASE") ||
            (stage=="PURCHASE"&&(code==null||code==yumo.achat.core.billing.BillingResponseCode.OK)))return@guarded
        save(record.copy(stage=PaymentStage.OFFICIAL_READY,officialLaunchRequiresUserAction=true,
            officialResultUnconfirmed=false,officialCheckoutReleased=false,officialPreparationStage=stage,
            officialPreparationCode=code,openedAt=null,deadline=null,error="official_preparation_failed"),session,false)
        notifyFailure(session)
    }
    /** Safe current preparation diagnostics only; no price, fulfillment, release, or historical launch inference. */
    suspend fun officialPreparationDiagnostic(key:String,stage:String,code:Int?,sdkAccepted:Boolean=false)=guarded { session ->
        val record=current(key,session)?:return@guarded
        if(record.initialized?.channelType!="official")return@guarded
        // A connection/product probe cannot prove a prior checkout-launch or order-preparation failure is fixed.
        if(!sdkAccepted&&stage in setOf("BILLING_INITIALIZATION","PRODUCT_QUERY","PRODUCT_READY","OWNED_QUERY")&&
            record.officialPreparationStage in setOf("PURCHASE","ORDER_CREATION","NO_ATTEMPT"))return@guarded
        save(record.copy(officialPreparationStage=stage,officialPreparationCode=code,
            officialSdkLaunchAccepted=record.officialSdkLaunchAccepted||sdkAccepted),session,
            mutable.value.checkoutVisible,publish=mutable.value.record==null||mutable.value.record?.key==key)
    }
    /** A returned/expired checkout is unknown, never an implicit cancellation. */
    suspend fun officialResultUnconfirmed(key: String) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.initialized?.channelType != "official" || record.locallyReleased || record.officialPurchasePending ||
            record.stage !in setOf(PaymentStage.OFFICIAL_LAUNCHED, PaymentStage.UNCERTAIN)) return@guarded
        save(record.copy(stage = PaymentStage.UNCERTAIN, officialResultUnconfirmed = true,
            error = "payment_unconfirmed"), session, false)
    }

    private suspend fun persistOfficialReceipt(record:PaymentRecord,session:Session,present:Boolean):PaymentRecord {
        val awaiting=record.copy(stage=PaymentStage.AWAITING_FULFILLMENT,error=null,retryAction=null,
            officialResultUnconfirmed=false,officialPurchasePending=false,officialCheckoutReleased=false,
            officialSdkLaunchAccepted=true,officialLaunchRequiresUserAction=false)
        save(awaiting,session,false,publish=present)
        return awaiting
    }

    suspend fun officialResult(key: String, cancelledOrUnavailable: Boolean, consumed: Boolean = false, failed: Boolean = false, userCancelled: Boolean = false, pendingStorePurchase: Boolean = false, sdkLaunchAccepted:Boolean=true, purchased:Boolean=false): Boolean {
        var fulfilled = false
        guarded { session ->
            val record = current(key, session) ?: return@guarded
            if (record.productType == "membership") return@guarded
            if (record.stage == PaymentStage.SUCCESS) {
                fulfilled = true
                return@guarded
            }
            val present = mutable.value.record == null || mutable.value.record?.key == key
            if(purchased&&record.productType=="diamond"&&record.initialized?.channelType=="official"){
                // Persist the real Play receipt before any backend request. Pending or network errors
                // cannot erase this evidence; diamonds are successful only after paid+fulfilled.
                val awaiting=persistOfficialReceipt(record,session,present)
                fulfilled=query(awaiting,session,closing=false,publish=present).stage==PaymentStage.SUCCESS
                return@guarded
            }
            if (record.stage == PaymentStage.AWAITING_FULFILLMENT) {
                fulfilled = query(record, session, closing = false, publish = present).stage == PaymentStage.SUCCESS
                return@guarded
            }
            if(record.officialPurchasePending && (userCancelled||cancelledOrUnavailable||failed)){
                fulfilled=query(record,session,closing=false,publish=present).stage==PaymentStage.SUCCESS
                return@guarded
            }
            // Only an explicit Play cancellation releases this order's amount selection.
            // 不把 consume 完成当作已发币，继续等真实充值通知。
            val now = clock.now()
            save(record.copy(
                stage = when {
                    userCancelled && sdkLaunchAccepted || cancelledOrUnavailable && sdkLaunchAccepted -> PaymentStage.CLOSED
                    failed -> PaymentStage.FAILED
                    consumed -> PaymentStage.OFFICIAL_CONSUMED
                    else -> PaymentStage.OFFICIAL_LAUNCHED
                },
                officialResultUnconfirmed = false,
                officialPurchasePending = pendingStorePurchase,
                officialCheckoutReleased = (userCancelled && sdkLaunchAccepted) || record.officialCheckoutReleased,
                officialSdkLaunchAccepted=record.officialSdkLaunchAccepted||sdkLaunchAccepted,
                officialUserCancelled=record.officialUserCancelled||(userCancelled&&sdkLaunchAccepted),
                openedAt = if (!cancelledOrUnavailable && !consumed && !userCancelled) record.openedAt ?: now else record.openedAt,
                deadline = if (!cancelledOrUnavailable && !consumed && !userCancelled) record.deadline ?: now + config.maxSeconds * 1000L else record.deadline,
            ), session, false, publish = present)
            if (!cancelledOrUnavailable && !userCancelled && !consumed && !failed) {
                current(key, session)?.let { fulfilled = query(it, session, closing = false, publish = present).stage == PaymentStage.SUCCESS }
            }
            if (failed) notifyFailure(session)
            if (cancelledOrUnavailable || consumed) presentWaitingSuccess(session)
        }
        return fulfilled
    }
    /** Legacy CLOSED alone is ambiguous; require fresh Play-empty and backend-pending evidence. */
    suspend fun releaseClosedOfficial(key: String, hasStorePurchase: Boolean, querySucceeded: Boolean,expectedEpoch:String?=sessions.current?.epoch) = guarded { session ->
        if(expectedEpoch==null||session.epoch!=expectedEpoch)return@guarded
        val record = current(key, session) ?: return@guarded
        if (record.stage != PaymentStage.CLOSED || record.initialized?.channelType != "official" ||
            record.locallyReleased || !querySucceeded || hasStorePurchase || record.orderId == null) return@guarded
        val status = try { repository.status(record.orderId, session) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return@guarded }
        owner(session)
        if (status.orderId != record.orderId) return@guarded
        val present = mutable.value.record == null || mutable.value.record?.key == key
        if (status.status == "pending") save(record.copy(officialCheckoutReleased = true, error = null,
            officialResultUnconfirmed=false,officialPurchasePending=false,officialLaunchRequiresUserAction=false), session, false, present)
        else if (status.status == "paid") query(record, session, false, present,knownStatus=status)
    }

    suspend fun officialQuote(key: String, price: Double?, currency: String?) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        val validPrice = price?.takeIf { it.isFinite() && it >= 0 } ?: return@guarded
        val validCurrency = currency?.trim()?.uppercase(java.util.Locale.ROOT)
            ?.takeIf { it.matches(Regex("[A-Z]{3}")) } ?: return@guarded
        save(record.copy(quotePrice = validPrice, quoteCurrency = validCurrency, quoteSource = "google_play"), session, false)
    }
    suspend fun recharge(orderId: String?,confirmedStorePurchase:Boolean=false): Boolean {
        var handled = true
        guarded { session ->
            val matching = records.lastOrNull { it.userId == session.userId && it.orderId == orderId && orderId != null }
            if(confirmedStorePurchase){
                // This branch is called only by actual tracked PURCHASED recovery, never generic notices.
                // Missing/foreign/legacy identities cannot lend receipt evidence to another pending order.
                if(matching==null||matching.productType!="diamond"||matching.initialized?.channelType!="official"||matching.initialized.orderId!=orderId){
                    handled=false;return@guarded
                }
                if(matching.stage==PaymentStage.SUCCESS)return@guarded
                val present=mutable.value.record==null||mutable.value.record?.key==matching.key
                val awaiting=persistOfficialReceipt(matching,session,present)
                query(awaiting,session,false,present)
                return@guarded
            }
            if (matching != null) {
                handled = true
                if (matching.productType != "diamond") return@guarded
                if (matching.stage == PaymentStage.SUCCESS) return@guarded
                val present = mutable.value.record == null || mutable.value.record?.key == matching.key
                if (matching.initialized != null || matching.stage == PaymentStage.AWAITING_FULFILLMENT) query(matching, session, false, present)
            } else {
                val pending = records.filter { it.userId == session.userId && it.initialized != null }
                handled = records.any { it.userId == session.userId }
                pending.filter { it.unresolved && it.orderId != null }.forEach { query(it, session, false, mutable.value.record == null || mutable.value.record?.key == it.key) }
            }
        }
        return handled
    }
    suspend fun releaseUnconfirmedSelection(key: String, expectedEpoch: String): Boolean {
        var released = false
        guarded { session ->
            if (session.epoch != expectedEpoch) return@guarded
            val record = current(key, session) ?: return@guarded
            if (record.selectionReleased) {
                released = true
                return@guarded
            }
            if (mutable.value.record?.key != key || !allowsUnconfirmedPaymentReplacement(mutable.value)) return@guarded
            save(record.copy(selectionReleased = true), session, false, publish = false)
            mutable.value = PaymentViewState(session.epoch)
            released = true
        }
        return released
    }
    suspend fun pollReleasedOrders():Boolean {
        var fulfilled=false
        guarded { session ->
            val pending=records.filter{it.userId==session.userId&&it.selectionReleased&&(it.unresolved||it.needsContinuationReconciliation)&&it.orderId!=null}.take(1)
            for(record in pending){
                val next=query(record,session,false,publish=false)
                if(next.stage==PaymentStage.SUCCESS)fulfilled=true
            }
        }
        return fulfilled
    }
    private fun paymentValues(record: PaymentRecord, status: String, stage: String, reason: String? = null): Map<String, Any> =
        paymentProperties(status, record.initialized?.channelCode ?: "unknown", "SERVICE", record.source, record.productId,
            record.orderId, stage, reason) + paymentPriceProperties(record.quotePrice, record.quoteCurrency, record.quoteSource) +
            mapOf("af_content_id" to (record.initialized?.sdkParams?.productId?.takeIf { it.isNotBlank() } ?: record.productId))
    suspend fun shown(key: String) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.stage == PaymentStage.SUCCESS && record.successShownAt == null) {
            save(record.copy(successShownAt = clock.now()), session, publish = false)
        }
    }
    suspend fun acknowledge(key: String) = guarded { session ->
        val record = current(key, session) ?: return@guarded
        if (record.stage == PaymentStage.SUCCESS) {
            val wasCurrent = mutable.value.record?.key == key
            save(record.copy(successAcknowledged = true), session, publish = false)
            if (!wasCurrent) return@guarded
            val next = records.firstOrNull { it.userId == session.userId && !it.selectionReleased && it.productType != "membership" && it.stage == PaymentStage.SUCCESS && !it.successAcknowledged }
            next?.let {
                mutable.value = PaymentViewState(session.epoch, it.copy(source = "restored"))
            } ?: run { mutable.value = PaymentViewState(session.epoch) }
        }
    }
}


/** Null means the Play query was not proven successful; an explicit successful empty list is positive evidence. */
fun closedOfficialReleaseEvidence(purchases:List<yumo.achat.core.billing.BillingPurchase>?,sku:String):Boolean {
    if(purchases==null||sku.isBlank())return false
    return purchases.all { purchase ->
        purchase.productType==yumo.achat.core.billing.BillingProductType.IN_APP && purchase.productId.isNotBlank() &&
            purchase.purchaseState!=yumo.achat.core.billing.PurchaseState.UNSPECIFIED &&
            !(purchase.productId==sku&&purchase.purchaseState in setOf(
                yumo.achat.core.billing.PurchaseState.PENDING,yumo.achat.core.billing.PurchaseState.PURCHASED))
    }
}

/** A fresh successful Play INAPP query, with no token or payload logging. null is unknown. */
fun interface OfficialClosureProbe { suspend fun purchases():List<yumo.achat.core.billing.BillingPurchase>? }

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
object OfficialClosureProbeModule {
    @dagger.Provides @javax.inject.Singleton
    fun provideOfficialClosureProbe(manager:yumo.achat.core.billing.BillingManager):OfficialClosureProbe = OfficialClosureProbe {
        if(!manager.connect().isSuccess)null else {
            val result=manager.queryPurchases(yumo.achat.core.billing.BillingProductType.IN_APP,emitRecoveryEvents=false)
            result.data?.takeIf{result.isSuccess}
        }
    }
}
