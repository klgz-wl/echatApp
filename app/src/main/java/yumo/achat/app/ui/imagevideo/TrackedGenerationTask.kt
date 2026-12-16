package yumo.achat.app.ui.imagevideo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import yumo.achat.core.backend.VisualGenerationTask
import yumo.achat.core.backend.VisualResource
import yumo.achat.core.backend.isVisualGenerationFinished
import yumo.achat.core.backend.visualGenerationPollIntervalSeconds

internal data class TrackedGenerationTask(
    val taskId: String,
    val title: String,
    val modality: String,
    val status: String,
    val resultUrl: String?,
    val mimeType: String,
    val errorMessage: String?,
    val thumbnailUrl: String? = null,
    val pollIntervalSeconds: Int = 3,
    val requestId: String = "",
    val templateId: String = "",
    val categoryId: String = "",
    val quality: String = "",
    val diamondCost: Int = 0,
    val source: String = "",
    val viewed: Boolean = false,
    val submittedAtMillis: Long = 0,
    val videoDurationSeconds: Int? = null,
    val ownerUserId: String = "",
    val vip: Boolean = false,
    val hasDiamondCost: Boolean = false,
    val debitSnapshot: yumo.achat.core.wallet.WalletDebitSnapshot? = null,
) {
    val isFinished: Boolean
        get() = isVisualGenerationFinished(status)

    val canOpenResult: Boolean
        get() = status == "succeeded" && !resultUrl.isNullOrBlank()

    val canPreviewAsImage: Boolean
        get() = canOpenResult && (mimeType.startsWith("image/") || modality == "image")
}

internal enum class HomeTaskStatusBadge {
    Generating,
    Completed,
}

internal fun homeTaskStatusBadges(tasks: List<TrackedGenerationTask>): List<HomeTaskStatusBadge> = buildList {
    if (tasks.any { !it.isFinished }) add(HomeTaskStatusBadge.Generating)
    if (tasks.any { it.status == "succeeded" && !it.viewed }) add(HomeTaskStatusBadge.Completed)
}

internal fun VisualGenerationTask.toTrackedGenerationTask(
    title: String,
    previous: TrackedGenerationTask? = null,
): TrackedGenerationTask {
    require(previous == null || previous.taskId == taskId) { "Generation task identity changed" }
    return TrackedGenerationTask(
        taskId = taskId,
        title = title,
        modality = modality,
        status = status,
        resultUrl = resource?.url?.takeIf { it.isNotBlank() },
        thumbnailUrl = resource?.thumbnailUrl?.takeIf { it.isNotBlank() },
        mimeType = resource?.mimeType.orEmpty(),
        errorMessage = errorMessage,
        pollIntervalSeconds = visualGenerationPollIntervalSeconds(estimatedPollIntervalSeconds),
        requestId = previous?.requestId.orEmpty(),
        templateId = templateId,
        categoryId = previous?.categoryId.orEmpty(),
        quality = quality,
        // Acceptance fixes the original debit. Poll metadata cannot rewrite that fact.
        diamondCost = previous?.takeIf { it.hasDiamondCost }?.diamondCost ?: diamondCost,
        hasDiamondCost = true,
        debitSnapshot = previous?.debitSnapshot ?: debitSnapshot,
        source = previous?.source.orEmpty(),
        viewed = previous?.viewed == true,
        submittedAtMillis = previous?.submittedAtMillis ?: 0,
        videoDurationSeconds = resource?.durationSeconds?.takeIf { it > 0 } ?: previous?.videoDurationSeconds,
        ownerUserId = previous?.ownerUserId.orEmpty(),
        vip = previous?.vip == true,
    )

}

internal fun VisualResource.toTrackedGenerationTask(defaultTitle: String): TrackedGenerationTask =
    TrackedGenerationTask(
        taskId = taskId?.takeIf { it.isNotBlank() } ?: id,
        title = templateName?.takeIf { it.isNotBlank() } ?: defaultTitle,
        modality = modality,
        status = "succeeded",
        resultUrl = url.takeIf { it.isNotBlank() },
        thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() },
        mimeType = mimeType,
        errorMessage = null,
    )

internal fun upsertTrackedGenerationTask(
    tasks: List<TrackedGenerationTask>,
    updatedTask: TrackedGenerationTask,
): List<TrackedGenerationTask> {
    val existing = tasks.firstOrNull { it.taskId == updatedTask.taskId }
    if (existing?.isFinished == true && !updatedTask.isFinished) return tasks
    val merged = if (existing?.viewed == true && !updatedTask.viewed) {
        updatedTask.copy(viewed = true)
    } else {
        updatedTask
    }
    val withOriginalDebit = merged.copy(debitSnapshot = existing?.debitSnapshot ?: merged.debitSnapshot)
    return listOf(withOriginalDebit) + tasks.filterNot { it.taskId == updatedTask.taskId }
}

internal fun markTrackedGenerationTaskViewed(
    tasks: List<TrackedGenerationTask>,
    taskId: String,
): List<TrackedGenerationTask> = tasks.map { task ->
    if (task.taskId == taskId && task.canOpenResult && !task.viewed) task.copy(viewed = true) else task
}

internal fun mergeTrackedGenerationTasks(
    sessionTasks: List<TrackedGenerationTask>,
    serverHistory: List<TrackedGenerationTask>,
): List<TrackedGenerationTask> {
    val sessionTaskIds = sessionTasks.mapTo(mutableSetOf()) { it.taskId }
    return sessionTasks + serverHistory.filterNot { it.taskId in sessionTaskIds }
}

internal fun encodeTrackedGenerationTasks(tasks: List<TrackedGenerationTask>): String {
    val array = JSONArray()
    tasks.forEach { task ->
        array.put(
            JSONObject()
                .put("task_id", task.taskId)
                .put("title", task.title)
                .put("modality", task.modality)
                .put("status", task.status)
                .put("result_url", task.resultUrl)
                .put("thumbnail_url", task.thumbnailUrl)
                .put("mime_type", task.mimeType)
                .put("error_message", task.errorMessage)
                .put("poll_interval_seconds", task.pollIntervalSeconds)
                .put("request_id", task.requestId)
                .put("template_id", task.templateId)
                .put("category_id", task.categoryId)
                .put("quality", task.quality)
                .put("diamond_cost", task.diamondCost)
                .put("has_diamond_cost", task.hasDiamondCost)
                .put("debit_snapshot", task.debitSnapshot?.toJson())
                .put("source", task.source)
                .put("video_duration_seconds", task.videoDurationSeconds)
                .put("submitted_at", task.submittedAtMillis)
                .put("owner_user_id", task.ownerUserId)
                .put("vip", task.vip)
                .put("viewed", task.viewed),
        )
    }
    return array.toString()
}

internal fun decodeTrackedGenerationTasks(value: String?): List<TrackedGenerationTask> {
    if (value.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(value)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val taskId = item.optString("task_id").takeIf { it.isNotBlank() } ?: continue
                add(
                    TrackedGenerationTask(
                        taskId = taskId,
                        title = item.optString("title").takeIf { it.isNotBlank() } ?: "Visual generation",
                        modality = item.optString("modality"),
                        status = item.optString("status").takeIf { it.isNotBlank() } ?: "processing",
                        resultUrl = item.optNullableString("result_url"),
                        thumbnailUrl = item.optNullableString("thumbnail_url"),
                        mimeType = item.optString("mime_type"),
                        errorMessage = item.optNullableString("error_message"),
                        pollIntervalSeconds = item.optInt("poll_interval_seconds", 3).coerceAtLeast(1),
                        requestId = item.optString("request_id"),
                        submittedAtMillis = item.optLong("submitted_at", 0),
                        videoDurationSeconds = item.optInt("video_duration_seconds", 0).takeIf { it > 0 },
                        ownerUserId = item.optString("owner_user_id"),
                        vip = item.optBoolean("vip", false),
                        templateId = item.optString("template_id"),
                        categoryId = item.optString("category_id"),
                        quality = item.optString("quality"),
                        diamondCost = item.optInt("diamond_cost", 0),
                        hasDiamondCost = item.optBoolean("has_diamond_cost", false),
                        debitSnapshot = yumo.achat.core.wallet.WalletDebitSnapshot.fromJson(item.optJSONObject("debit_snapshot")),
                        source = item.optString("source"),
                        viewed = if (item.has("viewed")) {
                            item.optBoolean("viewed", false)
                        } else {
                            item.optString("status") == "succeeded"
                        },
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}

internal fun tasksForLocalSnapshot(tasks: List<TrackedGenerationTask>, limit: Int = 30): List<TrackedGenerationTask> =
    tasks.filter { it.taskId.isNotBlank() }
        .take(limit.coerceAtLeast(1))

/** Account-bound snapshots. The old global tracked_tasks key has no ownership proof and is never adopted. */
internal class LocalGenerationTaskStore(
    userId: String,
    private val readValue: (String) -> String?,
    private val writeValue: (String, String) -> Unit,
    private val removeValue: (String) -> Unit = { key -> writeValue(key, "[]") },
) {
    private val accountKey: String
    private var invalidated = false
    init {
        require(userId.isNotBlank()) { "Task cache requires an account" }
        accountKey = "tracked_tasks_user:${userId.length}:$userId"
    }
    constructor(context: Context, userId: String) : this(userId,
        { key -> context.getSharedPreferences("achat_generation_tasks", Context.MODE_PRIVATE).getString(key, null) },
        { key, value -> context.getSharedPreferences("achat_generation_tasks", Context.MODE_PRIVATE)
            .edit().putString(key, value).apply() },
        { key -> context.getSharedPreferences("achat_generation_tasks", Context.MODE_PRIVATE)
            .edit().remove(key).apply() })

    @Synchronized fun read(): List<TrackedGenerationTask> =
        if (invalidated) emptyList() else decodeTrackedGenerationTasks(readValue(accountKey))
    @Synchronized fun write(tasks: List<TrackedGenerationTask>) {
        if (!invalidated) writeValue(accountKey, encodeTrackedGenerationTasks(tasksForLocalSnapshot(tasks)))
    }
    @Synchronized fun clear() {
        invalidated = true
        removeValue(accountKey)
    }
}

private fun JSONObject.optNullableString(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

internal const val MyTaskVideoPreloadBytes = TemplateCurrentVideoPreloadBytes

internal fun List<TrackedGenerationTask>.myTaskImagePrefetchUrls(): List<String> =
    filter { it.canOpenResult }
        .flatMap { task ->
            buildList {
                task.thumbnailUrl?.takeIf { it.isNotBlank() }?.let(::add)
                task.resultUrl?.takeIf { task.canPreviewAsImage && it.isNotBlank() }?.let(::add)
            }
        }
        .distinct()

internal fun shouldShowMyTaskImageLoading(hasRenderedImage: Boolean, hasImageError: Boolean): Boolean =
    !hasRenderedImage && !hasImageError

internal fun shouldShowEmptyTasksCard(taskCount: Int, isLoading: Boolean, errorMessage: String?): Boolean =
    taskCount == 0 && !isLoading && errorMessage.isNullOrBlank()

internal fun myTaskPlaybackProgress(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
}

internal fun myTaskSeekPosition(progress: Float, durationMs: Long): Long {
    if (durationMs <= 0L) return 0L
    return (progress.coerceIn(0f, 1f) * durationMs).toLong()
}

internal fun formatMyTaskPlaybackTime(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1_000L
    return "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

internal fun List<TrackedGenerationTask>.myTaskVideoPreloadTargets(): List<TemplateVideoPreloadTarget> =
    filter { it.canOpenResult && (it.mimeType.startsWith("video/") || it.modality == "video") }
        .mapNotNull { task ->
            task.resultUrl?.takeIf { it.isNotBlank() }?.let { url ->
                TemplateVideoPreloadTarget(url, MyTaskVideoPreloadBytes)
            }
        }
        .distinctBy { it.url }
