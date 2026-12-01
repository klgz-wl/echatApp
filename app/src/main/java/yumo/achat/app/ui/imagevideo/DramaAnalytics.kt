package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.repeatOnLifecycle
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.NoOpEventTracker

/** Account-scoped event context. Only identifiers, never playback grants or URLs. */
internal class DramaAnalytics(
    private val tracker: EventTracker,
    private val userId: () -> String?,
) {
    var entrySource: String = "short_bottom_tab"
    var dramaId: String? = null
    var episodeId: String? = null

    fun event(name: String, properties: Map<String, Any> = emptyMap()) {
        val parameters = buildMap<String, Any> {
            put("entry_source", entrySource)
            if (name in setOf("short_drama_subscription_open", "short_drama_coin_page_expose")) {
                dramaId?.takeIf(String::isNotBlank)?.let { put("drama_id", it) }
                episodeId?.takeIf(String::isNotBlank)?.let { put("episode_id", it) }
            }
            putAll(properties.filterValues { it !is String || it.isNotBlank() })
        }
        try { tracker.track(name, parameters, userId()) }
        catch (_: Exception) { /* Reporting must never interrupt playback or purchase. */ }
    }
}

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
