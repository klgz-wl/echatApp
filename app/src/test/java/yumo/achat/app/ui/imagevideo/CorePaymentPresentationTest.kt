package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import yumo.achat.core.payment.PaymentRecord
import yumo.achat.core.payment.PaymentStage
import yumo.achat.core.payment.PaymentViewState

class CorePaymentPresentationTest {
    @Test fun `expired terminal failure does not follow another amount`() {
        val record = PaymentRecord("old", "user", "coins100", "main", orderId = "old-order",
            productType = "diamond", stage = PaymentStage.FAILED, error = "payment_expired",
            initialized = yumo.achat.core.payment.InitializedPayment("old-order", "third_party", "payu_web", "webview"))
        val state = PaymentViewState("epoch", record)
        assertTrue(canStartFreshAfterFailedPayment(state))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(busy = true)))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(storageFailed = true)))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(checkoutVisible = true)))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(record = record.copy(officialPurchasePending = true))))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(record = record.copy(stage = PaymentStage.AWAITING_FULFILLMENT))))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(record = record.copy(stage = PaymentStage.CHECKOUT))))
        assertFalse(canStartFreshAfterFailedPayment(state.copy(record = record.copy(productType = "membership"))))
        org.junit.Assert.assertNull(visibleTopUpPaymentState(state, "coins200").record)
        org.junit.Assert.assertEquals(record, visibleTopUpPaymentState(state, "coins100").record)
    }
    @Test fun `unknown official result unlocks amount selection and explicit new payment`() {
        val record = PaymentRecord("old", "user", "coins100", "main", orderId = "old-order",
            productType = "diamond", stage = PaymentStage.UNCERTAIN,
            officialResultUnconfirmed = true, error = "payment_unconfirmed",
            initialized = yumo.achat.core.payment.InitializedPayment("old-order", "official", "google_play", "sdk"))
        val state = PaymentViewState("epoch", record)
        val presentation = corePaymentPresentation(state)
        assertFalse(presentation.locksProductSelection)
        assertTrue(presentation.canStartPurchase)
        assertTrue(presentation.canRetry)
        assertFalse(shouldAdoptPaymentProduct("different-key", state, locked = false))
        assertTrue(locksTopUpProductSelection(state,
            yumo.achat.core.billing.CoinPurchaseState("epoch", yumo.achat.core.billing.CoinPurchaseStatus.BUSY), "user"))
        val pending = state.copy(record = record.copy(officialPurchasePending = true))
        assertTrue(locksTopUpProductSelection(pending,
            yumo.achat.core.billing.CoinPurchaseState("epoch", yumo.achat.core.billing.CoinPurchaseStatus.PENDING), "user"))
    }
    @Test fun `new amount hides old order identity and retry error`() {
        val record=PaymentRecord("old","user","coins100","main",orderId="old-order",productType="diamond",stage=PaymentStage.UNCERTAIN,officialResultUnconfirmed=true,error="payment_unconfirmed")
        val state=PaymentViewState("epoch",record)
        org.junit.Assert.assertNull(visibleTopUpPaymentState(state,"coins200").record)
        org.junit.Assert.assertEquals(record,visibleTopUpPaymentState(state,"coins100").record)
        org.junit.Assert.assertNull(visibleTopUpPaymentState(state.copy(record=record.copy(selectionReleased=true)),"coins100").record)
    }
    @Test fun `cancelled order refresh cannot overwrite manually selected amount`() {
        val record = PaymentRecord("old", "user", "coins100", "main", orderId = "old-order",
            stage = PaymentStage.CLOSED, officialCheckoutReleased = true,
            initialized = yumo.achat.core.payment.InitializedPayment("old-order", "official", "google_play", "sdk",
                yumo.achat.core.payment.PaymentSdkParams("sku")))
        assertFalse(shouldAdoptPaymentProduct("old", PaymentViewState("epoch", record), locked = false))
        val next = record.copy(key = "new", stage = PaymentStage.CREATING, officialCheckoutReleased = false)
        assertTrue(shouldAdoptPaymentProduct("old", PaymentViewState("epoch", next), locked = true))
    }
    @Test fun `explicitly cancelled official checkout releases selection and allows new purchase`() {
        val record = PaymentRecord("key", "user", "coins", "main", orderId = "order",
            stage = PaymentStage.CLOSED, officialCheckoutReleased = true,
            initialized = yumo.achat.core.payment.InitializedPayment("order", "official", "google_play", "sdk",
                yumo.achat.core.payment.PaymentSdkParams("sku")))
        val presentation = corePaymentPresentation(PaymentViewState("epoch", record))
        assertFalse(presentation.locksProductSelection)
        assertTrue(presentation.canStartPurchase)
        assertFalse(presentation.canRetry)
    }
    @Test
    fun `active core payment locks product selection`() {
        val activeStages = listOf(
            PaymentStage.CREATING,
            PaymentStage.INITIALIZING,
            PaymentStage.OFFICIAL_READY,
            PaymentStage.OFFICIAL_LAUNCHED,
            PaymentStage.CHECKOUT,
            PaymentStage.VERIFYING,
            PaymentStage.AWAITING_FULFILLMENT,
            PaymentStage.UNCERTAIN,
            PaymentStage.OFFICIAL_CONSUMED,
        )

        activeStages.forEach { stage ->
            assertTrue(corePaymentPresentation(state(stage)).locksProductSelection)
        }
        listOf(PaymentStage.CLOSED, PaymentStage.TIMED_OUT).forEach { stage ->
            assertTrue(corePaymentPresentation(state(stage)).locksProductSelection)
        }
        listOf(PaymentStage.FAILED, PaymentStage.SUCCESS).forEach { stage ->
            assertFalse(corePaymentPresentation(state(stage)).locksProductSelection)
        }
    }

    @Test
    fun `terminal order with order id can start a fresh purchase`() {
        listOf(PaymentStage.FAILED, PaymentStage.ACCESS_DENIED).forEach { stage ->
            val presentation = corePaymentPresentation(state(stage, orderId = "order"))

            assertFalse(presentation.locksProductSelection)
            assertFalse(presentation.canRetry)
            assertTrue(presentation.canStartPurchase)
        }
    }

    @Test
    fun `initialization backend error retries the same purchase`() {
        val presentation = corePaymentPresentation(
            state(
                stage = PaymentStage.INITIALIZING,
                orderId = "order",
                error = "initialize_failed",
            ),
        )

        assertTrue(presentation.locksProductSelection)
        assertTrue(presentation.canRetry)
        assertFalse(presentation.canStartPurchase)
    }

    @Test
    fun `same pack retries fresh after Play preparation failed before launch`() {
        val state = PaymentViewState(
            epoch = "epoch",
            record = PaymentRecord(
                key = "key", userId = "user", productId = "pack", source = "main", orderId = "order",
                productType = "diamond", stage = PaymentStage.OFFICIAL_READY,
                initialized = yumo.achat.core.payment.InitializedPayment("order", "official", "google_play", "sdk"),
                error = "official_preparation_failed", officialLaunchRequiresUserAction = true,
                officialPreparationStage = "BILLING_INITIALIZATION", officialPreparationCode = 3,
            ),
        )
        assertTrue(shouldStartFreshOfficialPreparation(state, "pack"))
        assertFalse(shouldStartFreshOfficialPreparation(state, "other"))
        assertFalse(shouldStartFreshOfficialPreparation(state.copy(record = state.record!!.copy(
            officialSdkLaunchAccepted = true,
        )), "pack"))
        assertFalse(shouldStartFreshOfficialPreparation(state.copy(record = state.record!!.copy(
            officialPurchasePending = true,
        )), "pack"))
    }

    @Test
    fun `active stage with visible error cannot replace an unconfirmed purchase`() {
        listOf(
            PaymentStage.CREATING,
            PaymentStage.INITIALIZING,
            PaymentStage.OFFICIAL_READY,
            PaymentStage.OFFICIAL_LAUNCHED,
            PaymentStage.CHECKOUT,
            PaymentStage.VERIFYING,
            PaymentStage.AWAITING_FULFILLMENT,
            PaymentStage.UNCERTAIN,
            PaymentStage.OFFICIAL_CONSUMED,
        ).forEach { stage ->
            val presentation = corePaymentPresentation(
                state(
                    stage = stage,
                    orderId = "order",
                    error = "payment_channel_unavailable",
                ),
            )

            assertTrue(presentation.locksProductSelection)
            assertTrue(presentation.canRetry)
            assertFalse(presentation.canStartPurchase)
        }
    }

    @Test
    fun `unknown creation remains locked and offers same request retry`() {
        val presentation = corePaymentPresentation(
            state(
                stage = PaymentStage.UNCERTAIN,
                orderId = null,
                error = "order_unknown",
            ),
        )

        assertTrue(presentation.locksProductSelection)
        assertTrue(presentation.canRetry)
        assertFalse(presentation.canStartPurchase)
    }

    private fun state(
        stage: PaymentStage,
        orderId: String? = "order",
        error: String? = null,
    ) = PaymentViewState(
        epoch = "epoch",
        record = PaymentRecord(
            key = "key",
            userId = "user",
            productId = "pack",
            source = "main",
            orderId = orderId,
            stage = stage,
            error = error,
        ),
    )
}
