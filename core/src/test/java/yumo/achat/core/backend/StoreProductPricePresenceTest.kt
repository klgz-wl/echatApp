package yumo.achat.core.backend

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class StoreProductPricePresenceTest {
    private fun parse(extra: String) = AchatBackendParsers.parseStoreCatalog(
        """{"data":{"products":[{"id":"pack","type":"diamond","value":100,"price":3.99,$extra}]}}"""
    ).products.single()

    @Test fun `missing or null promotional and original prices remain absent`() {
        val missing = parse("\"is_first_buy_promotion\":true")
        assertNull(missing.firstBuyPrice); assertNull(missing.originalPrice)
        val explicit = parse("\"first_buy_price\":null,\"original_price\":null")
        assertNull(explicit.firstBuyPrice); assertNull(explicit.originalPrice)
    }
    @Test fun `actual zero price remains zero while malformed price is unavailable`() {
        val zero = parse("\"first_buy_price\":0,\"original_price\":3.99")
        assertEquals(BigDecimal.ZERO, zero.firstBuyPrice)
        assertEquals(BigDecimal("3.99"), zero.originalPrice)
        assertNull(parse("\"first_buy_price\":\"invalid\",\"original_price\":\"invalid\"").firstBuyPrice)
    }
}
