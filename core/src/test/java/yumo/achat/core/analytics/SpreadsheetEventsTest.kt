package yumo.achat.core.analytics

import org.junit.Assert.*
import org.junit.Test

class SpreadsheetEventsTest {
    @Test fun catalogContainsOnlyApprovedNamesAndRejectsOldCustomEvents() {
        assertEquals(139,SpreadsheetEventCatalog.names.size)
        assertFalse(SpreadsheetEventCatalog.accepts("live_gift_tab_switch"))
        assertFalse(SpreadsheetEventCatalog.accepts("short_vip_access"))
        listOf("page_view","feature_click","purchase_success","generate_result","3rdpayment_link_ok","silent_login").forEach {
            assertFalse(SpreadsheetEventCatalog.accepts(it))
            assertTrue(projectSpreadsheetEvents(it,emptyMap()).isEmpty())
        }
    }
    @Test fun cashAppendRetainsOrderCurrencyAndAmountsWithoutExchange() {
        val original=mapOf<String,Any>("pay_id" to "original","price" to 30.0,"currency" to "CNY","source" to "profile_coin","pay_channel" to "google_iap")
        val pending=projectSpreadsheetEvents("coin_pay_result",original+mapOf("pay_result" to "pending"))
        val success=projectSpreadsheetEvents("coin_pay_result",original+mapOf("pay_result" to "success"))
        assertEquals(setOf("app_pay","app_coin_recharge"),success.map{it.name}.toSet())
        assertTrue(success.all{it.parameters["pay_id"]=="original" && it.parameters["currency"]=="CNY"})
        assertEquals(30.0,success.single{it.name=="app_pay"}.parameters["pay_amount"])
        assertNotEquals(pending.first().key,success.first().key)
        assertFalse(success.single{it.name=="app_coin_recharge"}.parameters.containsKey("coin_gain"))
    }
    @Test fun quotesAndRefundsDoNotBecomeConsumption() {
        val events=projectSpreadsheetEvents("short_ep_unlock_success",mapOf("request_id" to "original","diamond_cost" to 50,"refund_amount" to 7))
        assertTrue(events.isEmpty())
        assertTrue(events.none{it.parameters.containsKey("cost_coin")||it.parameters.containsKey("refund_amount")})
    }
    @Test fun knownGenerationDurationAndActualDebitPropagateOnce() {
        val input=mapOf<String,Any>("gen_id" to "task","cost_coin" to 12,"balance_before" to 20,"balance_after" to 8,"video_duration" to 8,"source" to "video_home_feed")
        val events=projectSpreadsheetEvents("face_swap_gen_success",input)
        assertEquals(8,events.single{it.name=="app_video_generate"}.parameters["video_seconds"])
        assertEquals(12L,events.single{it.name=="app_coin_consume"}.parameters["cost_coin"])
        assertTrue(events.all{SpreadsheetEventCatalog.accepts(it.name)})
    }
    @Test fun paymentNormalizationPreservesCanonicalSourceAndOriginalOrder() {
        val values=spreadsheetPaymentParameters(mapOf("af_order_id" to "old-order","entry_source" to "profile_coin","af_price" to 7,"af_currency" to "EUR","pay_method" to "google_play"),false)
        assertEquals("old-order",values["pay_id"])
        assertEquals("profile_coin",values["source"])
        assertEquals("EUR",values["currency"])
        assertEquals("google_iap",values["pay_channel"])
    }
    @Test fun upfrontPrivateChargeCountsOnceAndNativeEntryIsNotAnotherDebit() {
        val entry=projectSpreadsheetEvents("live_private_room_enter",mapOf("consume_id" to "session:prepay","cost_coin" to 15))
        val charge=projectSpreadsheetEvents("live_private_room_period_charge",mapOf("consume_id" to "session:prepay","minute_index" to 0,"charge_coin" to 15,"cost_coin" to 15,"balance_before" to 15,"balance_after" to 0,"charge_result" to "success"))
        assertTrue(entry.isEmpty())
        assertEquals(15L,charge.single().parameters["cost_coin"])
        assertEquals(0L,charge.single().parameters["balance_after"])
        assertEquals("app_coin_consume",charge.single().name)
        assertEquals("live_private_room",charge.single().parameters["consume_type"])
        val recharge=projectSpreadsheetEvents("coin_pay_result",mapOf("pay_id" to "original","coin_amount" to 180L,"pay_result" to "success"))
        assertEquals(180L,recharge.single{it.name=="app_coin_recharge"}.parameters["coin_gain"])
    }
}
