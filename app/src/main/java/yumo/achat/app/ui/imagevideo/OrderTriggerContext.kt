package yumo.achat.app.ui.imagevideo

/** Send only navigation facts and actual entity IDs, not prices or inferred consumption facts. */
internal fun orderTriggerContext(
    trigger: String,
    subscription: Boolean = false,
    popup: String? = null,
    details: Map<String, Any> = emptyMap(),
): Map<String, String> = buildMap {
    val module = when {
        trigger == "live_room" -> "live"
        trigger == "short" || trigger.contains("short_drama") -> "short_drama"
        trigger.contains("face_swap") || trigger == "generation" -> "face_swap"
        trigger.startsWith("profile") -> "profile"
        trigger.startsWith("video") -> "video"
        trigger.startsWith("image") -> "image"
        else -> "wallet"
    }
    put("module_name", module)
    put("page_name", if (subscription) "subscribe" else if (module == "live") "live_room" else "purchase")
    popup?.let { put("popup_name", it) }
    put("button_name", if (subscription) "subscribe" else "buy_coin_pack")
    val identifiers = when (module) {
        "live" -> listOf("room_id", "anchor_id", "live_session_id")
        "face_swap" -> listOf("template_id")
        "short_drama" -> listOf("drama_id", "episode_id")
        else -> emptyList()
    }
    for (key in identifiers) {
        details[key]?.toString()?.takeIf { it.isNotBlank() }?.let { put(key, it) }
    }
    // Template analytics use card_id; the order contract uses template_id.
    if (module == "face_swap" && "template_id" !in this) {
        details["card_id"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("template_id", it) }
    }
    if (module == "short_drama") {
        details["next_episode_id"]?.toString()?.takeIf { it.isNotBlank() }?.let { put("episode_id", it) }
    }
}

/** Called at an accepted player/preview recharge action, before leaving its current episode. */
internal fun DramaAnalytics.coinOrderTriggerContext(): Map<String, String> = orderTriggerContext(
    "short_drama_unlock", details = buildMap {
        dramaId?.let { put("drama_id",it) }
        episodeId?.let { put("episode_id",it) }
    },
)
