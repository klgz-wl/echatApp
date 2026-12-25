package yumo.achat.core.payment

import android.app.Activity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.billing.CoinPurchaseController
import yumo.achat.core.billing.CoinPurchaseStatus
import yumo.achat.core.billing.ConsumablePurchaseStage
import yumo.achat.core.billing.BillingConfiguration
import yumo.achat.core.wallet.CoinProduct
import javax.inject.Inject
import javax.inject.Singleton

/** 新流程：业务建单 → 初始化选择渠道；只有官方渠道可以调用 Play。 */
@Singleton
class ServicePaymentFlow @Inject constructor(private val engine: PaymentEngine,
    private val purchases: CoinPurchaseController, private val sessions: SessionCoordinator,
    private val billingConfiguration: BillingConfiguration) {
    suspend fun buy(product: CoinProduct, source: String, preference: String? = null, quote: PaymentOptions? = null, isPresentationValid: () -> Boolean = { true }) =
        engine.buy(product.id, source, product, preference=preference, quote=quote, isPresentationValid=isPresentationValid)

    /** 即使配置切为旧流程，已初始化的新订单仍使用原订单及服务器返回的 SKU。 */
    suspend fun launchOfficial(activity: Activity, key: String, epoch: String, isPresentationValid: () -> Boolean = { true }) {
        if (!isPresentationValid() || sessions.current?.epoch != epoch || activity.isFinishing || activity.isDestroyed) return
        val order = engine.claimOfficial(key) ?: return
        val revisionBefore = purchases.state.value.revision
        val launchValid = { isPresentationValid() && engine.officialLaunchEvidenceAllows(key) }
        try { purchases.buy(
            activity = activity,
            orderId = order.orderId!!,
            sku = order.initialized!!.sdkParams!!.productId!!,
            expectedEpoch = epoch,
            source = order.source,
            packageId = order.productId,
            obfuscatedAccountId = order.obfuscatedAccountId,
            obfuscatedProfileId = order.obfuscatedProfileId,
            isPresentationValid = launchValid,
            onStoreQuote = { price, currency -> engine.officialQuote(key, price, currency) },
        ) }catch(cancelled:CancellationException){
            val cancelledResult=purchases.state.value
            withContext(NonCancellable){
                if(sessions.current?.epoch==epoch){
                    if(isProvenOfficialPreparationFailure(cancelledResult,revisionBefore))
                        engine.officialPreparationNotLaunched(key,cancelledResult.failureStage?.name?:"NO_ATTEMPT",cancelledResult.failureCode)
                    else engine.officialResultUnconfirmed(key)
                }
            }
            throw cancelled
        }
        val result = purchases.state.value
        if(result.revision==revisionBefore){
            engine.officialPreparationNotLaunched(key,"NO_ATTEMPT",null)
            return
        }
        if(result.epoch!=epoch)return
        if(isProvenOfficialPreparationFailure(result,revisionBefore)){
            engine.officialPreparationNotLaunched(key,result.failureStage?.name?:"NO_ATTEMPT",result.failureCode)
            return
        }
        engine.officialPreparationDiagnostic(key,result.failureStage?.name?:if(result.sdkLaunchAccepted)"SDK_ACCEPTED" else "NO_ATTEMPT",result.failureCode,result.sdkLaunchAccepted)
        if(!result.sdkLaunchAccepted || result.status==CoinPurchaseStatus.FAILED){
            engine.officialResultUnconfirmed(key)
            return
        }
        val fulfilled=engine.officialResult(key,
            cancelledOrUnavailable=result.status==CoinPurchaseStatus.CANCELLED,
            consumed=result.status==CoinPurchaseStatus.COMPLETED&&!billingConfiguration.backendOwnedFulfillment,
            userCancelled=result.status==CoinPurchaseStatus.CANCELLED,
            pendingStorePurchase=result.status==CoinPurchaseStatus.PENDING,sdkLaunchAccepted=true,
            purchased=result.storePurchaseConfirmed&&billingConfiguration.backendOwnedFulfillment)
        val currentPurchase=purchases.state.value
        if (fulfilled && sessions.current?.epoch == epoch && currentPurchase.epoch==epoch && currentPurchase.revision==result.revision)
            purchases.backendFulfilled(epoch)
    }
}


internal fun isProvenOfficialPreparationFailure(result:yumo.achat.core.billing.CoinPurchaseState,revisionBefore:Long):Boolean {
    if(result.revision==revisionBefore)return true
    if(result.sdkLaunchAccepted)return false
    if(result.status==CoinPurchaseStatus.BUSY&&result.failureStage==null)return true
    return result.failureStage in setOf(ConsumablePurchaseStage.BILLING_INITIALIZATION,
        ConsumablePurchaseStage.PRODUCT_QUERY,ConsumablePurchaseStage.ORDER_CREATION) ||
        (result.failureStage==ConsumablePurchaseStage.PURCHASE && result.failureCode!=null && result.failureCode!=yumo.achat.core.billing.BillingResponseCode.OK)
}
