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
        var entrySource: String = "bottom_tab_short"
        var dramaId: String? = null
        var episodeId: String? = null
        var source: String? = null
        var wallet: (() -> Long?)? = null
        var invalidateWallet: (() -> Unit)? = null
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

    fun withWallet(knownWallet: () -> Long?, invalidateWallet: () -> Unit): DramaAnalytics = apply {
        context.wallet = knownWallet
        context.invalidateWallet = invalidateWallet
    }
    fun walletBalance(fallback: Int, known: Boolean): Long? = try {
        if (!isOwner()) null else context.wallet?.let { it()?.takeIf { value -> value >= 0 } }
            ?: if (context.wallet == null && known && fallback >= 0) fallback.toLong() else null
    } catch (_: Exception) { null }
    fun walletRejected() {
        try { if (isOwner()) context.invalidateWallet?.invoke() }
        catch (_: Exception) { /* Refresh observation cannot change rejection handling. */ }
    }

    fun event(name: String, properties: Map<String, Any> = emptyMap(), onceKey: String? = null) {
        try {
            if (!isOwner()) return
            val p = properties.toMutableMap()
            val page = (p["page"] ?: p["page_variant"] ?: p["page_name"]) as? String
            val module = p["module"] as? String
            val canonical = when (name) {
                "short_drama_banner_expose" -> "short_home_banner_expose"
                "short_drama_banner_click" -> "short_home_banner_click"
                "short_drama_history_click" -> if (page == "short_home") "short_home_history_click" else return
                "short_drama_card_expose" -> when (module) {
                    "history" -> if (page == "short_home") "short_home_history_expose" else return
                    "top10" -> if (page == "short_rank") "short_top10_drama_expose" else "short_home_top10_expose"
                    "all" -> if (page == "short_all") "short_all_drama_expose" else "short_home_all_drama_expose"
                    else -> return
                }
                "short_drama_top10_click" -> if (page == "short_rank") "short_top10_drama_click" else "short_home_top10_click"
                "short_drama_all_click" -> if (page == "short_all") "short_all_drama_click" else "short_home_all_drama_click"
                "short_drama_section_click" -> when (p["action"]) {
                    "open_top10" -> "short_home_top10_more_click"
                    "open_all" -> "short_home_all_more_click"
                    "expand" -> "short_top10_show_all_click"
                    else -> return
                }
                "short_drama_detail_expose" -> "short_player_view"
                "short_drama_playback_speed_confirm" -> "short_player_speed_click"
                "short_drama_subtitle_language_confirm" -> "short_player_subtitle_click"
                "short_drama_unlock_click" -> "short_ep_pay_confirm_click"
                else -> name.takeIf { it in EVENTS } ?: return
            }
            fun rename(from: String, to: String) { p.remove(from)?.let { p[to] = it } }
            rename("rank", "top_rank")
            rename("speed", "play_speed")
            rename("language", "subtitle_language")
            rename("price", "need_coin")
            if (canonical.contains("banner")) rename("position", "banner_index")
            else if (canonical.contains("history")) rename("position", "history_index")
            else rename("position", "card_index")
            val resolvedPage = when {
                canonical.startsWith("short_home_") -> "short_home"
                canonical.startsWith("short_top10_") -> "short_top10"
                canonical.startsWith("short_all_") -> "short_all"
                canonical.startsWith("short_episode_select") || canonical == "short_episode_item_click" -> "short_episode_select"
                else -> "short_player"
            }
            val directSource = when {
                canonical.contains("banner_click") -> "short_home_banner"
                canonical.contains("history_click") -> "short_home_history"
                canonical.contains("top10") -> if (canonical == "short_top10_show_all_click") "short_top10" else "short_home_top10"
                canonical == "short_all_drama_click" -> "short_all_more"
                canonical.contains("all_drama") || canonical == "short_home_all_more_click" || canonical == "short_all_view" -> "short_home_all_drama"
                canonical == "short_home_view" -> "bottom_tab_short"
                canonical == "short_home_setting_click" -> "short_home_setting"
                else -> if ((p["source"] as? String)?.startsWith("short_") == true) p["source"] as String else when(entrySource) {
                    "short_banner" -> "short_home_banner"
                    "short_history" -> "short_home_history"
                    "short_top10" -> "short_home_top10"
                    "short_all" -> "short_home_all_drama"
                    else -> p["source"] as? String ?: entrySource
                }
            }
            val parameters = p.filter { (key, value) -> key in FIELDS && scalar(value) && (key != "request_id" || value is String && value.matches(Regex("[0-9a-f]{64}"))) }.toMutableMap()
            parameters["page_name"] = resolvedPage
            parameters["page_variant"] = when(resolvedPage) { "short_home" -> "feed"; "short_top10", "short_all" -> "list"; else -> "normal" }
            parameters["source"] = directSource
            tracker.trackProduct(canonical, parameters, userId(), onceKey)
        } catch (_: Exception) { /* Telemetry never owns playback or charging. */ }
    }
    companion object {
        private val SOURCES = setOf("home", "short", "video", "image", "live", "short_home_banner", "short_home_history", "short_home_top10", "short_home_all_drama", "short_all_more", "short_player_episode")
        private val EVENTS = setOf("short_home_view", "short_home_setting_click", "short_top10_view", "short_all_view", "short_player_view", "short_player_play", "short_player_pause", "short_player_leave", "short_player_ep_btn_click", "short_player_audio_toggle", "short_episode_select_view", "short_episode_item_click", "short_episode_finish", "short_next_ep_check_vip", "short_redirect_subscribe", "short_next_ep_check_coin", "short_redirect_coin_shop", "short_ep_pay_confirm_click", "short_ep_unlock_success", "short_ep_unlock_fail")
        private val FIELDS = setOf("drama_id", "drama_name", "episode_id", "episode_right_type", "next_episode_id", "next_episode_right_type", "banner_id", "banner_type", "banner_index", "history_index", "last_play_position", "top_rank", "card_index", "load_duration", "show_type", "play_position", "stay_duration", "play_speed", "subtitle_language", "audio_status", "check_result", "coin_balance_status", "need_coin", "user_coin", "request_id", "unlock_id", "cost_coin", "balance_before", "charged_amount", "balance_after", "error_code", "error_msg")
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
    // Shared commerce pages own their canonical render events.
}

internal fun dramaEpisodeRightType(episode: yumo.achat.core.backend.ShortDramaEpisode): String? {
    val paid = when {
        episode.isFree == true -> false
        episode.isFree == false -> true
        episode.amount != null -> (episode.amount ?: 0) > 0
        else -> return null
    }
    return when {
        episode.vip && paid -> "vip_and_pay"
        episode.vip -> "vip_only"
        paid -> "pay_only"
        else -> "free"
    }
}

internal fun dramaEpisodeRights(episode: yumo.achat.core.backend.ShortDramaEpisode, key: String = "episode_right_type"): Map<String, Any> =
    dramaEpisodeRightType(episode)?.let { mapOf(key to it) } ?: emptyMap()

internal fun dramaVipCheckResult(episode: yumo.achat.core.backend.ShortDramaEpisode): String? = when {
    episode.accessReason in setOf("VIP_REQUIRED", "VIP_EXPIRED") -> "reject"
    !episode.vip -> null
    episode.canPlay && episode.accessReason == "allowed" -> "pass"
    episode.accessReason == "EPISODE_LOCKED" -> "pass"
    else -> null
}
