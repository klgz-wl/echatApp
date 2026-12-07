package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.billing.CoinPurchaseState
import yumo.achat.core.billing.CoinPurchaseStatus
import yumo.achat.core.payment.*

class TopUpReleasedOrderPresentationTest {
    private fun unknown() = PaymentViewState("epoch", PaymentRecord(
        "old-key", "user", "coins", "main", orderId = "old-order", productType = "diamond",
        stage = PaymentStage.UNCERTAIN, officialResultUnconfirmed = true, error = "payment_unconfirmed",
        initialized = InitializedPayment("old-order", "official", "google_play", "sdk"),
    ))

    @Test fun changedAmountDoesNotShowOriginalErrorButOriginalRemainsCheckable() {
        val original = unknown()
        val checkout = original.toTopUpCheckoutState(CoinPurchaseState()) as TopUpCheckoutState.Failed
        assertTrue(checkout.recoverable)
        val changed = visibleTopUpPaymentState(original, "other")
        assertNull(changed.record)
        assertEquals(TopUpCheckoutState.Idle, changed.toTopUpCheckoutState(CoinPurchaseState()))
        assertEquals(original.record, visibleTopUpPaymentState(original, "coins").record)
        assertFalse(shouldAdoptPaymentProduct("old-key", original, locked = false))
    }

    @Test fun releasedSameAmountHasNoOldErrorOrCheckoutWhileStoreEvidenceStillStaysVisible() {
        val original = unknown()
        val released = original.copy(record = original.record!!.copy(selectionReleased = true))
        assertNull(visibleTopUpPaymentState(released, "coins").record)
        assertEquals(TopUpCheckoutState.Idle,
            visibleTopUpPaymentState(released, "coins").toTopUpCheckoutState(CoinPurchaseState()))
        for (pending in listOf(false, true)) {
            val record = original.record!!.copy(
                stage = if (pending) PaymentStage.OFFICIAL_LAUNCHED else PaymentStage.AWAITING_FULFILLMENT,
                officialResultUnconfirmed = false, officialPurchasePending = pending, error = null,
            )
            val state = original.copy(record = record)
            val purchase = CoinPurchaseState("epoch", if (pending) CoinPurchaseStatus.PENDING else CoinPurchaseStatus.AWAITING_FULFILLMENT)
            val visible = visibleTopUpPaymentState(state, "other")
            assertEquals(record, visible.record)
            assertTrue(locksTopUpProductSelection(state, purchase, "user"))
            assertTrue(visible.toTopUpCheckoutState(purchase) is TopUpCheckoutState.AwaitingPayment)
        }
    }
}
