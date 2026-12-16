package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoinShopExitAnalyticsTest {
    @Test fun `browsing or definitive failed purchase may abandon shop`() {
        assertTrue(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Idle))
        assertTrue(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Cancelled))
        assertTrue(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Failed("declined")))
    }
    @Test fun `fulfillment is never abandonment even after checkout is acknowledged`() {
        assertFalse(coinShopExitIsCancel(true,false,false,TopUpCheckoutState.Idle))
        assertFalse(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Succeeded("order")))
    }
    @Test fun `busy pending unknown and closing orders are not abandoned payments`() {
        assertFalse(coinShopExitIsCancel(false,true,false,TopUpCheckoutState.Idle))
        assertFalse(coinShopExitIsCancel(false,false,true,TopUpCheckoutState.Failed("network")))
        assertFalse(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.AwaitingPayment(true)))
        assertFalse(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Launching))
        assertFalse(coinShopExitIsCancel(false,false,false,TopUpCheckoutState.Closing))
    }
    @Test fun `recreation retains success but never restores an obsolete serial baseline`() {
        val first=CoinShopVisitProgress(8)
        assertFalse(first.observe(8)) // Prior orders do not belong to this visit.
        val unpurchasedAfterRestart=CoinShopVisitProgress(0, first.observe(8))
        assertFalse(unpurchasedAfterRestart.observe(0))
        assertTrue(unpurchasedAfterRestart.observe(1))
        val purchasedAfterRestart=CoinShopVisitProgress(0, unpurchasedAfterRestart.observe(1))
        assertTrue(purchasedAfterRestart.observe(0))
        assertFalse(CoinShopVisitProgress(1).observe(1)) // New visit starts afresh.
    }
}
