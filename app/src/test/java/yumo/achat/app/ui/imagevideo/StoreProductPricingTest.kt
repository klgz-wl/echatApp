package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import yumo.achat.core.backend.AchatBackendParsers
import yumo.achat.core.backend.StoreUserInfo

class StoreProductPricingTest {
    private val firstUser = StoreUserInfo(0, false, false)
    private val returningUser = StoreUserInfo(0, true, false)
    private fun product(extra: String = "") = AchatBackendParsers.parseStoreCatalog(
        """{"data":{"products":[{"id":"pack-100","name":"100","type":"diamond","value":100,"currency":"USD","price":3.99,"original_price":3.99,"is_first_buy_promotion":true,"third_party_product_id":"yumo_pack_100"$extra}]}}"""
    ).products.single()
    @Test fun `missing first buy price uses original price for UI and exact purchase quote`() {
        val product = product()
        assertEquals(BigDecimal("3.99"), product.effectiveCatalogPrice(firstUser))
        assertTrue(product.canDisplayForPurchase(firstUser))
        val quote = product.toCoinProductForPurchase(firstUser)
        assertEquals(3.99, quote.displayPrice!!, 0.0)
        assertEquals("yumo_pack_100", quote.playProductId)
        assertEquals(100L, quote.coins)
        assertNull(quote.firstBuyPrice)
        assertEquals("$3.99",product.toCreditPackPresentation(firstUser,0,java.util.Locale.US).price)
    }
    @Test fun `explicit promotional zero is preserved and absent original never falls back to price`() {
        val free = product(",\"first_buy_price\":0")
        assertEquals(BigDecimal.ZERO, free.effectiveCatalogPrice(firstUser))
        assertEquals(0.0, free.toCoinProductForPurchase(firstUser).displayPrice!!, 0.0)
        val absent = product().copy(originalPrice = null)
        assertNull(absent.effectiveCatalogPrice(firstUser))
        assertFalse(absent.canDisplayForPurchase(firstUser))
        assertFalse(absent.toCoinProductForPurchase(firstUser).canDisplay)
    }
    @Test fun `returning or unknown buyer uses original even if cheaper generic price supplied`() {
        val product = product(",\"first_buy_price\":1.99").copy(price = BigDecimal("0.01"))
        assertEquals(BigDecimal("3.99"), product.effectiveCatalogPrice(returningUser))
        assertEquals(BigDecimal("3.99"), product.effectiveCatalogPrice(null))
        assertEquals(3.99, product.toCoinProductForPurchase(returningUser).displayPrice!!, 0.0)
    }
}
