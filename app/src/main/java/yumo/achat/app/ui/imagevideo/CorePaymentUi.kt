package yumo.achat.app.ui.imagevideo

import yumo.achat.app.BuildConfig
import yumo.achat.app.R
import yumo.achat.core.billing.BillingConfiguration
import yumo.achat.core.payment.PaymentConfiguration
import yumo.achat.core.payment.PaymentStage
import yumo.achat.core.payment.PaymentViewState
import yumo.achat.core.wallet.RechargeStreamConfiguration

internal data class CorePaymentConfiguration(
    val payment: PaymentConfiguration,
    val billing: BillingConfiguration,
)

internal fun corePaymentConfiguration() = CorePaymentConfiguration(
    payment = PaymentConfiguration(
        baseUrl = BuildConfig.PAYMENT_BASE_URL,
        storageName = BuildConfig.PAYMENT_STORAGE_NAME,
        intervalSeconds = BuildConfig.PAYMENT_POLL_INTERVAL_SECONDS,
        maxSeconds = BuildConfig.PAYMENT_POLL_MAX_SECONDS,
        successDisplayMs = BuildConfig.PAYMENT_SUCCESS_DISPLAY_MS.toLong(),
        eventLimit = BuildConfig.PAYMENT_EVENT_LIMIT,
        eventAttempts = BuildConfig.PAYMENT_EVENT_ATTEMPTS,
        eventRetryMs = BuildConfig.PAYMENT_EVENT_RETRY_MS.toLong(),
    ),
    billing = BillingConfiguration(
        storageName = BuildConfig.BILLING_STORAGE_NAME,
        defaultTrigger = BuildConfig.PURCHASE_TRIGGER,
        backendOwnedFulfillment = true,
    ),
)

internal fun coreRechargeStreamConfiguration() = RechargeStreamConfiguration(
    initialRetry = BuildConfig.RECHARGE_RETRY_INITIAL_MS.toLong(),
    maxRetry = BuildConfig.RECHARGE_RETRY_MAX_MS.toLong(),
    firstMessageTimeout = BuildConfig.RECHARGE_FIRST_MESSAGE_TIMEOUT_MS.toLong(),
    idleTimeout = BuildConfig.RECHARGE_IDLE_TIMEOUT_MS.toLong(),
    checkInterval = BuildConfig.RECHARGE_CHECK_INTERVAL_MS.toLong(),
    dedupeWindow = BuildConfig.RECHARGE_DEDUPE_WINDOW_MS.toLong(),
)

internal data class CorePaymentPresentation(
    val locksProductSelection: Boolean,
    val canStartPurchase: Boolean,
    val canRetry: Boolean,
)

internal fun allowsUnconfirmedTopUpSelection(state: PaymentViewState): Boolean =
    yumo.achat.core.payment.allowsUnconfirmedPaymentReplacement(state)

/** Only a terminal failed diamond order can be replaced without original-order retry. */
internal fun canStartFreshAfterFailedPayment(state: PaymentViewState): Boolean =
    !state.busy && !state.storageFailed && !state.checkoutVisible &&
        state.record?.let { it.productType == "diamond" && it.stage == PaymentStage.FAILED &&
            !it.officialPurchasePending } == true

/** A failed official preparation never opened Play; retrying the same pack must re-route. */
internal fun shouldStartFreshOfficialPreparation(state: PaymentViewState, selectedProductId: String?): Boolean {
    val record = state.record ?: return false
    return selectedProductId == record.productId &&
        record.initialized?.channelType == "official" &&
        record.stage == PaymentStage.OFFICIAL_READY &&
        record.officialLaunchRequiresUserAction &&
        !record.officialSdkLaunchAccepted &&
        !record.officialPurchasePending &&
        record.openedAt == null &&
        record.error == "official_preparation_failed" &&
        allowsUnconfirmedTopUpSelection(state)
}

/** Hide detached/changed-amount identity without deleting original-order evidence. */
internal fun visibleTopUpPaymentState(state:PaymentViewState,selectedProductId:String?):PaymentViewState =
    if(state.record?.selectionReleased==true || (selectedProductId!=null && state.record?.productId!=selectedProductId &&
            (allowsUnconfirmedTopUpSelection(state) || canStartFreshAfterFailedPayment(state))))
        state.copy(record=null,checkoutVisible=false) else state

internal fun locksTopUpProductSelection(state: PaymentViewState,
    purchase: yumo.achat.core.billing.CoinPurchaseState, userId: String?): Boolean =
    yumo.achat.core.payment.blocksTopUpPurchase(purchase, state, userId) ||
        (!allowsUnconfirmedTopUpSelection(state) && corePaymentPresentation(state).locksProductSelection)

internal fun corePaymentPresentation(state: PaymentViewState): CorePaymentPresentation {
    val record = state.record?.takeUnless { it.productType == "membership" }
    val stage = record?.stage
    val hasVisibleError = record?.error != null
    val active = record != null && (record.unresolved || stage in setOf(
        PaymentStage.CREATING,
        PaymentStage.INITIALIZING,
        PaymentStage.OFFICIAL_READY,
        PaymentStage.OFFICIAL_LAUNCHED,
        PaymentStage.CHECKOUT,
        PaymentStage.VERIFYING,
        PaymentStage.AWAITING_FULFILLMENT,
        PaymentStage.UNCERTAIN,
        PaymentStage.OFFICIAL_CONSUMED,
    )) && stage !in setOf(PaymentStage.SUCCESS, PaymentStage.FAILED, PaymentStage.ACCESS_DENIED)
    return CorePaymentPresentation(
        locksProductSelection = active && !allowsUnconfirmedTopUpSelection(state),
        canStartPurchase = !state.busy && !state.storageFailed && (allowsUnconfirmedTopUpSelection(state) || (!active && (record == null || record.locallyReleased || stage in setOf(
            PaymentStage.FAILED,
            PaymentStage.ACCESS_DENIED,
            PaymentStage.SUCCESS,
        )))),
        canRetry = active && !state.busy && !state.storageFailed && (record?.recoveryRequired == true || record?.officialLaunchRequiresUserAction == true || hasVisibleError ||
            (stage == PaymentStage.CHECKOUT && !state.checkoutVisible) || stage in setOf(
            PaymentStage.INITIALIZING,
            PaymentStage.UNCERTAIN,
            PaymentStage.CLOSED,
            PaymentStage.TIMED_OUT,
        )),
    )
}

internal fun requestsThirdPartyLaunch(previous: PaymentViewState, next: PaymentViewState): Boolean =
    next.checkoutVisible && next.record?.thirdParty == true &&
        (!previous.checkoutVisible || previous.record?.key != next.record?.key || previous.epoch != next.epoch)

internal class ThirdPartyLaunchGate {
    private var claimed: Triple<String, String, Long>? = null

    @Synchronized fun claim(epoch: String, key: String, serial: Long): Boolean {
        val previous = claimed
        if (serial <= 0 || (previous != null && serial <= previous.third)) return false
        claimed = Triple(epoch, key, serial)
        return true
    }
}

/** Owned by the ViewModel controller, so replacing the Activity observer retains departure. */
internal class BrowserReturnController {
    private var pending: Pair<String, String>? = null
    private var leftForBrowser = false

    fun launched(epoch: String, key: String) {
        pending = epoch to key
        leftForBrowser = false
    }

    fun paused() { if (pending != null) leftForBrowser = true }

    fun resumed(epoch: String?): String? {
        val launch = pending ?: return null
        if (launch.first != epoch) { clear(); return null }
        if (!leftForBrowser) return null
        clear()
        return launch.second
    }

    fun clear() { pending = null; leftForBrowser = false }
}

internal fun paymentIssueMessageRes(reason: String?): Int = when (reason) {
    "payment_review_required" -> R.string.top_up_payment_review_required
    "recovery_lookup_failed" -> R.string.top_up_recovery_lookup_failed
    "linked_original_paid" -> R.string.payment_linked_original_paid
    "invalid_order_request" -> R.string.payment_order_request_rejected
    "quote_refresh_required" -> R.string.payment_quote_refresh_required
    "checkout_load_error" -> R.string.top_up_checkout_page_error
    "network_error" -> R.string.top_up_payment_network_error
    "card_declined" -> R.string.top_up_card_declined
    "card_expired" -> R.string.top_up_card_expired
    "card_invalid" -> R.string.top_up_card_invalid
    "insufficient_funds" -> R.string.top_up_card_insufficient_funds
    "payment_expired", "expired_link", "timeout" -> R.string.top_up_payment_timeout
    "payment_unconfirmed" -> R.string.top_up_previous_payment_unconfirmed
    "order_unknown", "verification_failed", "initialize_failed" -> R.string.top_up_payment_unconfirmed
    else -> R.string.top_up_payment_failed
}

internal fun paymentRetryActionRes(reason: String?, action: String?): Int =
    if (reason == "payment_unconfirmed") R.string.top_up_check_payment_status
    else if (action == "change_card" && reason in setOf("card_declined", "card_expired", "card_invalid", "insufficient_funds")) {
        R.string.top_up_use_another_card
    } else R.string.top_up_try_again

/** UI may discard stale account snapshots; process-global admission remains busy across accounts. */
internal fun ownedTopUpPaymentState(state: PaymentViewState, session: yumo.achat.core.auth.Session?): PaymentViewState {
    val record = state.record
    return if (session != null && state.epoch == session.epoch &&
        (record == null || record.userId == session.userId)) state
    else PaymentViewState(epoch = session?.epoch)
}

internal fun topUpOperationBusy(globalBusy: Boolean, localAdmission: Boolean, payment: PaymentViewState,
    purchase: yumo.achat.core.billing.CoinPurchaseState, session: yumo.achat.core.auth.Session?,
    officialPresentationValid: Boolean): Boolean {
    val owned = ownedTopUpPaymentState(payment, session)
    val record = owned.record
    val playBusy = session != null && purchase.epoch == session.epoch &&
        purchase.status == yumo.achat.core.billing.CoinPurchaseStatus.BUSY
    return globalBusy || localAdmission || playBusy || owned.busy || owned.checkoutVisible ||
        (officialPresentationValid && record?.stage == PaymentStage.OFFICIAL_READY && !record.officialLaunchRequiresUserAction)
}

internal fun topUpRetryIsReadOnly(record: yumo.achat.core.payment.PaymentRecord,
    purchase: yumo.achat.core.billing.CoinPurchaseState, epoch: String,
    presentationAllowed: Boolean): Boolean {
    // A released order no longer blocks a new explicit purchase, even if legacy unknown flags remain.
    if (record.locallyReleased) return false
    // No order ID means there is no server order to poll; an explicit retry must recover the original request.
    if (record.orderId.isNullOrBlank()) return false
    val knownOfficialQuery = record.initialized?.channelType == "official" && record.stage in setOf(
        PaymentStage.OFFICIAL_LAUNCHED, PaymentStage.AWAITING_FULFILLMENT, PaymentStage.UNCERTAIN)
    return knownOfficialQuery || !presentationAllowed || record.officialResultUnconfirmed ||
        (purchase.epoch == epoch && purchase.status in setOf(
            yumo.achat.core.billing.CoinPurchaseStatus.PENDING,
            yumo.achat.core.billing.CoinPurchaseStatus.AWAITING_FULFILLMENT))
}

/** Only a fresh visible entry and the displayed original product can resume a restored Play order. */
internal fun canExplicitlyResumeOfficial(payment: PaymentViewState, session: yumo.achat.core.auth.Session?,
    selectedProductId: String?, presentationAllowed: Boolean): Boolean {
    val owned=ownedTopUpPaymentState(payment,session)
    val record=owned.record ?: return false
    return presentationAllowed && record.stage==PaymentStage.OFFICIAL_READY &&
        record.initialized?.channelType=="official" && record.productId==selectedProductId
}

internal data class PlayPreparationPresentation(val messageRes: Int, val args: List<Any> = emptyList())

/** Only typed preparation stage names and numeric SDK codes may reach user-visible diagnostics. */
internal fun playPreparationPresentation(stage: String?, code: Int?, sdkLaunchAccepted: Boolean): PlayPreparationPresentation? {
    if(sdkLaunchAccepted)return null
    val resources = when (stage) {
        "BILLING_INITIALIZATION" -> R.string.top_up_play_connection_failed to R.string.top_up_play_connection_failed_code
        "PRODUCT_QUERY" -> R.string.top_up_play_product_failed to R.string.top_up_play_product_failed_code
        "PURCHASE" -> if (!sdkLaunchAccepted) R.string.top_up_play_launch_failed to R.string.top_up_play_launch_failed_code else return null
        "NO_ATTEMPT" -> return PlayPreparationPresentation(R.string.top_up_play_prepare_incomplete)
        else -> return null
    }
    return if (code == null) PlayPreparationPresentation(resources.first)
        else PlayPreparationPresentation(resources.second,listOf(code))
}

/** Classify typed payment failures before the shared formatter normalizes their suffix. */
internal fun topUpFailureDiagnosticCode(messageRes: Int?): String = when (messageRes) {
    R.string.top_up_prepare_error, R.string.top_up_payment_failed,
    R.string.top_up_card_declined, R.string.top_up_card_expired,
    R.string.top_up_card_invalid, R.string.top_up_card_insufficient_funds,
    R.string.top_up_payment_channel_unavailable, R.string.top_up_google_play_unavailable -> "E-601"
    R.string.top_up_checkout_page_error -> "E-303"
    else -> "E-602"
}
