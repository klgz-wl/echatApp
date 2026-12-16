package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker

class LiveAnalyticsTest {
    @Test fun `cancelled gift tabs never emit and report has no category`() {
        val tracker=Recorder()
        val analytics=LiveAnalytics(tracker,{"owner"})
        analytics.event("live_gift_tab_switch",mapOf("tab_type" to "public_gift"))
        assertNull(tracker.user)
        analytics.event("live_report_submit",mapOf("submit_result" to "success","report_type" to "other","anchor_id" to "anchor","room_id" to "room"))
        assertEquals("success",tracker.properties["submit_result"])
        assertFalse(tracker.properties.containsKey("report_type"))
    }
    @Test fun `privacy whitelist drops secrets errors comments and invalid request ids`() {
        val tracker = Recorder()
        LiveAnalytics(tracker, { "original-owner" }).event("live_danmaku_send", mapOf(
            "send_result" to "success", "request_id" to "raw-key", "danmaku_len" to 0,
            "token" to "secret", "text" to "private comment", "error" to "server body", "url" to "https://secret"))
        assertEquals(mapOf("send_result" to "success", "danmaku_len" to 0), tracker.properties)
        assertEquals("original-owner", tracker.user)
        assertTrue(tracker.product)
    }
    @Test fun `nested owner fence retains original identity and stops stale callbacks`() {
        val tracker = Recorder()
        var active = true
        val nested = LiveAnalytics(tracker, { "original-owner" }).withOwner { active }
        nested.event("live_mute_click", mapOf("mute_status" to "on"))
        assertEquals("original-owner", tracker.user)
        active = false
        nested.event("live_mute_click", mapOf("mute_status" to "off"))
        assertEquals("on", tracker.properties["mute_status"])
    }
    @Test fun `hash is lowercase SHA256 UTF8 and retry stable`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", liveRequestId("abc"))
        assertEquals(liveRequestId("原键"), liveRequestId("原键"))
    }
    @Test fun `late owner and analytics failure cannot affect business`() {
        val recorder = Recorder()
        LiveAnalytics(recorder, { "old" }, { false }).event("live_mute_click")
        assertNull(recorder.user)
        LiveAnalytics(object: EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { error("sink down") }
        }, { "owner" }).event("live_mute_click")
    }
    private class Recorder: EventTracker {
        var properties = emptyMap<String, Any>(); var user: String? = null; var product = false
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = Unit
        override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            properties = parameters; user = userId; product = true
        }
    }
}
