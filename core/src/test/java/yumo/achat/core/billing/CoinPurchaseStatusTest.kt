package yumo.achat.core.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class CoinPurchaseStatusTest {
    @Test
    fun `accepted Play purchase is distinct from a store pending payment`() {
        assertEquals(
            "AWAITING_FULFILLMENT",
            resolvedCoinPurchaseStatus(
                ConsumablePurchaseResult.Success("product"),
                backendOwnedFulfillment = true,
            ).name,
        )
        assertEquals(CoinPurchaseStatus.PENDING, resolvedCoinPurchaseStatus(
            ConsumablePurchaseResult.Pending("product"), backendOwnedFulfillment = true,
        ))
        assertEquals(
            CoinPurchaseStatus.COMPLETED,
            resolvedCoinPurchaseStatus(
                ConsumablePurchaseResult.Success("product"),
                backendOwnedFulfillment = false,
            ),
        )
    }

    @Test
    fun `busy and pending purchases block a second purchase`() {
        assertEquals(true, blocksNewCoinPurchase(CoinPurchaseStatus.BUSY))
        assertEquals(true, blocksNewCoinPurchase(CoinPurchaseStatus.PENDING))
        assertEquals(true, blocksNewCoinPurchase(CoinPurchaseStatus.AWAITING_FULFILLMENT))
        assertEquals(false, blocksNewCoinPurchase(CoinPurchaseStatus.COMPLETED))
        assertEquals(false, blocksNewCoinPurchase(CoinPurchaseStatus.FAILED))
    }
    @Test fun `only actual PURCHASED success carries store evidence not cancellation awaiting state`() {
        assertEquals(true,resolvedStorePurchaseConfirmed(ConsumablePurchaseResult.Success("sku")))
        assertEquals(false,resolvedStorePurchaseConfirmed(ConsumablePurchaseResult.Pending("sku")))
        assertEquals(false,resolvedStorePurchaseConfirmed(ConsumablePurchaseResult.InProgress))
        assertEquals(false,resolvedStorePurchaseConfirmed(ConsumablePurchaseResult.Failure(ConsumablePurchaseStage.PURCHASE,"cancelled",BillingResponseCode.CANCELLED)))
        assertEquals(false,CoinPurchaseState(status=CoinPurchaseStatus.AWAITING_FULFILLMENT,sdkLaunchAccepted=true).storePurchaseConfirmed)
    }
}
