package yumo.achat.core.analytics

fun spreadsheetBusinessSource(value: Any?): String? = (value as? String)?.takeIf {
    it in setOf("video","image","live","shortdrama","play","mine","other")
}

/** Normalizes a real payment fact; never performs checkout, fulfillment or FX conversion. */
fun spreadsheetPaymentParameters(values: Map<String, Any>, subscription: Boolean): Map<String, Any> = buildMap {
    listOf("package_id", "package_name", "coin_amount", "order_id", "pay_id", "price", "currency", "source", "error_code", "error_msg", "scene_type", "room_id").forEach { key -> values[key]?.let { put(key, it) } }
    spreadsheetBusinessSource(values["business_source"])?.let {put("business_source",it)}
    put("pay_type", if (subscription) "subscription" else "coin_package")
    val method=values["pay_method"] as? String
    (values["pay_channel"] ?: when { method=="google_play" -> "google_iap"; !method.isNullOrBlank() && method!="unknown" -> "third_party"; else -> null })?.let { put("pay_channel",it) }
    put("source", values["source"] ?: values["entry_source"] ?: "unknown")
    values["af_order_id"]?.let { put("order_id", it); put("pay_id", it) }
    values["af_price"]?.let { put("price", it) }; values["af_currency"]?.let { put("currency", it) }
    values["fail_reason"]?.let { put("error_code", it); put("error_msg", spreadsheetPaymentErrorMessage(it.toString())) }
}

fun EventTracker.spreadsheetPaymentStart(subscription: Boolean, values: Map<String, Any>, owner: String, identity: String? = null) {
    runCatching { track(if(subscription) "subscribe_pay_start" else "coin_pay_start", spreadsheetPaymentParameters(values, subscription) +
        (identity?.let { mapOf("pay_id" to it) } ?: emptyMap()), owner) }
}

fun EventTracker.spreadsheetPaymentResult(subscription: Boolean, result: String, values: Map<String, Any>, owner: String, identity: String) {
    if(result !in setOf("success", "fail", "cancel", "pending")) return
    runCatching {
        val base = spreadsheetPaymentParameters(values, subscription)
        val normalized = if(result=="success")base else base-"coin_amount"
        val code = if (result == "success") "" else normalized["error_code"]?.toString()?.takeIf(String::isNotBlank)
            ?: if (result == "fail") "payment_failed" else ""
        val message = if (result == "success" || code.isEmpty()) "" else normalized["error_msg"]?.toString()?.takeIf(String::isNotBlank)
            ?: spreadsheetPaymentErrorMessage(code)
        track(if(subscription) "subscribe_pay_result" else "coin_pay_result", normalized +
            mapOf("pay_id" to identity, "pay_result" to result, "error_code" to code, "error_msg" to message),
            owner, "canonical:payment:$identity:$result")
    }
}

private fun spreadsheetPaymentErrorMessage(code: String): String = when (code) {
    "card_declined" -> "Card was declined"
    "card_expired" -> "Card has expired"
    "card_invalid" -> "Card details are invalid"
    "insufficient_funds" -> "Insufficient funds"
    "timeout", "payment_expired" -> "Payment expired"
    else -> "Payment could not be completed"
}

data class SpreadsheetEvent(val name: String, val parameters: Map<String, Any>, val key: String?)

/** Global totals derive only from canonical detail facts, never from SDK or compatibility events. */
fun projectSpreadsheetEvents(name: String, p: Map<String, Any>): List<SpreadsheetEvent> {
    val events=mutableListOf<SpreadsheetEvent>()
    fun add(name:String,values:Map<String,Any>,key:String){events+=SpreadsheetEvent(name,values,key)}
    fun integer(key:String):Long?=(p[key] as? Number)?.toString()?.toLongOrNull()
    val debit=yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(integer("balance_before"),if(p.containsKey("charged_amount"))integer("charged_amount") else integer("cost_coin"),integer("balance_after"))
    val money=debit?.let{it.properties()+mapOf("cost_coin" to it.chargedAmount)} ?: emptyMap()
    val source=spreadsheetBusinessSource(p["business_source"]) ?: when {
        p["source"].toString().contains("short") -> "shortdrama"
        p["source"].toString().contains("live") -> "live"
        p["source"].toString().contains("face_swap") || p["source"].toString().contains("video") -> "video"
        p["source"].toString().contains("image") -> "image"
        p["source"].toString().contains("profile") || p["source"] == "main" -> "mine"
        else -> "other"
    }
    when(name){
        "coin_pay_result", "subscribe_pay_result" -> {
            val id=p["pay_id"]?.toString() ?: return events
            val result=p["pay_result"] ?: return events
            val sub=name=="subscribe_pay_result"
            val values=buildMap<String,Any>{
                put("pay_id",id);put("source",source);p["pay_channel"]?.let{put("pay_channel",it)}
                // Original amount + currency travel together; no USD relabelling.
                p["price"]?.let{put("pay_amount",it)};p["currency"]?.let{put("currency",it)}
            }
            add("app_pay",values+mapOf("pay_type" to if(sub)"subscription"else"recharge_coin","pay_result" to result),"app:pay:$id:$result")
            add(if(sub)"app_subscription_pay"else"app_coin_recharge",values+buildMap{
                put(if(sub)"sub_result"else"recharge_result",result)
                p["price"]?.let{put(if(sub)"sub_amount"else"recharge_amount",it)}
                p["package_id"]?.let{put("package_id",it)}
                if(!sub){if(result!="success")put("coin_gain",0)else p["coin_amount"]?.let{put("coin_gain",it)}}
            },"app:${if(sub)"subscription"else"recharge"}:$id:$result")
        }
        "face_swap_gen_success", "face_swap_gen_fail" -> {
            val id=(p["gen_id"] ?: p["task_id"] ?: p["request_id"])?.toString() ?: return events
            val result=if(name.endsWith("success"))"success"else"fail"
            val values=buildMap<String,Any>{put("gen_id",id);put("gen_result",result);put("source",source)
                putAll(money)
                if(result=="fail")put("video_seconds",0)else p["video_duration"]?.let{put("video_seconds",it)}
            }
            add("app_video_generate",values,"app:gen:$id")
            if(debit!=null)add("app_coin_consume",values+mapOf("consume_id" to id,"consume_type" to "video_gen","consume_result" to result),"app:consume:gen:$id")
        }
        "app_image_generate" -> {
            val id=p["gen_id"]?.toString() ?: return events
            if(debit!=null)add("app_coin_consume",money+p.filterKeys{it=="source"}+mapOf("consume_id" to id,"consume_type" to "image_gen","consume_result" to (p["gen_result"] ?: return events)),"app:consume:image:$id")
        }
        "short_ep_unlock_success", "short_ep_unlock_fail" -> {
            val id=(p["request_id"] ?: p["unlock_id"])?.toString() ?: return events
            val result=if(name.endsWith("success"))"success"else"fail"
            if(result=="success" && debit==null)return events
            val values=p.filterKeys{it in setOf("drama_id","episode_id")}+money+mapOf("unlock_id" to (p["unlock_id"] ?: id),"unlock_result" to result,"source" to "shortdrama")
            add("app_drama_unlock",values,"app:unlock:$id:$result")
            if(debit!=null)add("app_coin_consume",values+mapOf("consume_id" to id,"consume_type" to "drama_unlock","consume_result" to result),"app:consume:unlock:$id:$result")
        }
        "live_gift_send_success", "live_gift_send_fail", "live_private_room_period_charge" -> {
            if(debit==null)return events
            val id=(p["consume_id"] ?: p["charge_id"] ?: p["request_id"])?.toString() ?: return events
            val result=if(name.endsWith("fail")||p["charge_result"]=="fail")"fail"else"success"
            val values=buildMap<String,Any>{put("consume_id",id);put("consume_result",result);put("source","live")
                put("consume_type",if(name=="live_private_room_period_charge")"live_private_room"else"live_gift")
                putAll(money)
            }
            add("app_coin_consume",values,"app:consume:live:$id:$result")
        }
    }
    return events
}
