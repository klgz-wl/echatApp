package yumo.achat.app.ui.imagevideo

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch
import yumo.achat.core.billing.SubscriptionPurchaseController

@HiltViewModel
internal class SubscriptionViewModel @Inject constructor(
    val purchases: SubscriptionPurchaseController,
) : ViewModel() {
    fun buy(activity: Activity, productId: String, sku: String, period: String, trigger: String, isVip: Boolean?, preference: String? = null, quoteId: String? = null) {
        viewModelScope.launch { purchases.buy(activity, productId, sku, period, trigger, isVip, preference, quoteId) }
    }
    fun resume(activity: Activity) { viewModelScope.launch { purchases.resumeExisting(activity) } }
    fun refreshOptions(productIds: List<String>) { viewModelScope.launch { purchases.loadPaymentOptions(productIds) } }
    fun failed(activity: Activity, identity: yumo.achat.core.billing.SubscriptionCheckoutIdentity) { viewModelScope.launch { purchases.thirdPartyFailed(activity, identity) } }
    fun restore() { purchases.onForeground() }
}
