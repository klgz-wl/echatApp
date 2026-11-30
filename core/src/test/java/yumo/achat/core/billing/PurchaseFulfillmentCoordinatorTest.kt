package yumo.achat.core.billing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PurchaseFulfillmentCoordinatorTest {
    @Test
    fun `concurrent callers share one fulfillment and clear pending before completion`() = runBlocking {
        val operationStarted = CompletableDeferred<Unit>()
        val releaseOperation = CompletableDeferred<Unit>()
        val operationCount = AtomicInteger()
        val clearedTokens = mutableListOf<String>()
        val coordinator = PurchaseFulfillmentCoordinator(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onFulfilled = clearedTokens::add,
        )

        val first = async {
            coordinator.fulfill("token-1") {
                operationCount.incrementAndGet()
                operationStarted.complete(Unit)
                releaseOperation.await()
                BillingResult.success(Unit)
            }
        }
        operationStarted.await()
        val second = async {
            coordinator.fulfill("token-1") {
                operationCount.incrementAndGet()
                BillingResult.success(Unit)
            }
        }

        releaseOperation.complete(Unit)

        assertTrue(first.await().isSuccess)
        assertTrue(second.await().isSuccess)
        assertEquals(1, operationCount.get())
        assertTrue(clearedTokens.isNotEmpty())
        assertTrue(clearedTokens.all { it == "token-1" })
    }

    @Test
    fun `caller cancellation does not cancel shared fulfillment and completed token is idempotent`() = runBlocking {
        val operationStarted = CompletableDeferred<Unit>()
        val releaseOperation = CompletableDeferred<Unit>()
        val operationCount = AtomicInteger()
        val coordinator = PurchaseFulfillmentCoordinator(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onFulfilled = {},
        )

        val cancelledCaller = async {
            coordinator.fulfill("token-1") {
                operationCount.incrementAndGet()
                operationStarted.complete(Unit)
                releaseOperation.await()
                BillingResult.success(Unit)
            }
        }
        operationStarted.await()
        cancelledCaller.cancelAndJoin()
        releaseOperation.complete(Unit)

        val recoveredCaller = coordinator.fulfill("token-1") {
            operationCount.incrementAndGet()
            BillingResult.success(Unit)
        }

        assertTrue(recoveredCaller.isSuccess)
        assertEquals(1, operationCount.get())
    }

    @Test
    fun `current and recovery share only one asynchronous wallet schedule even when wallet hangs`() = runBlocking {
        val worker = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val walletStarted = CompletableDeferred<Unit>()
        val walletRelease = CompletableDeferred<Unit>()
        val schedules = AtomicInteger()
        val coordinator = PurchaseFulfillmentCoordinator(worker, {})
        val scheduled: () -> Unit = {
            schedules.incrementAndGet()
            worker.async { walletStarted.complete(Unit); walletRelease.await() }
            Unit
        }
        try {
            val current = async { coordinator.fulfill("same", onFirstSuccess = scheduled) {
                started.complete(Unit); release.await(); BillingResult.success(Unit)
            } }
            started.await()
            val recovered = async { coordinator.fulfill("same", onFirstSuccess = scheduled) { error("consume twice") } }
            release.complete(Unit)
            assertTrue(current.await().isSuccess)
            assertTrue(recovered.await().isSuccess)
            walletStarted.await()
            assertTrue(coordinator.fulfill("same", onFirstSuccess = scheduled) { error("consume twice") }.isSuccess)
            assertEquals(1, schedules.get())
        } finally { walletRelease.complete(Unit); worker.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
    }

    @Test
    fun `failed fulfillment can be retried immediately`() = runBlocking {
        val operationCount = AtomicInteger()
        val coordinator = PurchaseFulfillmentCoordinator(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            onFulfilled = {},
        )

        val failed = coordinator.fulfill("token-1") {
            operationCount.incrementAndGet()
            yumo.achat.core.billing.BillingResult.error(6, "failed")
        }
        val retried = coordinator.fulfill("token-1") {
            operationCount.incrementAndGet()
            BillingResult.success(Unit)
        }

        assertTrue(failed.isError)
        assertTrue(retried.isSuccess)
        assertEquals(2, operationCount.get())
    }
}
