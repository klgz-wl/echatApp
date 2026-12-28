package yumo.achat.core.billing

import org.junit.Assert.*
import org.junit.Test

class SubscriptionThirdPartyPolicyTest {
    @Test fun callbacksRequireFrozenCheckoutAndAccountAndEntryIdentity() {
        assertTrue(subscriptionCallbackCurrent("a","a","epoch","epoch",1,1))
        assertFalse(subscriptionCallbackCurrent("a","b","epoch","epoch",1,1))
        assertFalse(subscriptionCallbackCurrent("a","a","old","new",1,1))
        assertFalse(subscriptionCallbackCurrent("a","a","epoch","epoch",1,3))
    }
    @Test fun authoritativeInitializeFailuresCannotBecomeUnknownCheckoutFailures() {
        for (reason in listOf("PAYMENT_PAID_AWAITING_FULFILLMENT","PAYMENT_QUOTE_REFRESH_REQUIRED"))
            assertFalse(subscriptionInitializeAllowsFallback(yumo.achat.core.payment.PaymentFailure.Http(409,reason)))
        for(status in listOf(401,403)) assertFalse(subscriptionInitializeAllowsFallback(yumo.achat.core.payment.PaymentFailure.Http(status,null)))
        assertTrue(subscriptionInitializeAllowsFallback(java.io.IOException()))
    }

    @Test fun explicitCancellationAndCheckoutTimeoutSuppressEvenLateFailures() {
        for (exit in listOf("user_cancel", "timeout")) {
            assertFalse(subscriptionMayContinueToOfficial("third_party", exit, "checkout_failed", false))
            assertFalse(subscriptionMayContinueToOfficial("third_party", exit, "page_error", false))
        }
    }
    @Test fun pendingPollingAndLifecycleDoNotAuthorizeAnotherPurchase() {
        for (reason in listOf("pending", "poll_error", "foreground", "timeout", "user_cancel")) {
            assertFalse(subscriptionMayContinueToOfficial("third_party", null, reason, false))
        }
        assertTrue(subscriptionMayContinueToOfficial("third_party", null, "checkout_failed", false))
        assertTrue(subscriptionMayContinueToOfficial("third_party", null, "page_error", false))
    }
    @Test fun legacyPersistenceAndSuppressionSurviveUpgradeAndRestart() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val legacy = json.decodeFromString<SubscriptionOrder>(
            """{"owner":"user","productId":"vip","sku":"monthly","period":"P1M","requestId":"original"}""")
        assertNull(legacy.paymentPreference)
        assertNull(legacy.initialized)
        val exited = legacy.copy(paymentPreference = "third_party", checkoutExitReason = "timeout", fallbackRequestId = "frozen-request")
        val restored = json.decodeFromString<SubscriptionOrder>(
            json.encodeToString(SubscriptionOrder.serializer(), exited))
        assertFalse(subscriptionMayContinueToOfficial("third_party", restored.checkoutExitReason, "checkout_failed", false))
        assertEquals("frozen-request", restored.fallbackRequestId)
    }
    @Test fun leavingAndReenteringDoesNotReviveAStaleAutomaticLaunch() {
        assertTrue(subscriptionPresentationCurrent(1, 1, true))
        assertFalse(subscriptionPresentationCurrent(1, 2, false))
        assertFalse(subscriptionPresentationCurrent(1, 3, true))
    }
    @Test fun paidAndOfficialAttemptsNeverContinue() {
        assertFalse(subscriptionMayContinueToOfficial("third_party", null, "checkout_failed", true))
        assertFalse(subscriptionMayContinueToOfficial("official", null, "page_error", false))
    }
}
