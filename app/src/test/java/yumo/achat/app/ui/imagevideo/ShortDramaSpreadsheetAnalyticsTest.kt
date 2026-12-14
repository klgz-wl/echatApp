package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.ShortDramaEpisode

class ShortDramaSpreadsheetAnalyticsTest {
    @Test fun rankAndHomeCardsHaveDistinctNamesAndRetainLoadedMetadata() {
        val values = mapOf<String,Any>("page_variant" to "short_rank", "module" to "top10", "drama_id" to "d", "drama_name" to "Real title", "rank" to 3)
        val event = projectDramaSpreadsheetEvent("short_drama_card_expose",values)
        assertEquals("short_top10_drama_expose",event.first)
        assertEquals(3,event.second["top_rank"])
        assertEquals("Real title",event.second["drama_name"])
        assertEquals("list",event.second["page_variant"])
        assertEquals("short_home_top10_expose",projectDramaSpreadsheetEvent("short_drama_card_expose",values + ("page_variant" to "short_home")).first)
    }
    @Test fun uncertainUnlockDoesNotBecomeDefinitiveFailure() {
        assertEquals("short_drama_unlock_result",projectDramaSpreadsheetEvent("short_drama_unlock_result",mapOf("status" to "unknown")).first)
        val result = projectDramaSpreadsheetEvent("short_drama_unlock_result",mapOf("status" to "rejected","fail_reason" to "insufficient","request_id" to "stable"))
        assertEquals("short_ep_unlock_fail",result.first)
        assertEquals("insufficient",result.second["error_code"])
        assertEquals("stable",result.second["request_id"])
    }
    @Test fun oneUnlockOutcomeProducesOneSpreadsheetEventWithOriginalRequest() {
        val emitted=mutableListOf<Pair<String,Map<String,Any>>>()
        val tracker=object:yumo.achat.core.analytics.EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) { emitted+=name to parameters }
        }
        val analytics=DramaAnalytics(tracker){"owner"}
        val request=dramaRequestId("original-unlock")
        analytics.event("short_drama_unlock_result",mapOf("status" to "success","request_id" to request,"diamond_cost" to 7L,"price_source" to "episode_quote"))
        assertEquals("short_ep_unlock_success",emitted.single().first)
        assertEquals(request,emitted.single().second["request_id"])
        assertFalse(emitted.single().second.containsKey("cost_coin"))
        analytics.event("short_arbitrary_unapproved_event")
        assertEquals(1,emitted.size)
    }
    @Test fun explicitSheetSourcesSurviveIngress() {
        val emitted=mutableListOf<Map<String,Any>>()
        val analytics=DramaAnalytics(object:yumo.achat.core.analytics.EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) {emitted+=parameters}
        }){null}
        analytics.event("short_redirect_subscribe",mapOf("source" to "short_vip_limit"))
        assertEquals("short_vip_limit",emitted.single()["source"])
    }
    @Test fun incompleteRightsAreNotFabricatedAsFree() {
        fun episode(amount:Int?,vip:Boolean)=ShortDramaEpisode("e",1,"title",amount,vip,false,"LOCKED")
        assertEquals("unknown",dramaEpisodeRightType(episode(null,false)))
        assertEquals("free",dramaEpisodeRightType(episode(0,false)))
        assertEquals("vip_only",dramaEpisodeRightType(episode(0,true)))
        assertEquals("pay_only",dramaEpisodeRightType(episode(10,false)))
        assertEquals("vip_and_pay",dramaEpisodeRightType(episode(10,true)))
    }
}
