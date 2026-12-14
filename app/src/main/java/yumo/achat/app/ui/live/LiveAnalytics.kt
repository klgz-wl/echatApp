package yumo.achat.app.ui.live

import androidx.compose.runtime.staticCompositionLocalOf
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.NoOpEventTracker
import java.security.MessageDigest

/** Freeze the owner in the caller's account/session lifetime; never read a replacement login here. */
internal class LiveAnalytics(
    private val tracker: EventTracker,
    private val userId: () -> String?,
    private val isOwner: () -> Boolean = { true },
) {
    /** Add a retained feature/account owner fence without substituting its original identity. */
    fun withOwner(check: () -> Boolean): LiveAnalytics = LiveAnalytics(tracker, userId) { isOwner() && check() }

    fun event(name: String, properties: Map<String, Any> = emptyMap(), onceKey: String? = null) {
        try {
            if (!isOwner() || name !in EVENTS) return
            val safe = properties.filter { (key, value) ->
                key in FIELDS && when (value) {
                    is String -> value.isNotBlank() && !value.contains(Regex("(?i)https?://|bearer\\s|eyJ[a-zA-Z0-9_-]+\\.")) && when (key) {
                        "request_id" -> value.matches(Regex("[0-9a-f]{64}"))
                        "fail_reason" -> value in REASONS
                        "status" -> value in STATUSES
                        else -> true
                    }
                    is Float -> value.isFinite()
                    is Double -> value.isFinite()
                    is Boolean, is Byte, is Short, is Int, is Long -> true
                    else -> false
                }
            }
            val canonical = if (name == "live_room_view") safe + mapOf("source" to when(safe["source"]) {
                "home" -> "home_feed"
                "live" -> "live_home_feed"
                else -> safe["source"].toString()
            }) else safe
            tracker.trackProduct(name, canonical, userId(), onceKey)
        } catch (_: Exception) { /* Telemetry never changes receipts, media, charging or retries. */ }
    }
    companion object {
        val None = LiveAnalytics(NoOpEventTracker, { null })
        private val EVENTS = setOf("live_private_room_enter", "live_home_view", "live_home_error", "live_card_expose", "live_card_click", "live_setting_click", "live_home_leave", "live_room_view", "live_room_anchor_expose", "live_mute_click", "live_report_click", "live_close_room_click", "live_leave", "live_danmaku_send", "live_private_danmaku_send", "live_gift_btn_click", "live_private_gift_btn_click", "live_gift_expose", "live_public_gift_click", "live_private_gift_click", "live_private_gift_click_normal_room", "live_gift_send_click", "live_gift_send_fail", "live_gift_send_success", "live_balance_check", "live_redirect_coin_shop", "live_private_pop_confirm", "live_private_pop_cancel", "live_normal_video_play", "live_gift_video_play", "live_gift_video_complete", "page_view", "tab_click", "feature_click", "list_load_result", "feed_load_result",
            "feed_item_expose", "feed_ack_result", "feed_retry", "records_load_result", "live_replay_list_result",
            "live_replay_detail_result", "live_replay_media_result", "live_replay_playback", "report_open", "report_submit",
            "report_result", "live_room_enter_result", "live_room_leave_result", "live_comment_result", "live_action_result",
            "live_gift_result", "live_private_quote_result", "live_private_result", "live_private_end_result", "live_playback")
        private val FIELDS = setOf("cost_coin", "trigger_video_id", "anchor_id", "anchor_name", "online_count", "room_type", "load_duration", "stay_duration", "leave_type", "card_id", "card_index", "card_source", "card_expose_duration", "last_card_index", "mute_status", "danmaku_len", "send_result", "tab_type", "user_coin", "scene_type", "need_coin", "gap_coin", "coin_balance_status", "fee_3min", "video_id", "video_duration", "video_trigger_type", "play_position", "error_code", "error_msg", "page_name", "page_variant", "source", "persona_id", "visit_id", "room_mode", "live_session_id",
            "entry_source", "tab_name", "previous_tab", "is_reselect", "action", "is_insufficient", "operation", "page", "is_retry",
            "is_success", "item_count", "total_loaded", "has_more", "stage", "fail_reason", "batch_id", "offset", "request_id",
            "resource_id", "item_kind", "position", "acked_through_index", "ack_count", "status", "is_refresh", "replay_id",
            "replay_status", "entry_count", "seq", "asset_version_id", "report_mode", "room_id", "routine_count", "text_length",
            "action_id", "gift_id", "diamond_cost", "price_source", "charge_id", "minute_price", "initial_minutes", "time_cost",
            "gift_cost", "shortfall", "started_count", "clip_source", "play_instance_id")
        private val REASONS = setOf("unknown", "insufficient", "unavailable", "conflict", "network", "server", "route_not_found",
            "batch_not_found", "invalidated", "filter_conflict", "idempotency_conflict", "unauthorized", "forbidden", "invalid_response",
            "unsupported", "storage")
        private val STATUSES = setOf("success", "failed", "resolved", "completed", "local_completed", "rejected", "unknown", "accepted",
            "waiting_funds", "ended", "cancelled", "expired", "local_cancelled", "closed", "started")
    }
}

internal fun liveRequestId(key: String): String = MessageDigest.getInstance("SHA-256")
    .digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

internal val LocalLiveAnalytics = staticCompositionLocalOf { LiveAnalytics.None }
