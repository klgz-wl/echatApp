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
            if (!isOwner() || name !in EVENTS) return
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
            tracker.trackProduct(name, parameters, userId(), onceKey)
        } catch (_: Exception) { /* Telemetry cannot affect media, permission, storage or purchases. */ }
    }

    companion object {
        private val SOURCES = setOf("home", "short", "video", "image", "live")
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
        private val FIELDS = setOf("drama_id", "episode_id", "episode_index", "entry_source", "source", "page", "page_name", "page_variant",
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
