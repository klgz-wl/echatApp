package yumo.achat.core.payment

import android.app.Activity
import yumo.achat.core.analytics.*
import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.billing.CoinPurchaseController
import yumo.achat.core.billing.CoinPurchaseState
import yumo.achat.core.billing.CoinPurchaseStatus
import yumo.achat.core.wallet.CoinProduct
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.merge
import javax.inject.Inject
import javax.inject.Singleton

enum class RechargeNotificationRoute { LegacyFirst, Handled, Unknown }

/** Real store evidence wins; only an exact unconfirmed original order may release a stale UI lock. */
fun blocksTopUpPurchase(purchase: CoinPurchaseState, payment: PaymentViewState, userId: String?): Boolean {
    if (purchase.status in setOf(CoinPurchaseStatus.BUSY, CoinPurchaseStatus.PENDING) ||
        (purchase.status == CoinPurchaseStatus.AWAITING_FULFILLMENT && purchase.storePurchaseConfirmed)) return true
    if (payment.record?.locallyReleased == true && purchase.epoch == payment.epoch && payment.record.userId == userId) return false
    if (allowsUnconfirmedPaymentReplacement(payment) && purchase.epoch==payment.epoch && payment.record?.userId==userId &&
        !purchase.storePurchaseConfirmed && purchase.orderId != null && purchase.orderId == payment.record?.orderId &&
        purchase.status!=CoinPurchaseStatus.PENDING) return false
    if (purchase.status == CoinPurchaseStatus.AWAITING_FULFILLMENT) {
        val record = payment.record
        val backendFailed = purchase.epoch != null && purchase.epoch == payment.epoch &&
            record?.userId == userId && record?.initialized?.channelType == "official" &&
            record.stage == PaymentStage.FAILED && record.error == "payment_failed"
        return !backendFailed
    }
    if (purchase.status != CoinPurchaseStatus.PENDING) return false
    val record = payment.record
    return purchase.epoch == null || purchase.epoch != payment.epoch || record?.userId != userId ||
        record?.initialized?.channelType != "official" || record.error.isNullOrBlank()
}

/** 页面统一入口；配置只影响新购买，恢复与到账按持久化订单归属分派。 */
@Singleton
class PurchaseRouter @Inject constructor(private val dispatcher: PurchaseFlowDispatcher,
    private val service: ServicePaymentFlow, private val legacy: LegacyPaymentFlow,
    private val legacyOrders: LegacyOrderRegistry, private val payments: PaymentCoordinator,
    private val purchases: CoinPurchaseController, private val sessions: SessionCoordinator, private val events: EventTracker) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val failures = merge(payments.engine.failureEvents, legacy.failureEvents)
    val busy = dispatcher.busy
    suspend fun withPurchaseAdmission(action:suspend ()->Unit) = dispatcher.resumeOwnedOrder(action)
    suspend fun retryPaymentAwait(key:String,readOnly:Boolean=false) {
        val epoch=sessions.current?.epoch?:return
        dispatcher.resumeOwnedOrder {
            if(sessions.current?.epoch!=epoch)return@resumeOwnedOrder
            if(readOnly)payments.checkAwait(key)else payments.retryAwait(key)
        }
    }

    fun buy(activity: Activity, product: CoinProduct, source: String, preference: String? = null, quote: PaymentOptions? = null, isPresentationValid: () -> Boolean = { true }) {
        if (!isPresentationValid()) return
        val session = sessions.current ?: return
        val payment=payments.state.value.takeIf { it.epoch==session.epoch && (it.record==null||it.record.userId==session.userId) }
            ?: PaymentViewState(epoch=session.epoch)
        val purchase=purchases.state.value.takeIf{it.epoch==session.epoch}?:CoinPurchaseState(epoch=session.epoch)
        if (busy.value || payment.busy || payment.checkoutVisible ||
            (payment.record?.let { it.stage==PaymentStage.OFFICIAL_READY && !it.officialLaunchRequiresUserAction }==true && isPresentationValid()) ||
            blocksTopUpPurchase(purchase,payment,session.userId)) return
        val values = buildMap {
            put("package_id", product.id); put("entry_source", source)
            put("af_success", "false")
            putAll(paymentPriceProperties(product.displayPrice, product.currency, "catalog_quote"))
            product.playProductId?.takeIf { it.isNotBlank() }?.let { put("af_content_id", it) }
            product.coins?.let { put("diamond_amount", it) }; put("bonus_amount", product.displayBonus)
        }
        val epoch = session.epoch
        suspend fun executeCurrent(action:suspend ()->Unit) {
            if(!isPresentationValid()||sessions.current?.epoch!=epoch||activity.isFinishing||activity.isDestroyed)return
            events.track("click_package", values + paymentRechargeProperties(values, session.userId), session.userId)
            action()
        }
        dispatcher.dispatch(scope,
            service={executeCurrent { service.buy(product,source,preference,quote,isPresentationValid) }},
            legacy={executeCurrent { legacy.buy(activity,product,source,isPresentationValid) }})
    }

    suspend fun manualOfficialPaymentAwait(key: String, epoch: String, isPresentationValid: () -> Boolean) {
        dispatcher.resumeOwnedOrder {
            val session=sessions.current?.takeIf { it.epoch==epoch } ?: return@resumeOwnedOrder
            val purchase=purchases.state.value.takeIf { it.epoch==epoch } ?: CoinPurchaseState(epoch=epoch)
            if (!isPresentationValid() || blocksTopUpPurchase(purchase,payments.state.value,session.userId)) return@resumeOwnedOrder
            payments.engine.manualOfficialContinuation(key,epoch,isPresentationValid)
        }
    }
    /** A fresh explicit click may continue the original READY order; no new order is created. */
    suspend fun resumeOfficialPaymentAwait(activity:Activity,key:String,epoch:String,isPresentationValid:()->Boolean) {
        dispatcher.resumeOwnedOrder {
            if(sessions.current?.epoch!=epoch||!isPresentationValid())return@resumeOwnedOrder
            val saved=payments.state.value
            val record=saved.record?:return@resumeOwnedOrder
            if(saved.epoch!=epoch||record.userId!=sessions.current?.userId||record.key!=key||record.stage!=PaymentStage.OFFICIAL_READY)return@resumeOwnedOrder
            payments.engine.retry(key)
            if(sessions.current?.epoch==epoch&&isPresentationValid())service.launchOfficial(activity,key,epoch,isPresentationValid)
        }
    }

    suspend fun launchOfficial(activity: Activity, key: String, epoch: String, isPresentationValid: () -> Boolean = { true }) =
        dispatcher.resumeOwnedOrder { service.launchOfficial(activity, key, epoch, isPresentationValid) }

    /** Play 恢复事件只让新流程查单，不能提前消费旧流程的真实到账通知。 */
    suspend fun recoveredPurchase(orderId: String?) {
        payments.engine.recharge(orderId,confirmedStorePurchase=true)
    }

    /** 明确区分首次旧流程到账、已由 Core 接管及未知通知，避免未知订单触发成功 UI。 */
    suspend fun rechargeNotification(orderId: String?): RechargeNotificationRoute {
        val session = sessions.current ?: return RechargeNotificationRoute.Unknown
        return try {
            when (legacyOrders.recharge(orderId, session.userId)) {
                LegacyRechargeMatch.FIRST -> if (sessions.current?.epoch == session.epoch) {
                    RechargeNotificationRoute.LegacyFirst
                } else {
                    RechargeNotificationRoute.Handled
                }
                LegacyRechargeMatch.DUPLICATE -> RechargeNotificationRoute.Handled
                LegacyRechargeMatch.UNKNOWN -> if (payments.engine.recharge(orderId)) {
                    RechargeNotificationRoute.Handled
                } else {
                    RechargeNotificationRoute.Unknown
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            // 无法确认归属时只刷新钱包，不把新流程通知误判为旧流程到账。
            payments.refreshWallet(session)
            RechargeNotificationRoute.Unknown
        }
    }

    suspend fun reconcileLegacyWalletTransactions(orderIds: Set<String>): String? {
        val session = sessions.current ?: return null
        return try {
            legacyOrders.rechargeFirstMatching(orderIds, session.userId)
                ?.takeIf { sessions.current?.epoch == session.epoch }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun hasPendingLegacyOrder(): Boolean {
        val session = sessions.current ?: return false
        return try {
            legacyOrders.hasPending(session.userId) && sessions.current?.epoch == session.epoch
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
