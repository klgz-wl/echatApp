package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.billing.SubscriptionPurchaseStage
import yumo.achat.core.billing.SubscriptionPurchaseUiState
import java.io.*

class SubscriptionReturnAnalyticsTest {
    private data class Event(val name:String,val values:Map<String,Any>,val owner:String?,val key:String?)
    private class Events : EventTracker {
        val values=mutableListOf<Event>()
        private val seen=mutableSetOf<Pair<String?,String>>()
        override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) {
            if(onceKey==null || seen.add(userId to onceKey))values+=Event(name,parameters.toMap(),userId,onceKey)
        }
    }
    private fun payment(order:String?="new-order",owner:String="owner",stage:SubscriptionPurchaseStage=SubscriptionPurchaseStage.Success,visitId:String?=null)=
        SubscriptionPurchaseUiState(stage=stage,fulfilledOrderId=order,ownerUserId=owner,fulfilledReturnVisitId=visitId)
    private fun report(events:EventTracker,visit:SubscriptionReturnVisit?,payment:SubscriptionPurchaseUiState=payment(visitId=visit?.id),returned:Boolean=true,
        activeId:String?=visit?.id,owns:(String,String)->Boolean={user,epoch->user=="owner"&&epoch=="epoch"})=
        reportSubscriptionSuccessReturn(events,visit,payment,returned,activeId,owns)

    @Test fun templateAutomaticAndManualReturnsShareOrderKeysWithoutCashOrGenerationEvents() {
        val events=Events();val visit=SubscriptionReturnVisit("owner","epoch","old-order",cardId="template",cardType="video_vip",faceSwap=true)
        assertTrue(report(events,visit));assertTrue(report(events,visit))
        assertEquals(listOf("subscribe_success_back","face_swap_subscribe_success_back"),events.values.map {it.name})
        assertTrue(events.values.all {it.owner=="owner" && it.values["source"]=="subscribe_success_back" && it.values["card_id"]=="template" && it.values["order_id"]=="new-order"})
        assertEquals("subscription:return:new-order",events.values.first().key)
        assertTrue(events.values.none {it.name in setOf("app_pay","app_subscription_pay","subscribe_pay_result","face_swap_gen_submit","face_swap_check_coin_result")})
    }
    @Test fun shortReturnUsesFrozenCurrentEpisodeAndNoRetainedTemplate() {
        val events=Events();var currentEpisode="current-episode"
        val visit=SubscriptionReturnVisit("owner","epoch",null,dramaId="drama",nextEpisodeId=currentEpisode)
        currentEpisode="later-episode"
        assertTrue(report(events,visit))
        val fact=events.values.single()
        assertEquals("current-episode",fact.values["next_episode_id"])
        assertNotEquals(currentEpisode,fact.values["next_episode_id"])
        assertEquals("drama",fact.values["drama_id"]);assertFalse(fact.values.containsKey("card_id"))
    }
    @Test fun historyPendingCancelledAndUnreturnedPresentationsDoNotReportSuccess() {
        val events=Events();val visit=SubscriptionReturnVisit("owner","epoch","old-order")
        assertFalse(report(events,visit,payment("old-order",visitId=visit.id)))
        for(stage in SubscriptionPurchaseStage.entries.filter {it!=SubscriptionPurchaseStage.Success})
            assertFalse(report(events,visit,payment(stage=stage,visitId=visit.id)))
        assertFalse(report(events,visit,returned=false))
        assertFalse(report(events,visit,payment(order=null)))
        assertFalse(report(events,null));assertTrue(events.values.isEmpty())
    }
    @Test fun oldAccountEpochOrAbandonedVisitCannotReportIntoReplacement() {
        val events=Events();val visit=SubscriptionReturnVisit("owner","epoch",null,cardId="card",faceSwap=true)
        assertFalse(report(events,visit,payment(owner="other",visitId=visit.id)))
        assertFalse(report(events,visit,owns={_,epoch->epoch=="new-epoch"}))
        val replacement=visit.copy(id="replacement")
        assertFalse(report(events,visit,activeId=replacement.id))
        assertFalse(report(events,visit,activeId=null))
        assertTrue(events.values.isEmpty())
    }
    @Test fun sameSourceReentryFreezesNewBaselineAndContext() {
        val events=Events();val first=SubscriptionReturnVisit("owner","epoch",null,cardId="one")
        report(events,first)
        val second=SubscriptionReturnVisit("owner","epoch","new-order",cardId="two")
        assertNotEquals(first.id,second.id)
        assertFalse(report(events,second))
        assertTrue(report(events,second,payment("next-order",visitId=second.id)))
        assertEquals(listOf("one","two"),events.values.map {it.values["card_id"]})
    }
    @Test fun savedVisitRestoresOwnerEpochBaselineAndBusinessIdsWithoutCredentials() {
        val visit=SubscriptionReturnVisit("owner","epoch","old",dramaId="drama",nextEpisodeId="episode",originSource="short_home_setting")
        val bytes=ByteArrayOutputStream().also {out->ObjectOutputStream(out).use {it.writeObject(visit)}}.toByteArray()
        val restored=ObjectInputStream(ByteArrayInputStream(bytes)).use {it.readObject()} as SubscriptionReturnVisit
        assertEquals(visit,restored)
        val events=Events();assertTrue(report(events,restored))
        assertEquals("episode",events.values.single().values["next_episode_id"])
    }
    @Test fun throwingObserverCannotBlockReturnOrSuppressIndependentDetailAttempt() {
        var detail=0
        val throwing=object:EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) {
                if(name=="subscribe_success_back")error("telemetry unavailable") else detail++
            }
        }
        val visit=SubscriptionReturnVisit("owner","epoch",null,cardId="card",faceSwap=true)
        assertTrue(report(throwing,visit));assertEquals(1,detail)
        assertFalse(report(throwing,visit,owns={_,_->error("session unavailable")}))
    }
    @Test fun unknownEntryBaselineCannotBorrowALateHistoricalFulfillment() {
        val events=Events();val visit=SubscriptionReturnVisit("owner","epoch",null,dramaId="drama",nextEpisodeId="current")
        assertFalse(report(events,visit,payment("historical-order")))
        assertFalse(report(events,visit,payment("historical-order",visitId="old-presentation")))
        assertTrue(events.values.isEmpty())
    }
    @Test fun delayedReturnForAVisitCannotCloseOrReportANewerPresentation() {
        val first=SubscriptionReturnVisit("owner","epoch",null,cardId="one")
        val second=SubscriptionReturnVisit("owner","epoch",null,cardId="two")
        val fulfilled=payment("order-one",visitId=first.id)
        var active=second.id
        if(canCompleteSubscriptionReturn(first,fulfilled,active){_,_->true})active="returned"
        assertEquals(second.id,active)
        assertFalse(canCompleteSubscriptionReturn(second,fulfilled,active){_,_->true})
        assertTrue(canCompleteSubscriptionReturn(first,fulfilled,first.id){_,_->true})
    }

}
