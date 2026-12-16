package yumo.achat.core.wallet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.WalletTransaction
import yumo.achat.core.backend.WalletTransactionPage
import java.io.IOException

class WalletTransactionEvidenceCollectorTest {
    private val row = WalletTransaction("tx", "income", 10, null, "purchase", "", 20, "order", "payment_order")
    private fun page(vararg rows: WalletTransaction) = WalletTransactionPage(rows.toList(), true)

    @Test fun `second page failure retains first page without claiming completeness`() = runBlocking {
        val requested = mutableListOf<Int>()
        val result = collectWalletTransactionEvidence("owner", "epoch", 20, 10, {}, { index, size ->
            requested += index
            assertEquals(20, size)
            if (index == 1) page(row) else throw IOException("unavailable")
        })
        assertEquals(listOf(1, 2), requested)
        assertEquals(listOf(row), result.transactions)
        assertFalse(result.complete)
        assertEquals("owner", result.ownerUserId)
        assertEquals("epoch", result.ownerEpoch)
    }

    @Test fun `short page continues until valid empty page proves completeness`() = runBlocking {
        val requested = mutableListOf<Int>()
        val result = collectWalletTransactionEvidence("owner", "epoch", 20, 10, {}, { index, _ ->
            requested += index
            if (index == 1) page(row) else page()
        })
        assertEquals(listOf(1, 2), requested)
        assertTrue(result.complete)
        assertEquals(listOf(row), result.transactions)
    }

    @Test fun `overlap cap and malformed list remain incomplete`() = runBlocking {
        val overlap = collectWalletTransactionEvidence("owner", "epoch", 20, 10, {}, { _, _ -> page(row) })
        assertFalse(overlap.complete)
        assertEquals(2, overlap.transactions.size)
        val cap = collectWalletTransactionEvidence("owner", "epoch", 20, 1, {}, { _, _ -> page(row) })
        assertFalse(cap.complete)
        assertEquals(listOf(row), cap.transactions)
        val malformed = collectWalletTransactionEvidence("owner", "epoch", 20, 10, {}, { _, _ ->
            WalletTransactionPage(emptyList(), false)
        })
        assertFalse(malformed.complete)
    }

    @Test fun `cancellation is propagated without returning optional evidence`() = runBlocking {
        try {
            collectWalletTransactionEvidence("owner", "epoch", 20, 10, {}, { _, _ ->
                throw CancellationException("cancelled")
            })
            fail("Cancellation must propagate")
        } catch (expected: CancellationException) {
            assertEquals("cancelled", expected.message)
        }
    }

    @Test fun `owner change while loading or handling failure cannot return foreign evidence`() = runBlocking {
        for (failure in listOf(false, true)) {
            var current = true
            try {
                collectWalletTransactionEvidence("owner", "epoch", 20, 10,
                    checkOwner = { if (!current) throw CancellationException("owner changed") },
                    loadPage = { _, _ ->
                        current = false
                        if (failure) throw IOException("unavailable")
                        page(row)
                    },
                )
                fail("Owner changes must propagate")
            } catch (expected: CancellationException) {
                assertEquals("owner changed", expected.message)
            }
        }
    }
}
