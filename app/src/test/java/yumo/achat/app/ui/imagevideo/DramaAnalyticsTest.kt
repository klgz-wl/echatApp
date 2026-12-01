package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker

class DramaAnalyticsTest {
    private val recorded = mutableListOf<Pair<String, Map<String, Any>>>()
    private val tracker = object : EventTracker {
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            recorded += name to parameters
        }
    }
    @Test fun `context follows entry and unavailable ids are omitted`() {
        val analytics = DramaAnalytics(tracker) { "user" }
        analytics.entrySource = "short_banner"
        analytics.dramaId = "drama"
        analytics.event("short_drama_subscription_open", mapOf("trigger" to "short"))
        assertEquals("short_banner", recorded.single().second["entry_source"])
        assertEquals("drama", recorded.single().second["drama_id"])
        assertFalse(recorded.single().second.containsKey("episode_id"))
    }
    @Test fun `explicit content properties override ambient context`() {
        val analytics = DramaAnalytics(tracker) { null }
        analytics.dramaId = "old"
        analytics.event("short_drama_history_click", mapOf("drama_id" to "new"))
        assertEquals("new", recorded.single().second["drama_id"])
    }
    @Test fun `module impressions do not inherit content from prior playback`() {
        val analytics = DramaAnalytics(tracker) { null }
        analytics.dramaId = "old"; analytics.episodeId = "old-episode"
        analytics.event("short_drama_page_expose", mapOf("page" to "short_home"))
        assertFalse(recorded.single().second.containsKey("drama_id"))
        assertFalse(recorded.single().second.containsKey("episode_id"))
    }
    @Test fun `analytics failure cannot interrupt playback or billing`() {
        val analytics = DramaAnalytics(object : EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { error("offline") }
        }) { null }
        analytics.event("short_drama_unlock_click")
    }
}
