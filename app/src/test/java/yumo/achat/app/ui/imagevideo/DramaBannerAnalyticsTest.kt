package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.backend.ShortDramaAd

class DramaBannerAnalyticsTest {
    @Test fun exposureAndClickUseSameConfiguredTypeAndRealIdentity() {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        val tracker = object : EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { fail("PRODUCT required") }
            override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { events += name to parameters }
        }
        val analytics = DramaAnalytics(tracker) { "owner" }
        for (type in listOf("new_drama", "vip_free_drama", "all_free_drama", "activity", null, "future_type")) {
            events.clear()
            val ad = ShortDramaAd("actual-ad", "actual-drama", "new_drama", "activity", "", "VIP", "vip_free_drama", type)
            val properties = dramaBannerProperties(ad, 2)
            analytics.event("short_drama_banner_expose", properties)
            analytics.event("short_drama_banner_click", properties + mapOf("action" to "subscribe"))
            assertEquals(listOf("short_home_banner_expose", "short_home_banner_click"), events.map { it.first })
            for ((_, params) in events) {
                assertEquals("actual-ad", params["banner_id"])
                assertEquals("actual-drama", params["drama_id"])
                assertEquals(2, params["banner_index"])
                if (type == null || type == "future_type") assertFalse(params.containsKey("banner_type"))
                else assertEquals(type, params["banner_type"])
            }
        }
    }
}
