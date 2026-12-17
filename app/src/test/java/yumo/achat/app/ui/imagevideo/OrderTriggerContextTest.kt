package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test

class OrderTriggerContextTest {
    @Test fun liveSheetIncludesRealRoomAndPurchaseLocation() {
        val context = orderTriggerContext("live_room", popup = "coin_recharge", details = mapOf("room_id" to "room-42", "need_coin" to 100))
        assertEquals(mapOf("module_name" to "live", "page_name" to "live_room", "popup_name" to "coin_recharge", "button_name" to "buy_coin_pack", "room_id" to "room-42"), context)
    }
    @Test fun templateSubscriptionUsesActualTemplateId() {
        val context = orderTriggerContext("face_swap_vip_limit", subscription = true, details = mapOf("card_id" to "template-42"))
        assertEquals("template-42", context["template_id"])
        assertEquals("subscribe", context["page_name"])
        assertFalse(context.containsKey("room_id"))
    }
    @Test fun profilePurchaseDoesNotBorrowPreviouslyBrowsedEntity() {
        val context = orderTriggerContext("profile_coin", details = mapOf("drama_id" to "old-drama", "card_id" to "old-template"))
        assertFalse(context.containsKey("drama_id"))
        assertFalse(context.containsKey("template_id"))
        assertEquals("short_drama", orderTriggerContext("short", subscription = true)["module_name"])
    }
    @Test fun dramaContextUsesRealEpisodeAndDoesNotInventIdentifiers() {
        val context = orderTriggerContext("short_drama_unlock", details = mapOf("drama_id" to "drama-1", "next_episode_id" to "episode-2"))
        assertEquals("short_drama", context["module_name"])
        assertEquals("episode-2", context["episode_id"])
        assertFalse(orderTriggerContext("main").containsKey("template_id"))
    }
    @Test fun shortRechargeFreezesCurrentEpisodeInsteadOfInitialOrLaterNavigation() {
        val analytics=DramaAnalytics(yumo.achat.core.analytics.NoOpEventTracker){"user"}
        analytics.dramaId="current-drama";analytics.episodeId="initial-episode"
        analytics.episodeId="current-episode" // Accepted player/preview CTA has selected or advanced.
        val frozen=analytics.coinOrderTriggerContext()
        analytics.dramaId="another-drama";analytics.episodeId="later-episode"
        assertEquals("current-drama",frozen["drama_id"])
        assertEquals("current-episode",frozen["episode_id"])
        assertEquals("short_drama",frozen["module_name"])
        assertEquals("purchase",frozen["page_name"])
        assertEquals("buy_coin_pack",frozen["button_name"])
        val ordinary=orderTriggerContext("profile_coin")
        assertFalse(ordinary.containsKey("drama_id"));assertFalse(ordinary.containsKey("episode_id"))
    }
    @Test fun bannerSubscriptionKeepsKnownDramaWhileHeaderHasNoSelectedEntity() {
        val banner=SubscriptionReturnVisit("user","epoch",null,dramaId="banner-drama")
        val context=orderTriggerContext("short",subscription=true,details=banner.context())
        assertEquals("banner-drama",context["drama_id"])
        assertFalse(context.containsKey("episode_id"));assertFalse(context.containsKey("template_id"))
        val header=SubscriptionReturnVisit("user","epoch",null)
        assertFalse(orderTriggerContext("short",subscription=true,details=header.context()).containsKey("drama_id"))
    }

}
