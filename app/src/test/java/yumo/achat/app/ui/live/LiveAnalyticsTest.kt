package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker

class LiveAnalyticsTest {
    @Test fun `privacy whitelist drops secrets errors comments and invalid request ids`() {
        val tracker = Recorder()
        LiveAnalytics(tracker, { "original-owner" }).event("live_comment_result", mapOf(
            "status" to "accepted", "request_id" to "raw-key", "text_length" to 0,
            "token" to "secret", "text" to "private comment", "error" to "server body", "url" to "https://secret"))
        assertEquals(mapOf("status" to "accepted", "text_length" to 0), tracker.properties)
        assertEquals("original-owner", tracker.user)
        assertTrue(tracker.product)
    }
    @Test fun `nested owner fence retains original identity and stops stale callbacks`() {
        val tracker = Recorder()
        var active = true
        val nested = LiveAnalytics(tracker, { "original-owner" }).withOwner { active }
        nested.event("feature_click", mapOf("action" to "gifts_open"))
        assertEquals("original-owner", tracker.user)
        active = false
        nested.event("feature_click", mapOf("action" to "private_open"))
        assertEquals("gifts_open", tracker.properties["action"])
    }
    @Test fun `hash is lowercase SHA256 UTF8 and retry stable`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", liveRequestId("abc"))
        assertEquals(liveRequestId("原键"), liveRequestId("原键"))
    }
    @Test fun `late owner and analytics failure cannot affect business`() {
        val recorder = Recorder()
        LiveAnalytics(recorder, { "old" }, { false }).event("feature_click")
        assertNull(recorder.user)
        LiveAnalytics(object: EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { error("sink down") }
        }, { "owner" }).event("feature_click")
    }
    @Test fun `spreadsheet gift cost survives privacy allowlist`() {
        val tracker = Recorder()
        LiveAnalytics(tracker, { "owner" }).event("live_public_gift_click", mapOf("gift_id" to "gift", "gift_cost" to 50L))
        assertEquals(50L, tracker.properties["gift_cost"])
    }
    private class Recorder: EventTracker {
        var properties = emptyMap<String, Any>(); var user: String? = null; var product = false
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = Unit
        override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            properties = parameters; user = userId; product = true
        }
    }
}
