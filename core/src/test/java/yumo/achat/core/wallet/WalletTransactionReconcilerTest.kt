package yumo.achat.core.wallet

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.AchatBackendParsers
import yumo.achat.core.backend.WalletTransaction

class WalletTransactionReconcilerTest {
    private val request = WalletTransactionRequest("owner", "payment_order", "order", "income", "purchase")
    private fun row(id: String = "tx", amount: Int = 30) = WalletTransaction(
        id, "income", amount, null, "purchase", "old-time", 95, "order", "payment_order",
        balanceBefore = 65, userId = "owner",
    )
    private fun match(rows: List<WalletTransaction>, req: WalletTransactionRequest = request) =
        WalletTransactionReconciler.reconcile(rows, req, complete = true)

    @Test fun `duplicates dedupe but multiple and conflicting IDs are ambiguous`() {
        assertEquals(30L, match(listOf(row(), row()))!!.signedAmount)
        assertNull(match(listOf(row(), row("other"))))
        assertNull(match(listOf(row(), row(amount = 31))))
    }

    @Test fun `ownership reference direction category and amount must be verified`() {
        listOf(
            row().copy(userId = "foreign"), row().copy(relatedId = "another"),
            row().copy(relatedType = "gift"), row().copy(type = "expense"),
            row().copy(category = "reward"), row().copy(hasAmount = false),
            row().copy(id = ""),
        ).forEach { assertNull(match(listOf(it))) }
        assertNull(match(listOf(row().copy(appId = "foreign")), request.copy(ownerAppId = "app")))
        assertNull(WalletTransactionReconciler.reconcile(listOf(row()), request))
    }

    @Test fun `direction controls signed amounts and balances are transaction specific`() {
        assertEquals(30L, match(listOf(row(amount = -30)))!!.signedAmount)
        val expense = row(amount = Int.MIN_VALUE).copy(type = "expense", category = "gift")
        val result = match(listOf(expense), request.copy(direction = "expense", category = "gift"))!!
        assertEquals(-2147483648L, result.signedAmount)
        assertEquals(65, result.balanceBefore)
        assertEquals(95, result.balanceAfter)
        assertEquals("old-time", result.transaction.createdAt)
        assertEquals(0L, match(listOf(row(amount = 0)))!!.signedAmount)
    }

    @Test fun `missing transaction array is not proof of an empty page`() {
        assertFalse(AchatBackendParsers.parseWalletTransactionPage("""{"data":{}}""").valid)
        val empty = AchatBackendParsers.parseWalletTransactionPage("""{"data":{"items":[]}}""")
        assertTrue(empty.valid)
        assertTrue(empty.transactions.isEmpty())
    }

    @Test fun `parser preserves actual fields and rejects unavailable invalid or overflowing amounts`() {
        listOf("null", "\"bad\"", "\"12\"", "1.2", "2147483648", "true").forEach { amount ->
            val parsed = AchatBackendParsers.parseWalletTransactions(
                """{"data":{"items":[{"id":"tx","amount":$amount,"balance_after":"bad"}]}}""",
            ).single()
            assertFalse(parsed.hasAmount)
            assertNull(parsed.balanceAfter)
        }
        val parsed = AchatBackendParsers.parseWalletTransactions(
            """{"data":{"items":[{"id":"tx","amount":0,"balance_before":10,"balance_after":10,"sub_category":"diamond_purchase","user_id":"owner","app_id":"app"}]}}""",
        ).single()
        assertTrue(parsed.hasAmount)
        assertEquals(10, parsed.balanceBefore)
        assertEquals("owner", parsed.userId)
        assertEquals("app", parsed.appId)
        assertEquals("diamond_purchase", parsed.subCategory)
    }
}
