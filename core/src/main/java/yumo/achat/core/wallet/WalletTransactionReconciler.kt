package yumo.achat.core.wallet

import yumo.achat.core.backend.WalletTransaction
import kotlin.math.abs

data class WalletTransactionRequest(
    val ownerUserId: String,
    val relatedType: String,
    val relatedId: String,
    val direction: String,
    val category: String,
    val ownerAppId: String? = null,
    val subCategory: String? = null,
)

data class WalletTransactionMatch(
    val transaction: WalletTransaction,
    val signedAmount: Long,
    val balanceBefore: Int?,
    val balanceAfter: Int?,
)

/** Optional enrichment only. Callers retain the original request owner and business result.
 * A match describes this transaction's balance, never the wallet's current balance.
 * Callers must obtain complete results for the exact reference before reconciling.
 */
object WalletTransactionReconciler {
    fun reconcile(
        transactions: List<WalletTransaction>,
        request: WalletTransactionRequest,
        complete: Boolean = false,
    ): WalletTransactionMatch? {
        if (!complete || request.ownerUserId.isBlank() || request.relatedType.isBlank() ||
            request.relatedId.isBlank() || request.category.isBlank() ||
            request.direction !in setOf("income", "expense")
        ) return null
        // Conflicting copies of an ID cannot be resolved by choosing a page or timestamp.
        val groups = transactions.groupBy { it.id }
        val candidates = groups.values.filter { rows ->
            rows.any { it.relatedId == request.relatedId && it.relatedType == request.relatedType }
        }
        if (candidates.any { it.distinct().size != 1 }) return null
        val matches = candidates.map { it.first() }.filter {
            it.id.isNotBlank() && it.type == request.direction && it.category == request.category &&
                (it.userId == null || it.userId == request.ownerUserId) &&
                (request.ownerAppId == null || it.appId == null || it.appId == request.ownerAppId) &&
                (request.subCategory == null || it.subCategory == request.subCategory)
        }
        val row = matches.singleOrNull()?.takeIf { it.hasAmount } ?: return null
        val magnitude = abs(row.amount.toLong())
        return WalletTransactionMatch(
            row,
            if (request.direction == "expense") -magnitude else magnitude,
            row.balanceBefore,
            row.balanceAfter,
        )
    }
}
