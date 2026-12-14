package yumo.achat.core.analytics

/** The spreadsheet's canonical facts. Projection never makes business requests or guesses debits. */
data class SpreadsheetEvent(val name: String, val parameters: Map<String, Any>, val key: String? = null)

fun analyticsBusinessSource(source: String): String = when {
    source.contains("short") || source.contains("drama") -> "shortdrama"
    source.contains("live") || source.contains("gift") || source.contains("private") -> "live"
    source.contains("video") || source.contains("face_swap") -> "video"
    source.contains("play") || source.contains("character") -> "play"
    source.contains("profile") || source.contains("mine") || source == "main" -> "mine"
    else -> "other"
}

fun spreadsheetPaymentParameters(values: Map<String, Any>, subscription: Boolean): Map<String, Any> = buildMap {
    putAll(values)
    put("pay_type", if (subscription) "subscription" else "coin_package")
    put("pay_channel", if (values["pay_method"] == "google_play") "google_iap" else "third_party")
    put("source", values["source"] ?: values["entry_source"] ?: "unknown")
    values["af_order_id"]?.let { put("order_id", it); put("pay_id", it) }
    values["af_price"]?.let { put("price", it) }
    values["af_currency"]?.let { put("currency", it) }
    values["diamond_amount"]?.let { put("coin_amount", it) }
    values["fail_reason"]?.let { put("error_code", it); put("error_msg", "Payment could not be completed") }
}

/** Only feed authoritative states here. Unknown network/fulfillment results are pending, not fail. */
fun EventTracker.spreadsheetPaymentResult(subscription: Boolean, result: String, values: Map<String, Any>,
    owner: String, identity: String) {
    if (result !in setOf("success", "fail", "cancel", "pending")) return
    runCatching {
        track(if (subscription) "subscribe_pay_result" else "coin_pay_result",
            spreadsheetPaymentParameters(values, subscription) + mapOf("pay_result" to result, "pay_id" to identity),
            owner, "spreadsheet:pay:$identity:$result")
    }
}

fun projectSpreadsheetEvents(name: String, values: Map<String, Any>): List<SpreadsheetEvent> {
    val result = mutableListOf<SpreadsheetEvent>()
    fun add(name: String, p: Map<String, Any>, key: String? = null) { result += SpreadsheetEvent(name, p, key) }
    when (name) {
        "click_package" -> add("coin_package_click", spreadsheetPaymentParameters(values, false))
        "initiate_pay" -> {
            if (values["payment_flow"] in setOf("subscription", "SERVICE", "LEGACY")) {
                val subscription = values["payment_flow"] == "subscription"
                add(if (subscription) "subscribe_pay_start" else "coin_pay_start", spreadsheetPaymentParameters(values, subscription))
            }
        }
        "purchase_success" -> if (values["payment_flow"] != "subscription" && values["stage"] in setOf("fulfilled", "play_consumed")) {
            val id = values["af_order_id"]?.toString()
            if (id != null) add("coin_pay_result", spreadsheetPaymentParameters(values, false) + mapOf("pay_result" to "success", "pay_id" to id), "spreadsheet:pay:$id:success")
        }
    }
    // Include projected canonical cash results, but never recursively project arbitrary events.
    val facts = listOf(SpreadsheetEvent(name, values)) + result.toList()
    for (fact in facts) {
        val p = fact.parameters
        val source = analyticsBusinessSource(p["source"]?.toString().orEmpty())
        when (fact.name) {
            "subscribe_pay_result", "coin_pay_result" -> {
                val id = p["pay_id"]?.toString() ?: continue
                val status = p["pay_result"] ?: continue
                val subscription = fact.name == "subscribe_pay_result"
                val base = buildMap<String, Any> {
                    put("pay_id", id); put("source", source); put("pay_channel", p["pay_channel"] ?: "unknown")
                    // A non-USD quote must never be relabelled USD. Backend normalization is required.
                    if (p["currency"] == "USD") (p["price"] as? Number)?.let { put("pay_amount", it) }
                }
                add("app_pay", base + mapOf("pay_type" to if (subscription) "subscription" else "recharge_coin", "pay_result" to status), "app:pay:$id:$status")
                add(if (subscription) "app_subscription_pay" else "app_coin_recharge", base + buildMap {
                    put(if (subscription) "sub_result" else "recharge_result", status)
                    base["pay_amount"]?.let { put(if (subscription) "sub_amount" else "recharge_amount", it) }
                    p["package_id"]?.let { put("package_id", it) }
                    if (!subscription) {
                        if (status != "success") put("coin_gain", 0)
                        else p["coin_amount"]?.let { put("coin_gain", it) }
                    }
                }, "app:${if (subscription) "sub" else "recharge"}:$id:$status")
            }
            "face_swap_gen_success", "face_swap_gen_fail", "image_gen_success", "image_gen_fail" -> {
                val id = (p["gen_id"] ?: p["task_id"] ?: p["request_id"])?.toString() ?: continue
                val success = fact.name.endsWith("success")
                val image = fact.name.startsWith("image_") || p["modality"] == "image"
                val base = buildMap<String, Any> {
                    put("gen_id", id); put("gen_result", if (success) "success" else "fail"); put("source", source)
                    (p["cost_coin"] ?: p["consume_coin"])?.let { put("cost_coin", it) }
                    if (!image) { if (!success) put("video_seconds", 0) else (p["video_duration"] ?: p["video_seconds"])?.let { put("video_seconds", it) } }
                    p["character_id"]?.let { put("character_id", it) }
                }
                add(if (image) "app_image_generate" else "app_video_generate", base, "app:gen:$id")
                add("app_coin_consume", base + mapOf("consume_id" to id, "consume_type" to if (image) "image_gen" else "video_gen", "consume_result" to if (success) "success" else "fail"), "app:consume:gen:$id")
            }
            "short_ep_unlock_success", "short_ep_unlock_fail" -> {
                val id = (p["unlock_id"] ?: p["request_id"])?.toString() ?: continue
                val status = if (fact.name.endsWith("success")) "success" else "fail"
                val base = buildMap<String, Any> {
                    put("unlock_id", id); put("unlock_result", status); put("source", "shortdrama")
                    listOf("drama_id", "episode_id", "cost_coin").forEach { key -> p[key]?.let { put(key, it) } }
                }
                add("app_drama_unlock", base, "app:unlock:$id:$status")
                add("app_coin_consume", base + mapOf("consume_id" to id, "consume_type" to "drama_unlock", "consume_result" to status), "app:consume:unlock:$id:$status")
            }
            "live_gift_send_success", "live_gift_send_fail", "live_private_room_period_charge" -> {
                val id = (p["consume_id"] ?: p["charge_id"] ?: p["request_id"])?.toString() ?: continue
                val status = if (fact.name.endsWith("fail") || p["charge_result"] == "fail") "fail" else "success"
                val base = buildMap<String, Any> {
                    put("consume_id", id); put("consume_type", if (fact.name == "live_private_room_period_charge") "live_private_room" else "live_gift")
                    put("consume_result", status); put("source", "live")
                    (p["cost_coin"] ?: p["charge_coin"])?.let { put("cost_coin", it) }
                }
                add("app_coin_consume", base, "app:consume:live:$id:$status")
            }
        }
    }
    return result
}
