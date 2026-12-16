package yumo.achat.app.ui.imagevideo

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.projectSpreadsheetEvents
import yumo.achat.core.backend.*

/** Product confirmation: VIP is eligibility; only a real coin purchase is an unlock. */
class ConfirmedDramaEligibilityTest {
    private class Gateway(var current: ShortDramaEpisode) : ShortDramaPlaybackGateway {
        var purchases = 0
        var plays = 0
        override suspend fun shortDramaDetail(dramaId: String) = ShortDramaDetail(dramaId, "Drama", "", emptyList(), listOf(current), 1)
        override suspend fun playDramaEpisode(dramaId: String, episodeId: String): DramaPlaybackGrant {
            plays++
            return DramaPlaybackGrant("authorization", "grant", "media", "2030-01-01T00:00:00Z", emptyList())
        }
        override suspend fun refreshDramaGrant(grant: String) = error("unexpected refresh")
        override suspend fun resolveDramaMedia(resolverUrl: String) = ResolvedDramaPreview("media", "2030-01-01T00:00:00Z")
        override suspend fun resolveDramaSubtitle(resolverUrl: String) = error("no subtitles")
        override suspend fun unlockDramaEpisode(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String) { purchases++ }
        override suspend fun homeFeed(requestId: String): HomeFeedBatch = error("unused")
        override suspend fun acknowledgeHomeFeed(batchId: String, displayedThroughIndex: Int, idempotencyKey: String) = Unit
        override suspend fun resolveDramaPreview(resolverUrl: String) = error("unused")
    }

    @Test fun vipFreeAndPreviouslyPurchasedEligibilityNeverCreatesPurchaseOrGlobalConsumption() {
        for (isFree in listOf(true, false)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val facts = mutableListOf<Pair<String, Map<String, Any>>>()
            val gateway = Gateway(ShortDramaEpisode("episode", 1, "Episode", if(isFree) 0 else 5, true, true, "allowed", isFree, !isFree))
            val store = object : DramaUnlockStore {
                override fun pending(dramaId: String, episodeId: String, amount: Int): DramaUnlockIntent = error("eligibility cannot create purchase intent")
                override fun clear(intent: DramaUnlockIntent) = error("no purchase intent")
            }
            val tracker = object : EventTracker {
                override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { facts += name to parameters }
            }
            val controller = ShortDramaPlaybackController(gateway, scope, store).apply { analytics = DramaAnalytics(tracker) { "user" } }
            try {
                controller.startConfirmedUnlock("drama", "episode", 5)
                controller.confirmUnlock()
                assertFalse(controller.watchPaidEpisode(100))
                assertEquals(1, gateway.plays)
                assertEquals(0, gateway.purchases)
                assertEquals(0L, controller.unlockSuccessSerial)
                assertEquals(listOf("pass"), facts.filter { it.first == "short_next_ep_check_vip" }.map { it.second["check_result"] })
                assertTrue(facts.none { it.first.startsWith("short_ep_unlock") || it.first == "short_vip_access" })
                assertTrue(facts.flatMap { projectSpreadsheetEvents(it.first, it.second) }.isEmpty())
            } finally { controller.close(); scope.cancel() }
        }
    }

    @Test fun eligibilityUsesOnlyAuthoritativePassRejectEvidenceAndDoesNotAddFirstAccessEvent() {
        val episode = ShortDramaEpisode("e", 1, "Episode", 5, true, false, "VIP_REQUIRED")
        assertEquals("reject", dramaVipCheckResult(episode))
        assertEquals("reject", dramaVipCheckResult(episode.copy(accessReason = "VIP_EXPIRED")))
        assertEquals("pass", dramaVipCheckResult(episode.copy(accessReason = "EPISODE_LOCKED")))
        assertNull(dramaVipCheckResult(episode.copy(accessReason = "unknown")))
        val emitted = mutableListOf<String>()
        val tracker = object : EventTracker {
            override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { emitted += name }
        }
        DramaAnalytics(tracker) { "user" }.event("short_vip_access", mapOf("episode_id" to "e"))
        assertTrue(emitted.isEmpty())
        for (name in listOf("short_next_ep_check_vip", "short_vip_access")) {
            for (result in listOf("pass", "reject")) {
                assertTrue(projectSpreadsheetEvents(name, mapOf("check_result" to result, "request_id" to "request", "cost_coin" to 5)).isEmpty())
            }
        }
    }
}
