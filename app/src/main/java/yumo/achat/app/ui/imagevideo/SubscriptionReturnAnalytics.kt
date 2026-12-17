package yumo.achat.app.ui.imagevideo

import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.billing.SubscriptionPurchaseStage
import yumo.achat.core.billing.SubscriptionPurchaseUiState

/** Frozen at presentation entry; saved with the original account and auth session. No credentials. */
internal data class SubscriptionReturnVisit(
    val owner: String,
    val epoch: String,
    val entryOrder: String?,
    val cardId: String? = null,
    val cardType: String? = null,
    val dramaId: String? = null,
    val nextEpisodeId: String? = null,
    val originSource: String? = null,
    val faceSwap: Boolean = false,
    val id: String = java.util.UUID.randomUUID().toString(),
) : java.io.Serializable {
    fun context(): Map<String, Any> = buildMap {
        cardId?.takeIf(String::isNotBlank)?.let { put("card_id", it) }
        cardType?.takeIf { it in setOf("video_vip", "video_normal") }?.let { put("card_type", it) }
        dramaId?.takeIf(String::isNotBlank)?.let { put("drama_id", it) }
        nextEpisodeId?.takeIf(String::isNotBlank)?.let { put("next_episode_id", it) }
        originSource?.takeIf(String::isNotBlank)?.let { put("origin_source", it) }
    }
}

/** Also guards actual automatic navigation after suspended refresh calls. */
internal fun canCompleteSubscriptionReturn(
    visit: SubscriptionReturnVisit?, payment: SubscriptionPurchaseUiState, activeVisitId: String?,
    isCurrentOwner: (String, String) -> Boolean,
): Boolean {
    visit ?: return false
    val order=payment.fulfilledOrderId?.takeIf(String::isNotBlank) ?: return false
    return activeVisitId==visit.id && payment.fulfilledReturnVisitId==visit.id &&
        payment.stage==SubscriptionPurchaseStage.Success && payment.ownerUserId==visit.owner &&
        order!=visit.entryOrder && runCatching { isCurrentOwner(visit.owner,visit.epoch) }.getOrDefault(false)
}

/** Both actual return paths use the same original-order keys; never projects a cash result. */
internal fun reportSubscriptionSuccessReturn(
    tracker: EventTracker,
    visit: SubscriptionReturnVisit?,
    payment: SubscriptionPurchaseUiState,
    returned: Boolean,
    activeVisitId: String?,
    isCurrentOwner: (String, String) -> Boolean,
): Boolean {
    if(!returned || !canCompleteSubscriptionReturn(visit,payment,activeVisitId,isCurrentOwner))return false
    val original=requireNotNull(visit)
    val order=requireNotNull(payment.fulfilledOrderId)
    val fields = original.context() + mapOf("source" to "subscribe_success_back", "order_id" to order)
    runCatching {
        tracker.track("subscribe_success_back", fields + mapOf("page_name" to "subscribe", "page_variant" to "normal"),
            original.owner, "subscription:return:$order")
    }
    if (original.faceSwap && !original.cardId.isNullOrBlank()) runCatching {
        tracker.trackProduct("face_swap_subscribe_success_back", fields + mapOf("page_name" to "face_swap_create", "page_variant" to "normal"),
            original.owner, "face_swap:subscription:return:$order")
    }
    return true
}
