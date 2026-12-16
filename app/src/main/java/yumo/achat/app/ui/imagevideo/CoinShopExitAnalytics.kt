package yumo.achat.app.ui.imagevideo

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import yumo.achat.app.analytics.AchatAnalyticsRuntime
import yumo.achat.core.analytics.EventTracker

/** Leaving a shop is separate from cancelling an order; unknown payment outcomes suppress it. */
internal fun coinShopExitIsCancel(successDuringVisit: Boolean, busy: Boolean, unresolved: Boolean, checkout: TopUpCheckoutState): Boolean =
    !successDuringVisit && !busy && !unresolved && checkout !is TopUpCheckoutState.Succeeded &&
        checkout !is TopUpCheckoutState.AwaitingPayment && checkout != TopUpCheckoutState.Launching && checkout != TopUpCheckoutState.Closing

private fun Context.shopActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.takeUnless { it === this }?.shopActivity()
    else -> null
}

@Composable
internal fun TrackCoinShopExit(visit: String?, tracker: EventTracker, owner: String,
    controller: CoreTopUpPaymentController, properties: Map<String, Any>) {
    val context = LocalContext.current
    val activity = context.shopActivity()
    val succeeded = rememberSaveable(visit, owner) { mutableStateOf(false) }
    val progress = remember(visit, owner, controller) { CoinShopVisitProgress(controller.successSerial, succeeded.value) }
    val serial = controller.successSerial
    SideEffect { succeeded.value = progress.observe(serial) }
    // Freeze the accepted entry; wallet/catalog recompositions must not replace attribution.
    val entry = remember(visit, owner) { properties.toMap() }
    val visitKey = rememberSaveable(visit, owner) { java.util.UUID.randomUUID().toString() }
    DisposableEffect(visit, owner) {
        onDispose {
            runCatching {
                if (visit != null && activity?.isChangingConfigurations != true &&
                    AchatAnalyticsRuntime.get(context).currentUserId() == owner &&
                    coinShopExitIsCancel(succeeded.value || progress.observe(controller.successSerial), controller.operationBusy,
                        controller.hasUnresolvedShopPayment, controller.checkoutState)) {
                    tracker.trackProduct("coin_shop_back_cancel", entry + mapOf(
                        "page_name" to "coin_purchase", "page_variant" to "normal"), owner, "coin_shop_exit:$visitKey")
                }
            }
        }
    }
}

/** The baseline belongs to this controller; only the confirmed success latch survives recreation. */
internal class CoinShopVisitProgress(private val baseline: Long, private var succeeded: Boolean = false) {
    fun observe(serial: Long): Boolean {
        if (serial > baseline) succeeded = true
        return succeeded
    }
}
