package yumo.achat.core.payment

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PaymentSelectionRecoveryRegressionTest {
    @Test fun historicalOfficialTimeoutDetachesUnlessPlayIsActuallyPending() = runBlocking {
        for (pending in listOf(false, true)) {
            val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
            val old = PaymentRecord("old-timeout", "user", "coins", "main", orderId = "old-order",
                productType = "diamond", stage = PaymentStage.TIMED_OUT,
                initialized = InitializedPayment("old-order", "official", "google_play", "sdk"),
                officialPurchasePending = pending)
            f.store.records = listOf(old)
            val engine = f.engine(); engine.restore()
            val migrated = f.store.records.single()
            assertEquals(PaymentStage.UNCERTAIN, migrated.stage)
            assertEquals(pending, migrated.officialPurchasePending)
            assertEquals(!pending, migrated.selectionReleased)
            if (pending) {
                assertEquals(old.key, engine.state.value.record!!.key)
                assertFalse(migrated.officialResultUnconfirmed)
                engine.buy("other", "main")
                assertEquals(0, f.orders)
            } else {
                assertNull(engine.state.value.record)
                assertTrue(migrated.officialResultUnconfirmed)
                assertEquals("payment_unconfirmed", migrated.error)
                engine.buy("other", "main")
                assertEquals(1, f.orders)
                assertNotEquals(old.key, engine.state.value.record!!.key)
            }
        }
    }

    @Test fun firstColdRestoreReleasesHistoricalCreatingWithoutErasingRequest() = runBlocking {
        for (started in listOf(false, true)) {
            val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
            val old = PaymentRecord("old-create", "user", "coins", "main", productType = "diamond",
                stage = PaymentStage.CREATING, orderCreationSource = "business", orderCreateStarted = started)
            f.store.records = listOf(old)
            val engine = f.engine(); engine.restore()
            assertNull("First restore must detach historical create", engine.state.value.record)
            val saved = f.store.records.single()
            assertTrue(saved.selectionReleased)
            assertEquals(PaymentStage.UNCERTAIN, saved.stage)
            assertEquals("order_unknown", saved.error)
            assertEquals(old.key, saved.key)
            assertEquals(started, saved.orderCreateStarted)
            engine.buy("other", "main")
            assertEquals(1, f.orders)
            assertNotEquals(old.key, engine.state.value.record!!.key)
        }
    }

    @Test fun readOnlyNetworkFailureKeepsProvenUnlaunchedPreparationReplaceable() = runBlocking {
        val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        engine.officialPreparationNotLaunched(key, "BILLING_INITIALIZATION", 3)
        f.api.queryFailure = true
        engine.checkStatus(key)
        val record = engine.state.value.record!!
        assertEquals(PaymentStage.OFFICIAL_READY, record.stage)
        assertEquals("official_preparation_failed", record.error)
        assertEquals(3, record.officialPreparationCode)
        assertNull(record.openedAt)
        assertFalse(record.officialSdkLaunchAccepted)
        assertTrue(allowsUnconfirmedPaymentReplacement(engine.state.value))
        assertTrue(engine.releaseUnconfirmedSelection(key, f.sessions.current!!.epoch))
        assertNull(engine.state.value.record)
    }

    @Test fun statusQueryCannotTurnAcceptedPendingOrPurchasedIntoUnlaunchedReady() = runBlocking {
        for (kind in listOf("accepted", "pending", "purchased")) {
            val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
            val engine = f.engine(); engine.buy("coins", "main")
            val key = engine.state.value.record!!.key
            engine.claimOfficial(key)
            when (kind) {
                "accepted" -> engine.officialPreparationDiagnostic(key, "SDK_ACCEPTED", 0, sdkAccepted = true)
                "pending" -> engine.officialResult(key, false, pendingStorePurchase = true)
                else -> engine.officialResult(key, false, purchased = true)
            }
            f.api.queryFailure = true
            engine.checkStatus(key)
            val record = engine.state.value.record!!
            assertNotEquals(PaymentStage.OFFICIAL_READY, record.stage)
            assertTrue(record.officialSdkLaunchAccepted)
            if (kind == "pending") assertTrue(record.officialPurchasePending)
            if (kind == "purchased") assertEquals(PaymentStage.AWAITING_FULFILLMENT, record.stage)
        }
    }
}
