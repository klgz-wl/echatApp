package yumo.achat.app.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import yumo.achat.core.backend.AchatBackendHttpException
import yumo.achat.core.backend.GenerationCreationRejectedException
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

    @Test fun `definite creation rejection reports card fields original owner and safe details`() {
        val tracker=RecordingTracker()
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",99,true)
        val error=AchatBackendHttpException(422,"bearer secret raw response").apply {
            initCause(GenerationCreationRejectedException(400123,"sensitive moderation text"))
        }
        val analytics=GenerationAnalytics(tracker){"replacement"}
        analytics.creationRejected(context,"request",error,"original")
        val event=tracker.single("face_swap_gen_fail")
        assertEquals("template-1",event.parameters["card_id"])
        assertEquals("video_vip",event.parameters["card_type"])
        assertEquals("video_home_feed",event.parameters["source"])
        assertEquals("400123",event.parameters["error_code"])
        assertEquals("Generation request was rejected",event.parameters["error_msg"])
        assertEquals("original",event.userId)
        assertEquals("generation:request:creation_rejected",event.onceKey)
        assertFalse(event.parameters.values.contains("sensitive moderation text"))
        assertFalse(event.parameters.containsKey("cost_coin"))
        assertFalse(event.parameters.containsKey("consume_coin"))
        val totals=yumo.achat.core.analytics.projectSpreadsheetEvents(event.name,event.parameters)
        assertEquals(listOf("app_video_generate"),totals.map{it.name})
        assertEquals("fail",totals.single().parameters["gen_result"])
        assertEquals(0,totals.single().parameters["video_seconds"])
        assertFalse(totals.single().parameters.containsKey("cost_coin"))
    }
    @Test fun `business rejection on successful HTTP and definitive client response are recognized`() {
        assertEquals("422",generationCreationFailure(GenerationCreationRejectedException(422,"raw"))?.get("error_code"))
        for (status in listOf(400,403,404,413,415,422)) {
            assertEquals("http_$status",generationCreationFailure(AchatBackendHttpException(status,"unstructured"))?.get("error_code"))
        }
    }
    @Test fun `unknown creation outcomes and permission coin conflict gates are not generation failures`() {
        val unknown=listOf<Throwable>(java.io.IOException("lost response"),kotlinx.coroutines.CancellationException(),
            IllegalStateException("malformed successful response"),yumo.achat.core.backend.GenerationNotSubmittedException("local input")) +
            listOf(401,402,408,409,429,500,503,504).map{AchatBackendHttpException(it,"unknown")} +
            listOf(0,200,401,402,408,409,429,503,200101,400101,400409,500001).map{GenerationCreationRejectedException(it,"gate")} +
            listOf(AchatBackendHttpException(403,"""{"code":200101}"""),
                AchatBackendHttpException(503,"unavailable").apply {initCause(GenerationCreationRejectedException(422,"ambiguous"))})
        for(error in unknown)assertNull(error.javaClass.name+":"+error.message,generationCreationFailure(error))
    }
    @Test fun `creation rejection is video only stable per original request and isolated from sink failures`() {
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",9)
        val rejection=GenerationCreationRejectedException(422,"raw")
        val tracker=RecordingTracker();val analytics=GenerationAnalytics(tracker){"owner"}
        analytics.creationRejected(context,"request",rejection)
        analytics.creationRejected(context,"request",rejection)
        assertEquals(listOf("generation:request:creation_rejected","generation:request:creation_rejected"),tracker.events.map{it.onceKey})
        analytics.creationRejected(context.copy(modality="image"),"image",rejection)
        analytics.creationRejected(context,"unknown",java.io.IOException())
        assertEquals(2,tracker.events.size)
        val throwing=object:EventTracker {
            override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?){error("sink failed")}
        }
        GenerationAnalytics(throwing){"owner"}.creationRejected(context,"request",rejection)
    }

    @Test fun `server VIP rejection supplements pass with reject only for video VIP templates`() {
        val tracker=RecordingTracker();val analytics=GenerationAnalytics(tracker){"replacement"}
        val context=GenerationAnalyticsContext("template-1","","video","video_home_feed","fast",9,true)
        analytics.event(context,"face_swap_check_vip_result",mapOf("check_result" to "pass"))
        val error=AchatBackendHttpException(403,"""{"code":200101}""")
        analytics.vipRejected(context,error,"original")
        assertEquals(listOf("pass","reject"),tracker.events.map{it.parameters["check_result"]})
        val rejection=tracker.events.last();assertEquals("original",rejection.userId)
        assertEquals("template-1",rejection.parameters["card_id"]);assertEquals("video_home_feed",rejection.parameters["source"])
        analytics.vipRejected(context.copy(vip=false),error)
        analytics.vipRejected(context.copy(modality="image"),error)
        for(e in listOf(java.io.IOException(),AchatBackendHttpException(403,"""{"code":403}"""),AchatBackendHttpException(503,"""{"code":200101}""")))analytics.vipRejected(context,e)
        assertEquals(2,tracker.events.size)
    }
    @Test fun `roleless image result includes empty character id without inventing a role`() {
        val tracker=RecordingTracker()
        GenerationAnalytics(tracker){"owner"}.terminalResult(GenerationAnalyticsContext("t","","image","image","fast",9),"request",task("succeeded"))
        assertEquals("",tracker.single("app_image_generate").parameters["character_id"])
    }

    @Test fun `unknown wallet never becomes zero or insufficient and a calculated zero remains real zero`() {
        val context=GenerationAnalyticsContext("template","","video","video_home_feed","fast",9)
        val tracker=RecordingTracker();val analytics=GenerationAnalytics(tracker){"owner"}
        analytics.clickGenerate(context,"unknown",null,false);analytics.checkCoins(context,null,9)
        assertFalse(tracker.single("face_swap_gen_click").parameters.containsKey("coin_balance"))
        assertEquals(0,tracker.named("face_swap_check_coin_result").size)
        analytics.checkCoins(context,0,9)
        assertEquals(0,tracker.single("face_swap_check_coin_result").parameters["user_coin"])
        assertEquals("insufficient",tracker.single("face_swap_check_coin_result").parameters["coin_balance_status"])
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
