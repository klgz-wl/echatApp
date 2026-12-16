package yumo.achat.core.wallet

import kotlinx.coroutines.CancellationException
import yumo.achat.core.backend.WalletTransaction
import yumo.achat.core.backend.WalletTransactionEvidence
import yumo.achat.core.backend.WalletTransactionPage

/** Optional evidence collection retains usable rows when a later page is unavailable. */
internal suspend fun collectWalletTransactionEvidence(
    ownerUserId: String,
    ownerEpoch: String,
    pageSize: Int,
    maxPages: Int,
    checkOwner: suspend () -> Unit,
    loadPage: suspend (Int, Int) -> WalletTransactionPage,
): WalletTransactionEvidence {
    require(pageSize in 1..100 && maxPages in 1..100)
    val rows = mutableListOf<WalletTransaction>()
    val seen = mutableSetOf<String>()
    fun evidence(complete: Boolean) = WalletTransactionEvidence(rows.toList(), complete, ownerUserId, ownerEpoch)
    for (page in 1..maxPages) {
        checkOwner()
        val result = try {
            loadPage(page, pageSize)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            checkOwner()
            return evidence(false)
        }
        checkOwner()
        if (!result.valid) return evidence(false)
        if (result.transactions.isEmpty()) return evidence(true)
        rows += result.transactions
        // Overlapping pages cannot establish a complete scan.
        if (result.transactions.any { it.id.isBlank() || !seen.add(it.id) }) return evidence(false)
    }
    return evidence(false)
}
