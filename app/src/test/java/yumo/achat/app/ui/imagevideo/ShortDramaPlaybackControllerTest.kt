package yumo.achat.app.ui.imagevideo

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.*

class ShortDramaPlaybackControllerTest {
    private class Store : DramaUnlockStore {
        var value: DramaUnlockIntent? = null
        var sequence = 0
        var broken = false
        var clearBroken = false
        override fun pending(dramaId: String, episodeId: String, amount: Int): DramaUnlockIntent = if (broken) error("storage failure") else value ?: DramaUnlockIntent(dramaId, episodeId, amount, "key${++sequence}").also { value = it }
        override fun clear(intent: DramaUnlockIntent) { if (clearBroken) error("storage failure"); value = null }
    }
    private class Gateway : ShortDramaPlaybackGateway {
        var plays = 0; var refreshes = 0
        var nextReason = "allowed"
        var refreshFailure: String? = null
        var refreshFailureStatus = 0
        var playFailureCode: String? = null
        var playFailureStatus = 0
        var expiry = "2030-01-01T00:00:00Z"
        var mediaExpiry: String? = null
        var detailHeld: CompletableDeferred<Unit>? = null
        var unlockHeld: CompletableDeferred<Unit>? = null
        var subtitleExpiry: String? = null
        var subtitleFailure = false
        var mediaResolverHeld:CompletableDeferred<Unit>?=null
        var offeredSubtitles=listOf(DramaSubtitle("en","en","English","vtt","subtitle"))
        var vipA = false
        var amount: Int? = 5; var reason = "EPISODE_LOCKED"
        var unlocked = true; var failure: String? = null; var failureStatus = 0; var playFailure = false
        val keys = mutableListOf<String>()
        var held: CompletableDeferred<Unit>? = null
        override suspend fun shortDramaDetail(dramaId: String): ShortDramaDetail { detailHeld?.await(); return ShortDramaDetail(dramaId,"Drama","", emptyList(),listOf(ShortDramaEpisode("a",3,"A",amount,vipA,unlocked,reason),ShortDramaEpisode("b",4,"B",if(nextReason=="allowed")0 else 5,nextReason=="VIP_REQUIRED",nextReason=="allowed",nextReason)),2) }
        private fun grant(id: String) = DramaPlaybackGrant(id,id,"media/$id",expiry,offeredSubtitles)
        override suspend fun playDramaEpisode(dramaId: String, episodeId: String): DramaPlaybackGrant { plays++; playFailureCode?.let { throw HomeFeedServiceException(it,playFailureStatus) }; if (playFailure) throw HomeFeedServiceException("HOME_NETWORK_ERROR"); if (episodeId == "a") held?.await(); return grant(episodeId) }
        override suspend fun refreshDramaGrant(grant: String): DramaPlaybackGrant { refreshes++; refreshFailure?.let { throw HomeFeedServiceException(it,refreshFailureStatus) }; return grant(grant) }
        override suspend fun resolveDramaMedia(resolverUrl: String):ResolvedDramaPreview {mediaResolverHeld?.await();return ResolvedDramaPreview(resolverUrl,mediaExpiry ?: expiry)}
        override suspend fun resolveDramaSubtitle(resolverUrl: String): ResolvedDramaPreview { if (subtitleFailure) error("subtitle failure"); return ResolvedDramaPreview(resolverUrl,subtitleExpiry ?: expiry) }
        var unlockResult = DramaUnlockResult(true)
        override suspend fun unlockDramaEpisodeResult(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String): DramaUnlockResult {
            unlockDramaEpisode(dramaId,episodeId,confirmedAmount,idempotencyKey)
            return unlockResult
        }
        override suspend fun unlockDramaEpisode(dramaId: String, episodeId: String, confirmedAmount: Int, idempotencyKey: String) { keys += idempotencyKey; unlockHeld?.await(); failure?.let { throw HomeFeedServiceException(it,failureStatus) }; unlocked = true }
        override suspend fun homeFeed(requestId: String): HomeFeedBatch = error("unused")
        override suspend fun acknowledgeHomeFeed(batchId: String, displayedThroughIndex: Int, idempotencyKey: String) = Unit
        override suspend fun resolveDramaPreview(resolverUrl: String) = resolveDramaMedia(resolverUrl)
    }
    @Test fun languageChangedDuringMainResolverCannotBeOverwrittenByDefaultTrack()=runBlocking {
        val hold=CompletableDeferred<Unit>()
        val g=Gateway().apply {mediaResolverHeld=hold;offeredSubtitles=listOf(
            DramaSubtitle("en","en","English","vtt","subtitle-en"),DramaSubtitle("fr","fr","French","vtt","subtitle-fr"))}
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        c.selectSubtitle("fr");assertEquals("subtitle-fr",c.subtitleMedia?.url)
        hold.complete(Unit);yield()
        assertEquals("fr",c.selectedSubtitleId);assertEquals("subtitle-fr",c.subtitleMedia?.url)
        assertEquals(1,g.plays);c.close();scope.cancel()
    }
    @Test fun firstServerSubtitleIsSelectedByDefaultAndEmptyListStaysUnavailable() {
        for(available in listOf(true,false)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            val g=Gateway().apply {offeredSubtitles=if(available)listOf(DramaSubtitle("fr","fr","French","vtt","subtitle"),DramaSubtitle("en","en","English","vtt","subtitle")) else emptyList()}
            val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
            assertEquals(if(available)"fr" else null,c.selectedSubtitleId)
            assertEquals(available,c.subtitleMedia!=null)
            if(available){c.selectSubtitle("en");c.setVisible(false);c.setVisible(true);assertEquals("en",c.selectedSubtitleId)}
            assertEquals(1,g.plays);c.close();scope.cancel()
        }
    }
    @Test fun homeWatchUnlocksAtConfirmedPriceOnlyOnceAndThenPlays() = runBlocking {
        val g=Gateway().apply { unlocked=false }; val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store())
        c.startConfirmedUnlock("d","a",5)
        assertEquals(1,g.keys.size); assertEquals(1,g.plays)
        assertEquals("a",c.episode?.episodeId); assertNotNull(c.media)
        c.setVisible(false);c.setVisible(true)
        assertEquals(1,g.keys.size)
        c.close();scope.cancel()
    }
    @Test fun homeWatchPriceChangeOrExistingEntitlementNeverCharges() = runBlocking {
        for (entitled in listOf(false,true)) {
            val g=Gateway().apply { unlocked=entitled;amount=7 };val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            val c=ShortDramaPlaybackController(g,scope,Store());c.startConfirmedUnlock("d","a",5)
            assertTrue(g.keys.isEmpty())
            assertEquals(if(entitled) DramaPlaybackAction.None else DramaPlaybackAction.UnlockRequired,c.action)
            if(!entitled)assertEquals("PRICE_CHANGED",c.errorCode)
            c.close();scope.cancel()
        }
    }
    @Test fun homeWatchInsufficientServerBalanceKeepsEpisodeForTopUpWithoutRetryingCharge() = runBlocking {
        val g=Gateway().apply {unlocked=false;failure="INSUFFICIENT_BALANCE"};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.startConfirmedUnlock("d","a",5)
        assertEquals(DramaPlaybackAction.TopUpRequired,c.action)
        c.setVisible(false);c.setVisible(true)
        assertEquals("a",c.episode?.episodeId);assertEquals(1,g.keys.size)
        assertEquals(DramaPlaybackAction.UnlockRequired,c.action)
        c.close();scope.cancel()
    }
    @Test fun homeEntitledEpisodeCompletesWithoutTenSecondStopOrAutomaticNext() = runBlocking {
        val g=Gateway();val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        c.updatePosition(15000,20000)
        assertTrue(c.playing);assertFalse(c.completed);assertEquals("a",c.episode?.episodeId)
        c.episodeEnded("a",c.grant!!.authorizationId,advance=false)
        assertTrue(c.completed);assertFalse(c.playing);assertEquals("a",c.episode?.episodeId)
        assertEquals(1,g.plays);assertTrue(g.keys.isEmpty())
        c.close();scope.cancel()
    }
    @Test fun watchFullAfterHomeEndReplaysSameEpisodeWithoutRatingOrAnotherCharge() = runBlocking {
        val g=Gateway();val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        c.updatePosition(20000,20000);c.episodeEnded("a",c.grant!!.authorizationId,advance=false)
        assertFalse(c.seriesCompleted)
        val previousReplay=c.replaySerial
        c.start("d",restartCompleted=true)
        assertEquals(previousReplay+1,c.replaySerial)
        assertFalse(c.completed);assertFalse(c.seriesCompleted);assertTrue(c.playing)
        assertEquals(0L,c.positionMs);assertEquals("a",c.episode?.episodeId)
        assertEquals(1,g.plays);assertTrue(g.keys.isEmpty());assertNotNull(c.media)
        c.close();scope.cancel()
    }
    @Test fun fullPlayerEntryKeepsInProgressHomePosition() = runBlocking {
        val g=Gateway();val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d");c.updatePosition(8000,20000)
        c.start("d",restartCompleted=true)
        assertEquals(8000L,c.positionMs);assertEquals(1,g.plays);assertFalse(c.seriesCompleted)
        c.close();scope.cancel()
    }
    @Test fun confirmTelemetryRequiresRealSufficientWalletPrecheck() {
        for(balance in listOf(4,5)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val events=OutcomeEvents()
                val c=ShortDramaPlaybackController(Gateway().apply{unlocked=false},scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
                c.start("d");c.watchPaidEpisode(balance)
                val confirmations=events.values.filter{it.first=="short_ep_pay_confirm_click"}
                if(balance<5)assertTrue(confirmations.isEmpty()) else {
                    assertEquals(1,confirmations.size)
                    assertEquals(5,confirmations.single().second["need_coin"])
                    assertEquals("short_player_episode",confirmations.single().second["source"])
                    assertEquals("a",confirmations.single().second["episode_id"])
                }
            } finally {scope.cancel()}
        }
    }
    @Test fun paidWatchWithEnoughBalanceUnlocksAndPlaysExactlyOnce() = runBlocking {
        val g=Gateway().apply {unlocked=false};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        assertFalse(c.watchPaidEpisode(5));assertEquals(1,g.keys.size);assertEquals(1,g.plays)
        c.rechargeSucceeded();assertEquals(1,g.keys.size)
        c.close();scope.cancel()
    }
    @Test fun insufficientPaidWatchOnlyContinuesAfterConfirmedRechargeAndOnlyOnce() = runBlocking {
        val g=Gateway().apply {unlocked=false};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        assertTrue(c.watchPaidEpisode(4));assertTrue(g.keys.isEmpty())
        c.setVisible(false);c.setVisible(true);assertTrue(g.keys.isEmpty())
        c.rechargeSucceeded();c.rechargeSucceeded()
        assertEquals("a",c.episode?.episodeId);assertEquals(1,g.keys.size);assertEquals(1,g.plays)
        c.close();scope.cancel()
    }
    @Test fun rechargeRevalidatesVipAndPriceBeforeCharging() = runBlocking {
        for(vip in listOf(false,true)) {
            val g=Gateway().apply {unlocked=false};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            val c=ShortDramaPlaybackController(g,scope,Store());c.start("d");assertTrue(c.watchPaidEpisode(0))
            g.reason=if(vip)"VIP_REQUIRED" else "EPISODE_LOCKED";if(!vip)g.amount=7
            c.rechargeSucceeded();assertTrue(g.keys.isEmpty());assertEquals(0,g.plays)
            assertEquals(if(vip)DramaPlaybackAction.VipRequired else DramaPlaybackAction.UnlockRequired,c.action)
            c.close();scope.cancel()
        }
    }
    @Test fun serverInsufficientBalanceUsesSamePurchaseKeyAfterRecharge() = runBlocking {
        val g=Gateway().apply {unlocked=false;failure="INSUFFICIENT_BALANCE"};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d")
        assertFalse(c.watchPaidEpisode(5));assertEquals(DramaPlaybackAction.TopUpRequired,c.action)
        g.failure=null;c.rechargeSucceeded();c.rechargeSucceeded()
        assertEquals(2,g.keys.size);assertEquals(g.keys[0],g.keys[1]);assertEquals(1,g.plays)
        c.close();scope.cancel()
    }
    @Test fun selectingAnotherEpisodeCancelsRechargeContinuation() = runBlocking {
        val g=Gateway().apply {unlocked=false};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d");assertTrue(c.watchPaidEpisode(0))
        c.selectEpisode("b");c.rechargeSucceeded();assertTrue(g.keys.isEmpty());assertEquals("b",c.episode?.episodeId)
        c.close();scope.cancel()
    }
    @Test fun automaticNextEpisodeWaitsForSubscriptionOrPaymentWithoutUnlocking() = runBlocking {
        for (reason in listOf("VIP_REQUIRED","EPISODE_LOCKED")) {
            val g=Gateway().apply {nextReason=reason};val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            val c=ShortDramaPlaybackController(g,scope,Store());c.start("d");c.episodeEnded("a",c.grant!!.authorizationId)
            assertEquals("b",c.episode?.episodeId);assertEquals(1,g.plays);assertTrue(g.keys.isEmpty())
            assertEquals(if(reason=="VIP_REQUIRED")DramaPlaybackAction.VipRequired else DramaPlaybackAction.UnlockRequired,c.action)
            c.close();scope.cancel()
        }
    }
    @Test fun completionAdvancesActualEpisodeAndFinishesWithoutLoop() = runBlocking {
        val g=Gateway(); val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        c.episodeEnded("a", c.grant!!.authorizationId)
        assertEquals("b",c.episode?.episodeId); assertEquals(2,g.plays)
        c.episodeEnded("a","a"); assertEquals(2,g.plays)
        c.episodeEnded("b",c.grant!!.authorizationId)
        assertTrue(c.completed); assertTrue(c.seriesCompleted); assertFalse(c.playing); assertEquals(2,g.plays)
        c.close(); scope.cancel()
    }
    @Test fun sameDramaCanOpenExplicitHistoryEpisode() = runBlocking {
        val g=Gateway(); val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        c.start("d","b"); assertEquals("b",c.episode?.episodeId); assertEquals(2,g.plays)
        c.close(); scope.cancel()
    }
    @Test fun pausedBackgroundReturnDoesNotRenewUntilPlaybackResumes() = runBlocking {
        val g=Gateway(); val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store());c.start("d");c.setPlaying(false)
        c.setVisible(false);c.setVisible(true);assertEquals(0,g.refreshes)
        c.close();scope.cancel()
    }
    @Test fun pauseCancelsScheduledRefresh() = runBlocking {
        val g=Gateway(); val tick=CompletableDeferred<Unit>()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val c=ShortDramaPlaybackController(g,scope,Store(),wait={tick.await()})
        c.start("d"); c.setPlaying(false); tick.complete(Unit); yield()
        assertEquals(0,g.refreshes); c.close(); scope.cancel()
    }
    @Test fun resumeAndManualRefreshNeverReplay() = runBlocking {
        val g = Gateway(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store())
        c.start("d"); assertEquals("a",c.episode?.episodeId); assertEquals(1,g.plays)
        c.updatePosition(400,1000); c.setVisible(false); c.setVisible(true)
        c.retry(); assertEquals(1,g.plays); assertTrue(g.refreshes >= 1); assertEquals(400L,c.positionMs)
        c.close(); scope.cancel()
    }
    @Test fun switchingDiscardsOldEpisode() = runBlocking {
        val g = Gateway(); g.held = CompletableDeferred()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.selectEpisode("b"); g.held!!.complete(Unit)
        assertEquals("b",c.grant?.grant); c.close(); scope.cancel()
    }
    @Test fun unknownUnlockRetriesSameKey() = runBlocking {
        val g = Gateway().apply { unlocked = false; failure = "HOME_NETWORK_ERROR" }; val store = Store()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,store); c.start("d"); c.confirmUnlock(); g.failure = null; c.retry()
        assertEquals(listOf("key1","key1"),g.keys); assertNull(store.value); assertEquals(1,g.plays); assertEquals(1L,c.unlockSuccessSerial); c.close(); scope.cancel()
    }
    @Test fun priceChangeRequiresNewConfirmation() = runBlocking {
        val g = Gateway().apply { unlocked = false; failure = "PRICE_CHANGED" }; val store = Store()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,store); c.start("d"); c.confirmUnlock()
        assertNull(store.value); assertEquals(DramaPlaybackAction.UnlockRequired,c.action); assertEquals(1,g.keys.size); assertEquals(0,g.plays)
        g.failure = null; c.confirmUnlock(); assertEquals(listOf("key1","key2"),g.keys); assertEquals(1,g.plays)
        c.close(); scope.cancel()
    }
    @Test fun inactiveCancelsRenewal() = runBlocking {
        val g = Gateway(); val tick = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store(),wait = { tick.await() }); c.start("d"); c.setVisible(false); tick.complete(Unit)
        assertEquals(0,g.refreshes); c.close(); scope.cancel()
    }
    @Test fun unknownPlayDoesNotRetryOnResume() = runBlocking {
        val g = Gateway().apply { playFailure = true }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        c.setVisible(false); c.setVisible(true); assertEquals(1,g.plays)
        c.retry(); assertEquals(2,g.plays); c.close(); scope.cancel()
    }
    @Test fun timerRefreshesWithoutReplay() = runBlocking {
        val g = Gateway(); val ticks = kotlinx.coroutines.channels.Channel<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store(),wait = { ticks.receive() })
        c.start("d"); c.updatePosition(300,900); ticks.send(Unit)
        assertEquals(1,g.refreshes); assertEquals(1,g.plays); assertEquals(300L,c.positionMs)
        c.close(); scope.cancel()
    }

    @Test fun missingPriceCannotUnlockAndFreeAmountCannotBypassVip() = runBlocking {
        val g = Gateway().apply { unlocked = false; amount = null; reason = "PRICE_NOT_CONFIGURED" }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.confirmUnlock()
        assertEquals(DramaPlaybackAction.Unavailable,c.action); assertTrue(g.keys.isEmpty()); assertEquals(0,g.plays)
        g.amount = 0; g.reason = "VIP_REQUIRED"; c.retry(); c.confirmUnlock()
        assertEquals(DramaPlaybackAction.VipRequired,c.action); assertTrue(g.keys.isEmpty()); assertEquals(0,g.plays)
        c.close(); scope.cancel()
    }

    @Test fun failedPendingWriteDoesNotPurchase() = runBlocking {
        val g = Gateway().apply { unlocked = false }; val store = Store().apply { broken = true }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,store); c.start("d"); c.confirmUnlock()
        assertEquals(DramaPlaybackAction.Retry,c.action); assertTrue(g.keys.isEmpty()); assertEquals(0,g.plays)
        c.close(); scope.cancel()
    }
    @Test fun malformedOrExpiredGrantIsNeverPublished() = runBlocking {
        for (expiry in listOf("invalid", "2000-01-01T00:00:00Z")) {
            val g = Gateway().apply { this.expiry = expiry }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d")
            assertNull(c.grant); assertNull(c.media); assertEquals(DramaPlaybackAction.Retry,c.action)
            c.close(); scope.cancel()
        }
    }
    @Test fun nonExtendingRefreshStopsWithManualRetryAndClearsMedia() = runBlocking {
        val g = Gateway(); val ticks = kotlinx.coroutines.channels.Channel<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val current = java.time.Instant.parse(g.expiry).toEpochMilli() - 10_000
        val c = ShortDramaPlaybackController(g,scope,Store(),now = { current },wait = { ticks.receive() })
        c.start("d"); assertNotNull(c.media); ticks.send(Unit)
        assertEquals(1,g.refreshes); assertEquals(1,g.plays); assertNull(c.media)
        assertNotNull(c.grant); assertEquals(DramaPlaybackAction.Retry,c.action)
        c.setVisible(false); c.setVisible(true); assertEquals(1,g.refreshes)
        c.close(); scope.cancel()
    }

    @Test fun failedClearKeepsOriginalPurchaseIntentForSafeRetry() = runBlocking {
        val g = Gateway().apply { unlocked = false }; val store = Store().apply { clearBroken = true }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,store); c.start("d"); c.confirmUnlock()
        assertEquals(DramaPlaybackAction.Retry,c.action); assertNotNull(store.value); assertEquals(0,g.plays)
        store.clearBroken = false; c.retry(); assertEquals(listOf("key1","key1"),g.keys); assertEquals(1,g.plays)
        c.close(); scope.cancel()
    }
    @Test fun expiredResolvedMediaIsNeverPublished() = runBlocking {
        val g = Gateway().apply { mediaExpiry = "2000-01-01T00:00:00Z" }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        assertNull(c.media); assertNotNull(c.grant); assertEquals(DramaPlaybackAction.Retry,c.action)
        c.close(); scope.cancel()
    }

    @Test fun mediaFailureRetriesWithRefreshAndPreservesPosition() = runBlocking {
        val g = Gateway(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.updatePosition(450,900)
        c.reportMediaError()
        assertNull(c.media); assertNotNull(c.grant); assertFalse(c.playing)
        assertEquals("DRAMA_MEDIA_ERROR",c.errorCode); assertEquals(DramaPlaybackAction.Retry,c.action)
        c.retry(); assertEquals(1,g.plays); assertEquals(1,g.refreshes)
        assertTrue(c.playing); assertNotNull(c.media); assertEquals(450L,c.positionMs)
        c.setPlaying(false); c.setVisible(false); c.setVisible(true)
        assertFalse(c.playing)
        c.close(); scope.cancel()
    }

    @Test fun hiddenDetailCompletionDefersPlayUntilVisible() = runBlocking {
        val g = Gateway().apply { detailHeld = CompletableDeferred() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.setVisible(false)
        g.detailHeld!!.complete(Unit); assertNotNull(c.episode); assertEquals(0,g.plays)
        c.setVisible(true); assertEquals(1,g.plays); c.close(); scope.cancel()
    }
    @Test fun subtitleSelectionAndRemovalRescheduleEarliestExpiry() = runBlocking {
        val g = Gateway().apply { subtitleExpiry = "2029-12-31T23:59:00Z" }
        val waits = mutableListOf<Long>(); val tick = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val current = java.time.Instant.parse(g.expiry).toEpochMilli() - 300_000
        val c = ShortDramaPlaybackController(g,scope,Store(),now = { current },wait = { waits += it; tick.await() })
        c.start("d"); assertEquals(220_000L,waits.last())
        c.selectSubtitle("en"); assertEquals(220_000L,waits.last()); assertNotNull(c.subtitleMedia)
        c.selectSubtitle(null); assertEquals(280_000L,waits.last()); assertNull(c.subtitleMedia)
        g.subtitleFailure = true; c.selectSubtitle("en"); assertNotNull(c.media); assertNotNull(c.errorCode)
        c.close(); scope.cancel()
    }

    @Test fun confirmedUnlockFinishesHiddenButDefersPlay() = runBlocking {
        val g = Gateway().apply { unlocked = false; unlockHeld = CompletableDeferred() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.confirmUnlock(); c.setVisible(false)
        g.unlockHeld!!.complete(Unit); assertTrue(g.unlocked); assertEquals(0,g.plays)
        c.setVisible(true); assertEquals(1,g.plays); c.close(); scope.cancel()
    }

    @Test fun restoredVipRefreshesExistingGrantWithoutNewPlay() = runBlocking {
        val g = Gateway(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        g.refreshFailure = "VIP_REQUIRED"; c.retry()
        assertEquals(DramaPlaybackAction.VipRequired,c.action); assertNotNull(c.grant); assertNull(c.media)
        c.setVisible(false); g.refreshFailure = null; c.setVisible(true)
        assertEquals(1,g.plays); assertEquals(2,g.refreshes); assertNotNull(c.media)
        c.close(); scope.cancel()
    }
    @Test fun priceChangeToAlreadyAllowedStartsPlaybackWithoutAnotherPurchase() = runBlocking {
        val g = Gateway().apply { unlocked = false; failure = "PRICE_CHANGED"; unlockHeld = CompletableDeferred() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d"); c.confirmUnlock()
        g.unlocked = true; g.unlockHeld!!.complete(Unit)
        assertEquals(1,g.keys.size); assertEquals(1,g.plays); assertNotNull(c.media)
        c.close(); scope.cancel()
    }

    @Test fun deniedGrantRequiresExplicitRetryForFreshPlayback() = runBlocking {
        val g = Gateway(); val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val c = ShortDramaPlaybackController(g,scope,Store()); c.start("d")
        g.refreshFailure = "GRANT_DENIED"; c.retry()
        assertNull(c.grant); assertNull(c.media); assertEquals(DramaPlaybackAction.Unavailable,c.action)
        c.setVisible(false); c.setVisible(true); assertEquals(1,g.plays); assertEquals(1,g.refreshes)
        g.refreshFailure = null; c.retry(); assertEquals(2,g.plays); assertNotNull(c.media)
        c.setPlaying(false); c.selectEpisode("b"); assertTrue(c.playing); assertEquals("b",c.episode?.episodeId)
        c.close(); scope.cancel()
    }

    private class OutcomeEvents : yumo.achat.core.analytics.EventTracker {
        val values=mutableListOf<Pair<String,Map<String,Any>>>()
        override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){values+=name to parameters}
    }
    @Test fun vipPaidLockedPassIsOncePerVisitAndNeverPurchase() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val gateway = Gateway().apply { vipA = true; unlocked = false }
            val events = OutcomeEvents()
            val c = ShortDramaPlaybackController(gateway, scope, Store()).apply { analytics = DramaAnalytics(events) { "user" } }
            c.start("d", "a")
            c.retry()
            val checks = events.values.filter { it.first == "short_next_ep_check_vip" }
            assertEquals(1, checks.size)
            assertEquals("pass", checks.single().second["check_result"])
            assertTrue(events.values.none { it.first == "short_ep_unlock_success" })
            assertTrue(gateway.keys.isEmpty())
            c.selectEpisode("b"); c.selectEpisode("a")
            assertEquals(2, events.values.count { it.first == "short_next_ep_check_vip" })
            c.close()
        } finally { scope.cancel() }
    }
    @Test fun outcomeUnlockUnknownRetryPreservesOriginalDigestAndQuote() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply{unlocked=false;failure="HOME_NETWORK_ERROR";unlockResult=DramaUnlockResult(true, debit=yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(8,3,5))};val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
            c.startConfirmedUnlock("d","a",5);gateway.failure=null;c.retry()
            val results=events.values.filter{it.first=="short_ep_unlock_success"}.map{it.second}
            assertEquals(1,results.size)
            assertEquals(3L,results.single()["cost_coin"])
            assertEquals(dramaRequestId("key1"), results.single()["unlock_id"])
            assertTrue(events.values.none { it.first == "short_ep_unlock_fail" })
            assertEquals(results.first()["request_id"],results.last()["request_id"])
            assertTrue(results.first()["request_id"].toString().matches(Regex("[0-9a-f]{64}")))
            assertTrue(results.all{!it.containsKey("diamond_cost")})
            assertEquals(listOf("key1","key1"),gateway.keys)
        } finally {scope.cancel()}
    }
    @Test fun actualDebitWinsOverQuoteAndPreservesZeroBalanceAndSource() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply { unlocked=false; unlockResult=DramaUnlockResult(true,"real-unlock",
                yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(3,3,0)) }
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply { analytics=DramaAnalytics(events){"user"}.apply { entrySource="short_home_history"; source="short_home_history" } }
            c.startConfirmedUnlock("d","a",5)
            val result=events.values.single {it.first=="short_ep_unlock_success"}.second
            assertEquals(3L,result["cost_coin"]);assertEquals(0L,result["balance_after"])
            assertEquals("real-unlock",result["unlock_id"]);assertEquals(dramaRequestId("key1"),result["request_id"])
            assertEquals("short_home_history",result["source"]);assertEquals(1,gateway.plays)
        } finally {scope.cancel()}
    }
    @Test fun confirmedCoinUnlockWithoutOptionalDebitReportsSuccessAndContinuesPlayback() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply { unlocked=false; unlockResult=DramaUnlockResult(true,"owned") }
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply { analytics=DramaAnalytics(events){"user"} }
            c.startConfirmedUnlock("d","a",5)
            assertEquals(1,gateway.plays);assertEquals(1L,c.unlockSuccessSerial)
            val result=events.values.single {it.first=="short_ep_unlock_success"}.second
            assertEquals("owned",result["unlock_id"])
            assertEquals(dramaRequestId("key1"),result["request_id"])
            assertEquals("d",result["drama_id"]);assertEquals("a",result["episode_id"])
            assertTrue(listOf("cost_coin","balance_before","balance_after").none(result::containsKey))
        } finally {scope.cancel()}
    }
    @Test fun priceChangeNeverReportsConfirmedQuoteAsDebit() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply{unlocked=false;failure="PRICE_CHANGED"};val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
            c.startConfirmedUnlock("d","a",5)
            assertTrue(events.values.none { it.first=="short_ep_unlock_success" })
            assertTrue(events.values.none { it.second.containsKey("cost_coin") })
        } finally { scope.cancel() }
    }
    @Test fun outcomeStagesDoNotTreatSubtitleOrMediaFailureAsSuccessfulReadiness() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply{subtitleFailure=true};val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
            c.start("d")
            val stages=events.values.filter{it.first=="short_drama_load_result"}.map{it.second}
            assertTrue(stages.isEmpty())
            assertTrue(stages.isEmpty())
            assertTrue(stages.isEmpty())
            assertTrue(stages.isEmpty())
            assertTrue(stages.none{it.values.any{value->value.toString().contains("media/")||value.toString().contains("subtitle failure")}})
            assertNotNull(c.media)
        } finally {scope.cancel()}
    }
    @Test fun outcomeSummaryWaitsForRealEpisodeExitAndPreservesOriginalViewContext() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val events=OutcomeEvents();val g=Gateway()
            val helper=DramaAnalytics(events){"user"}.apply{entrySource="short_history"}
            val c=ShortDramaPlaybackController(g,scope,Store()).apply{analytics=helper;analyticsClock={600}}
            c.start("d")
            val view=c.analyticsSession.identity("a",0)
            c.analyticsSession.capture(mapOf("drama_id" to "d","episode_id" to "a","entry_source" to "short_history","page_name" to "short_drama_player"))
            c.analyticsSession.started("a",0);c.analyticsSession.playing("a",0,true,100)
            c.analyticsSession.playing("a",0,false,400)
            c.setVisible(false);c.setVisible(true)
            assertEquals(view,c.analyticsSession.identity("a",0))
            assertTrue(events.values.none{it.first=="short_drama_view_end"})
            helper.entrySource="short_all";c.selectEpisode("b")
            assertTrue(events.values.none{it.first=="short_drama_view_end"})
        } finally {scope.cancel()}
    }
    @Test fun outcomeTransportCannotAssertDefinitiveUnlockRejectionFromCodeAlone() {
        for((status,code) in listOf(500 to "PRICE_CHANGED",408 to "INSUFFICIENT_BALANCE",429 to "EPISODE_FREE")){
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val events=OutcomeEvents();val store=Store();val gateway=Gateway().apply{unlocked=false;failure=code;failureStatus=status}
                val c=ShortDramaPlaybackController(gateway,scope,store).apply{analytics=DramaAnalytics(events){"user"}}
                c.startConfirmedUnlock("d","a",5)
                assertTrue(events.values.none {it.first=="short_ep_unlock_fail"})
                assertEquals(1,gateway.keys.size)
                if(status==408)assertEquals("key1",store.value!!.idempotencyKey)
            }finally{scope.cancel()}
        }
    }
    @Test fun outcomeDeterministicUnlockDenialKeepsOriginalQuoteAndControlledReason() {
        for((status,code,reason) in listOf(Triple(0,"PRICE_CHANGED","price_changed"),Triple(402,"INSUFFICIENT_BALANCE","insufficient"),Triple(409,"EPISODE_FREE","became_free"))){
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val events=OutcomeEvents();val gateway=Gateway().apply{unlocked=false;failure=code;failureStatus=status}
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
                c.startConfirmedUnlock("d","a",5)
                val result=events.values.single{it.first=="short_ep_unlock_fail"}.second
                assertEquals(reason,result["error_code"])
                assertFalse(result.containsKey("diamond_cost"))
            }finally{scope.cancel()}
        }
    }
    @Test fun outcomeCancelledOldDetailNeverLeaksIntoNewDrama()=runBlocking {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val hold=CompletableDeferred<Unit>();val gateway=Gateway().apply{detailHeld=hold};val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply{analytics=DramaAnalytics(events){"user"}}
            c.start("old");c.start("new");hold.complete(Unit);yield()
            val loads=events.values.filter{it.first=="short_drama_load_result"}
            assertTrue(loads.isEmpty());assertEquals("new",c.detail?.dramaId)
        }finally{scope.cancel()}
    }
    @Test fun vipAuthorizationRejectReportsCompleteTarget() {
        for ((code,status) in listOf("VIP_REQUIRED" to 403,"VIP_EXPIRED" to 403,"VIP_REQUIRED" to 200,"VIP_EXPIRED" to 200)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val gateway=Gateway().apply { vipA=true; reason="allowed"; playFailureCode=code; playFailureStatus=status }
                val events=OutcomeEvents()
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply { analytics=DramaAnalytics(events){"user"} }
                c.start("d","a")
                assertEquals(DramaPlaybackAction.VipRequired,c.action)
                val checks=events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second}
                assertEquals(listOf("pass","reject"),checks.map {it["check_result"]})
                assertEquals("d",checks.last()["drama_id"])
                assertEquals("a",checks.last()["next_episode_id"])
                assertEquals("short_vip_limit",checks.last()["source"])
                assertTrue(gateway.keys.isEmpty())
                c.close()
            } finally { scope.cancel() }
        }
    }
    @Test fun vipRenewalRejectIsOnceUntilPermissionRestoredThenReportsPassAgain() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply {vipA=true;reason="allowed"}
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"}}
            c.start("d","a")
            gateway.refreshFailure="VIP_EXPIRED"; gateway.refreshFailureStatus=403
            c.retry();c.retry()
            assertEquals(listOf("pass","reject"),events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second["check_result"]})
            gateway.refreshFailure=null;c.retry();c.retry()
            assertEquals(listOf("pass","reject","pass"),events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second["check_result"]})
            assertEquals(1,gateway.plays);assertTrue(gateway.keys.isEmpty());c.close()
        } finally { scope.cancel() }
    }
    @Test fun unknownAuthorizationFailuresNeverInventVipReject() {
        for ((code,status) in listOf("HOME_NETWORK_ERROR" to 0,"VIP_REQUIRED" to 503,"VIP_EXPIRED" to 408,"VIP_REQUIRED" to 429)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val gateway=Gateway().apply {vipA=true;reason="allowed";playFailureCode=code;playFailureStatus=status}
                val events=OutcomeEvents()
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"}}
                c.start("d","a")
                assertEquals(listOf("pass"),events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second["check_result"]})
                c.close()
            } finally { scope.cancel() }
        }
    }
    @Test fun firstEntryManualSelectionAndAutomaticNextAllCheckVipButHomePreviewDoesNot() {
        for (entry in listOf("first","manual","next","home")) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val gateway=Gateway().apply {nextReason="VIP_REQUIRED"; if(entry=="first"||entry=="home"){vipA=true;reason="VIP_REQUIRED";unlocked=false}}
                val events=OutcomeEvents()
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"};if(entry=="home")analyticsPage="home"}
                c.start("d","a")
                if(entry=="manual")c.selectEpisode("b")
                if(entry=="next")c.episodeEnded("a",requireNotNull(c.grant).authorizationId)
                val checks=events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second}
                if(entry=="home") assertTrue(checks.isEmpty()) else {
                    assertEquals(1,checks.size)
                    assertEquals("reject",checks.single()["check_result"])
                    assertEquals(if(entry=="first")"a" else "b",checks.single()["next_episode_id"])
                    assertEquals("d",checks.single()["drama_id"])
                    assertEquals("short_vip_limit",checks.single()["source"])
                }
                assertTrue(gateway.keys.isEmpty());c.close()
            } finally { scope.cancel() }
        }
    }
    @Test fun authoritativeUnlockVipDenialAlsoReportsRejectWithoutAnotherCharge() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply {vipA=true;unlocked=false;failure="VIP_REQUIRED";failureStatus=403}
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"}}
            c.start("d","a");c.confirmUnlock()
            assertEquals(DramaPlaybackAction.VipRequired,c.action)
            assertEquals(listOf("pass","reject"),events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second["check_result"]})
            assertEquals(1,gateway.keys.size);assertEquals(0,gateway.plays);c.close()
        } finally {scope.cancel()}
    }
    @Test fun vipPlayAuthorizationCanRecoverAfterDefinitiveDenial() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply {vipA=true;reason="allowed";playFailureCode="VIP_REQUIRED";playFailureStatus=403}
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"}}
            c.start("d","a");assertEquals(DramaPlaybackAction.VipRequired,c.action)
            gateway.playFailureCode=null;c.retry()
            assertEquals(listOf("pass","reject","pass"),events.values.filter {it.first=="short_next_ep_check_vip"}.map {it.second["check_result"]})
            assertNotNull(c.media);assertEquals(DramaPlaybackAction.None,c.action)
            assertTrue(gateway.keys.isEmpty());c.close()
        } finally {scope.cancel()}
    }
    @Test fun unknownDisplayWalletDoesNotBecomeZeroCoinAnalyticsOrChangeExistingPurchaseDecision() {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val gateway=Gateway().apply {unlocked=false;vipA=false;reason="EPISODE_LOCKED"}
            val events=OutcomeEvents()
            val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {analytics=DramaAnalytics(events){"user"}}
            c.start("d","a")
            assertTrue(c.watchPaidEpisode(0,analyticsBalanceKnown=false))
            assertTrue(events.values.none{it.first=="short_next_ep_check_coin"})
            assertTrue(gateway.keys.isEmpty());assertEquals(0,gateway.plays)
            c.close()
        }finally{scope.cancel()}
    }
    @Test fun rejectedWalletBecomesUnknownUntilFreshFactsAndNeverUsesOldDisplayBalance() {
        for(status in listOf(0,200,402)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                val state=yumo.achat.app.analytics.SpreadsheetSessionContext("old")
                val session=AuthSession("user","token","refresh","session",false)
                state.updateSession(session);state.updateWallet("user",session.epoch,100)
                val oldQuery=state.walletRevision("user",session.epoch)
                var invalidations=0
                val events=OutcomeEvents()
                val analytics=DramaAnalytics(events){"user"}.withWallet(
                    {state.knownWallet("user",session.epoch)},
                    {state.invalidateWallet("user",session.epoch);invalidations++},
                ).withOwner {true}
                val gateway=Gateway().apply {unlocked=false;failure="INSUFFICIENT_BALANCE";failureStatus=status}
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {this.analytics=analytics}
                c.start("d");assertFalse(c.watchPaidEpisode(100))
                assertEquals(1,invalidations);assertNull(state.knownWallet("user",session.epoch))
                assertEquals(1,events.values.count {it.first=="short_ep_unlock_fail"})
                state.updateWallet("user",session.epoch,100,oldQuery)
                assertNull(state.knownWallet("user",session.epoch))
                assertTrue(c.watchPaidEpisode(100))
                assertEquals(1,events.values.count {it.first=="short_next_ep_check_coin"})
                state.updateWallet("user",session.epoch,0,state.walletRevision("user",session.epoch))
                assertTrue(c.watchPaidEpisode(100))
                val zero=events.values.last {it.first=="short_next_ep_check_coin"}.second
                assertEquals(0L,zero["user_coin"]);assertEquals("insufficient",zero["coin_balance_status"])
                state.updateWallet("user",session.epoch,100,state.walletRevision("user",session.epoch))
                assertTrue(c.watchPaidEpisode(0)) // Existing TopUp routing is unchanged; statistics use fresh facts.
                val funded=events.values.last {it.first=="short_next_ep_check_coin"}.second
                assertEquals(100L,funded["user_coin"]);assertEquals("sufficient",funded["coin_balance_status"])
                assertEquals(1,gateway.keys.size);assertEquals(0,gateway.plays)
                gateway.failure=null;c.rechargeSucceeded()
                assertEquals(listOf("key1","key1"),gateway.keys);assertEquals(1,gateway.plays)
                c.close()
            }finally{scope.cancel()}
        }
    }
    @Test fun unknownUnlockErrorsDoNotInvalidateWalletOrInventAnInsufficientResult() {
        for(status in listOf(408,429,503)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                var invalidations=0
                val events=OutcomeEvents();val gateway=Gateway().apply {unlocked=false;failure="INSUFFICIENT_BALANCE";failureStatus=status}
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {
                    analytics=DramaAnalytics(events){"user"}.withWallet({100L},{invalidations++})
                }
                c.start("d");c.watchPaidEpisode(100);c.watchPaidEpisode(100)
                assertEquals(0,invalidations)
                assertTrue(events.values.none {it.first=="short_ep_unlock_fail"})
                assertTrue(events.values.filter {it.first=="short_next_ep_check_coin"}.all {it.second["user_coin"]==100L && it.second["coin_balance_status"]=="sufficient"})
                c.close()
            }finally{scope.cancel()}
        }
    }
    @Test fun delayedRejectedUnlockCannotInvalidateAfterOwnerReplacementOrClose() {
        for(close in listOf(false,true)) {
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
            try {
                var owns=true;var wallet:Long?=100;var invalidations=0
                val events=OutcomeEvents();val held=CompletableDeferred<Unit>()
                val gateway=Gateway().apply {unlocked=false;failure="INSUFFICIENT_BALANCE";unlockHeld=held}
                val c=ShortDramaPlaybackController(gateway,scope,Store()).apply {
                    analytics=DramaAnalytics(events){"user"}.withWallet({wallet},{wallet=null;invalidations++}).withOwner {owns}
                }
                c.start("d");c.watchPaidEpisode(100)
                if(close)c.close() else owns=false
                wallet=200;held.complete(Unit)
                assertEquals(200L,wallet);assertEquals(0,invalidations)
                assertTrue(events.values.none {it.first=="short_ep_unlock_fail"})
                c.close()
            }finally{scope.cancel()}
        }
    }

}
