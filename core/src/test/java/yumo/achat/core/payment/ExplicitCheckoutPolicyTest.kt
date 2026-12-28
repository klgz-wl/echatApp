package yumo.achat.core.payment

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.launch

class ExplicitCheckoutPolicyTest {
    private fun record() = PaymentRecord("key", "user", "product", "main", orderId="order",
        productType="diamond", paymentPreference="third_party")
    @Test fun cancelledAndTimedOutAttemptsNeverContinueAfterLateFailure() {
        for (reason in listOf("user_cancel", "timeout")) {
            assertFalse(record().copy(checkoutExitReason=reason).canAutomaticallyContinue("checkout_failed"))
        }
    }
    @Test fun onlyCheckoutEndingFailuresContinueAndPaidEvidenceWins() {
        assertTrue(record().canAutomaticallyContinue("page_error"))
        assertTrue(record().canAutomaticallyContinue("checkout_failed"))
        assertFalse(record().canAutomaticallyContinue("pending"))
        assertFalse(record().canAutomaticallyContinue("network_error"))
        assertFalse(record().copy(stage=PaymentStage.AWAITING_FULFILLMENT).canAutomaticallyContinue("page_error"))
        assertFalse(record().copy(officialPurchasePending=true).canAutomaticallyContinue("page_error"))
        assertFalse(record().copy(fallbackLaunchClaimed=true).canAutomaticallyContinue("page_error"))
    }

    @Test fun pageFailureCreatesOneLinkedOfficialAndRetainsOriginalReconciliation() = kotlinx.coroutines.runBlocking {
        val f = PaymentEngineTest.Fixture(); f.login()
        val reasons = mutableListOf<String>()
        val api = object : PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String, requestId:String, trigger:String?, preference:String, quoteId:String?, session:yumo.achat.core.auth.Session) =
                PaymentBusinessOrder("third", session.userId, "third")
            override suspend fun fallback(orderId:String, requestId:String, reason:String, session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                reasons += reason
                assertTrue(f.store.records.single { it.orderId == orderId }.fallbackLaunchClaimed)
                return PaymentFallbackResult("official", "google", InitializedPayment("google","official","google_play","sdk",PaymentSdkParams("sku")))
            }
        }
        val engine=f.engine(api)
        engine.buy("coins","live_gift",preference="third_party")
        val key=engine.state.value.record!!.key
        engine.opened(key)
        engine.pageEvent(key,"page_load_error")
        engine.pageEvent(key,"page_load_error")
        assertEquals(listOf("page_error"), reasons)
        assertEquals("third", engine.state.value.record!!.fallbackFromOrderId)
        assertEquals(PaymentStage.OFFICIAL_READY,engine.state.value.record!!.stage)
        assertTrue(f.store.records.single { it.orderId == "third" }.selectionReleased)
        assertEquals(2,f.store.records.size)
        f.api.status="failed"
        engine.pollReleasedOrders()
        assertEquals(PaymentStage.FAILED,f.store.records.single { it.orderId=="third" }.stage)
        assertTrue(f.store.records.single { it.orderId=="third" }.needsContinuationReconciliation)
        f.api.status="paid";f.api.fulfillment="fulfilled"
        engine.pollReleasedOrders()
        assertEquals("google",engine.state.value.record!!.orderId)
        assertEquals(PaymentStage.SUCCESS,f.store.records.single { it.orderId=="third" }.stage)
        val childKey=engine.state.value.record!!.key
        assertFalse(engine.officialLaunchEvidenceAllows(childKey))
        assertNull(engine.claimOfficial(childKey))
        assertTrue(engine.state.value.record!!.officialLaunchRequiresUserAction)
        assertEquals("linked_original_paid",engine.state.value.record!!.error)
        assertEquals("google",engine.state.value.record!!.orderId)
    }
    @Test fun userCloseSuppressesLateFailureAndPollingErrorsNeverContinue() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login()
        val reasons=mutableListOf<String>()
        val api=object:PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session)=PaymentBusinessOrder("third",session.userId,"third")
            override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                reasons+=reason;return PaymentFallbackResult("no_fallback",orderId)
            }
        }
        val engine=f.engine(api);engine.buy("coins","main",preference="third_party")
        val key=engine.state.value.record!!.key;engine.opened(key)
        f.api.queryFailure=true;engine.poll(key)
        assertTrue(reasons.isEmpty())
        f.api.queryFailure=false;engine.close(key)
        f.api.status="failed";engine.poll(key);engine.pageEvent(key,"page_load_error")
        assertEquals(listOf("user_cancel"),reasons)
        assertEquals("user_cancel",f.store.records.single().checkoutExitReason)
        assertFalse(f.store.records.single().fallbackLaunchClaimed)
    }

    @Test fun backendCheckoutExpirySuppressesAutomaticGoogleContinuation() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login()
        val reasons=mutableListOf<String>()
        val api=object:PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session)=PaymentBusinessOrder("third",session.userId,"third")
            override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                reasons+=reason;return PaymentFallbackResult("no_fallback",orderId)
            }
        }
        val engine=f.engine(api);engine.buy("coins","main",preference="third_party")
        val key=engine.state.value.record!!.key;engine.opened(key)
        f.api.status="expired";engine.poll(key)
        assertEquals("Checkout expiry must only persist suppression",listOf("timeout"),reasons)
        assertEquals("timeout",f.store.records.single().checkoutExitReason)
    }

    @Test fun staleQuoteIsDefiniteNoOrderAndFreshClickHasNewBusinessIdentity() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();val keys=mutableListOf<String>()
        var reject=true
        val api=object:PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session):PaymentBusinessOrder {
                keys+=requestId
                assertEquals("third_party",preference)
                if(reject)throw PaymentFailure.Http(409,"PAYMENT_QUOTE_REFRESH_REQUIRED")
                return PaymentBusinessOrder("fresh",session.userId,"fresh")
            }
        }
        val engine=f.engine(api);engine.buy("coins","main",preference="third_party")
        assertEquals(PaymentStage.FAILED,engine.state.value.record!!.stage)
        assertEquals("quote_refresh_required",engine.state.value.record!!.error)
        assertNull(engine.state.value.record!!.orderId)
        reject=false;engine.buy("coins","main",preference="third_party")
        assertEquals("fresh",engine.state.value.record!!.orderId)
        assertNotEquals(keys[0],keys[1])
    }

    @Test fun browserReturnIsReadOnlyAndNeverAUserCancellationOrAutomaticContinuation() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();f.api.openMode="external_browser"
        val engine=f.engine();engine.buy("coins","live_gift");val key=engine.state.value.record!!.key
        engine.opened(key);engine.externalCheckoutReturned(key)
        assertFalse(engine.state.value.checkoutVisible)
        assertEquals(PaymentStage.CHECKOUT,engine.state.value.record!!.stage)
        assertNull(engine.state.value.record!!.checkoutExitReason)
        assertFalse(f.events.contains("user_cancel"))
        assertEquals(1,f.orders)
    }

    @Test fun explicitCloseDuringFailureAuthorizationOverridesEarlierErrorAndNeverLaunchesChild() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login()
        val entered=kotlinx.coroutines.CompletableDeferred<Unit>();val release=kotlinx.coroutines.CompletableDeferred<Unit>()
        val api=object:PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session)=PaymentBusinessOrder("third",session.userId,"third")
            override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                if(reason=="page_error") {
                    entered.complete(Unit);release.await()
                    return PaymentFallbackResult("official","google",InitializedPayment("google","official","google_play","sdk",PaymentSdkParams("sku")))
                }
                return PaymentFallbackResult("no_fallback",orderId)
            }
        }
        val engine=f.engine(api);engine.buy("coins","live_gift",preference="third_party")
        val key=engine.state.value.record!!.key;engine.opened(key)
        val error=launch { engine.pageEvent(key,"page_load_error") }
        entered.await()
        val close=launch { engine.close(key) }
        kotlinx.coroutines.yield();release.complete(Unit);error.join();close.join()
        assertEquals(1,f.store.records.size)
        assertEquals("user_cancel",f.store.records.single().checkoutExitReason)
        assertEquals("third",engine.state.value.record!!.orderId)
    }

    @Test fun trustedFailureAfterBrowserReturnContinuesOnlyForTheOriginalVisibleEntry() = kotlinx.coroutines.runBlocking {
        for (entryCurrent in listOf(true,false)) {
            val f=PaymentEngineTest.Fixture();f.login();f.api.openMode="external_browser"
            var visible=true;var continuations=0
            val api=object:PaymentRepository by f.api {
                override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session)=PaymentBusinessOrder("third",session.userId,"third")
                override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                    continuations++
                    return PaymentFallbackResult("official","google",InitializedPayment("google","official","google_play","sdk",PaymentSdkParams("sku")))
                }
            }
            val engine=f.engine(api);engine.buy("coins","live_gift",preference="third_party",isPresentationValid={visible})
            val key=engine.state.value.record!!.key;engine.opened(key);engine.externalCheckoutReturned(key)
            assertEquals(0,continuations)
            visible=entryCurrent;f.api.status="failed";engine.poll(key)
            assertEquals(if(entryCurrent)1 else 0,continuations)
        }
    }

    @Test fun explicitOriginalOrderCheckNeverCreatesAnOfficialContinuation() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();var continuations=0
        val api=object:PaymentRepository by f.api {
            override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session)=PaymentBusinessOrder("third",session.userId,"third")
            override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                continuations++;return PaymentFallbackResult("no_fallback",orderId)
            }
        }
        val engine=f.engine(api);engine.buy("coins","main",preference="third_party")
        val key=engine.state.value.record!!.key;engine.opened(key)
        f.api.status="failed";engine.checkStatus(key)
        assertEquals(0,continuations)
        assertEquals("third",engine.state.value.record!!.orderId)
    }

    @Test fun explicitIapAfterCancelUsesLinkedChildAndRetainsAutomaticSuppression() = kotlinx.coroutines.runBlocking {
        for(exit in listOf("user_cancel","timeout")) {
            val f=PaymentEngineTest.Fixture();f.login();val reasons=mutableListOf<String>();var creates=0
            val api=object:PaymentRepository by f.api {
                override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session):PaymentBusinessOrder {
                    creates++;return PaymentBusinessOrder("third",session.userId,"third")
                }
                override suspend fun fallback(orderId:String,requestId:String,reason:String,session:yumo.achat.core.auth.Session):PaymentFallbackResult {
                    reasons+=reason
                    return if(reason=="manual_official") PaymentFallbackResult("official","google",InitializedPayment("google","official","google_play","sdk",PaymentSdkParams("sku")))
                    else PaymentFallbackResult("no_fallback",orderId)
                }
            }
            val engine=f.engine(api);engine.buy("coins","live_gift",preference="third_party")
            val key=engine.state.value.record!!.key;engine.opened(key)
            if(exit=="user_cancel") engine.close(key) else {f.now=engine.state.value.record!!.checkoutDeadline!!;engine.expireCheckout(key)}
            engine.manualOfficialContinuation(key,f.sessions.current!!.epoch) {true}
            assertEquals(1,creates)
            assertEquals(listOf(exit,"manual_official"),reasons)
            assertEquals(exit,f.store.records.single {it.orderId=="third"}.checkoutExitReason)
            assertEquals("third",engine.state.value.record!!.fallbackFromOrderId)
            assertEquals("official",engine.state.value.record!!.paymentPreference)
            assertFalse(engine.state.value.record!!.officialLaunchRequiresUserAction)
        }
    }

    @Test fun unsupportedOptionsUseLegacyCreatorWithoutExplicitChoice() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login()
        val engine=f.engine()
        assertNull(engine.options(listOf("coins")))
        engine.buy("coins","live_gift",preference=paymentPreferenceForOptions(null,"coins",false,f.now))
        assertEquals(1,f.orders)
        assertNull(engine.state.value.record!!.paymentPreference)
        assertNull(engine.state.value.record!!.quoteId)
    }
    @Test fun typedInvalidCreateIsRejectedButUnknown400RemainsUnknown() = kotlinx.coroutines.runBlocking {
        for(reason in listOf("INVALID_PAYMENT_ORDER_REQUEST",null)) {
            val f=PaymentEngineTest.Fixture();f.login()
            val api=object:PaymentRepository by f.api {
                override suspend fun createOrderWithChoice(productId:String,requestId:String,trigger:String?,preference:String,quoteId:String?,session:yumo.achat.core.auth.Session):PaymentBusinessOrder =
                    throw PaymentFailure.Http(400,reason)
            }
            val engine=f.engine(api);engine.buy("coins","main",preference="official")
            assertEquals(if(reason!=null) PaymentStage.FAILED else PaymentStage.UNCERTAIN,engine.state.value.record!!.stage)
            assertEquals(if(reason!=null) "invalid_order_request" else "order_unknown",engine.state.value.record!!.error)
            assertNull(engine.state.value.record!!.orderId)
        }
    }

    @Test fun closedCheckoutRetryKeepsNeutralPreparationUntilSameOrderCanOpen() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login()
        val entered=kotlinx.coroutines.CompletableDeferred<Unit>();val release=kotlinx.coroutines.CompletableDeferred<Unit>()
        var delayQuery=false
        val api=object:PaymentRepository by f.api {
            override suspend fun status(orderId:String,session:yumo.achat.core.auth.Session):PaymentOrderStatus {
                if(delayQuery){entered.complete(Unit);release.await()}
                return f.api.status(orderId,session)
            }
        }
        val engine=f.engine(api);engine.buy("coins","main");val key=engine.state.value.record!!.key
        engine.opened(key);engine.close(key);delayQuery=true
        val retry=launch { engine.retry(key) };entered.await()
        val preparing=engine.state.value
        release.complete(Unit);retry.join()
        assertTrue(preparing.checkoutPreparing)
        assertTrue(preparing.busy)
        assertFalse(preparing.checkoutVisible)
        assertEquals("order-1",preparing.record!!.orderId)
        assertFalse(engine.state.value.checkoutPreparing)
        assertTrue(engine.state.value.checkoutVisible)
        assertNull(engine.state.value.record!!.error)
        assertEquals(1,f.orders)
    }

    @Test fun retryTransportFailureStaysVisibleAndCancellationClearsPreparation() = kotlinx.coroutines.runBlocking {
        val f=PaymentEngineTest.Fixture();f.login();var delayQuery=false
        val entered=kotlinx.coroutines.CompletableDeferred<Unit>()
        val api=object:PaymentRepository by f.api {
            override suspend fun status(orderId:String,session:yumo.achat.core.auth.Session):PaymentOrderStatus {
                if(delayQuery){entered.complete(Unit);kotlinx.coroutines.awaitCancellation()}
                return f.api.status(orderId,session)
            }
        }
        val engine=f.engine(api);engine.buy("coins","main");val key=engine.state.value.record!!.key
        engine.opened(key);engine.close(key)
        f.api.queryFailure=true;engine.retry(key)
        assertFalse(engine.state.value.checkoutPreparing)
        assertFalse(engine.state.value.checkoutVisible)
        assertEquals("network_error",engine.state.value.record!!.error)
        f.api.queryFailure=false;delayQuery=true
        val retry=launch { engine.retry(key) };entered.await();retry.cancel();retry.join()
        assertFalse(engine.state.value.checkoutPreparing)
        assertFalse(engine.state.value.busy)
        assertEquals("order-1",engine.state.value.record!!.orderId)
        assertEquals(1,f.orders)
    }
}
