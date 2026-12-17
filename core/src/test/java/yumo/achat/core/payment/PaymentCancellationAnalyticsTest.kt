package yumo.achat.core.payment

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.spreadsheetPaymentResult

class PaymentCancellationAnalyticsTest {
    private suspend fun cancel(f: PaymentEngineTest.Fixture, engine: PaymentEngine): PaymentRecord {
        engine.buy("coins", "profile_coin")
        val original=engine.claimOfficial(engine.state.value.record!!.key)!!
        // CoinPurchaseController emits the real SDK result before ServicePaymentFlow updates the engine.
        f.tracker.spreadsheetPaymentResult(false,"cancel",mapOf("source" to original.source),original.userId,original.orderId!!)
        engine.officialResult(original.key,true,userCancelled=true)
        return original
    }
    private fun results(f: PaymentEngineTest.Fixture) = f.tracker.events
        .filter { it.name=="coin_pay_result" }.map { it.values["pay_result"] }

    @Test fun explicitCancellationIsNotRegressedByPendingLookupsOrRestart() = runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
        var engine=f.engine();val original=cancel(f,engine)
        val calls=f.api.statusCalls
        engine.recharge(original.orderId)
        assertTrue(f.api.statusCalls>calls)
        assertTrue(f.store.records.single().officialUserCancelled)
        assertTrue(f.store.records.single().locallyReleased)
        assertEquals(listOf("cancel"),results(f))
        engine=f.engine();engine.restore();engine.recharge(original.orderId)
        assertEquals(listOf("cancel"),results(f))
        assertEquals(original.orderId,f.store.records.single().orderId)
    }
    @Test fun newPaidEvidenceAfterCancellationStillReportsPendingThenFulfilledSuccessOnce() = runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
        val engine=f.engine();val original=cancel(f,engine)
        f.api.status="paid";engine.recharge(original.orderId)
        assertEquals(PaymentStage.AWAITING_FULFILLMENT,f.store.records.single().stage)
        assertEquals(listOf("cancel","pending"),results(f))
        f.api.fulfillment="fulfilled";engine.recharge(original.orderId);engine.recharge(original.orderId)
        assertEquals(listOf("cancel","pending","success"),results(f))
        val success=f.tracker.events.single {it.name=="coin_pay_result" && it.values["pay_result"]=="success"}
        assertEquals(original.orderId,success.values["pay_id"])
        assertEquals(original.userId,success.user)
    }
    @Test fun realPlayPendingAndPurchasedEvidenceAreNotHiddenByOldCancellation() = runBlocking {
        for(purchased in listOf(false,true)) {
            val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
            val engine=f.engine();val original=cancel(f,engine)
            engine.officialResult(original.key,false,pendingStorePurchase=!purchased,purchased=purchased)
            assertEquals(listOf("cancel","pending"),results(f))
            assertFalse(f.store.records.single().locallyReleased)
            if(purchased)assertEquals(PaymentStage.AWAITING_FULFILLMENT,f.store.records.single().stage)
            else assertTrue(f.store.records.single().officialPurchasePending)
        }
    }
    @Test fun unavailableWithoutCancellationStillReportsPendingAndDoesNotFabricateCancel() = runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
        val engine=f.engine();engine.buy("coins","profile_coin")
        val original=engine.claimOfficial(engine.state.value.record!!.key)!!
        engine.officialResult(original.key,true,userCancelled=false);engine.recharge(original.orderId)
        assertEquals(listOf("pending"),results(f))
        assertFalse(f.store.records.single().officialUserCancelled)
    }
    @Test fun historicalClosedWithoutExplicitCancelEvidenceIsNotSilenced() = runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
        var engine=f.engine();engine.buy("coins","profile_coin")
        val original=engine.claimOfficial(engine.state.value.record!!.key)!!
        f.store.records=listOf(original.copy(stage=PaymentStage.CLOSED,
            officialCheckoutReleased=true,officialUserCancelled=false,officialSdkLaunchAccepted=true))
        engine=f.engine();engine.restore();engine.recharge(original.orderId)
        assertEquals(listOf("pending"),results(f))
    }
    @Test fun anotherOrderPendingIsIndependentFromTheCancelledOrder() = runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
        val engine=f.engine();val original=cancel(f,engine)
        engine.buy("another-product","profile_coin")
        val next=engine.claimOfficial(engine.state.value.record!!.key)!!
        assertNotEquals(original.orderId,next.orderId)
        engine.officialResult(next.key,false,pendingStorePurchase=true)
        val pending=f.tracker.events.single {it.name=="coin_pay_result" && it.values["pay_result"]=="pending"}
        assertEquals(next.orderId,pending.values["pay_id"])
        assertEquals(listOf("cancel","pending"),results(f))
    }
}
