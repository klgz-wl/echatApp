package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker

class DramaAnalyticsTest {
    private val recorded = mutableListOf<Pair<String, Map<String, Any>>>()
    private var lastOnceKey: String? = null
    private val tracker = object : EventTracker {
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            lastOnceKey = onceKey
            recorded += name to parameters
        }
    }
    @Test fun `product scopes canonical page fields and preserves compatibility aliases`() {
        var product = false
        val productTracker = object: EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { fail("must use PRODUCT") }
            override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { product = true; recorded += name to parameters }
        }
        val analytics = DramaAnalytics(productTracker) { "owner" }
        analytics.event("short_drama_page_expose", mapOf("page" to "short_home"))
        assertTrue(product)
        assertEquals("short", recorded.single().second["page_name"])
        assertEquals("short_home", recorded.single().second["page_variant"])
        assertEquals("short_home", recorded.single().second["page"])
        assertEquals("compatibility", recorded.single().second["analytics_role"])
    }
    @Test fun `delegates share content context while ownership cannot revive stale account`() {
        var active = true
        val original = DramaAnalytics(tracker) { "owner" }
        val delegate = original.withOwner { active }
        delegate.entrySource = "home_short_drama"
        delegate.dramaId = "same-drama"
        assertEquals("same-drama", original.dramaId)
        original.episodeId = "episode"
        delegate.event("short_drama_coin_page_expose")
        assertEquals("episode", recorded.single().second["episode_id"])
        assertEquals("home", recorded.single().second["source"])
        active = false
        delegate.event("short_drama_unlock_click")
        assertEquals(1, recorded.size)
    }
    @Test fun `privacy request hash and retry once key preserve safe outcome`() {
        val digest = dramaRequestId("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", digest)
        val analytics = DramaAnalytics(tracker) { "owner" }
        analytics.event("short_drama_unlock_result", mapOf("request_id" to digest, "status" to "unknown", "reason" to "price_changed",
            "url" to "https://secret", "token" to "secret", "comment" to "private", "price" to 0, "error" to RuntimeException("secret")), "unlock:$digest")
        assertEquals(digest, recorded.single().second["request_id"])
        assertEquals("unlock:$digest", lastOnceKey)
        assertEquals(0, recorded.single().second["price"])
        assertFalse(recorded.single().second.containsKey("url"))
        assertFalse(recorded.single().second.containsKey("comment"))
        assertFalse(recorded.single().second.containsKey("token"))
        assertFalse(recorded.single().second.containsKey("error"))
    }
    @Test fun `invalid and numeric request ids are omitted without losing failure`() {
        val analytics = DramaAnalytics(tracker) { "owner" }
        analytics.event("short_drama_load_result", mapOf("request_id" to 123L, "status" to "failed", "reason" to "raw error body"))
        assertFalse(recorded.single().second.containsKey("request_id"))
        assertFalse(recorded.single().second.containsKey("reason"))
        assertEquals("failed", recorded.single().second["status"])
    }
    @Test fun `history origin follows actual open into playback without contaminating discovery`() {
        val analytics = DramaAnalytics(tracker) { "owner" }
        analytics.event("feature_click", mapOf("action" to "short_drama_open", "source" to "video", "page_name" to "short_history"))
        assertEquals("video", analytics.source)
        val delegated = analytics.withOwner { true }
        delegated.entrySource = "short_history"
        delegated.event("short_drama_episode_play", mapOf("page" to "short_drama_player"))
        assertEquals("video", recorded.last().second["source"])
        delegated.event("short_drama_view_end", mapOf("page" to "short_drama_player", "watch_duration_ms" to 12L))
        assertEquals("video", recorded.last().second["source"])
        delegated.event("short_drama_history_expose", mapOf("page" to "short_home", "module" to "history"))
        assertEquals("short", recorded.last().second["source"])
        assertEquals("video", analytics.source)
        delegated.source = "home"
        assertEquals("home", analytics.source)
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
