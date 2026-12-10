package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import yumo.achat.core.backend.TemplateLoadResult
import yumo.achat.core.backend.VisualTemplate

class TemplateRetryStateTest {
    @Test fun `entering video refresh keeps the displayed video until replacement`() {
        val video=template("retained")
        val original=AchatBackendUiState(videoTemplates=listOf(video),videoTemplatePage=3,videoTemplatesHasMore=true,
            videoTemplateErrorMessage="old failure",videoTemplatesLoading=false)
        val loading=original.withTemplateLoadStarted(TemplateSection.Video)
        assertEquals(listOf(video),loading.videoTemplates)
        assertEquals(3,loading.videoTemplatePage)
        assertTrue(loading.videoTemplatesHasMore)
        assertTrue(loading.videoTemplatesLoading)
        assertNull(loading.videoTemplateErrorMessage)
        val failed=loading.withTemplateLoadResult("video",TemplateLoadResult(emptyList(),"HTTP 503"))
        assertEquals(listOf(video),failed.videoTemplates)
        assertEquals(3,failed.videoTemplatePage)
        assertTrue(failed.videoTemplatesHasMore)
    }

    @Test
    fun `unfiltered template catalogs use modality default sort`() {
        assertEquals("hot", templateSortBy(TemplateSection.Video))
        assertEquals("latest", templateSortBy(TemplateSection.Image))
    }

    @Test
    fun `loaded template does not show its name above media`() {
        assertFalse(
            shouldShowTemplateBackendStatus(
                isLoading = false,
                errorMessage = null,
                hasSelectedTemplate = true,
            ),
        )
        assertTrue(
            shouldShowTemplateBackendStatus(
                isLoading = true,
                errorMessage = null,
                hasSelectedTemplate = false,
            ),
        )
    }

    @Test
    fun `template retry escalates to startup retry when initial home load failed`() {
        val state = AchatBackendUiState(
            isLoading = false,
            errorMessage = "Backend unavailable",
            videoTemplates = emptyList(),
            videoTemplatesLoading = false,
            videoTemplateErrorMessage = "Unable to load video templates",
        )

        assertEquals(TemplateRetryAction.Startup, templateRetryAction(state, TemplateSection.Video))
    }

    @Test
    fun `template retry stays scoped after home load succeeded`() {
        val state = AchatBackendUiState(
            isLoading = false,
            errorMessage = null,
            videoTemplates = emptyList(),
            videoTemplatesLoading = false,
            videoTemplateErrorMessage = "Unable to load video templates",
        )

        assertEquals(TemplateRetryAction.Section, templateRetryAction(state, TemplateSection.Video))
    }

    @Test
    fun `failed video retry preserves both successful modality lists`() {
        val oldVideo = template("video-old")
        val oldImage = template("image-old")
        val state = AchatBackendUiState(
            videoTemplates = listOf(oldVideo),
            imageTemplates = listOf(oldImage),
            videoTemplatesLoading = true,
        )

        val updated = state.withTemplateLoadResult(
            modality = "video",
            result = TemplateLoadResult(emptyList(), "HTTP 503"),
        )

        assertEquals(listOf(oldVideo), updated.videoTemplates)
        assertEquals(listOf(oldImage), updated.imageTemplates)
        assertEquals("HTTP 503", updated.videoTemplateErrorMessage)
        assertFalse(updated.videoTemplatesLoading)
    }

    @Test
    fun `successful image retry only replaces image list and clears its error`() {
        val oldVideo = template("video-old")
        val newImage = template("image-new")
        val state = AchatBackendUiState(
            videoTemplates = listOf(oldVideo),
            imageTemplateErrorMessage = "old error",
            imageTemplatesLoading = true,
        )

        val updated = state.withTemplateLoadResult(
            modality = "image",
            result = TemplateLoadResult(listOf(newImage), null),
        )

        assertEquals(listOf(oldVideo), updated.videoTemplates)
        assertEquals(listOf(newImage), updated.imageTemplates)
        assertNull(updated.imageTemplateErrorMessage)
        assertFalse(updated.imageTemplatesLoading)
    }

    @Test
    fun `next template page appends without resetting existing items`() {
        val first = template("video-1")
        val second = template("video-2")
        val state = AchatBackendUiState(videoTemplates = listOf(first), videoTemplatePage = 1)

        val updated = state.withTemplateLoadResult(
            modality = "video",
            result = TemplateLoadResult(
                templates = listOf(second),
                errorMessage = null,
                page = 2,
                pageSize = 1,
                total = 3L,
            ),
            append = true,
        )

        assertEquals(listOf(first, second), updated.videoTemplates)
        assertEquals(2, updated.videoTemplatePage)
        assertTrue(updated.videoTemplatesHasMore)
    }

    @Test
    fun `pagination failure keeps list and exposes separate error`() {
        val first = template("video-1")
        val state = AchatBackendUiState(videoTemplates = listOf(first), videoTemplatePage = 1)

        val updated = state.withTemplateLoadResult(
            modality = "video",
            result = TemplateLoadResult(emptyList(), "HTTP 503", page = 2),
            append = true,
        )

        assertEquals(listOf(first), updated.videoTemplates)
        assertEquals("HTTP 503", updated.videoPaginationErrorMessage)
        assertNull(updated.videoTemplateErrorMessage)
        assertFalse(
            shouldAutoLoadNextTemplatePage(
                hasItems = true,
                atLastItem = true,
                hasMore = true,
                loading = false,
                errorMessage = "HTTP 503",
            ),
        )
    }

    @Test
    fun `offline template failure does not use local visual fallback`() {
        assertFalse(
            shouldShowLocalTemplateFallback(
                templates = emptyList(),
                isLoading = false,
                errorMessage = "Unable to resolve host",
            ),
        )
        assertNull(visibleTemplatePrice(null))
    }

    @Test
    fun `template price is shown only for selected live template quote`() {
        assertEquals(1, visibleTemplatePrice(template("video-live")))
    }

    @Test
    fun `live template placeholder animates only while loading`() {
        assertTrue(shouldAnimateLiveTemplatePlaceholder(isLoading = true))
        assertFalse(shouldAnimateLiveTemplatePlaceholder(isLoading = false))
    }

    private fun template(id: String) = VisualTemplate(
        id = id,
        categoryId = null,
        categoryName = null,
        name = id,
        fileUrl = "https://example.test/$id",
        mimeType = "image/webp",
        width = 1,
        height = 1,
        durationSeconds = 0,
        hotScore = 0,
        fastPrice = 1,
        qualityPrice = 2,
    )
}
