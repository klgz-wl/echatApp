package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.repeatOnLifecycle
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.NoOpEventTracker

/** Account-scoped context. Delegates share context, but retain their original owner fence. */
internal class DramaAnalytics private constructor(
    private val tracker: EventTracker,
    private val userId: () -> String?,
    private val isOwner: () -> Boolean,
    private val context: Context,
) {
    constructor(tracker: EventTracker, userId: () -> String?) : this(tracker, userId, { true }, Context())
    private class Context {
        var entrySource: String = "short_bottom_tab"
        var dramaId: String? = null
        var episodeId: String? = null
        var source: String? = null
    }
    var entrySource: String
        get() = context.entrySource
        set(value) { context.entrySource = value }
    var dramaId: String?
        get() = context.dramaId
        set(value) { context.dramaId = value }
    var episodeId: String?
        get() = context.episodeId
        set(value) { context.episodeId = value }

    var source: String?
        get() = context.source
        set(value) { context.source = value?.takeIf { it in SOURCES } }

    fun withOwner(check: () -> Boolean): DramaAnalytics = DramaAnalytics(tracker, userId, { isOwner() && check() }, context)

    fun event(name: String, properties: Map<String, Any> = emptyMap(), onceKey: String? = null) {
        try {
            if (!isOwner() || (name !in EVENTS && name !in SPREADSHEET_EVENTS)) return
            val explicitSource = (properties["source"] as? String)?.takeIf { it in SOURCES }
            val pageSource = when ((properties["page"] ?: properties["page_name"]) as? String) {
                "home" -> "home"
                "short", "short_home", "short_rank", "short_all", "rank", "all" -> "short"
                else -> null
            }
            val resolvedSource = explicitSource ?: pageSource ?: source ?: if (entrySource.startsWith("home_")) "home" else "short"
            // Only accepting a content-open action updates the retained viewing origin.
            if (name == "feature_click" && properties["action"] == "short_drama_open") source = resolvedSource
            // Freeze at ingress; neither deferred dispatch nor a newer card can change this map.
            val parameters = buildMap<String, Any> {
                put("entry_source", entrySource)
                if (name in COMMERCE) {
                    dramaId?.takeIf(String::isNotBlank)?.let { put("drama_id", it) }
                    episodeId?.takeIf(String::isNotBlank)?.let { put("episode_id", it) }
                }
                putAll(properties.filter { (key, value) -> key in FIELDS && safe(key, value) })
                val oldPage = get("page") as? String
                val page = (get("page_name") as? String) ?: when (oldPage) {
                    "short_home", "short_rank", "short_all", "rank", "all" -> "short"
                    null -> if (name == "short_drama_coin_page_expose") "purchase" else if (name == "short_drama_subscription_open") "subscription" else "short"
                    else -> oldPage
                }
                put("page_name", page)
                if (!containsKey("page_variant")) put("page_variant", oldPage ?: if (page == "short") "short_home" else page)
                put("source", explicitSource ?: pageSource ?: source ?: if ((get("entry_source") as? String).orEmpty().startsWith("home_")) "home" else "short")
                if (name in COMPATIBILITY) put("analytics_role", "compatibility")
            }
            val projected = projectDramaSpreadsheetEvent(name, parameters)
            tracker.trackProduct(projected.first, projected.second, userId(), onceKey)
        } catch (_: Exception) { /* Telemetry cannot affect media, permission, storage or purchases. */ }
    }

    companion object {
        private val SPREADSHEET_EVENTS = setOf("short_home_view", "short_top10_view", "short_all_view", "short_home_setting_click", "short_player_leave", "short_next_ep_check_vip", "short_redirect_subscribe", "short_redirect_coin_shop", "short_player_ep_btn_click", "short_player_audio_toggle", "short_episode_select_view", "short_episode_item_click", "short_player_subtitle_click", "short_player_play", "short_player_pause", "short_episode_finish", "short_next_ep_check_coin", "short_ep_pay_confirm_click")
        private val SOURCES = setOf("bottom_tab_short", "short_home_banner", "short_home_history", "short_home_top10", "short_home_all_drama", "short_player_episode", "short_top10_more", "short_all_more", "short_home_setting", "short_vip_limit", "short_coin_limit", "home", "short", "video", "image", "live")
        private val COMMERCE = setOf("short_drama_subscription_open", "short_drama_coin_page_expose")
        private val COMPATIBILITY = COMMERCE + setOf("short_drama_tab_click", "short_drama_page_expose", "short_drama_detail_expose", "short_drama_banner_click", "short_drama_history_click",
            "short_drama_top10_click", "short_drama_all_click", "short_drama_home_entry_click")
        private val EVENTS = setOf("page_view", "tab_click", "feature_click", "short_drama_tab_click", "short_drama_page_expose",
            "short_drama_banner_expose", "short_drama_banner_click", "short_drama_history_expose", "short_drama_history_click",
            "short_drama_top10_expose", "short_drama_top10_click", "short_drama_all_expose", "short_drama_all_click",
            "short_drama_section_click", "short_drama_filter_click", "short_drama_home_entry_click", "short_drama_detail_expose",
            "short_drama_episode_play", "short_drama_episode_complete", "short_drama_auto_next", "short_drama_manual_next",
            "short_drama_episode_select", "short_drama_subtitle_language_confirm", "short_drama_playback_speed_confirm",
            "short_drama_subscription_open", "short_drama_coin_page_expose", "short_drama_unlock_expose", "short_drama_unlock_click",
            "short_drama_card_expose", "short_drama_load_result", "short_drama_unlock_result", "short_drama_playback_result",
            "short_drama_watch_summary", "short_drama_view_end")
        private val FIELDS = setOf("drama_name", "banner_type", "banner_index", "history_index", "top_rank", "card_index", "episode_right_type", "next_episode_right_type", "next_episode_id", "load_duration", "show_type", "play_position", "last_play_position", "stay_duration", "play_speed", "subtitle_language", "audio_status", "check_result", "coin_balance_status", "need_coin", "user_coin", "error_code", "error_msg", "drama_id", "episode_id", "episode_index", "entry_source", "source", "page", "page_name", "page_variant",
            "module", "position", "rank", "banner_id", "item_count", "total_loaded", "has_more", "page_no", "sort", "tag", "action",
            "from_tab", "to_tab", "tab_name", "previous_tab", "is_reselect", "from_episode_id", "to_episode_id", "selection_type",
            "language", "previous_language", "speed", "previous_speed", "price", "balance", "trigger", "play_type", "watch_duration_ms",
            "play_session_id", "request_id", "status", "stage", "operation", "is_retry", "is_success", "reason", "fail_reason",
            "diamond_cost", "price_source", "duration_ms", "position_ms", "analytics_role", "filter_type", "filter_value",
            "end_reason", "playback_position_ms", "completed", "is_started")
        private val REASONS = setOf("unknown", "insufficient", "unavailable", "conflict", "network", "server", "unauthorized", "forbidden",
            "invalid_response", "not_found", "invalid_expiry", "expired", "vip_required", "price_changed", "became_free", "cancelled",
            "media_error", "subtitle_error", "storage", "grant_denied", "episode_unavailable", "retry", "access_denied")
        private val STATUSES = setOf("success", "failed", "rejected", "unknown", "started", "completed", "accepted", "resolved", "ended")
        private fun safe(key: String, value: Any): Boolean = when {
            key == "request_id" -> value is String && value.matches(Regex("[0-9a-f]{64}"))
            key == "reason" || key == "fail_reason" -> value is String && value in REASONS
            key == "status" -> value is String && value in STATUSES
            else -> scalar(value)
        }
        private fun scalar(value: Any): Boolean = when (value) {
            is String -> value.isNotBlank() && !value.contains(Regex("(?i)https?://|bearer\\s|eyJ[a-zA-Z0-9_-]+\\."))
            is Float -> value.isFinite()
            is Double -> value.isFinite()
            is Boolean, is Byte, is Short, is Int, is Long -> true
            else -> false
        }
    }
}

internal fun dramaRequestId(key: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal val LocalDramaAnalytics = staticCompositionLocalOf {
    DramaAnalytics(NoOpEventTracker) { null }
}

@androidx.compose.runtime.Composable
internal fun TrackDramaCommercePresentation(analytics: DramaAnalytics, subscriptionTrigger: String?, coinTrigger: String?) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(analytics, subscriptionTrigger, coinTrigger, lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            subscriptionTrigger?.let {
                analytics.event("short_drama_subscription_open", mapOf("trigger" to it, "page" to "subscription"))
            }
            coinTrigger?.let {
                analytics.event("short_drama_coin_page_expose", mapOf("trigger" to it, "page" to "purchase"))
            }
            kotlinx.coroutines.awaitCancellation()
        }
    }
}

/** One projection at the authoritative ingress, so legacy facts cannot count twice. */
internal fun projectDramaSpreadsheetEvent(name: String, values: Map<String, Any>): Pair<String, Map<String, Any>> {
    val p = values.toMutableMap()
    val variant = values["page_variant"] ?: values["page"]
    val list = variant == "short_rank"
    val all = variant == "short_all"
    val module = values["module"]
    val projected = when(name) {
        "short_drama_banner_expose" -> "short_home_banner_expose"
        "short_drama_banner_click" -> "short_home_banner_click"
        "short_drama_history_click" -> "short_home_history_click"
        "short_drama_top10_click" -> if(list) "short_top10_drama_click" else "short_home_top10_click"
        "short_drama_all_click" -> if(all) "short_all_drama_click" else "short_home_all_drama_click"
        "short_drama_card_expose" -> when(module) {
            "history" -> "short_home_history_expose"
            "top10" -> if(list) "short_top10_drama_expose" else "short_home_top10_expose"
            "all" -> if(all) "short_all_drama_expose" else "short_home_all_drama_expose"
            else -> name
        }
        "short_drama_section_click" -> when(values["action"]) {
            "open_top10" -> "short_home_top10_more_click"
            "open_all" -> "short_home_all_more_click"
            "expand" -> "short_top10_show_all_click"
            else -> name
        }
        "short_drama_detail_expose" -> "short_player_view"
        "short_drama_playback_speed_confirm" -> "short_player_speed_click"
        "short_drama_subtitle_language_confirm" -> "short_player_subtitle_click"
        "short_drama_unlock_result" -> when(values["status"]) {
            "success" -> "short_ep_unlock_success"
            "rejected" -> "short_ep_unlock_fail"
            else -> name // An uncertain response is never a definitive failure.
        }
        else -> name
    }
    if(projected != name || name.startsWith("short_") && !name.startsWith("short_drama_")) {
        p.remove("analytics_role")
        p["page_name"] = when {
            projected.startsWith("short_home") -> "short_home"
            projected.startsWith("short_top10") -> "short_top10"
            projected.startsWith("short_all") -> "short_all"
            projected.startsWith("short_episode_select") || projected.startsWith("short_episode_item") -> "short_episode_select"
            else -> "short_player"
        }
        p["page_variant"] = when(p["page_name"]) { "short_home" -> "feed"; "short_top10", "short_all" -> "list"; else -> "normal" }
        val source = when {
            projected.contains("banner") -> "short_home_banner"
            projected.contains("history") -> "short_home_history"
            projected == "short_top10_show_all_click" -> "short_top10"
            projected.contains("top10") -> "short_home_top10"
            projected == "short_all_drama_click" -> "short_all_more"
            projected == "short_home_view" -> "bottom_tab_short"
            projected.contains("all") -> "short_home_all_drama"
            projected == "short_player_view" -> when(values["entry_source"]) {
                "short_banner" -> "short_home_banner"
                "short_history" -> "short_home_history"
                "short_top10" -> "short_home_top10"
                "short_all" -> "short_home_all_drama"
                else -> values["entry_source"] as? String
            }
            else -> null
        }
        source?.let { p["source"] = it }
        values["position"]?.let { p[when(module) {"banner"->"banner_index";"history"->"history_index";"top10"->"top_rank";else->"card_index"}] = it }
        values["rank"]?.let { p["top_rank"] = it }
        values["speed"]?.let { p["play_speed"] = it }
        values["language"]?.let { p["subtitle_language"] = it }
        if(projected == "short_ep_unlock_fail") { p["error_code"] = values["fail_reason"] ?: "unknown"; p["error_msg"] = values["fail_reason"] ?: "unknown" }
    }
    return projected to p
}

internal fun dramaEpisodeRightType(episode: yumo.achat.core.backend.ShortDramaEpisode): String = when {
    episode.vip && (episode.amount ?: 0) > 0 -> "vip_and_pay"
    episode.vip && episode.amount == 0 -> "vip_only"
    (episode.amount ?: 0) > 0 -> "pay_only"
    episode.amount == 0 -> "free"
    else -> "unknown"
}
