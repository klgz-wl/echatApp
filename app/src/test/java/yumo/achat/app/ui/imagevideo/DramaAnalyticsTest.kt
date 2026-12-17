package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker

class DramaAnalyticsTest {
    private val recorded = mutableListOf<Pair<String, Map<String, Any>>>()
    private val tracker = object : EventTracker {
        override fun track(name:String, parameters:Map<String,Any>,userId:String?,onceKey:String?) { fail("PRODUCT required") }
        override fun trackProduct(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) { recorded += name to parameters }
    }
    @Test fun translatesRealCardsWithoutLegacyOutputs() {
        val a=DramaAnalytics(tracker){"owner"}
        a.event("short_drama_card_expose",mapOf("page" to "short_rank","module" to "top10","drama_id" to "d","drama_name" to "title","rank" to 3))
        assertEquals("short_top10_drama_expose",recorded.single().first)
        assertEquals("short_top10",recorded.single().second["page_name"])
        assertEquals(3,recorded.single().second["top_rank"])
        assertFalse(recorded.single().second.containsKey("analytics_role"))
    }
    @Test fun removesCustomDiagnosticsAndCompatibilityEvents() {
        val a=DramaAnalytics(tracker){"owner"}
        listOf("short_drama_load_result","page_view","feature_click","short_drama_view_end","short_drama_subscription_open","short_drama_history_expose").forEach { a.event(it) }
        assertTrue(recorded.isEmpty())
    }
    @Test fun preservesOriginalRequestAndOmitsQuotesAndPrivateFields() {
        val a=DramaAnalytics(tracker){"owner"}
        val request=dramaRequestId("original")
        a.event("short_ep_unlock_success",mapOf("request_id" to request,"diamond_cost" to 5L,"cost_coin" to 0,"unlock_id" to request,"token" to "secret","url" to "https://secret"))
        assertEquals(request,recorded.single().second["request_id"])
        assertEquals(request,recorded.single().second["unlock_id"])
        assertEquals(0,recorded.single().second["cost_coin"])
        assertFalse(recorded.single().second.containsKey("diamond_cost"))
        assertFalse(recorded.single().second.containsKey("token"))
    }
    @Test fun staleOwnerCannotEmit() {
        val a=DramaAnalytics(tracker){"owner"}.withOwner { false }
        a.event("short_home_view")
        assertTrue(recorded.isEmpty())
    }
    private fun episode(amount: Int? = 5, vip: Boolean = true, canPlay: Boolean = false, reason: String = "EPISODE_LOCKED", unlocked: Boolean? = null) =
        yumo.achat.core.backend.ShortDramaEpisode("e", 1, "", amount, vip, canPlay, reason, isUnlocked = unlocked)
    @Test fun vipOrderedGateAndUnknownAreDistinct() {
        assertEquals("pass", dramaVipCheckResult(episode()))
        assertEquals("pass", dramaVipCheckResult(episode(canPlay = true, reason = "allowed")))
        assertEquals("reject", dramaVipCheckResult(episode(reason = "VIP_EXPIRED")))
        assertEquals("reject", dramaVipCheckResult(episode(canPlay = true, reason = "VIP_REQUIRED")))
        assertNull(dramaVipCheckResult(episode(reason = "PRICE_NOT_CONFIGURED")))
    }
    @Test fun paidUnlockedIsNotFreeAndMissingQuoteStaysUnknown() {
        assertEquals("pay_only", dramaEpisodeRightType(episode(vip = false, canPlay = true, reason = "allowed", unlocked = true)))
        assertNull(dramaEpisodeRightType(episode(amount = null)))
        assertTrue(dramaEpisodeRights(episode(amount = null)).isEmpty())
    }
    @Test fun walletDelegatesKeepKnownZeroAndNeverReviveUnknownFromCaller() {
        var wallet:Long?=0;var invalidations=0;var reads=0;var owns=true
        val analytics=DramaAnalytics(tracker){"owner"}.withWallet({reads++;wallet},{wallet=null;invalidations++}).withOwner {owns}
        assertEquals(0L,analytics.walletBalance(100,false))
        analytics.walletRejected();assertEquals(1,invalidations)
        assertNull(analytics.walletBalance(100,true))
        wallet=75;assertEquals(75L,analytics.walletBalance(0,true))
        owns=false;val before=reads
        assertNull(analytics.walletBalance(100,true));analytics.walletRejected()
        assertEquals(before,reads);assertEquals(1,invalidations);assertEquals(75L,wallet)
    }

}
