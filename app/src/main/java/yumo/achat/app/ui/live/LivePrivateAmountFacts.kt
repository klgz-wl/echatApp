package yumo.achat.app.ui.live

/** Receipt of the original completed upfront debit; authorization extensions are not charges. */
internal class LivePrivateAmountFacts(
    val sessionId: String,
    val requestId: String,
    val prepay: Long,
    val context: Map<String,Any> = emptyMap(),
    val snapshot: yumo.achat.core.wallet.WalletDebitSnapshot? = null,
) {
    private var delivered = false
    val consumeId: String get() = liveRequestId("$requestId:$sessionId:prepay")
    fun pending(): List<Map<String, Any>> = if (delivered || snapshot == null) emptyList() else listOf(mapOf(
        "minute_index" to 0L, "charge_coin" to snapshot!!.chargedAmount, "cost_coin" to snapshot.chargedAmount,
        "debit_confirmed" to true,
        "charge_result" to "success", "consume_id" to consumeId, "request_id" to requestId,
        "live_session_id" to sessionId, "room_type" to "private",
    ) + snapshot!!.properties())
    fun acknowledge() { delivered = true }
    fun dump(): String = org.json.JSONObject().put("version",3).put("session",sessionId)
        .put("request",requestId).put("prepay",prepay).put("delivered",delivered)
        .put("snapshot",snapshot?.toJson()).put("context",org.json.JSONObject(context)).toString()
    companion object {
        fun restore(raw: String, session: String): LivePrivateAmountFacts? = runCatching {
            val value = org.json.JSONObject(raw)
            // Legacy renewal ledgers cannot prove a new upfront receipt.
            require(value.getInt("version") in 2..3 && value.getString("session") == session)
            val amount = value.getLong("prepay"); require(amount >= 0)
            val rawContext=value.optJSONObject("context")
            val context=buildMap<String,Any>{rawContext?.keys()?.forEach{key->rawContext.opt(key)?.let{if(it is String || it is Number || it is Boolean)put(key,it)}}}
            LivePrivateAmountFacts(session,value.getString("request"),amount,context,
                yumo.achat.core.wallet.WalletDebitSnapshot.fromJson(value.optJSONObject("snapshot"))).also {
                it.delivered = value.getBoolean("delivered")
            }
        }.getOrNull()
    }
}

internal fun liveBalanceRunout(reason: String): Boolean = reason in setOf(
    "insufficient_funds", "insufficient_balance", "balance_insufficient")

/** Shared by the live callback and cold recovery; only an original completed intent creates a receipt. */
internal fun recordLivePrivateAmount(
    store: LiveOperationStore, prefix: String, session: String, analytics: LiveAnalytics,
    context: Map<String, Any>, original: org.json.JSONObject? = null,
    quote: org.json.JSONObject? = null, completedSession: org.json.JSONObject? = null,
    debitData: org.json.JSONObject? = null,
): LivePrivateAmountFacts? = runCatching {
    val key="$prefix:amount:$session"
    var facts=store.read(key)?.let{LivePrivateAmountFacts.restore(it,session)}
    val snapshot=yumo.achat.core.wallet.WalletDebitSnapshot.fromJson(debitData)
    if(facts==null && original!=null && completedSession!=null && snapshot!=null) {
        val parsed=yumo.achat.core.live.LiveParsers.session(completedSession)
        require(parsed.id==session)
        facts=LivePrivateAmountFacts(session,liveRequestId(original.getString("idempotency_key")),snapshot.chargedAmount,context.filterKeys{it !in setOf("gift_cost","cost_coin","diamond_cost","time_cost")},snapshot)
        store.save(key,facts.dump())
    }
    facts?.let{receipt->receipt.pending().forEach{fact->
        if(analytics.eventAccepted("live_private_room_period_charge",receipt.context+fact,"private_upfront:${fact["consume_id"]}")){
            receipt.acknowledge();store.save(key,receipt.dump())
        }
    }}
    facts
}.getOrNull()
