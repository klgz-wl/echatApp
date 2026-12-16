package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import yumo.achat.core.backend.VisualGenerationTask

class GenerationBalanceTest {
    @Test fun `pre recharge snapshots cannot restore known stale wallet before or after refreshed response`() {
        val oldRevision=7L
        val confirmedRechargeRevision=8L
        val unknown=AchatBackendUiState(diamondBalance=4,diamondBalanceKnown=false)
        val rejectedBeforeRefresh=applyCurrencyBalanceSnapshotIfCurrent(oldRevision,confirmedRechargeRevision,unknown,TopUpUiState(diamondBalance=4),4)
        assertFalse(rejectedBeforeRefresh.backendState.diamondBalanceKnown)
        org.junit.Assert.assertNull(rejectedBeforeRefresh.backendState.liveAvailableBalance())
        val fresh=applyCurrencyBalanceSnapshotIfCurrent(9,9,unknown,TopUpUiState(diamondBalance=4),104)
        assertEquals(104L,fresh.backendState.liveAvailableBalance())
        val rejectedAfterRefresh=applyCurrencyBalanceSnapshotIfCurrent(oldRevision,9,fresh.backendState,fresh.topUpState,4,balanceKnown=false)
        assertEquals(104L,rejectedAfterRefresh.backendState.liveAvailableBalance())
        assertEquals(104,rejectedAfterRefresh.topUpState.diamondBalance)
    }

    @Test fun `generation debit revision prevents old catalog balance undoing charge`() {
        val afterCharge=AchatBackendUiState(diamondBalance=91,diamondBalanceKnown=true)
        val oldCatalog=applyCurrencyBalanceSnapshotIfCurrent(3,4,afterCharge,TopUpUiState(diamondBalance=100),100,balanceKnown=false)
        assertEquals(91,oldCatalog.backendState.diamondBalance)
        assertEquals(91L,oldCatalog.backendState.liveAvailableBalance())
        assertEquals(91,oldCatalog.topUpState.diamondBalance)
    }

    @Test
    fun `live precheck requires a successful balance snapshot even after loading completes`() {
        assertEquals(null, AchatBackendUiState(isLoading = false).liveAvailableBalance())
        val loaded = applyCurrencyBalanceSnapshot(AchatBackendUiState(), TopUpUiState(), 0)
        assertEquals(0L, loaded.backendState.liveAvailableBalance())
        val unknown = applyCurrencyBalanceSnapshot(AchatBackendUiState(), TopUpUiState(), 0, balanceKnown = false)
        assertEquals(null, unknown.backendState.liveAvailableBalance())
    }

    @Test fun `catalog binding changes require a new generation operation identity`() {
        val context = yumo.achat.core.backend.HomeCatalogContext("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222", 1)
        val first = nextGenerationSubmissionKey(null, "template", "fast", "photo", context) { "first" }
        val retry = nextGenerationSubmissionKey(first, "template", "fast", "photo", context) { "unused" }
        val changed = nextGenerationSubmissionKey(first, "template", "fast", "photo", context.copy(catalogBindingRevision = 2)) { "changed" }
        org.junit.Assert.assertEquals("first", retry.idempotencyKey)
        org.junit.Assert.assertEquals("changed", changed.idempotencyKey)
    }
    @Test
    fun `task creation immediately deducts backend reported diamond cost`() {
        assertEquals(91, balanceAfterGenerationTaskCreated(currentBalance = 100, diamondCost = 9))
        assertEquals(0, balanceAfterGenerationTaskCreated(currentBalance = 5, diamondCost = 9))
    }

    @Test
    fun `terminal task status requests authoritative currency refresh`() {
        assertFalse(shouldRefreshBalanceForTaskStatus("pending"))
        assertTrue(shouldRefreshBalanceForTaskStatus("succeeded"))
        assertTrue(shouldRefreshBalanceForTaskStatus("failed"))
    }

    @Test
    fun `same task id is charged optimistically only once`() {
        val charged = setOf("task-1")
        assertFalse(shouldApplyGenerationCharge("task-1", charged))
        assertTrue(shouldApplyGenerationCharge("task-2", charged))
    }

    @Test
    fun `older currency refresh response cannot overwrite latest request`() {
        assertFalse(shouldApplyCurrencySnapshot(responseSerial = 1, latestSerial = 2))
        assertTrue(shouldApplyCurrencySnapshot(responseSerial = 2, latestSerial = 2))
    }

    @Test
    fun `currency refresh updates shared and top up balances together`() {
        val currentBackend = AchatBackendUiState(diamondBalance = 10)
        val currentTopUp = TopUpUiState(diamondBalance = 10)

        val updated = applyCurrencyBalanceSnapshot(
            backendState = currentBackend,
            topUpState = currentTopUp,
            diamondBalance = 42,
        )

        assertEquals(42, updated.backendState.diamondBalance)
        assertEquals(42, updated.topUpState.diamondBalance)
    }

    @Test
    fun `top up header uses top up state balance`() {
        assertEquals(
            42,
            topUpHeaderDiamondBalance(
                backendState = AchatBackendUiState(diamondBalance = 10),
                topUpState = TopUpUiState(diamondBalance = 42),
            ),
        )
    }

    @Test
    fun `generation idempotency key is retained for same uploaded resource retry`() {
        val first = nextGenerationSubmissionKey(
            previous = null,
            templateId = "template-1",
            quality = "fast",
            resourceId = "resource-1",
            newKey = { "key-1" },
        )
        val retry = nextGenerationSubmissionKey(
            previous = first,
            templateId = "template-1",
            quality = "fast",
            resourceId = "resource-1",
            newKey = { "key-2" },
        )
        val changedPhoto = nextGenerationSubmissionKey(
            previous = retry,
            templateId = "template-1",
            quality = "fast",
            resourceId = "resource-2",
            newKey = { "key-3" },
        )

        assertEquals("key-1", retry.idempotencyKey)
        assertEquals("key-3", changedPhoto.idempotencyKey)
    }

    @Test
    fun `polling continues through unchanged status and transient failure`() = runBlocking {
        val responses = ArrayDeque<Result<VisualGenerationTask>>().apply {
            add(Result.success(task("processing")))
            add(Result.failure(IllegalStateException("temporary")))
            add(Result.success(task("succeeded")))
        }
        val statuses = mutableListOf<String>()

        val terminal = pollGenerationTaskUntilFinished(
            initialTask = task("processing").toTrackedGenerationTask("Template"),
            waitForNextPoll = {},
            fetch = { responses.removeFirst().getOrThrow() },
            onUpdate = { statuses += it.status },
        )

        assertEquals("succeeded", terminal.status)
        assertEquals(listOf("processing", "succeeded"), statuses)
    }

    private fun task(status: String) = VisualGenerationTask(
        taskId = "task-1",
        status = status,
        modality = "image",
        quality = "fast",
        templateId = "template-1",
        diamondCost = 9,
        estimatedPollIntervalSeconds = 1,
        refunded = false,
        errorMessage = null,
        resource = null,
    )
}
