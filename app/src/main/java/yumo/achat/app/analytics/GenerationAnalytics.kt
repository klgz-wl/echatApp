package yumo.achat.app.analytics

import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.backend.AchatBackendHttpException
import yumo.achat.core.backend.VisualGenerationTask

internal data class GenerationAnalyticsContext(
    val templateId: String,
    val categoryId: String,
    val modality: String,
    val source: String,
    val quality: String,
    val quotedDiamondCost: Int,
    val vip: Boolean = false,
)

internal class GenerationAnalytics(
    private val events: EventTracker,
    private val userId: () -> String?,
) {
    fun event(context: GenerationAnalyticsContext, name: String, fields: Map<String, Any> = emptyMap()) {
        events.trackProduct(name, context.baseProperties() + fields, userId())
    }

    fun submit(context: GenerationAnalyticsContext, requestId: String) {
        event(context, "face_swap_gen_submit", mapOf("gen_id" to requestId, "request_id" to requestId))
    }

    fun localPrepare(context: GenerationAnalyticsContext, success: Boolean, reason: String? = null) {
        events.track(
            name = "upload_img_result",
            parameters = context.baseProperties() + buildMap {
                put("phase", "local_prepare")
                put("selection_source", "device")
                put("is_success", success)
                reason?.let { put("fail_reason", it) }
            },
            userId = userId(),
        )
    }

    fun clickGenerate(context: GenerationAnalyticsContext, requestId: String, balance: Int? = null, isVip: Boolean? = null) {
        events.trackProduct(
            name = "face_swap_gen_click",
            parameters = context.baseProperties() + (isVip?.let { mapOf("vip_status" to if(it) "yes" else "no") } ?: emptyMap()) + (balance?.let { mapOf("coin_balance" to it) } ?: emptyMap()) + mapOf(
                "request_id" to requestId,
                "quality" to context.quality,
                "quoted_coin" to context.quotedDiamondCost.toLong(),
            ),
            userId = userId(),
        )
    }

    fun submitResult(
        context: GenerationAnalyticsContext,
        requestId: String,
        task: VisualGenerationTask?,
        error: Throwable?,
    ) {
        if (task == null) events.trackProduct(
            if(context.modality == "image") "image_gen_fail" else "face_swap_gen_fail",
            context.baseProperties() + mapOf("gen_id" to requestId, "request_id" to requestId,
                "error_code" to controlledGenerationReason(error), "error_msg" to "Generation submission failed", "failure_stage" to "submit"),
            userId(), onceKey = "generation:$requestId:submit_failure",
        )
        events.track(
            name = "upload_img_result",
            parameters = context.baseProperties() + buildMap {
                put("phase", "task_submit")
                put("request_id", requestId)
                put("is_success", task != null)
                task?.taskId?.let { put("task_id", it) }
                if (task == null) put("fail_reason", controlledGenerationReason(error))
            },
            userId = userId(),
        )
    }

    fun terminalResult(context: GenerationAnalyticsContext, requestId: String, task: VisualGenerationTask) {
        terminalResult(
            context = context,
            requestId = requestId,
            taskId = task.taskId,
            status = task.status,
            quality = task.quality,
            diamondCost = task.diamondCost,
            videoDurationSeconds = task.resource?.durationSeconds?.takeIf { it > 0 },
        )
    }

    fun terminalResult(
        context: GenerationAnalyticsContext,
        requestId: String,
        taskId: String,
        status: String,
        quality: String,
        diamondCost: Int,
        submittedAtMillis: Long = 0,
        videoDurationSeconds: Int? = null,
    ) {
        val succeeded = status == "succeeded"
        events.trackProduct(
            name = if(context.modality == "image") { if(succeeded) "image_gen_success" else "image_gen_fail" } else if (succeeded) "face_swap_gen_success" else "face_swap_gen_fail",
            parameters = context.baseProperties() + buildMap {
                put("gen_id", requestId)
                put("request_id", requestId)
                put("task_id", taskId)
                put("cost_coin", diamondCost.toLong())
                if (submittedAtMillis > 0) put("gen_cost_time", (System.currentTimeMillis() - submittedAtMillis).coerceAtLeast(0))
                videoDurationSeconds?.let { put("video_duration", it) }
                put("quality", quality)
                put("diamond_cost", diamondCost.toLong())
                put("is_success", succeeded)
                if (!succeeded) { put("error_code", "generation_failed"); put("error_msg", "Generation failed") }
            },
            userId = userId(),
            onceKey = "generation:$taskId:terminal",
        )
    }

    private fun GenerationAnalyticsContext.baseProperties(): Map<String, Any> = mapOf(
        "template_id" to templateId,
        "category_id" to categoryId,
        "modality" to modality,
        "source" to when(source) { "video" -> "video_home_feed"; "home" -> "home_feed"; else -> source },
        "card_id" to templateId,
        "card_type" to if (vip) "video_vip" else "video_normal",
        "page_name" to "face_swap_create",
        "page_variant" to "normal",
    )
}

internal fun controlledGenerationReason(error: Throwable?): String = when ((error as? AchatBackendHttpException)?.statusCode) {
    400 -> "invalid_image"
    401, 403 -> "signed_out"
    402 -> "insufficient"
    409 -> "conflict"
    in 500..599 -> "unavailable"
    else -> "unknown"
}
