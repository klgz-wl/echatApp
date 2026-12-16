package yumo.achat.app.ui.live

/** Immutable original consumption context; quote is required coins, never an actual debit. */
internal data class LiveRechargeContext(val scene: String, val need: Long, val wallet: Long?) {
    init { require(scene in setOf("public_gift","enter_private_room","private_gift") && need >= 0 && (wallet == null || wallet >= 0)) }
    fun check():Map<String,Any>? = wallet?.let { mapOf("scene_type" to scene,"need_coin" to need,"user_coin" to it,
        "coin_balance_status" to if(it >= need) "sufficient" else "insufficient") }
    fun redirect():Map<String,Any> = buildMap {
        put("scene_type",scene);put("need_coin",need)
        wallet?.takeIf { it < need }?.let { put("gap_coin",need-it) }
    }
}
