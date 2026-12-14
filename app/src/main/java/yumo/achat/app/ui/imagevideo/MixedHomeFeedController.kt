package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import yumo.achat.app.ui.live.LiveAnalytics
import yumo.achat.app.ui.live.liveRequestId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import yumo.achat.core.backend.HomeFeedBatch
import yumo.achat.core.backend.HomeFeedGateway
import yumo.achat.core.backend.HomeFeedItem
import yumo.achat.core.backend.HomeFeedServiceException

data class HomeFeedEntry(val item: HomeFeedItem, val batchId: String, val absoluteIndex: Int) {
    val key: String get() = "$batchId:$absoluteIndex"
}

/** Call UI methods from the same dispatcher as [scope]. Only one request is active at a time. */
internal class MixedHomeFeedController(
    private val gateway: HomeFeedGateway,
    private val scope: CoroutineScope,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
    private val isOwner: suspend () -> Boolean = { true },
    private val analytics: LiveAnalytics = LiveAnalytics.None,
) {
    var initialRequestStartedMillis: Long = 0
        private set
    var entries by mutableStateOf<List<HomeFeedEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    var exhausted by mutableStateOf(false)
        private set
    val empty: Boolean get() = exhausted && entries.isEmpty()

    private data class Ack(val batchId: String, val index: Int, val key: String, var retry: Boolean = false)
    private var requestId = idFactory()
    private var batch: HomeFeedBatch? = null
    private var acknowledged = -1
    private val shown = mutableSetOf<String>()
    private var pendingAck: Ack? = null
    private var job: Job? = null
    private var generation = 0
    private var closed = false
    private var recoveryUsed = false
    private var loadRetry = false
    private var lastFailure = "unknown"

    fun start() {
        if (!error) pump()
    }

    fun displayed(entryKey: String) {
        if (closed || entries.none { it.key == entryKey }) return
        val entry = entries.first { it.key == entryKey }
        if (entry.absoluteIndex > acknowledged && entryKey !in shown && entry.item.kind in supportedFeedKinds) {
            analytics.event("feed_item_expose", mapOf("source" to "home", "batch_id" to entry.batchId,
                "resource_id" to entry.item.resourceId, "item_kind" to entry.item.kind, "position" to entry.absoluteIndex + 1),
                "feed_expose:${entry.batchId}:${entry.absoluteIndex}")
        }
        shown += entryKey
        if (!error) pump()
    }

    fun retry() {
        if (closed || !error || job?.isActive == true) return
        analytics.event("feed_retry", mapOf("source" to "home", "fail_reason" to lastFailure))
        error = false
        recoveryUsed = false
        pump()
    }

    fun refresh() {
        if (closed) return
        generation++
        job?.cancel()
        job = null
        reset()
        recoveryUsed = false
        pump()
    }

    fun close() {
        closed = true
        generation++
        job?.cancel()
        job = null
        entries = emptyList()
        shown.clear()
        pendingAck = null
        batch = null
        loading = false
    }

    private fun reset() {
        entries = emptyList()
        shown.clear()
        batch = null
        pendingAck = null
        acknowledged = -1
        requestId = idFactory()
        loadRetry = false
        error = false
        exhausted = false
    }

    private suspend fun owns(token: Int): Boolean {
        if (closed || token != generation) return false
        val valid = isOwner()
        if (closed || token != generation) return false
        if (!valid) close()
        return valid
    }

    private fun pump() {
        if (closed || exhausted || error || job?.isActive == true) return
        val token = generation
        job = scope.launch {
            loading = true
            try {
                while (owns(token)) {
                    try {
                        val current = batch
                        if (current == null) {
                            if (initialRequestStartedMillis == 0L) initialRequestStartedMillis = System.nanoTime() / 1_000_000
                            val result = HomeLoadDiagnostics.timed("feed") {gateway.homeFeed(requestId)}
                            if (!owns(token)) return@launch
                            analytics.event("feed_load_result", mapOf("source" to "home", "is_success" to true,
                                "batch_id" to result.batchId, "item_count" to result.items.size, "offset" to result.offset,
                                "is_retry" to loadRetry, "request_id" to liveRequestId(requestId)))
                            loadRetry = false
                            if (result.items.isEmpty()) {
                                exhausted = true
                                return@launch
                            }
                            batch = result
                            acknowledged = result.offset - 1
                            val existing = entries.mapTo(mutableSetOf()) { it.key }
                            entries = entries + result.items.mapIndexed { index, item ->
                                HomeFeedEntry(item, result.batchId, result.offset + index)
                            }.filter { existing.add(it.key) }
                            continue
                        }
                        if (pendingAck == null) {
                            var through = acknowledged
                            val last = current.offset + current.items.lastIndex
                            while (through < last && "${current.batchId}:${through + 1}" in shown) through++
                            if (through == acknowledged) return@launch
                            pendingAck = Ack(current.batchId, through, idFactory())
                        }
                        val ack = checkNotNull(pendingAck)
                        gateway.acknowledgeHomeFeed(ack.batchId, ack.index, ack.key)
                        if (!owns(token)) return@launch
                        analytics.event("feed_ack_result", mapOf("source" to "home", "is_success" to true,
                            "batch_id" to ack.batchId, "acked_through_index" to ack.index, "ack_count" to (ack.index - acknowledged)),
                            "feed_ack:${ack.batchId}:${ack.key}:success")
                        acknowledged = ack.index
                        pendingAck = null
                        if (acknowledged == current.offset + current.items.lastIndex) {
                            batch = null
                            requestId = idFactory()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (!owns(token)) return@launch
                        lastFailure = feedFailureReason(failure)
                        val ack = pendingAck
                        if (ack != null) {
                            analytics.event("feed_ack_result",mapOf("source" to "home","is_success" to false,"batch_id" to ack.batchId,
                                "stage" to "ack","fail_reason" to lastFailure,"is_retry" to ack.retry))
                            ack.retry = true
                        } else {
                            analytics.event("feed_load_result",mapOf("source" to "home","is_success" to false,
                                "stage" to "fetch","fail_reason" to lastFailure,"is_retry" to loadRetry))
                            loadRetry = true
                        }
                        val invalidated = failure is HomeFeedServiceException &&
                            failure.statusCode == 409 &&
                            failure.code in setOf("BATCH_INVALIDATED", "FEED_FILTER_CONFLICT")
                        if (invalidated) {
                            reset()
                            if (!recoveryUsed) {
                                recoveryUsed = true
                                continue
                            }
                        }
                        error = true
                        return@launch
                    }
                }
            } finally {
                if (token == generation) loading = false
            }
        }
    }
}

internal val supportedFeedKinds = setOf("video_template", "image_template", "short_drama", "live_persona")
internal fun feedItemVisible(kind: String, visiblePixels: Int, itemPixels: Int): Boolean =
    kind in supportedFeedKinds && itemPixels > 0 && visiblePixels.toLong() * 2 >= itemPixels

internal fun feedFailureReason(error: Exception): String = when {
    error is java.io.IOException -> "network"
    error is HomeFeedServiceException -> when (error.code.uppercase()) {
        "BATCH_INVALIDATED" -> "invalidated"
        "BATCH_NOT_FOUND" -> "batch_not_found"
        "FEED_FILTER_CONFLICT" -> "filter_conflict"
        "IDEMPOTENCY_CONFLICT" -> "idempotency_conflict"
        else -> when (error.statusCode) {401 -> "unauthorized";403 -> "forbidden";404 -> "route_not_found";in 500..599 -> "server";else -> "invalid_response"}
    }
    else -> "invalid_response"
}
