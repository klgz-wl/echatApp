package yumo.achat.core.payment

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/** Frozen pre-selectionReleased payloads exercise upgrades without clearing app data. */
class PaymentLegacyUpgradeRegressionTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun legacy(stage: String = "UNCERTAIN", flags: String = "\"officialResultUnconfirmed\":true"): PaymentRecord =
        json.decodeFromString("""{
            "key":"legacy-key","userId":"user","productId":"coins","source":"main",
            "orderId":"legacy-order","productType":"diamond","stage":"$stage",
            "initialized":{"order_id":"legacy-order","channel_type":"official","channel_code":"google_play",
                "open_mode":"sdk","sdk_params":{"product_id":"server-sku"}},$flags
        }""")

    @Test fun oldUnknownOrderUpgradesWithoutErasingEvidenceOrReusingIdentity() = runBlocking {
        val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
        val old = legacy()
        assertFalse(old.selectionReleased)
        f.store.records = listOf(old)
        var engine = f.engine(); engine.restore()
        assertNull(engine.state.value.record)
        val detached = f.store.records.single()
        assertTrue(detached.selectionReleased)
        assertEquals("legacy-order", detached.orderId)
        assertEquals(PaymentStage.UNCERTAIN, detached.stage)
        assertTrue(detached.officialResultUnconfirmed)
        // Re-decode the persisted result before a second cold start, rather than sharing only objects.
        f.store.records = json.decodeFromString(json.encodeToString(f.store.records))
        engine = f.engine(); engine.restore(); engine.buy("other", "main")
        val current = engine.state.value.record!!
        assertEquals("other", current.productId)
        assertNotEquals(old.key, current.key)
        assertEquals(1, f.orders)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        assertTrue(engine.pollReleasedOrders())
        assertEquals(current.key, engine.state.value.record!!.key)
        assertEquals(PaymentStage.SUCCESS, f.store.records.single { it.key == old.key }.stage)
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
        assertFalse(engine.pollReleasedOrders())
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }

    @Test fun oldUnknownCreateWithoutOrderIdCanStartFreshAfterUpgrade() = runBlocking {
        val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
        val old = json.decodeFromString<PaymentRecord>("""{
            "key":"lost-create","userId":"user","productId":"coins","source":"main",
            "productType":"diamond","stage":"UNCERTAIN","error":"order_unknown",
            "orderCreationSource":"business","orderCreateStarted":true
        }""")
        f.store.records = listOf(old)
        val engine = f.engine(); engine.restore(); engine.buy("coins", "main")
        assertEquals(1, f.orders)
        assertNotEquals(old.key, engine.state.value.record!!.key)
        assertTrue(f.store.records.single { it.key == old.key }.selectionReleased)
        assertNull(f.store.records.single { it.key == old.key }.orderId)
    }

    @Test fun upgradingPendingOrPurchasedOrderDoesNotReleaseItsPaymentProtection() = runBlocking {
        val protected = listOf(
            legacy("OFFICIAL_LAUNCHED", "\"officialPurchasePending\":true"),
            legacy("AWAITING_FULFILLMENT", "\"officialSdkLaunchAccepted\":true"),
        )
        for (old in protected) {
            val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
            f.store.records = listOf(old)
            val engine = f.engine(); engine.restore()
            assertEquals(old.key, engine.state.value.record!!.key)
            assertFalse(f.store.records.single().selectionReleased)
            assertFalse(engine.releaseUnconfirmedSelection(old.key, f.sessions.current!!.epoch))
            engine.buy("other", "main")
            assertEquals(0, f.orders)
            assertEquals(old.key, engine.state.value.record!!.key)
            assertFalse(f.store.records.single().selectionReleased)
        }
    }
}
