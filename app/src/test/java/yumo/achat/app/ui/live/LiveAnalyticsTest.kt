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
    @Test fun `accepted report click emits both events with same frozen context and success without category`() {
        val records=mutableListOf<Triple<String,Map<String,Any>,String?>>()
        val tracker=object:EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?)=Unit
            override fun trackProduct(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){records+=Triple(name,parameters,userId)}
        }
        val analytics=LiveAnalytics(tracker,{"owner"})
        analytics.reportClicked(mapOf("room_id" to "room","room_type" to "private","anchor_id" to "anchor","source" to "home","report_type" to "other"))
        assertEquals(listOf("live_report_click","live_report_submit"),records.map{it.first})
        assertTrue(records.all{it.second["room_id"]=="room"&&it.second["room_type"]=="private"&&it.second["anchor_id"]=="anchor"&&it.second["source"]=="live_room"&&it.third=="owner"})
        assertEquals("success",records.last().second["submit_result"])
        assertTrue(records.none{it.second.containsKey("report_type")})
    }
    @Test fun `stale report owner or failed click observation never fabricates submit and exceptions stay isolated`() {
        val recorder=Recorder()
        LiveAnalytics(recorder,{"old"},{false}).reportClicked(mapOf("room_id" to "room"));assertNull(recorder.user)
        var attempts=0
        val throwing=object:EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?)=Unit
            override fun trackProduct(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){attempts++;error("sink failed")}
        }
        LiveAnalytics(throwing,{"owner"}).reportClicked(mapOf("room_id" to "room"));assertEquals(1,attempts)
    }
    @Test fun `current wallet overrides old explicit balances and unknown never revives cached value`() {
        val recorder=Recorder();var wallet:Long?=3525
        val analytics=LiveAnalytics(recorder,{"owner"},knownWallet={wallet})
        analytics.event("live_private_gift_click",mapOf("gift_id" to "gift","user_coin" to 3600L))
        assertEquals(3525L,recorder.properties["user_coin"])
        wallet=null
        analytics.event("live_private_gift_click",mapOf("gift_id" to "gift","user_coin" to 3600L))
        assertFalse(recorder.properties.containsKey("user_coin"))
        assertFalse(analytics.eventAccepted("live_balance_check",mapOf("need_coin" to 1L,"user_coin" to 3600L,"coin_balance_status" to "sufficient")))
        wallet=0
        analytics.withOwner{true}.event("live_balance_check",mapOf("need_coin" to 1L,"user_coin" to 3600L,"coin_balance_status" to "sufficient"))
        assertEquals(0L,recorder.properties["user_coin"]);assertEquals("insufficient",recorder.properties["coin_balance_status"])
    }
    private class Recorder: EventTracker {
        var properties = emptyMap<String, Any>(); var user: String? = null; var product = false
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = Unit
        override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            properties = parameters; user = userId; product = true
        }
    }
}
