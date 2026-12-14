package yumo.achat.core.analytics

import org.junit.Assert.*
import org.junit.Test

class SpreadsheetEventsTest {
    @Test fun `Play purchased subscription cannot project fulfilled revenue`() {
        assertTrue(projectSpreadsheetEvents("purchase_success", mapOf("payment_flow" to "subscription", "stage" to "play_purchased", "af_order_id" to "order")).isEmpty())
    }
    @Test fun `fulfilled cash keeps one order identity through detailed and global totals`() {
        val events = projectSpreadsheetEvents("purchase_success", mapOf("payment_flow" to "SERVICE", "stage" to "fulfilled",
            "af_order_id" to "original", "entry_source" to "short_drama_unlock", "af_price" to 4.0, "af_currency" to "USD"))
        assertEquals(setOf("coin_pay_result", "app_pay", "app_coin_recharge"), events.map { it.name }.toSet())
        assertTrue(events.all { it.parameters["pay_id"] == "original" })
        assertEquals(4.0, events.single { it.name == "app_pay" }.parameters["pay_amount"])
        assertFalse(events.single { it.name == "app_coin_recharge" }.parameters.containsKey("coin_gain"))
    }
    @Test fun `local currency is never relabelled as USD`() {
        val events = projectSpreadsheetEvents("coin_pay_result", mapOf("pay_id" to "o", "pay_result" to "success", "price" to 30.0, "currency" to "CNY"))
        assertTrue(events.none { it.parameters.containsKey("pay_amount") || it.parameters.containsKey("recharge_amount") })
    }
    @Test fun `quoted cost does not become actual global debit`() {
        val events = projectSpreadsheetEvents("short_ep_unlock_success", mapOf("request_id" to "req", "diamond_cost" to 50)) +
            projectSpreadsheetEvents("face_swap_gen_success", mapOf("gen_id" to "gen", "diamond_cost" to 20))
        assertTrue(events.none { it.parameters.containsKey("cost_coin") })
    }
    @Test fun `failed generation uses zero duration and stable generation correlation`() {
        val events = projectSpreadsheetEvents("face_swap_gen_fail", mapOf("gen_id" to "gen", "source" to "video_home_feed"))
        val generation = events.single { it.name == "app_video_generate" }
        assertEquals("gen", generation.parameters["gen_id"])
        assertEquals("fail", generation.parameters["gen_result"])
        assertEquals(0, generation.parameters["video_seconds"])
        assertEquals("video", generation.parameters["source"])
    }
    @Test fun `pending and terminal payments share order but have distinct dedupe states`() {
        val a = projectSpreadsheetEvents("subscribe_pay_result", mapOf("pay_id" to "o", "pay_result" to "pending"))
        val b = projectSpreadsheetEvents("subscribe_pay_result", mapOf("pay_id" to "o", "pay_result" to "success"))
        assertEquals("o", a.first().parameters["pay_id"])
        assertNotEquals(a.first().key, b.first().key)
    }
}
