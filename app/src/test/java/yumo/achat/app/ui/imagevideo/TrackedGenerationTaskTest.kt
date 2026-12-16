package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import yumo.achat.core.backend.VisualGenerationTask
import yumo.achat.core.backend.VisualResource

class TrackedGenerationTaskTest {
    @Test fun `original atomic debit persists and polls cannot rewrite it`() {
        val original = yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(10, 7, 3)!!
        val accepted = VisualGenerationTask("t", "processing", "video", "fast", "template", 99, null, false, null, null, original)
        val tracked = accepted.toTrackedGenerationTask("Title")
        val restored = decodeTrackedGenerationTasks(encodeTrackedGenerationTasks(listOf(tracked))).single()
        assertEquals(original, restored.debitSnapshot)
        val poll = accepted.copy(status = "failed", refunded = true, debitSnapshot = yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(100, 7, 93))
        assertEquals(original, poll.toTrackedGenerationTask("Title", restored).debitSnapshot)
        assertEquals(original, accepted.copy(debitSnapshot = null).toTrackedGenerationTask("Title", restored).debitSnapshot)
        assertEquals(null, decodeTrackedGenerationTasks("""[{"task_id":"old","diamond_cost":7,"has_diamond_cost":true}]""").single().debitSnapshot)
    }

    @Test fun `polling cannot replace original debit and unknown snapshot adopts actual amount`() {
        val accepted = VisualGenerationTask("t", "processing", "video", "fast", "template", 7, null, false, null, null)
        val original = accepted.toTrackedGenerationTask("Title").copy(ownerUserId = "owner")
        val polled = accepted.copy(status = "succeeded", diamondCost = 9).toTrackedGenerationTask("Title", original)
        assertEquals(7, polled.diamondCost)
        assertEquals("succeeded", polled.status)
        assertEquals("owner", polled.ownerUserId)
        val adopted = accepted.copy(diamondCost = 0).toTrackedGenerationTask("Title", original.copy(hasDiamondCost = false))
        assertEquals(0, adopted.diamondCost)
        assertTrue(adopted.hasDiamondCost)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            accepted.copy(taskId = "other").toTrackedGenerationTask("Title", original)
        }
    }

    @Test fun `zero debit survives storage while legacy and history remain unknown`() {
        val legacy = decodeTrackedGenerationTasks("""[{"task_id":"t","diamond_cost":0}]""").single()
        assertFalse(legacy.hasDiamondCost)
        val knownZero = legacy.copy(hasDiamondCost = true)
        val restored = decodeTrackedGenerationTasks(encodeTrackedGenerationTasks(listOf(knownZero))).single()
        assertTrue(restored.hasDiamondCost)
        assertEquals(0, restored.diamondCost)
    }

    @Test
    fun `home badges only show active generation and unviewed completion`() {
        val base = TrackedGenerationTask(
            taskId = "task-base",
            title = "Template",
            modality = "video",
            status = "processing",
            resultUrl = null,
            mimeType = "",
            errorMessage = null,
        )
        val tasks = listOf(
            base.copy(taskId = "failed", status = "failed"),
            base.copy(taskId = "generating", status = "processing"),
            base.copy(taskId = "completed", status = "succeeded"),
            base.copy(taskId = "older-generating", status = "queued"),
        )

        assertEquals(
            listOf(HomeTaskStatusBadge.Generating, HomeTaskStatusBadge.Completed),
            homeTaskStatusBadges(tasks),
        )
        assertEquals(emptyList<HomeTaskStatusBadge>(), homeTaskStatusBadges(listOf(tasks.first())))
        assertEquals(
            emptyList<HomeTaskStatusBadge>(),
            homeTaskStatusBadges(
                listOf(tasks[2].copy(viewed = true)),
            ),
        )
    }

    @Test
    fun `opening a successful result marks only that task viewed`() {
        val completed = TrackedGenerationTask(
            taskId = "completed",
            title = "Completed",
            modality = "video",
            status = "succeeded",
            resultUrl = "https://example.test/result.mp4",
            mimeType = "video/mp4",
            errorMessage = null,
        )
        val other = completed.copy(taskId = "other")

        val viewed = markTrackedGenerationTaskViewed(listOf(completed, other), completed.taskId)

        assertTrue(viewed.first().viewed)
        assertFalse(viewed.last().viewed)
        assertEquals(listOf(HomeTaskStatusBadge.Completed), homeTaskStatusBadges(viewed))
    }

    @Test
    fun `successful task exposes generated result url`() {
        val task = VisualGenerationTask(
            taskId = "task-12345678",
            status = "succeeded",
            modality = "image",
            quality = "fast",
            templateId = "template-1",
            diamondCost = 22,
            estimatedPollIntervalSeconds = 5,
            refunded = false,
            errorMessage = null,
            resource = VisualResource(
                id = "resource-1",
                taskId = "task-12345678",
                resourceType = "generated",
                modality = "image",
                url = "https://example.test/generated.webp",
                thumbnailUrl = "https://example.test/thumb.webp",
                mimeType = "image/webp",
                width = 720,
                height = 1280,
                durationSeconds = 0,
            ),
        )

        val trackedTask = task.toTrackedGenerationTask("Rose template")

        assertEquals("task-12345678", trackedTask.taskId)
        assertTrue(trackedTask.hasDiamondCost)
        assertEquals("Rose template", trackedTask.title)
        assertEquals("https://example.test/generated.webp", trackedTask.resultUrl)
        assertEquals("https://example.test/thumb.webp", trackedTask.thumbnailUrl)
        assertEquals("image/webp", trackedTask.mimeType)
        assertTrue(trackedTask.isFinished)
        assertTrue(trackedTask.canOpenResult)
        assertEquals(5, trackedTask.pollIntervalSeconds)
    }

    @Test
    fun `failed task keeps error but cannot open result`() {
        val task = VisualGenerationTask(
            taskId = "task-failed",
            status = "failed",
            modality = "video",
            quality = "quality",
            templateId = "template-2",
            diamondCost = 44,
            estimatedPollIntervalSeconds = null,
            refunded = true,
            errorMessage = "Source image is invalid",
            resource = null,
        )

        val trackedTask = task.toTrackedGenerationTask("Video template")

        assertEquals("Source image is invalid", trackedTask.errorMessage)
        assertTrue(trackedTask.isFinished)
        assertFalse(trackedTask.canOpenResult)
    }

    @Test
    fun `upsert tracked task keeps latest status first`() {
        val processing = TrackedGenerationTask(
            taskId = "task-1",
            title = "Template",
            modality = "image",
            status = "processing",
            resultUrl = null,
            mimeType = "",
            errorMessage = null,
        )
        val succeeded = processing.copy(
            status = "succeeded",
            resultUrl = "https://example.test/result.webp",
            mimeType = "image/webp",
        )
        val older = TrackedGenerationTask(
            taskId = "task-2",
            title = "Older",
            modality = "video",
            status = "processing",
            resultUrl = null,
            mimeType = "",
            errorMessage = null,
        )

        val tasks = upsertTrackedGenerationTask(listOf(processing, older), succeeded)

        assertEquals(listOf("task-1", "task-2"), tasks.map { it.taskId })
        assertEquals("succeeded", tasks.first().status)
        assertEquals("https://example.test/result.webp", tasks.first().resultUrl)
    }

    @Test
    fun `late processing response cannot revive a terminal task`() {
        val terminal = TrackedGenerationTask(
            taskId = "task-1",
            title = "Template",
            modality = "video",
            status = "succeeded",
            resultUrl = "https://example.test/result.mp4",
            mimeType = "video/mp4",
            errorMessage = null,
        )
        val stale = terminal.copy(status = "processing", resultUrl = null, mimeType = "")

        assertEquals(listOf(terminal), upsertTrackedGenerationTask(listOf(terminal), stale))
    }

    @Test
    fun `polling update cannot reset a viewed result`() {
        val viewed = TrackedGenerationTask(
            taskId = "task-1",
            title = "Template",
            modality = "image",
            status = "succeeded",
            resultUrl = "https://example.test/result.webp",
            mimeType = "image/webp",
            errorMessage = null,
            viewed = true,
        )

        val updated = upsertTrackedGenerationTask(listOf(viewed), viewed.copy(viewed = false))

        assertTrue(updated.single().viewed)
    }

    @Test
    fun `server history merge preserves response order and keeps live task first`() {
        val liveTask = TrackedGenerationTask(
            taskId = "task-live",
            title = "Live",
            modality = "image",
            status = "processing",
            resultUrl = null,
            mimeType = "",
            errorMessage = null,
        )
        val newestHistory = liveTask.copy(taskId = "task-newest", title = "Newest", status = "succeeded")
        val oldestHistory = newestHistory.copy(taskId = "task-oldest", title = "Oldest")

        val merged = mergeTrackedGenerationTasks(
            sessionTasks = listOf(liveTask),
            serverHistory = listOf(newestHistory, oldestHistory),
        )

        assertEquals(listOf("task-live", "task-newest", "task-oldest"), merged.map { it.taskId })
    }

    @Test
    fun `tracked task snapshots preserve processing video tasks for local restore`() {
        val processingVideo = TrackedGenerationTask(
            taskId = "task-video-processing",
            title = "Video template",
            modality = "video",
            status = "processing",
            resultUrl = null,
            thumbnailUrl = null,
            mimeType = "",
            errorMessage = null,
            pollIntervalSeconds = 7,
            requestId = "request-1",
            templateId = "template-video",
            categoryId = "category-video",
            quality = "fast",
            diamondCost = 10,
            source = "video",
        )

        val restored = decodeTrackedGenerationTasks(encodeTrackedGenerationTasks(listOf(processingVideo)))

        assertEquals(listOf(processingVideo), restored)
        assertFalse(restored.single().isFinished)
    }

    @Test
    fun `tracked task snapshots preserve viewed result state`() {
        val viewed = TrackedGenerationTask(
            taskId = "task-viewed",
            title = "Viewed",
            modality = "image",
            status = "succeeded",
            resultUrl = "https://example.test/result.webp",
            mimeType = "image/webp",
            errorMessage = null,
            viewed = true,
        )

        val restored = decodeTrackedGenerationTasks(encodeTrackedGenerationTasks(listOf(viewed)))

        assertTrue(restored.single().viewed)
        assertEquals(emptyList<HomeTaskStatusBadge>(), homeTaskStatusBadges(restored))
    }

    @Test
    fun `legacy successful snapshots migrate as already viewed`() {
        val restored = decodeTrackedGenerationTasks(
            """[{"task_id":"legacy","title":"Old result","modality":"image","status":"succeeded","result_url":"https://example.test/old.webp","mime_type":"image/webp"}]""",
        )

        assertTrue(restored.single().viewed)
        assertEquals(emptyList<HomeTaskStatusBadge>(), homeTaskStatusBadges(restored))
    }

    @Test
    fun `generated resource maps to successful tracked task`() {
        val resource = VisualResource(
            id = "generated-1",
            taskId = null,
            resourceType = "generated",
            modality = "image",
            templateId = "template-1",
            templateName = "Rose portrait",
            url = "https://example.test/generated.webp",
            thumbnailUrl = "https://example.test/generated-thumb.webp",
            mimeType = "image/webp",
            width = 720,
            height = 1280,
            durationSeconds = 0,
            createdAt = "2026-09-16T08:00:00Z",
            expiresAt = null,
        )

        val trackedTask = resource.toTrackedGenerationTask(defaultTitle = "Visual generation")

        assertEquals("generated-1", trackedTask.taskId)
        assertEquals("Rose portrait", trackedTask.title)
        assertEquals("succeeded", trackedTask.status)
        assertEquals("https://example.test/generated.webp", trackedTask.resultUrl)
        assertEquals("https://example.test/generated-thumb.webp", trackedTask.thumbnailUrl)
        assertTrue(trackedTask.canOpenResult)
    }

    @Test
    fun `my tasks media prefetch prefers thumbnails and video result prefixes`() {
        val image = TrackedGenerationTask(
            taskId = "task-image",
            title = "Image",
            modality = "image",
            status = "succeeded",
            resultUrl = "https://example.test/full.webp",
            thumbnailUrl = "https://example.test/thumb.webp",
            mimeType = "image/webp",
            errorMessage = null,
        )
        val video = TrackedGenerationTask(
            taskId = "task-video",
            title = "Video",
            modality = "video",
            status = "succeeded",
            resultUrl = "https://example.test/video.mp4",
            thumbnailUrl = "https://example.test/video-poster.webp",
            mimeType = "video/mp4",
            errorMessage = null,
        )
        val processing = image.copy(taskId = "task-processing", status = "processing", resultUrl = null)

        assertEquals(
            listOf(
                "https://example.test/thumb.webp",
                "https://example.test/full.webp",
                "https://example.test/video-poster.webp",
            ),
            listOf(image, video, processing).myTaskImagePrefetchUrls(),
        )
        assertEquals(
            listOf(TemplateVideoPreloadTarget("https://example.test/video.mp4", MyTaskVideoPreloadBytes)),
            listOf(image, video, processing).myTaskVideoPreloadTargets(),
        )
    }

    @Test
    fun `my task image loading indicator hides after image success or error`() {
        assertTrue(shouldShowMyTaskImageLoading(hasRenderedImage = false, hasImageError = false))
        assertFalse(shouldShowMyTaskImageLoading(hasRenderedImage = true, hasImageError = false))
        assertFalse(shouldShowMyTaskImageLoading(hasRenderedImage = false, hasImageError = true))
    }
}
