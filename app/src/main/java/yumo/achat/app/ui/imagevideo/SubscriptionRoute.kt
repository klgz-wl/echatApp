package yumo.achat.app.ui.imagevideo

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import kotlinx.coroutines.delay
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.CancellationException
import yumo.achat.app.R
import yumo.achat.app.ui.error.diagnosticMessage
import yumo.achat.core.backend.AchatRepository
import yumo.achat.core.backend.StoreProduct
import yumo.achat.core.billing.SubscriptionPurchaseStage

@Composable
internal fun SubscriptionRoute(repository: AchatRepository, trigger: String, isVip: Boolean?, onBack: () -> Unit, templateEntry: Boolean = false) {
    val viewModel: SubscriptionViewModel = hiltViewModel()
    val payment by viewModel.purchases.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var products by remember { mutableStateOf<List<StoreProduct>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var planToast by remember { mutableStateOf<Toast?>(null) }
    DisposableEffect(viewModel) {
        viewModel.purchases.setEntryVisible(true)
        onDispose { planToast?.cancel(); viewModel.purchases.setEntryVisible(false) }
    }
    BackHandler(onBack = onBack)
    DisposableEffect(lifecycle, viewModel) {
        var paused = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) paused = true
            if (event == Lifecycle.Event.ON_RESUME) {
                if (paused) viewModel.purchases.onCheckoutReturned()
                paused = false
                viewModel.restore()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(repository, revision) {
        loading = true
        error = null
        try {
            products = subscriptionProducts(repository.membershipCatalog().products)
            loading = false
            if (products.isNotEmpty()) {
                viewModel.purchases.loadPaymentOptions(products.map { it.id })
                try {
                    viewModel.purchases.queryProducts(products.map { it.officialProductId })
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep authoritative API prices visible when Play is unavailable. */ }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            error = context.diagnosticMessage(resources.getString(R.string.subscription_catalog_error), "E-501")
        } finally { loading = false }
    }
    val busy = payment.stage in setOf(SubscriptionPurchaseStage.Loading, SubscriptionPurchaseStage.Purchasing,
        SubscriptionPurchaseStage.Pending, SubscriptionPurchaseStage.AwaitingFulfillment, SubscriptionPurchaseStage.Closing, SubscriptionPurchaseStage.Checkout)
    val plans = products.map { product ->
        val playProduct = payment.products.firstOrNull { it.id == product.officialProductId }
        val quote = playProduct?.let { subscriptionOfferForProduct(it, product.value)?.pricingPhases?.singleOrNull() }
        val period = quote?.billingPeriod ?: subscriptionBillingPeriod(product.value)
        val title = resources.getString(when (period) {
            "P1W" -> R.string.subscription_weekly
            "P1M" -> R.string.subscription_monthly
            "P1Y" -> R.string.subscription_yearly
            else -> R.string.subscription_days
        }, product.value)
        SubscriptionPlan(product.id, title,
            if (payment.paymentOptions?.thirdPartyAvailable == true) formatStoreMoney(product.price, product.currency, locale)
            else quote?.priceFormatted ?: formatStoreMoney(product.price, product.currency, locale),
            if (payment.paymentOptions?.thirdPartyAvailable == true) resources.getString(R.string.subscription_non_renewing_duration, product.value)
            else resources.getString(when (period) {
                "P1W" -> R.string.subscription_renews_weekly
                "P1M" -> R.string.subscription_renews_monthly
                "P3M" -> R.string.subscription_renews_quarterly
                "P6M" -> R.string.subscription_renews_half_yearly
                "P1Y" -> R.string.subscription_renews_yearly
                else -> R.string.subscription_duration
            }, product.value))
    }
    val message = when (payment.stage) {
        SubscriptionPurchaseStage.Success -> resources.getString(R.string.subscription_purchase_success)
        SubscriptionPurchaseStage.Pending -> resources.getString(R.string.subscription_purchase_pending)
        SubscriptionPurchaseStage.AwaitingFulfillment -> resources.getString(R.string.subscription_purchase_verifying)
        SubscriptionPurchaseStage.Error -> when {
            payment.error == "subscription_invalid_order_request" -> resources.getString(R.string.payment_order_request_rejected)
            payment.error == "subscription_quote_updated" -> resources.getString(R.string.subscription_quote_updated)
            payment.error == "subscription_checkout_timeout" -> resources.getString(R.string.subscription_checkout_timeout)
            payment.error == "subscription_product_unavailable" -> resources.getString(R.string.subscription_account_product_unavailable)
            payment.error == "subscription_order_creation_unknown" -> resources.getString(R.string.subscription_order_creation_unknown)
            payment.error == "subscription_already_owned" -> resources.getString(R.string.subscription_already_owned)
            payment.error == "subscription_products_unavailable" -> resources.getString(R.string.subscription_plan_unavailable)
            payment.canRetrySamePlan && !payment.canChangePlan -> resources.getString(R.string.subscription_previous_checkout_unconfirmed)
            payment.hasUnresolvedOrder -> resources.getString(R.string.subscription_check_existing)
            else -> context.diagnosticMessage(resources.getString(R.string.subscription_purchase_retry_error), "E-602")
        }
        SubscriptionPurchaseStage.Cancelled, SubscriptionPurchaseStage.Closing -> resources.getString(R.string.subscription_purchase_cancelled)
        else -> null
    }
    fun purchasePlan(id: String, officialOnly: Boolean = false) {
        val options = payment.paymentOptions
        if (options != null && !options.validAt(System.currentTimeMillis())) {
            viewModel.refreshOptions(products.map { it.id })
            planToast?.cancel()
            planToast = Toast.makeText(context, resources.getString(R.string.subscription_quote_updated), Toast.LENGTH_SHORT).also { it.show() }
            return
        }
        val product = products.firstOrNull { it.id == id }
        val playProduct = product?.let { p -> payment.products.firstOrNull { it.id == p.officialProductId } }
        val offer = if (product != null && playProduct != null) subscriptionOfferForProduct(playProduct, product.value) else null
        val activity = context as? Activity
        val useThirdParty = !officialOnly && options?.thirdPartyAvailable == true
        if (product != null && (offer != null || useThirdParty) && activity != null) {
            val preference = yumo.achat.core.payment.paymentPreferenceForOptions(options,product.id,officialOnly,System.currentTimeMillis())
            viewModel.buy(activity, product.id, product.officialProductId, offer?.pricingPhases?.single()?.billingPeriod ?: (subscriptionBillingPeriod(product.value) ?: "P${product.value}D"), trigger, isVip,
                preference, options?.quoteId.takeIf { preference != null })
        } else {
            val messageRes = if (product == null || offer == null) R.string.subscription_play_plan_unavailable
                else R.string.subscription_purchase_retry_error
            planToast?.cancel()
            planToast = Toast.makeText(context, resources.getString(messageRes), Toast.LENGTH_SHORT).also { it.show() }
        }
    }
    val web = payment.thirdPartyCheckout
    val webIdentity = remember(web?.key) { web?.let { viewModel.purchases.captureCheckoutIdentity(it.key) } }
    LaunchedEffect(webIdentity) {
        val identity = webIdentity ?: return@LaunchedEffect
        val record = web ?: return@LaunchedEffect
        val activity = context as? Activity ?: return@LaunchedEffect
        if (record.initialized?.openMode == "external_browser") {
            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(record.initialized?.paymentUrl))) }
            catch (_: Exception) { viewModel.failed(activity, identity); return@LaunchedEffect }
        }
        while (true) {
            val deadline = record.checkoutDeadline
            if (deadline != null && deadline <= System.currentTimeMillis()) {
                viewModel.purchases.dismissThirdParty("timeout", identity)
                break
            }
            delay((record.initialized?.queryIntervalSeconds?.toLong() ?: 3L).coerceAtLeast(2L) * 1000)
            viewModel.purchases.refreshThirdParty(activity, identity)
        }
    }
    Box {
    SubscriptionScreen(plans, loading, error, onRetry = { revision++ }, onBack = onBack,
        purchaseBusy = busy,
        planSelectionEnabled = payment.stage != SubscriptionPurchaseStage.Purchasing,
        purchaseMessage = message,
        checkoutState = payment,
        templateEntry = templateEntry,
        onPlanSelected = { planToast?.cancel(); planToast = null },
        onCheckPurchase = viewModel::restore,
        onResumePurchase = { (context as? Activity)?.let(viewModel::resume) },
        onSubscribe = { purchasePlan(it) },
        paymentOptions = payment.paymentOptions,
        onSubscribeOfficial = { purchasePlan(it, officialOnly = true) })
    if (web?.initialized?.openMode == "webview" && webIdentity != null) {
        ThirdPartyCheckoutOverlay(TopUpPurchaseState.ThirdPartyReady(web),
            onLoaded = { url, _ -> viewModel.purchases.recordThirdPartyEvent("page_loaded", url) },
            onError = { url, _ ->
                viewModel.purchases.recordThirdPartyEvent("page_load_error", url)
                (context as? Activity)?.let { viewModel.failed(it, webIdentity) }
            },
            onClose = { viewModel.purchases.dismissThirdParty("user_cancel", webIdentity) },
            onRetry = {}, onExpired = { viewModel.purchases.dismissThirdParty("timeout", webIdentity) })
    }
    }
}
