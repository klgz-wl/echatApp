package yumo.achat.app.ui.imagevideo

import android.app.Activity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import yumo.achat.core.auth.SessionCoordinator
import yumo.achat.core.billing.BillingRepository
import yumo.achat.core.billing.CoinPurchaseController
import yumo.achat.core.billing.CoinPurchaseState
import yumo.achat.core.billing.CoinPurchaseStatus
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.StoreProduct
import yumo.achat.core.backend.StoreUserInfo
import yumo.achat.core.network.AuthResponse
import yumo.achat.core.payment.PaymentCoordinator
import yumo.achat.core.payment.PaymentClientEventDetails
import yumo.achat.core.payment.PaymentRecord
import yumo.achat.core.payment.PaymentStage
import yumo.achat.core.payment.PaymentViewState
import yumo.achat.core.payment.PurchaseRouter
import yumo.achat.core.payment.blocksTopUpPurchase
import yumo.achat.core.payment.RechargeNotificationRoute
import yumo.achat.core.wallet.CoinProduct
import yumo.achat.core.wallet.RechargeNotifications
import yumo.achat.app.R

internal sealed interface TopUpCheckoutState {
    data object Idle : TopUpCheckoutState
    data object Launching : TopUpCheckoutState
    data object Closing : TopUpCheckoutState
    data class AwaitingPayment(val pendingStorePurchase: Boolean) : TopUpCheckoutState
    data class Succeeded(val orderId: String) : TopUpCheckoutState
    data class Failed(
        val message: String,
        val retryPreparedRoute: Boolean = false,
        val recoverable: Boolean = false,
        val messageRes: Int? = null,
        val actionRes: Int? = null,
        val recoverySummary: String? = null,
        val messageArgs: List<Any> = emptyList(),
    ) : TopUpCheckoutState
    data object Cancelled : TopUpCheckoutState
    data object UserCancelled : TopUpCheckoutState
    data object TimedOut : TopUpCheckoutState
}

internal fun fulfilledBillingPurchaseEpoch(
    payment: PaymentViewState,
    purchase: CoinPurchaseState,
): String? = payment.epoch?.takeIf { epoch ->
    payment.record?.stage == PaymentStage.SUCCESS &&
        purchase.epoch == epoch && purchase.status in setOf(
            CoinPurchaseStatus.PENDING, CoinPurchaseStatus.AWAITING_FULFILLMENT,
        )
}

@HiltViewModel
internal class TopUpPaymentViewModel @Inject constructor(
    private val payments: PaymentCoordinator,
    private val router: PurchaseRouter,
    private val sessions: SessionCoordinator,
    private val billing: BillingRepository,
    private val purchases: CoinPurchaseController,
    private val rechargeNotifications: RechargeNotifications,
) : ViewModel() {
    val controller = CoreTopUpPaymentController(payments, router, sessions, billing, purchases, viewModelScope)

    init {
        viewModelScope.launch {
            rechargeNotifications.events.collect { notice ->
                val isCurrentSession = rechargeNotifications.isCurrent(notice)
                val route = if (isCurrentSession) {
                    router.rechargeNotification(notice.orderId)
                } else {
                    RechargeNotificationRoute.Unknown
                }
                controller.applyRechargeNotice(
                    action = rechargeNoticeAction(
                        isCurrentSession = isCurrentSession && rechargeNotifications.isCurrent(notice),
                        route = route,
                    ),
                    orderId = notice.orderId,
                )
            }
        }
    }

    fun syncSession(session: AuthSession) = controller.syncSession(session)

    fun launchOfficial(activity: Activity, route: TopUpPurchaseState.OfficialReady) {
        if (route.record.officialLaunchRequiresUserAction) return
        val epoch = payments.state.value.epoch ?: return
        val valid = controller.presentationValidator(route.record.key)
        if (!valid()) return
        viewModelScope.launch { router.launchOfficial(activity, route.record.key, epoch, valid) }
    }

    suspend fun reconcileLegacyWalletTransactions(orderIds: Set<String>): Boolean {
        val orderId = router.reconcileLegacyWalletTransactions(orderIds) ?: return false
        controller.applyRechargeNotice(RechargeNoticeAction.LegacySuccess, orderId)
        return true
    }

    suspend fun hasPendingLegacyOrder(): Boolean = router.hasPendingLegacyOrder()

    fun startReconciliation() = Unit
}

internal class CoreTopUpPaymentController(
    private val payments: PaymentCoordinator,
    private val router: PurchaseRouter,
    private val sessions: SessionCoordinator,
    private val billing: BillingRepository,
    private val purchases: CoinPurchaseController,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    var selectedProductId by mutableStateOf<String?>(null)
        private set
    var state by mutableStateOf<TopUpPurchaseState>(TopUpPurchaseState.Idle)
        private set
    var checkoutState by mutableStateOf<TopUpCheckoutState>(TopUpCheckoutState.Idle)
        private set
    var successSerial by mutableLongStateOf(0L)
        private set
    var reconciliationCount by mutableIntStateOf(0)
        private set
    var rechargeRefreshSerial by mutableLongStateOf(0L)
        private set
    var productSelectionLocked by mutableStateOf(false)
        private set
    var operationBusy by mutableStateOf(false)
        private set
    var paymentOptions by mutableStateOf<yumo.achat.core.payment.PaymentOptions?>(null)
        private set
    var optionsLoading by mutableStateOf(false)
        private set
    private var optionsEpoch: String? = null
    private var optionsProductIds: List<String> = emptyList()
    private var optionsRevision = 0L
    private fun refreshOptions() {
        val epoch = sessions.current?.epoch ?: return
        val ids = products.keys.sorted()
        if (ids.isEmpty()) return
        val revision = ++optionsRevision
        optionsEpoch = epoch
        optionsProductIds = ids
        paymentOptions = null
        optionsLoading = true
        scope.launch {
            val quote = payments.engine.options(ids)
            if (sessions.current?.epoch == epoch && optionsEpoch == epoch && optionsProductIds == ids && optionsRevision == revision) {
                paymentOptions = quote
                optionsLoading = false
            }
        }
    }
    private var localAdmission = false
    var checkoutVisible by mutableStateOf(false)
        private set
    var thirdPartyLaunchSerial by mutableLongStateOf(0L)
        private set

    private var livePresentation by mutableStateOf<yumo.achat.core.payment.PaymentPresentationLease?>(null)
    private var preparingPresentation: yumo.achat.core.payment.PaymentPresentationLease? = null
    private var preparationBaselineKey: String? = null
    private val orderPresentations = mutableMapOf<String, yumo.achat.core.payment.PaymentPresentationLease>()
    val currentOrderKey: String? get() = visibleTopUpPaymentState(coreState,selectedProductId).record?.key
    val currentSheetId: String? get() = currentOrderKey?.let(orderPresentations::get)?.sheetId
    var successOrderKey by mutableStateOf<String?>(null)
        private set
    var successSheetId by mutableStateOf<String?>(null)
        private set

    fun bindLivePresentation(sheetId: String, isValid: () -> Boolean) {
        livePresentation?.revoke()
        livePresentation = yumo.achat.core.payment.PaymentPresentationLease(sheetId, isValid)
        updateOperationBusy()
    }
    fun revokeLivePresentation(sheetId: String) {
        livePresentation?.takeIf { it.sheetId == sheetId }?.revoke()
        updateOperationBusy()
    }
    fun presentationValidator(key: String): () -> Boolean {
        val lease = orderPresentations[key] ?: preparingPresentation
        return { lease?.allowed() ?: true }
    }

    private var products: Map<String, StoreProduct> = emptyMap()
    private var userInfo: StoreUserInfo? = null
    private var coreState: PaymentViewState = PaymentViewState()
    private var purchaseState: CoinPurchaseState = CoinPurchaseState()
    /** A previous pack's terminal Play result must not reappear after selection changes. */
    private var ignoredPurchaseRevision: Long = -1L
    private var lastSuccessKey: String? = null
    private val thirdPartyLaunchGate = ThirdPartyLaunchGate()
    private val browserReturn = BrowserReturnController()

    private fun purchaseStateForUi(next: CoinPurchaseState): CoinPurchaseState =
        next.takeUnless { it.revision <= ignoredPurchaseRevision } ?: CoinPurchaseState()

    init {
        scope.launch { router.busy.collect { updateOperationBusy() } }
        scope.launch { sessions.state.collect {
            if (it == null || it.epoch != coreState.epoch) {
                ignoredPurchaseRevision = -1L
                paymentOptions = null
                optionsLoading = false
                optionsEpoch = null
                if (it != null) refreshOptions()
            }
            coreState = ownedTopUpPaymentState(payments.state.value, it)
            purchaseState = purchases.state.value.let(::purchaseStateForUi)
                .takeIf { purchase -> it != null && purchase.epoch == it.epoch } ?: CoinPurchaseState()
            checkoutVisible = coreState.checkoutVisible
            productSelectionLocked = locksTopUpProductSelection(coreState, purchaseState, it?.userId)
            state = visibleTopUpPaymentState(coreState,selectedProductId).toTopUpPurchaseState()
            checkoutState = visibleTopUpPaymentState(coreState,selectedProductId).toTopUpCheckoutState(purchaseState)
            updateOperationBusy()
        } }
        scope.launch {
            payments.state.collect { raw ->
                val next = ownedTopUpPaymentState(raw, sessions.current)
                purchaseState = purchaseStateForUi(purchases.state.value)
                    .takeIf { sessions.current != null && it.epoch == sessions.current?.epoch } ?: CoinPurchaseState()
                if (requestsThirdPartyLaunch(coreState, next)) thirdPartyLaunchSerial += 1
                val nextKey = next.record?.key
                preparingPresentation?.let { lease ->
                    if (nextKey != null && nextKey != preparationBaselineKey && !orderPresentations.containsKey(nextKey)) {
                        orderPresentations[nextKey] = lease
                        preparingPresentation = null
                    }
                }
                val previousKey = coreState.record?.key
                if (next.record?.error == "quote_refresh_required" &&
                    (previousKey != nextKey || coreState.record?.error != "quote_refresh_required")) refreshOptions()
                if (next.record?.fallbackFromOrderId != null && nextKey != null) {
                    coreState.record?.takeIf { it.orderId == next.record?.fallbackFromOrderId }?.let { original ->
                        orderPresentations[original.key]?.let { orderPresentations[nextKey] = it }
                    }
                }
                coreState = next
                checkoutVisible = next.checkoutVisible
                fulfilledBillingPurchaseEpoch(next, purchaseState)?.let { epoch ->
                    purchases.backendFulfilled(epoch)
                    purchaseState = purchaseStateForUi(purchases.state.value)
                }
                productSelectionLocked = locksTopUpProductSelection(next, purchaseState, sessions.current?.userId)
                if (shouldAdoptPaymentProduct(previousKey, next, productSelectionLocked)) {
                    next.record?.productId?.let { selectedProductId = it }
                }
                state = visibleTopUpPaymentState(next,selectedProductId).toTopUpPurchaseState()
                checkoutState = visibleTopUpPaymentState(next,selectedProductId).toTopUpCheckoutState(purchaseState)
                updateOperationBusy()
                val successKey = next.record?.takeIf { it.stage == PaymentStage.SUCCESS }?.key
                if (successKey != null && successKey != lastSuccessKey) {
                    successOrderKey = successKey
                    successSheetId = orderPresentations[successKey]?.takeIf { it.allowed() }?.sheetId
                    lastSuccessKey = successKey
                    refreshOptions()
                    successSerial += 1
                    payments.shown(successKey)
                    scope.launch {
                        delay(payments.configuration.successDisplayMs)
                        payments.acknowledge(successKey)
                    }
                }
            }
        }
        scope.launch {
            purchases.state.collect { next ->
                purchaseState = purchaseStateForUi(next)
                    .takeIf { sessions.current != null && it.epoch == sessions.current?.epoch } ?: CoinPurchaseState()
                fulfilledBillingPurchaseEpoch(coreState, next)?.let { epoch ->
                    purchases.backendFulfilled(epoch)
                    purchaseState = purchaseStateForUi(purchases.state.value)
                }
                productSelectionLocked = locksTopUpProductSelection(coreState, purchaseState, sessions.current?.userId)
                checkoutState = visibleTopUpPaymentState(coreState,selectedProductId).toTopUpCheckoutState(purchaseState)
                updateOperationBusy()
            }
        }
    }

    val canResumeOfficialReady: Boolean
        get() = canExplicitlyResumeOfficial(coreState,sessions.current,selectedProductId,livePresentation?.allowed()==true)

    private fun updateOperationBusy() {
        val record = coreState.record
        operationBusy = topUpOperationBusy(router.busy.value, localAdmission, payments.state.value,
            purchases.state.value, sessions.current,
            record?.let { presentationValidator(it.key)() } ?: false)
    }

    fun syncSession(session: AuthSession) {
        scope.launch {
            sessions.synchronize()
            val current = sessions.current
            if (current?.userId != session.userId || current.token != session.token || current.refreshToken != session.refreshToken) {
                sessions.saveLogin(AuthResponse(session.token, session.refreshToken, session.userId))
            }
            billing.onForeground()
        }
    }

    fun retainAvailableProducts(products: List<StoreProduct>, userInfo: StoreUserInfo? = null) {
        val availableProducts = products.filter { it.canDisplayForPurchase(userInfo) }
        this.products = availableProducts.associateBy(StoreProduct::id)
        this.userInfo = userInfo
        if (optionsEpoch != sessions.current?.epoch || optionsProductIds != this.products.keys.sorted()) refreshOptions()
        val owned = ownedTopUpPaymentState(coreState, sessions.current)
        val activeProduct = owned.record?.takeIf {
            it.unresolved && !allowsUnconfirmedTopUpSelection(owned)
        }?.productId?.takeIf(this.products::containsKey)
        selectedProductId = activeProduct ?: selectedProductId?.takeIf(this.products::containsKey) ?: availableProducts.firstOrNull()?.id
    }

    fun selectProduct(productId: String?) {
        if (productSelectionLocked || operationBusy) return
        val previousProductId = selectedProductId
        selectedProductId = productId?.takeIf(products::containsKey)
        if (selectedProductId != null && selectedProductId != previousProductId) {
            ignoredPurchaseRevision = maxOf(ignoredPurchaseRevision, purchaseState.revision)
            purchaseState = CoinPurchaseState()
            state = TopUpPurchaseState.Idle
            checkoutState = TopUpCheckoutState.Idle
        }
        val old = coreState.record ?: return
        val epoch = sessions.current?.epoch ?: return
        if (selectedProductId == null || old.productId == selectedProductId ||
            (!allowsUnconfirmedTopUpSelection(coreState) && !canStartFreshAfterFailedPayment(coreState))) return

        val previousPresentation = orderPresentations[old.key]
        if (previousPresentation != null && previousPresentation === livePresentation) {
            livePresentation = previousPresentation.successor()
        }
        previousPresentation?.revoke()
        preparingPresentation = null
        preparationBaselineKey = null
        browserReturn.clear()
        successOrderKey = null
        successSheetId = null
        state = TopUpPurchaseState.Idle
        checkoutState = TopUpCheckoutState.Idle

        if (canStartFreshAfterFailedPayment(coreState)) return
        localAdmission = true
        updateOperationBusy()
        scope.launch {
            try {
                if (payments.releaseUnconfirmedSelectionAwait(old.key, epoch)) {
                    old.orderId?.let { purchases.releaseUnconfirmedOrder(epoch, it) }
                }
            } finally {
                localAdmission = false
                updateOperationBusy()
            }
        }
    }

    fun prepare(activity: Activity, entrySource: String = "main", official: Boolean = false) {
        updateOperationBusy()
        if (operationBusy || localAdmission) return
        val lease = livePresentation
        val product = selectedProductId?.let(products::get)
        val expectedEpoch = sessions.current?.epoch ?: return
        val displayedOptions = paymentOptions
        // Reserve before launching: two taps in one main-loop turn cannot enqueue two purchases.
        localAdmission = true
        updateOperationBusy()
        scope.launch {
            var purchaseOptionsRevision: Long? = null
            try {
                sessions.synchronize()
                val current = sessions.current?.takeIf { it.epoch == expectedEpoch } ?: return@launch
                var owned = ownedTopUpPaymentState(payments.state.value, current)
                var record = owned.record
                var replacing=canStartFreshAfterFailedPayment(owned) ||
                    (record!=null && selectedProductId!=record.productId && allowsUnconfirmedTopUpSelection(owned))
                if (record != null && official && record.paymentPreference == "third_party" &&
                    record.productId == selectedProductId && record.initialized?.channelType != "official" && lease?.allowed()==true) {
                    orderPresentations[record.key]=lease
                    router.manualOfficialPaymentAwait(record.key,current.epoch) { lease.allowed() }
                    return@launch
                }
                if (record != null && shouldStartFreshOfficialPreparation(owned, selectedProductId)) {
                    if (payments.releaseUnconfirmedSelectionAwait(record.key, current.epoch)) {
                        record = null
                        replacing = true
                        owned = PaymentViewState(epoch = current.epoch)
                    }
                }
                if (!replacing && record != null && canExplicitlyResumeOfficial(owned,current,selectedProductId,lease?.allowed()==true)) {
                    val capturedLease=requireNotNull(lease)
                    orderPresentations[record.key]=capturedLease
                    router.resumeOfficialPaymentAwait(activity,record.key,current.epoch) { capturedLease.allowed() }
                    return@launch
                }
                val readOnly = record?.let {
                    !it.locallyReleased && !it.orderId.isNullOrBlank() && (lease?.allowed()!=true || it.stage==PaymentStage.OFFICIAL_READY ||
                        topUpRetryIsReadOnly(it,purchaseState,current.epoch,presentationValidator(it.key)()))
                } ?: false
                if (!replacing && record != null && (corePaymentPresentation(owned).canRetry || readOnly)) {
                    if (!readOnly && lease?.allowed()!=true) return@launch
                    router.retryPaymentAwait(record.key, readOnly = readOnly)
                    return@launch
                }
                val purchase = purchaseState.takeIf { it.epoch == current.epoch } ?: CoinPurchaseState()
                if (blocksTopUpPurchase(purchase, owned, current.userId)) return@launch
                if (!corePaymentPresentation(owned).canStartPurchase) return@launch
                val selectedProduct = product ?: return@launch
                if (lease?.allowed()!=true) return@launch
                val ids = products.keys.sorted()
                val revision = ++optionsRevision
                purchaseOptionsRevision = revision
                optionsLoading = true
                val quote = payments.engine.options(ids)
                if (sessions.current?.epoch != expectedEpoch || optionsRevision != revision ||
                    selectedProductId != selectedProduct.id || products.keys.sorted() != ids || !lease.allowed()) return@launch
                optionsEpoch = expectedEpoch
                optionsProductIds = ids
                paymentOptions = quote
                optionsLoading = false
                // A click cannot authorize different rewards or another payment method than it displayed.
                if (topUpOptionsRequireReview(displayedOptions,quote,selectedProduct.id,official,System.currentTimeMillis())) return@launch
                val preference = yumo.achat.core.payment.paymentPreferenceForOptions(quote,selectedProduct.id,official,System.currentTimeMillis())
                preparingPresentation = lease
                preparationBaselineKey = owned.record?.key
                router.buy(activity, selectedProduct.toCoinProductForPurchase(userInfo), entrySource,
                    preference = preference, quote = quote.takeIf { preference != null }) { lease?.allowed() ?: true }
            } finally {
                if (purchaseOptionsRevision == optionsRevision) optionsLoading = false
                localAdmission = false
                updateOperationBusy()
            }
        }
    }

    private fun retryOwned(key: String) {
        updateOperationBusy()
        if (localAdmission || operationBusy) return
        val epoch = sessions.current?.epoch ?: return
        val record=ownedTopUpPaymentState(coreState,sessions.current).record?.takeIf{it.key==key} ?: return
        val readOnly=topUpRetryIsReadOnly(record,purchaseState,epoch,presentationValidator(key)())
        localAdmission = true
        updateOperationBusy()
        scope.launch {
            try {
                if (sessions.current?.epoch == epoch && (readOnly || presentationValidator(key)())) router.retryPaymentAwait(key,readOnly=readOnly)
            } finally {
                localAdmission = false
                updateOperationBusy()
            }
        }
    }

    fun claimThirdPartyLaunch(): TopUpPurchaseState.ThirdPartyReady? {
        val epoch = coreState.epoch ?: return null
        if (sessions.current?.epoch != epoch || !checkoutVisible) return null
        val route = state as? TopUpPurchaseState.ThirdPartyReady ?: return null
        if (!presentationValidator(route.record.key)()) return null
        if (!thirdPartyLaunchGate.claim(epoch, route.record.key, thirdPartyLaunchSerial)) return null
        if (route.openMode == "external_browser") browserReturn.launched(epoch, route.record.key)
        return route
    }

    private val officialReturn = OfficialCheckoutReturn()
    fun onHostPaused() {
        officialReturn.paused(coreState.epoch, coreState.record)
        browserReturn.paused()
    }
    fun onHostResumed() {
        val epoch = sessions.current?.epoch
        officialReturn.resumed(epoch)?.let { key -> payments.officialCheckoutReturned(epoch!!, key) }
        browserReturn.resumed(epoch)?.let(payments::externalCheckoutReturned)
    }

    fun openThirdParty(route: TopUpPurchaseState.ThirdPartyReady) = payments.opened(route.record.key)
    fun onThirdPartyPageLoaded(route: TopUpPurchaseState.ThirdPartyReady, url: String?, htmlExcerpt: String?) =
        payments.pageEvent(
            route.record.key,
            "page_loaded",
            PaymentClientEventDetails(url = url, htmlExcerpt = htmlExcerpt),
        )
    fun onThirdPartyPageError(route: TopUpPurchaseState.ThirdPartyReady, url: String?, message: String) =
        payments.pageEvent(
            route.record.key,
            "page_load_error",
            PaymentClientEventDetails(url = url, errorMessage = message.takeIf(String::isNotBlank)),
        )
    fun closeThirdParty(route: TopUpPurchaseState.ThirdPartyReady) = payments.close(route.record.key)
    fun refreshPayment(route: TopUpPurchaseState.ThirdPartyReady) = payments.poll(route.record.key)
    fun retryPayment(route: TopUpPurchaseState.ThirdPartyReady) = retryOwned(route.record.key)
    fun expireThirdParty(route: TopUpPurchaseState.ThirdPartyReady) = payments.expireCheckout(route.record.key)
    fun onCheckoutLaunchError(message: String) {
        browserReturn.clear()
        coreState.record?.let { record ->
            payments.pageEvent(
                record.key,
                "page_load_error",
                PaymentClientEventDetails(errorMessage = message.takeIf(String::isNotBlank)),
            )

        }
    }

    fun applyRechargeNotice(action: RechargeNoticeAction, orderId: String?) {
        when (action) {
            RechargeNoticeAction.Ignore -> Unit
            RechargeNoticeAction.RefreshBalance -> rechargeRefreshSerial += 1
            RechargeNoticeAction.LegacySuccess -> {
                purchases.backendFulfilled(sessions.current?.epoch)
                checkoutState = TopUpCheckoutState.Succeeded(orderId.orEmpty())
                successSerial += 1
            }
        }
    }

    fun retryVisibleSuccess() {
        if (shouldRetryLegacySuccess(
                hasCoreRecord = coreState.record != null,
                checkoutSucceeded = checkoutState is TopUpCheckoutState.Succeeded,
            )
        ) {
            successSerial += 1
        }
    }

    fun acknowledgeLegacySuccess() {
        if (coreState.record == null && checkoutState is TopUpCheckoutState.Succeeded) {
            checkoutState = TopUpCheckoutState.Idle
        }
    }
}

private fun PaymentViewState.toTopUpPurchaseState(): TopUpPurchaseState {
    if (storageFailed) {
        return TopUpPurchaseState.Error("", "", R.string.top_up_payment_storage_unavailable)
    }
    if (recoveryLookupFailed) return TopUpPurchaseState.Error("", "", paymentIssueMessageRes(recoveryLookupError ?: "recovery_lookup_failed"))
    val value = record?.takeUnless { it.productType == "membership" } ?: return TopUpPurchaseState.Idle
    if (checkoutPreparing && busy && value.stage !in setOf(PaymentStage.SUCCESS,PaymentStage.AWAITING_FULFILLMENT))
        return TopUpPurchaseState.Preparing(value.productId)
    if (value.recoveryRequired) return TopUpPurchaseState.Error(value.productId, "", R.string.top_up_recovered_order)
    return when {
        value.stage in setOf(PaymentStage.CREATING, PaymentStage.INITIALIZING) && value.error == null ->
            TopUpPurchaseState.Preparing(value.productId)
        value.initialized?.channelType == "official" && value.stage in setOf(
            PaymentStage.OFFICIAL_READY,
            PaymentStage.OFFICIAL_LAUNCHED,
            PaymentStage.AWAITING_FULFILLMENT,
            PaymentStage.CLOSED,
            PaymentStage.TIMED_OUT,
            PaymentStage.SUCCESS,
        ) -> TopUpPurchaseState.OfficialReady(value)
        value.thirdParty -> TopUpPurchaseState.ThirdPartyReady(value)
        value.error != null -> TopUpPurchaseState.Error(
            value.productId,
            "",
            paymentIssueMessageRes(value.error),
        )
        else -> TopUpPurchaseState.Idle
    }
}

internal fun PaymentViewState.toTopUpCheckoutState(purchase: CoinPurchaseState): TopUpCheckoutState {
    if (recoveryLookupFailed) return TopUpCheckoutState.Failed("", recoverable = true,
        messageRes = paymentIssueMessageRes(recoveryLookupError ?: "recovery_lookup_failed"))
    val value = record?.takeUnless { it.productType == "membership" }
    if (value == null) {
        if (record != null) return TopUpCheckoutState.Idle
        // Legacy has no SERVICE record. Only its current owner may present a typed preparation failure.
        val issue = purchase.takeIf { epoch != null && it.epoch == epoch && it.status == CoinPurchaseStatus.FAILED }?.let {
            playPreparationPresentation(it.failureStage?.name,it.failureCode,it.sdkLaunchAccepted)
        }
        return issue?.let { TopUpCheckoutState.Failed("",retryPreparedRoute=true,messageRes=it.messageRes,
            actionRes=R.string.top_up_try_again,messageArgs=it.args) } ?: TopUpCheckoutState.Idle
    }
    if (value.stage == PaymentStage.SUCCESS) return TopUpCheckoutState.Succeeded(value.orderId.orEmpty())
    if (value.locallyReleased && value.officialUserCancelled) return TopUpCheckoutState.UserCancelled
    if (value.stage == PaymentStage.AWAITING_FULFILLMENT) return TopUpCheckoutState.AwaitingPayment(false)
    if (checkoutPreparing && busy) return TopUpCheckoutState.Launching
    // SERVICE record diagnostics are authoritative; a previous same-epoch Coin failure may belong to another order.
    val diagnostic = playPreparationPresentation(value.officialPreparationStage,value.officialPreparationCode,value.officialSdkLaunchAccepted)
    if (diagnostic != null) return TopUpCheckoutState.Failed("", recoverable = true,
        messageRes = diagnostic.messageRes, messageArgs = diagnostic.args,
        actionRes = if (!value.locallyReleased && (value.officialResultUnconfirmed || value.stage in setOf(PaymentStage.OFFICIAL_LAUNCHED,PaymentStage.UNCERTAIN)))
            R.string.top_up_check_payment_status else R.string.top_up_try_again)
    if (value.locallyReleased) return TopUpCheckoutState.Cancelled
    if (value.recoveryRequired) return TopUpCheckoutState.Failed("", recoverable = true,
        messageRes = R.string.top_up_recovered_order,
        recoverySummary = "${value.productId}: ${value.quoteCurrency.orEmpty()} ${value.quotePrice?.toString().orEmpty()}")
    if (value.error != null && value.stage != PaymentStage.TIMED_OUT &&
        corePaymentPresentation(this).canRetry
    ) {
        return TopUpCheckoutState.Failed(
            "", recoverable = true, messageRes = paymentIssueMessageRes(value.error),
            actionRes = paymentRetryActionRes(value.error, value.retryAction),
        )
    }
    if (value.initialized?.channelType == "official" && purchase.epoch == epoch &&
        value.stage in setOf(PaymentStage.OFFICIAL_LAUNCHED, PaymentStage.AWAITING_FULFILLMENT)
    ) {
        when (purchase.status) {
            CoinPurchaseStatus.PENDING -> return TopUpCheckoutState.AwaitingPayment(true)
            CoinPurchaseStatus.AWAITING_FULFILLMENT -> return TopUpCheckoutState.AwaitingPayment(false)
            // Only the original SERVICE record's committed cancellation is authoritative.
            CoinPurchaseStatus.CANCELLED -> return TopUpCheckoutState.AwaitingPayment(false)
            CoinPurchaseStatus.FAILED -> return TopUpCheckoutState.Failed("", retryPreparedRoute = true, messageRes = R.string.top_up_payment_failed)
            else -> Unit
        }
    }
    return when (value.stage) {
        PaymentStage.OFFICIAL_LAUNCHED,
        PaymentStage.VERIFYING,
        PaymentStage.AWAITING_FULFILLMENT,
        PaymentStage.OFFICIAL_CONSUMED,
        -> TopUpCheckoutState.AwaitingPayment(false)
        PaymentStage.CHECKOUT -> if (!checkoutVisible) {
            TopUpCheckoutState.Failed("", recoverable = true, messageRes = R.string.top_up_payment_unconfirmed)
        } else if (value.openedAt == null) {
            TopUpCheckoutState.Idle
        } else {
            TopUpCheckoutState.AwaitingPayment(false)
        }
        PaymentStage.SUCCESS -> TopUpCheckoutState.Succeeded(value.orderId.orEmpty())
        PaymentStage.FAILED,
        PaymentStage.ACCESS_DENIED,
        -> TopUpCheckoutState.Failed("", messageRes = paymentIssueMessageRes(value.error),
            actionRes = paymentRetryActionRes(value.error, value.retryAction))
        PaymentStage.CLOSED -> TopUpCheckoutState.Cancelled
        PaymentStage.TIMED_OUT -> TopUpCheckoutState.TimedOut
        else -> TopUpCheckoutState.Idle
    }
}

internal fun shouldAdoptPaymentProduct(previousKey: String?, next: PaymentViewState, locked: Boolean): Boolean =
    !allowsUnconfirmedTopUpSelection(next) && (locked || (previousKey != next.record?.key && next.record?.unresolved == true))

/** Play's translucent window may pause the host without stopping it. */
internal class OfficialCheckoutReturn {
    private var captured: Pair<String, String>? = null
    fun paused(epoch: String?, record: PaymentRecord?) {
        captured = if (epoch != null && record?.productType == "diamond" &&
            record.initialized?.channelType == "official" &&
            record.stage in setOf(PaymentStage.OFFICIAL_LAUNCHED, PaymentStage.UNCERTAIN)) epoch to record.key else null
    }
    fun resumed(epoch: String?): String? {
        val previous = captured
        captured = null
        return previous?.takeIf { it.first == epoch }?.second
    }
}
