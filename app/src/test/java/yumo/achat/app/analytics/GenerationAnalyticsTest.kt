package yumo.achat.app.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.backend.VisualGenerationTask

class GenerationAnalyticsTest {
    @Test
    fun `generate click and accepted submit use same request id`() {
        val tracker = RecordingTracker()
        val analytics = GenerationAnalytics(tracker) { "user-1" }
        val context = GenerationAnalyticsContext("template-1", "category-1", "video", "video_home_feed", "fast", 9)

        analytics.clickGenerate(context, "request-1")
        analytics.submit(context, "request-1", task("processing"))

        assertEquals("request-1", tracker.single("face_swap_gen_click").parameters["gen_id"])
        assertFalse(tracker.single("face_swap_gen_click").parameters.containsKey("consume_coin"))
        assertEquals("request-1", tracker.single("face_swap_gen_submit").parameters["gen_id"])
        assertEquals(9L, tracker.single("face_swap_gen_submit").parameters["consume_coin"])
    }

    @Test
    fun `failed submit is sanitized to controlled reason`() {
        val tracker = RecordingTracker()
        val analytics = GenerationAnalytics(tracker) { "user-1" }
        val context = GenerationAnalyticsContext("template-1", "", "image", "image", "quality", 5)

        analytics.terminalResult(context,"request-1",task(status="processing"))

        assertEquals(emptyList<RecordingTracker.Event>(), tracker.events)
    }

    @Test
    fun `terminal generation result is deduped by task`() {
        val tracker = RecordingTracker()
        val analytics = GenerationAnalytics(tracker) { "user-1" }
        val context = GenerationAnalyticsContext("template-1", "", "video", "video_home_feed", "fast", 9)
        val task = task(status = "succeeded")

        analytics.terminalResult(context, "request-1", task)
        analytics.terminalResult(context, "request-1", task)

        assertEquals(2, tracker.named("face_swap_gen_success").size)
        assertEquals("generation:task-1:terminal", tracker.named("face_swap_gen_success").first().onceKey)
        assertEquals("success", tracker.named("face_swap_gen_success").first().parameters["gen_result"])
    }

    @Test fun `image terminal uses only global image event and never reports quote as debit`() {
        val tracker=RecordingTracker()
        GenerationAnalytics(tracker) { "user-1" }.terminalResult(
            GenerationAnalyticsContext("template-1","","image","image","fast",99),"request-1",task("succeeded"))
        val event=tracker.single("app_image_generate")
        assertEquals("other",event.parameters["source"])
        assertEquals(9L,event.parameters["cost_coin"])
        assertEquals(listOf("app_image_generate"),tracker.events.map { it.name })
    }
    @Test fun `terminal preserves owner and actual elapsed time without a quote debit`() {
        val tracker=RecordingTracker()
        val started=System.currentTimeMillis()-1500
        GenerationAnalytics(tracker) { "replacement" }.terminalResult(
            GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",99,true),
            "request-1","task-1","succeeded","fast",99,started,7,"original", debitSnapshot = yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(100, 99, 1))
        val event=tracker.single("face_swap_gen_success")
        assertEquals("original",event.userId)
        assertEquals("video_vip",event.parameters["card_type"])
        assertEquals(7,event.parameters["video_duration"])
        assertEquals(true,(event.parameters["gen_cost_time"] as Long)>=1500)
        assertEquals(99L,event.parameters["cost_coin"])
    }

    @Test fun `zero actual debit and failed refunded original debit are retained`() {
        for (cost in listOf(0, 7)) {
            val tracker = RecordingTracker()
            GenerationAnalytics(tracker) { "owner" }.terminalResult(
                GenerationAnalyticsContext("t", "", "image", "image", "fast", 99), "request",
                task("failed").copy(diamondCost = cost, refunded = true, debitSnapshot = yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(cost.toLong(), cost.toLong(), 0)))
            assertEquals(cost.toLong(), tracker.single("app_image_generate").parameters["cost_coin"])
        }
    }
    @Test fun `unknown legacy snapshot cost is omitted`() {
        val tracker = RecordingTracker()
        GenerationAnalytics(tracker) { "owner" }.terminalResult(
            GenerationAnalyticsContext("t", "", "video", "video", "fast", 99), "request",
            "task", "succeeded", "fast", 99, hasDiamondCost = true)
        assertFalse(tracker.single("face_swap_gen_success").parameters.containsKey("cost_coin"))
    }

    @Test fun `accepted submit uses original charged amount instead of either quote`() {
        val tracker=RecordingTracker()
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",99,true)
        GenerationAnalytics(tracker){"replacement"}.submit(context,"request",task("processing").copy(
            diamondCost=88, debitSnapshot=yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(10,7,3)),"original")
        val event=tracker.single("face_swap_gen_submit")
        assertEquals(7L,event.parameters["consume_coin"])
        assertEquals("template-1",event.parameters["card_id"])
        assertEquals("video_vip",event.parameters["card_type"])
        assertEquals("video_home_feed",event.parameters["source"])
        assertEquals("original",event.userId)
        assertEquals("generation:task-1:submit",event.onceKey)
    }
    @Test fun `accepted submit preserves confirmed zero but never guesses absent debit`() {
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",99)
        for (debit in listOf(yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(10,0,10),null)) {
            val tracker=RecordingTracker()
            GenerationAnalytics(tracker){"owner"}.submit(context,"request",task("processing").copy(debitSnapshot=debit))
            val parameters=tracker.single("face_swap_gen_submit").parameters
            if(debit==null)assertFalse(parameters.containsKey("consume_coin"))else assertEquals(0L,parameters["consume_coin"])
        }
    }
    @Test fun `idempotent accepted task replay has stable queue dedupe identity`() {
        val tracker=RecordingTracker()
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",9)
        val analytics=GenerationAnalytics(tracker){"owner"}
        analytics.submit(context,"request",task("processing"))
        analytics.submit(context,"retry-request",task("processing"))
        assertEquals(listOf("generation:task-1:submit","generation:task-1:submit"),tracker.events.map {it.onceKey})
        assertEquals(listOf("face_swap_gen_submit","face_swap_gen_submit"),tracker.events.map {it.name})
    }
    @Test fun `image creation never emits video submission and telemetry exceptions do not escape`() {
        val tracker=RecordingTracker()
        val context=GenerationAnalyticsContext("template-1","","image","image","fast",9)
        GenerationAnalytics(tracker){"owner"}.submit(context,"request",task("processing"))
        assertEquals(emptyList<RecordingTracker.Event>(),tracker.events)
        val throwing=object:EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){error("sink failed")}
        }
        GenerationAnalytics(throwing){"owner"}.submit(context.copy(modality="video"),"request",task("processing"))
    }

    private fun task(status: String) = VisualGenerationTask(
        taskId = "task-1", status = status, modality = "video", quality = "fast",
        templateId = "template-1", diamondCost = 9, estimatedPollIntervalSeconds = null,
        refunded = false, errorMessage = null, resource = null,
        debitSnapshot = yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(9, 9, 0),
    )

    private class RecordingTracker : EventTracker {
        data class Event(val name: String, val parameters: Map<String, Any>, val onceKey: String?, val userId: String?)
        val events = mutableListOf<Event>()
        override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) {
            events += Event(name, parameters, onceKey, userId)
        }
        fun named(name: String) = events.filter { it.name == name }
        fun single(name: String) = named(name).single()
    }
}
