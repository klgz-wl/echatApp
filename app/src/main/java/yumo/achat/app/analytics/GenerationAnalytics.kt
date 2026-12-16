package yumo.achat.app.analytics

import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.backend.AchatBackendHttpException
import yumo.achat.core.backend.VisualGenerationTask
import yumo.achat.core.backend.GenerationCreationRejectedException
import yumo.achat.core.backend.isTemplateVipRejection
import kotlinx.coroutines.CancellationException

internal data class GenerationAnalyticsContext(
    val templateId: String, val categoryId: String, val modality: String,
    val source: String, val quality: String, val quotedDiamondCost: Int,
    val vip: Boolean = false,
)

internal class GenerationAnalytics(private val events: EventTracker, private val userId: () -> String?) {
    fun event(context: GenerationAnalyticsContext, name: String, values: Map<String, Any> = emptyMap(), onceKey: String? = null) {
        if (context.modality != "video") return
        events.trackProduct(name, context.properties() + values, userId(), onceKey)
    }
    fun clickGenerate(context: GenerationAnalyticsContext, requestId: String, balance: Int? = null, vip: Boolean? = null) {
        event(context, "face_swap_gen_click", buildMap {
            put("gen_id", requestId)
            balance?.let { put("coin_balance", it) }
            vip?.let { put("vip_status", if (it) "yes" else "no") }
        })
    }
    fun checkCoins(context: GenerationAnalyticsContext, balance: Int?, need: Int) {
        if(balance==null)return
        event(context,"face_swap_check_coin_result",mapOf("coin_balance_status" to if(balance>=need)"sufficient" else "insufficient", "need_coin" to need, "user_coin" to balance))
    }
    fun submit(context: GenerationAnalyticsContext, requestId: String, task: VisualGenerationTask, ownerUserId: String? = userId()) {
        if (context.modality != "video") return
        // Accepted task creation owns this observation; telemetry cannot orphan the real task.
        runCatching {
            events.trackProduct("face_swap_gen_submit", context.properties() + buildMap<String, Any> {
                put("gen_id", requestId)
                task.debitSnapshot?.let { put("consume_coin", it.chargedAmount) }
            }, ownerUserId, "generation:${task.taskId}:submit")
        }
    }
    fun vipRejected(context: GenerationAnalyticsContext, error: Throwable, ownerUserId: String? = userId()) {
        if (context.modality != "video" || !context.vip || !isTemplateVipRejection(error)) return
        runCatching {
            events.trackProduct("face_swap_check_vip_result", context.properties() + mapOf("check_result" to "reject"), ownerUserId)
        }
    }
    fun creationRejected(context: GenerationAnalyticsContext, requestId: String, error: Throwable, ownerUserId: String? = userId()) {
        if (context.modality != "video") return
        runCatching {
            val failure = generationCreationFailure(error) ?: return@runCatching
            events.trackProduct("face_swap_gen_fail", context.properties() + failure + mapOf("gen_id" to requestId),
                ownerUserId, "generation:$requestId:creation_rejected")
        }
    }
    fun terminalResult(context: GenerationAnalyticsContext, requestId: String, task: VisualGenerationTask, submittedAtMillis: Long = 0) =
        terminalResult(context, requestId, task.taskId, task.status, task.quality, task.diamondCost, submittedAtMillis, task.resource?.durationSeconds, debitSnapshot = task.debitSnapshot)
    fun terminalResult(context: GenerationAnalyticsContext, requestId: String, taskId: String, status: String,
        quality: String, diamondCost: Int, submittedAtMillis: Long = 0, videoDurationSeconds: Int? = null, ownerUserId: String? = userId(), hasDiamondCost: Boolean = true, debitSnapshot: yumo.achat.core.wallet.WalletDebitSnapshot? = null) {
        if (status !in setOf("succeeded", "failed")) return
        val success = status == "succeeded"
        val properties = context.properties() + buildMap<String, Any> {
            put("gen_id", taskId)
            debitSnapshot?.let { putAll(it.properties().filterKeys { key -> key != "charged_amount" }); put("cost_coin", it.chargedAmount) }
            put("gen_result", if(success) "success" else "fail")
            if(submittedAtMillis > 0) put("gen_cost_time", (System.currentTimeMillis()-submittedAtMillis).coerceAtLeast(0))
            videoDurationSeconds?.takeIf { it > 0 }?.let { put("video_duration", it) }
            if(!success) { put("error_code", "generation_failed"); put("error_msg", "generation_failed") }
        }
        events.trackProduct(if(context.modality == "image") "app_image_generate" else if(success) "face_swap_gen_success" else "face_swap_gen_fail",
            if(context.modality == "image") properties.filterKeys { it in setOf("gen_id", "gen_result", "balance_before", "balance_after", "charged_amount", "cost_coin", "gen_cost_time", "error_code", "error_msg") } + mapOf("source" to "other", "character_id" to "") else properties, ownerUserId, "generation:$taskId:terminal")
    }
    private fun GenerationAnalyticsContext.properties(): Map<String, Any> = mapOf(
        "card_id" to templateId, "card_type" to if(vip) "video_vip" else "video_normal",
        "source" to source, "page_name" to "face_swap_create", "page_variant" to "normal")
}
internal fun controlledGenerationReason(error: Throwable?): String = when ((error as? AchatBackendHttpException)?.statusCode) {
    400 -> "invalid_image"; 401,403 -> "signed_out"; 402 -> "insufficient"; 409 -> "conflict"; in 500..599 -> "unavailable"; else -> "unknown"
}

/** A lost response is not a failed task; only definite creation rejections count here. */
internal fun generationCreationFailure(error: Throwable): Map<String, Any>? {
    if (error is CancellationException || isTemplateVipRejection(error)) return null
    val http = error as? AchatBackendHttpException
    if (http != null && (http.statusCode !in 400..499 || http.statusCode in setOf(401,402,408,409,429))) return null
    val business = error as? GenerationCreationRejectedException ?: http?.cause as? GenerationCreationRejectedException
    val code = business?.backendCode
    // Permission/coin gates and an uncertain duplicate request are not a model failure.
    if (code in setOf(0,200,401,402,408,409,429,200101,400101,400409,500001) || (code != null && code in 500..599)) return null
    if (http == null && business == null) return null
    return mapOf("error_code" to (code?.toString() ?: "http_${http!!.statusCode}"),
        "error_msg" to "Generation request was rejected")
}
