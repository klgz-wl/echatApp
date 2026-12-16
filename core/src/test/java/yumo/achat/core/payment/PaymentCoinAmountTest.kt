package yumo.achat.core.payment

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.wallet.CoinProduct

class PaymentCoinAmountTest {
    @Test fun `eligible promotion replaces regular bonus and invalid amounts stay unknown`() {
        val product = CoinProduct("p", "diamond", "Coins", 1.0, coins = 100, bonus = 10,
            firstBuyBonus = 80, firstBuyPromotion = true)
        assertEquals(180L, product.orderCoinAmount)
        assertEquals(110L, product.copy(firstBuyPromotion = false).orderCoinAmount)
        assertEquals(100L, product.copy(firstBuyBonus = null).orderCoinAmount)
        assertNull(product.copy(coins = null).orderCoinAmount)
        assertNull(product.copy(coins = -1).orderCoinAmount)
        assertNull(product.copy(firstBuyBonus = -1).orderCoinAmount)
        assertNull(product.copy(coins = Long.MAX_VALUE).orderCoinAmount)
    }

    @Test fun `quantity snapshot persists with owner and legacy JSON stays unknown`() {
        val json = Json { encodeDefaults = true }
        val record = PaymentRecord("key", "owner", "product", "store", productType = "diamond", originalCoinAmount = 180)
        val restored = json.decodeFromString<PaymentRecord>(json.encodeToString(record))
        assertEquals(record, restored)
        assertNull(restored.fulfilledCoinAmount)
        assertEquals(180L, restored.copy(stage = PaymentStage.SUCCESS).fulfilledCoinAmount)
        assertNull(restored.copy(stage = PaymentStage.SUCCESS, productType = "membership").fulfilledCoinAmount)
        val legacy = json.decodeFromString<PaymentRecord>("""{"key":"old","userId":"owner","productId":"product","source":"store","stage":"SUCCESS"}""")
        assertNull(legacy.originalCoinAmount)
        assertNull(legacy.fulfilledCoinAmount)
    }
}
