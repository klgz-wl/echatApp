package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.ui.theme.AchatTheme

class SubscriptionScreenTest {
    @get:Rule val composeRule = createComposeRule()
    private val plans = listOf(
        SubscriptionPlan("year", "YEARLY", "$49.00"),
        SubscriptionPlan("month", "MONTHLY", "$8.00"),
        SubscriptionPlan("week", "WEEKLY", "$3.00"),
    )

    @Test fun fullSubscriptionUsesOfficialOnlyDespiteThirdPartyOptions() = verifyOfficialOnly(false)
    @Test fun templateSubscriptionUsesOfficialOnlyDespiteThirdPartyOptions() = verifyOfficialOnly(true)

    private fun verifyOfficialOnly(template: Boolean) {
        var thirdParty: String? = null
        var official: String? = null
        val options = yumo.achat.core.payment.PaymentOptions(true, policyVersion = 2,
            quoteId = "quote", expiresAt = "2099-01-01T00:00:00Z", bonusBps = 2000,
            products = plans.map { yumo.achat.core.payment.PaymentRewardQuote(it.id, 100, 120, 20, 100, 0, 30) })
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, { thirdParty = it },
                templateEntry = template, paymentOptions = options, onSubscribeOfficial = { official = it }) }
        }
        composeRule.onNodeWithText("CONTINUE WITH IAP").assertDoesNotExist()
        composeRule.onNodeWithText("+20% Coins").assertDoesNotExist()
        composeRule.onNodeWithText("You receive 120 diamonds").assertDoesNotExist()
        if (!template) composeRule.onNodeWithText("CONTINUE").performScrollTo()
        composeRule.onNodeWithText("CONTINUE").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("month", official); assertEquals(null, thirdParty) }
        composeRule.onNodeWithText("WEEKLY").performScrollTo().performClick()
        if (!template) composeRule.onNodeWithText("CONTINUE").performScrollTo()
        composeRule.onNodeWithText("CONTINUE").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("week", official); assertEquals(null, thirdParty) }
    }

    @Test fun officialPreparationDoesNotPromiseThirdPartyBonus() {
        val options = yumo.achat.core.payment.PaymentOptions(true, policyVersion = 2, quoteId = "quote",
            expiresAt = "2099-01-01T00:00:00Z", bonusBps = 2000,
            products = plans.map { yumo.achat.core.payment.PaymentRewardQuote(it.id, 100, 120, 20, 100, 0, 30) })
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, {}, paymentOptions = options,
                purchaseBusy = true, checkoutState = yumo.achat.core.billing.SubscriptionPurchaseUiState(
                    stage = yumo.achat.core.billing.SubscriptionPurchaseStage.Purchasing,
                    hasUnresolvedOrder = true, activePaymentMethod = "official")) }
        }
        composeRule.onNodeWithText("+20% Coins").assertDoesNotExist()
        composeRule.onNodeWithText("CONTINUE WITH IAP").assertDoesNotExist()
        composeRule.onNodeWithText("PROCESSING…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().assertIsNotEnabled()
    }

    @Test fun switchingPlanClearsPreviousResultAndIgnoresLateOldPlanMessage() {
        var message by mutableStateOf("Monthly is already owned")
        var resultProduct by mutableStateOf("month")
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, { product ->
                resultProduct = product
                message = "New result for $product"
            }, purchaseMessage = message, checkoutState = yumo.achat.core.billing.SubscriptionPurchaseUiState(
                stage = yumo.achat.core.billing.SubscriptionPurchaseStage.Error, productId = resultProduct)) }
        }
        composeRule.onNodeWithText("Monthly is already owned").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("WEEKLY").performScrollTo().performClick()
        composeRule.onNodeWithText("Monthly is already owned").assertDoesNotExist()
        composeRule.runOnIdle { message = "Late result for monthly" }
        composeRule.onNodeWithText("Late result for monthly").assertDoesNotExist()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.onNodeWithText("New result for week").performScrollTo().assertIsDisplayed()
    }

    @Test fun previousSuccessDoesNotPermanentlyBlockFreshOwnershipCheck() {
        var requested: String? = null
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, { requested = it },
                checkoutState = yumo.achat.core.billing.SubscriptionPurchaseUiState(
                    stage = yumo.achat.core.billing.SubscriptionPurchaseStage.Success, productId = "month")) }
        }
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("month", requested) }
        composeRule.onNodeWithText("WEEKLY").performScrollTo().performClick().assertIsSelected()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("week", requested) }
        composeRule.onNodeWithText("MONTHLY").performScrollTo().performClick()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("month", requested) }
    }

    @Test fun cancelledPurchaseAllowsSelectingDuringCloseAndBuyingAfterClose() {
        var closing by mutableStateOf(true)
        var requested: String? = null
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, { requested = it },
                purchaseBusy = closing, planSelectionEnabled = true) }
        }
        composeRule.onNodeWithText("YEARLY").performScrollTo().performClick().assertIsSelected()
        composeRule.onNodeWithText("PROCESSING…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().assertIsNotEnabled()
        composeRule.runOnIdle { closing = false }
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("year", requested) }
    }

    @Test fun selectingAPlanSubscribesToThatExactProduct() {
        var requested: String? = null
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, {}, { requested = it }) }
        }
        composeRule.onNodeWithText("MONTHLY").performScrollTo().assertIsSelected()
        composeRule.onNodeWithText("WEEKLY").performScrollTo().performClick()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals("week", requested) }
    }

    @Test fun loadingErrorAndEmptyStatesKeepSubscribeDisabledAndRetryAvailable() {
        var loading by mutableStateOf(true)
        var error by mutableStateOf<String?>(null)
        var retries = 0
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(emptyList(), loading, error, { retries++ }, {}, {}) }
        }
        composeRule.onNodeWithText("CONTINUE").performScrollTo().assertIsNotEnabled()
        composeRule.runOnIdle { loading = false; error = "Network unavailable" }
        composeRule.onNodeWithText("Network unavailable").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, retries); error = null }
        composeRule.onNodeWithText("Subscriptions are currently unavailable.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().assertIsNotEnabled()
    }

    @Test fun backReturnsToMeAndBusyPurchaseDisablesAction() {
        var backs = 0
        composeRule.setContent {
            AchatTheme { SubscriptionScreen(plans, false, null, {}, { backs++ }, {}, purchaseBusy = true) }
        }
        composeRule.onNodeWithContentDescription("Back to Me").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, backs) }
        composeRule.onNodeWithText("PROCESSING…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("CONTINUE").performScrollTo().assertIsNotEnabled()
    }
}
