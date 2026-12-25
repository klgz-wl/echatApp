package yumo.achat.core.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionCheckoutActionTest {
    @Test fun timedOutWebCheckoutAllowsExplicitPaymentChoiceWithoutAutomaticContinuation() {
        val state = SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Error,
            error = "subscription_checkout_timeout", productId = "monthly", hasUnresolvedOrder = true, canChangePlan = true)
        assertEquals(SubscriptionCheckoutAction.Buy, subscriptionCheckoutAction(state, "monthly"))
    }
    @Test fun cancelledConfirmedEmptyOrderCanBuySelectedPlanAgain() {
        assertEquals(SubscriptionCheckoutAction.Buy, subscriptionCheckoutAction(
            SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Cancelled,
                productId = "monthly", hasUnresolvedOrder = false, canRetrySamePlan = true, canChangePlan = true), "monthly"))
    }
    @Test fun unknownResultOnlyChecksExistingOrderEvenWhenAnotherPlanIsSelected() {
        assertEquals(SubscriptionCheckoutAction.Check, subscriptionCheckoutAction(
            SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Error,
                productId = "monthly", hasUnresolvedOrder = true), "weekly"))
    }
    @Test fun interruptedOrderCreationMustResumeOriginalRequestRatherThanCheckMissingOrderId() {
        val state = SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Error,
            error = "subscription_retry_required", productId = "original", hasUnresolvedOrder = true,
            canRetrySamePlan = true, canChangePlan = false)
        assertEquals(SubscriptionCheckoutAction.Resume, subscriptionCheckoutAction(state, "another-plan"))
    }
    @Test fun legacySamePlanOnlyHasExplicitResumeAction() {
        val state = SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Error,
            productId = "monthly", hasUnresolvedOrder = true, canRetrySamePlan = true)
        assertEquals(SubscriptionCheckoutAction.Resume, subscriptionCheckoutAction(state, "weekly"))
    }
    @Test fun playOwnershipFeedbackDoesNotPermanentlyDisableRetry() {
        val state = SubscriptionPurchaseUiState(stage = SubscriptionPurchaseStage.Error,
            error = "subscription_already_owned", productId = "monthly")
        assertEquals(SubscriptionCheckoutAction.Buy, subscriptionCheckoutAction(state, "monthly"))
        assertEquals(SubscriptionCheckoutAction.Buy, subscriptionCheckoutAction(state, "weekly"))
    }
    @Test fun serverRejectedProductsKeepTheirExistingGuard() {
        val state = SubscriptionPurchaseUiState(unavailableProductIds = setOf("monthly"))
        assertEquals(SubscriptionCheckoutAction.Unavailable, subscriptionCheckoutAction(state, "monthly"))
        assertEquals(SubscriptionCheckoutAction.Buy, subscriptionCheckoutAction(state, "weekly"))
    }
}
