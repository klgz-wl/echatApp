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
    private val knownWallet: (() -> Long?)? = null,
) {
    /** Add a retained feature/account owner fence without substituting its original identity. */
    fun withOwner(check: () -> Boolean): LiveAnalytics = LiveAnalytics(tracker, userId, { isOwner() && check() }, knownWallet)

    /** Product proxy receipt: an accepted report click means received, without a separate backend request. */
    fun reportClicked(properties: Map<String, Any>) {
        val frozen=properties.toMap()+mapOf("source" to "live_room")
        if(eventAccepted("live_report_click",frozen)) event("live_report_submit",frozen+mapOf("submit_result" to "success"))
    }

    fun event(name: String, properties: Map<String, Any> = emptyMap(), onceKey: String? = null) {
        eventAccepted(name,properties,onceKey)
    }
    fun eventAccepted(name: String, properties: Map<String, Any> = emptyMap(), onceKey: String? = null): Boolean {
        try {
            if (!isOwner() || name !in EVENTS) return false
            val wallet=knownWallet?.invoke()?.takeIf {it>=0}
            if(knownWallet!=null && name=="live_balance_check" && wallet==null)return false
            val observed=if(knownWallet==null)properties else buildMap<String,Any> {
                putAll(properties-"user_coin")
                wallet?.let {put("user_coin",it)}
                if(name=="live_balance_check" && wallet!=null)(properties["need_coin"] as? Number)?.toLong()?.let {
                    put("coin_balance_status",if(wallet>=it)"sufficient" else "insufficient")
                }
            }
            val safe = observed.filter { (key, value) ->
                (key in FIELDS || key in setOf("balance_before", "charged_amount", "debit_confirmed", "request_id", "charge_id", "cost_coin", "consume_id", "live_session_id", "visit_id")) && when (value) {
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
            tracker.trackProduct(name, safe, userId(), onceKey)
            return true
        } catch (_: Exception) { return false /* Telemetry never changes receipts, media, charging or retries. */ }
    }
    companion object {
        val None = LiveAnalytics(NoOpEventTracker, { null })
        private val EVENTS = setOf("live_home_view","live_home_error","live_card_expose","live_card_click","live_setting_click","live_home_leave","live_room_view","live_room_anchor_expose","live_mute_click","live_report_click","live_report_submit","live_close_room_click","live_leave","live_danmaku_send","live_danmaku_receive","live_gift_btn_click","live_gift_expose","live_public_gift_click","live_private_gift_click_normal_room","live_balance_check","live_redirect_coin_shop","live_coin_buy_back","live_gift_send_click","live_gift_send_success","live_gift_send_fail","live_gift_video_play","live_gift_video_complete","live_normal_video_play","live_private_pop_confirm","live_private_pop_cancel","live_private_room_enter","live_private_room_period_charge","live_private_room_balance_runout","live_private_gift_btn_click","live_private_gift_click","live_private_danmaku_send")
        private val FIELDS = setOf("room_id","room_type","anchor_id","anchor_name","online_count","load_duration","source","card_id","card_index","card_source","stay_duration","last_card_index","leave_type","error_code","error_msg","mute_status","submit_result","danmaku_len","send_result","display_count","tab_type","gift_id","gift_cost","user_coin","scene_type","need_coin","coin_balance_status","gap_coin","added_coin","trigger_video_id","video_id","video_trigger_type","video_duration","play_position","fee_3min","prepay_coin","balance_after","minute_index","charge_coin","charge_result","last_balance")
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
