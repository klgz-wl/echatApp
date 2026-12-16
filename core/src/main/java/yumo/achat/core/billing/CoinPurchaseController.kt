package yumo.achat.core.billing

import android.app.Activity
import yumo.achat.core.analytics.*
import yumo.achat.core.auth.Session
import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.wallet.CoinProduct
import yumo.achat.core.wallet.WalletRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import javax.inject.Inject
import javax.inject.Singleton

enum class CoinPurchaseStatus { IDLE, BUSY, PENDING, AWAITING_FULFILLMENT, COMPLETED, CANCELLED, FAILED }
fun blocksNewCoinPurchase(status: CoinPurchaseStatus): Boolean =
    status == CoinPurchaseStatus.BUSY || status == CoinPurchaseStatus.PENDING ||
        status == CoinPurchaseStatus.AWAITING_FULFILLMENT

data class CoinPurchaseState(val epoch: String? = null, val status: CoinPurchaseStatus = CoinPurchaseStatus.IDLE,
    val failureStage: ConsumablePurchaseStage? = null, val revision: Long = 0,
    val price: Double? = null, val currency: String? = null,
    val sdkLaunchAccepted:Boolean=false,val failureCode:Int?=null,val storePurchaseConfirmed:Boolean=false, val orderId: String? = null)

/** 参考 DiamondViewModel 的顺序移到进程级控制器，离开页面不丢失已开始的交易。 */
@Singleton
class CoinPurchaseController @Inject constructor(private val billing: BillingRepository,
    private val wallet: WalletRepository, private val sessions: SessionCoordinator,
    private val admission: BillingPurchaseAdmission, private val orchestrator: ConsumablePurchaseOrchestrator,
    private val config: BillingConfiguration, private val tracker: EventTracker = NoOpEventTracker) {
    private val mutable = MutableStateFlow(CoinPurchaseState())
    val state = mutable.asStateFlow()
    suspend fun buy(activity: Activity, orderId: String, sku: String, expectedEpoch: String,
        source: String = config.defaultTrigger, packageId: String = sku, businessSource: String? = null,
        obfuscatedAccountId: String? = null, obfuscatedProfileId: String? = null,
        onStoreQuote: suspend (Double?, String?) -> Unit = { _, _ -> },
        isPresentationValid: () -> Boolean = { true }) =
        execute(activity, sku, expectedEpoch, source, packageId, "SERVICE", obfuscatedAccountId, obfuscatedProfileId, onStoreQuote, isPresentationValid, businessSource) {
            PurchaseStepResult.Success(orderId)
        }

    /** 旧流程在连接、查询 Play 成功后才建单；新流程只能传入已初始化的订单。 */
    suspend fun buyLegacy(activity: Activity, product: CoinProduct, expectedEpoch: String, source: String = config.defaultTrigger,
        isPresentationValid: () -> Boolean = { true }, businessSource: String? = null,
        createOrder: suspend (Session) -> String) = execute(activity, product.playProductId.orEmpty(), expectedEpoch, source, product.id, "LEGACY", isPresentationValid = isPresentationValid, businessSource = businessSource) { session ->
        try { PurchaseStepResult.Success(createOrder(session)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { PurchaseStepResult.Failure() }
    }

    fun backendFulfilled(expectedEpoch: String?) {
        val current = mutable.value
        if (expectedEpoch != null && current.epoch == expectedEpoch && current.status in setOf(
                CoinPurchaseStatus.PENDING, CoinPurchaseStatus.AWAITING_FULFILLMENT,
            )) {
            mutable.value = current.copy(status = CoinPurchaseStatus.COMPLETED)
        }
    }

    fun releaseUnconfirmedOrder(expectedEpoch: String, orderId: String) {
        val current = mutable.value
        if (current.epoch == expectedEpoch && current.orderId == orderId &&
            current.status == CoinPurchaseStatus.AWAITING_FULFILLMENT && !current.storePurchaseConfirmed) {
            mutable.compareAndSet(current, current.copy(status = CoinPurchaseStatus.IDLE, orderId = null))
        }
    }

    private suspend fun execute(activity: Activity, sku: String, expectedEpoch: String, source: String, packageId: String, flow: String,
        obfuscatedAccountId: String? = null, obfuscatedProfileId: String? = null,
        onStoreQuote: suspend (Double?, String?) -> Unit = { _, _ -> },
        isPresentationValid: () -> Boolean = { true }, businessSource: String? = null,
        createOrder: suspend (Session) -> PurchaseStepResult<String>) {
        val session = sessions.current ?: return
        if (!isPresentationValid() || session.epoch != expectedEpoch) return
        val lease = admission.tryAcquire() ?: return
        val revision = mutable.value.revision + 1
        mutable.value = CoinPurchaseState(session.epoch, CoinPurchaseStatus.BUSY, revision = revision)
        var reportedOrder: String? = null
        var price: Double? = null
        var priceAmountMicros: Long? = null
        var currency: String? = null
        var productQueryResponseCode:Int?=null
        var sdkLaunchAccepted=false
        var activeStage=ConsumablePurchaseStage.BILLING_INITIALIZATION
        fun paymentValues(status: String, stage: String, reason: String? = null): Map<String, Any> =
            paymentProperties(status, "google_play", flow, source, packageId, reportedOrder,
                stage, reason, price, currency) + mapOf("af_content_id" to sku) +
                (spreadsheetBusinessSource(businessSource)?.let {mapOf("business_source" to it)} ?: emptyMap())
        try { kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
            try {
                val result = orchestrator.purchase(
                    createOrder = {
                        activeStage=ConsumablePurchaseStage.ORDER_CREATION
                        if (!isPresentationValid() || sessions.current?.epoch != session.epoch) PurchaseStepResult.Failure()
                        else createOrder(session).also { if (it is PurchaseStepResult.Success) reportedOrder = it.value }
                    },
                    initializeBilling = { activeStage=ConsumablePurchaseStage.BILLING_INITIALIZATION;billing.initialize().toPurchaseStep() },
                    queryStoreProduct = {
                        activeStage=ConsumablePurchaseStage.PRODUCT_QUERY
                        if (sku.isBlank()) PurchaseStepResult.Failure(code = BillingResponseCode.ITEM_UNAVAILABLE)
                        else {
                            val result = billing.queryProducts(listOf(sku))
                            productQueryResponseCode=result.responseCode
                            matchingConsumableProduct(result,sku)?.let {
                                priceAmountMicros = it.priceAmountMicros
                                price = it.priceAmountMicros.toDouble() / 1_000_000
                                currency = it.currencyCode
                                onStoreQuote(price, currency)
                                PurchaseStepResult.Success(it)
                            }
                                ?: PurchaseStepResult.Failure(code = missingConsumableProductCode(result))
                        }
                    },
                    launchPurchase = { orderId ->
                        activeStage=ConsumablePurchaseStage.PURCHASE
                        if (!isPresentationValid() || sessions.current?.epoch != session.epoch || activity.isFinishing || activity.isDestroyed) PurchaseStepResult.Failure(code=BillingResponseCode.CANCELLED)
                        else {
                            val values = paymentProperties("initiated", "google_play", flow, source, packageId,
                                orderId, "sdk_launch", amount = price, currency = currency) + mapOf("af_content_id" to sku)
                            tracker.spreadsheetPaymentStart(false, values, session.userId, orderId)
                            val result = billing.purchase(
                                activity,
                                sku,
                                session.userId,
                                orderId,
                                obfuscatedAccountId ?: session.userId,
                                obfuscatedProfileId ?: orderId,
                                priceAmountMicros,
                                currency,
                                onLaunchAccepted={
                                    sdkLaunchAccepted=true
                                    if(mutable.value.epoch==session.epoch&&mutable.value.revision==revision)
                                        mutable.value=mutable.value.copy(sdkLaunchAccepted=true)
                                },
                            )
                            when (result.data?.purchaseState) {
                                PurchaseState.PURCHASED -> PurchaseStepResult.Success(result.data.purchaseToken)
                                PurchaseState.PENDING -> PurchaseStepResult.Pending(result.data.purchaseToken)
                                else -> PurchaseStepResult.Failure(code = result.responseCode)
                            }
                        }
                    },
                    consumePurchase = { activeStage=ConsumablePurchaseStage.CONSUMPTION;billing.consume(it, session).toPurchaseStep() },
                    clientConsumesPurchase = !config.backendOwnedFulfillment,
                )
                val status = resolvedCoinPurchaseStatus(result, config.backendOwnedFulfillment)
                mutable.value = CoinPurchaseState(session.epoch, status,
                    (result as? ConsumablePurchaseResult.Failure)?.stage, revision, price, currency,sdkLaunchAccepted,
                    (result as? ConsumablePurchaseResult.Failure)?.let { failure ->
                        if(failure.stage==ConsumablePurchaseStage.PRODUCT_QUERY)productQueryResponseCode?:failure.code else failure.code
                    },storePurchaseConfirmed=resolvedStorePurchaseConfirmed(result), orderId=reportedOrder)
                val analyticsResult = when(result) {
                    is ConsumablePurchaseResult.Success -> "pending" // Consumption alone does not prove wallet credit.
                    is ConsumablePurchaseResult.Pending -> "pending"
                    is ConsumablePurchaseResult.Failure -> if(result.code==BillingResponseCode.CANCELLED)"cancel"else if(sdkLaunchAccepted)"pending"else"fail"
                    ConsumablePurchaseResult.InProgress -> null
                }
                val failureReason = if (analyticsResult == "fail") mutable.value.failureCode?.let { "billing_$it" }
                    ?: mutable.value.failureStage?.let { "billing_${it.name.lowercase()}" } ?: "payment_failed" else null
                reportedOrder?.let { id -> analyticsResult?.let { tracker.spreadsheetPaymentResult(false,it,paymentValues(it,"play_result",failureReason),session.userId,id) } }
            } catch (cancelled: CancellationException) {
                if (mutable.value.epoch == session.epoch && mutable.value.status != CoinPurchaseStatus.COMPLETED) {
                    mutable.value = CoinPurchaseState(session.epoch, if(sdkLaunchAccepted)CoinPurchaseStatus.AWAITING_FULFILLMENT else CoinPurchaseStatus.FAILED, failureStage=activeStage,revision=revision,sdkLaunchAccepted=sdkLaunchAccepted,orderId=reportedOrder)
                }
                throw cancelled
            }
            catch (_: Exception) { mutable.value = CoinPurchaseState(session.epoch, CoinPurchaseStatus.FAILED, failureStage=activeStage,revision=revision,sdkLaunchAccepted=sdkLaunchAccepted,orderId=reportedOrder) }
            finally { lease.close() }
        } }catch(cancelled:CancellationException){
            if(mutable.value.epoch==session.epoch&&mutable.value.revision==revision&&mutable.value.status==CoinPurchaseStatus.BUSY)
                mutable.value=mutable.value.copy(status=if(sdkLaunchAccepted)CoinPurchaseStatus.AWAITING_FULFILLMENT else CoinPurchaseStatus.FAILED,
                    failureStage=activeStage,sdkLaunchAccepted=sdkLaunchAccepted,orderId=reportedOrder)
            throw cancelled
        }finally{lease.close()}
    }
}

internal fun resolvedCoinPurchaseStatus(
    result: ConsumablePurchaseResult<*>,
    backendOwnedFulfillment: Boolean,
): CoinPurchaseStatus = when (result) {
    is ConsumablePurchaseResult.Success -> if (backendOwnedFulfillment) CoinPurchaseStatus.AWAITING_FULFILLMENT else CoinPurchaseStatus.COMPLETED
    is ConsumablePurchaseResult.Pending -> CoinPurchaseStatus.PENDING
    is ConsumablePurchaseResult.Failure -> if (result.code == BillingResponseCode.CANCELLED) CoinPurchaseStatus.CANCELLED else CoinPurchaseStatus.FAILED
    ConsumablePurchaseResult.InProgress -> CoinPurchaseStatus.BUSY
}


internal fun matchingConsumableProduct(result:BillingResult<List<BillingProduct>>,sku:String):BillingProduct? =
    result.data?.takeIf{result.isSuccess}?.firstOrNull{it.id==sku&&it.productType==BillingProductType.IN_APP&&
        it.priceAmountMicros>=0&&it.currencyCode.matches(Regex("[A-Z]{3}"))&&it.price.isNotBlank()}
internal fun missingConsumableProductCode(result:BillingResult<List<BillingProduct>>):Int =
    if(result.isSuccess)BillingResponseCode.ITEM_UNAVAILABLE else result.responseCode

/** Only PURCHASED resolved by the orchestrator proves a store purchase; launch/cancellation do not. */
internal fun resolvedStorePurchaseConfirmed(result:ConsumablePurchaseResult<*>):Boolean = result is ConsumablePurchaseResult.Success
