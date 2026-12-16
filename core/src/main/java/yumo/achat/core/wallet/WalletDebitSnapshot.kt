package yumo.achat.core.wallet

import org.json.JSONObject

/** Original atomic wallet debit, never a current-wallet or price snapshot. */
data class WalletDebitSnapshot private constructor(
    val balanceBefore: Long,
    val chargedAmount: Long,
    val balanceAfter: Long,
) {
    fun properties(): Map<String, Any> = mapOf(
        "balance_before" to balanceBefore, "charged_amount" to chargedAmount, "balance_after" to balanceAfter)
    fun toJson(): JSONObject = JSONObject().put("balance_before",balanceBefore)
        .put("charged_amount",chargedAmount).put("balance_after",balanceAfter)
    companion object {
        fun fromFields(before: Long?, amount: Long?, after: Long?): WalletDebitSnapshot? {
            if(before==null || amount==null || after==null || before<0 || amount<0 || after<0 || before<amount || before-amount!=after)return null
            return WalletDebitSnapshot(before,amount,after)
        }
        fun fromJson(data: JSONObject?): WalletDebitSnapshot? = runCatching {
            fun integer(key:String):Long? = (data?.opt(key) as? Number)?.toString()?.toLongOrNull()
            fromFields(integer("balance_before"),integer("charged_amount"),integer("balance_after"))
        }.getOrNull()
    }
}
