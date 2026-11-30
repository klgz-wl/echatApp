package yumo.achat.core.wallet

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.auth.Session

class WalletSyncSchedulerTest {
    @Test fun `queued wallet work checks original owner before starting`() = runBlocking {
        val original = Session("t", "r", "user", "epoch")
        var current: Session? = original
        var calls = 0
        val scheduler = WalletSyncScheduler({ current }, { calls++ }, this)
        val queued = scheduler.schedule(original)
        current = original.copy(epoch = "new-epoch")
        queued.join()
        assertEquals(0, calls)
    }
    @Test fun `same owner refresh failure is independent of scheduling caller`() = runBlocking {
        val original = Session("t", "r", "user", "epoch")
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val scheduler = WalletSyncScheduler({ original }, { entered.complete(Unit); release.await(); error("wallet unavailable") }, this)
        val job = scheduler.schedule(original)
        entered.await()
        assertTrue(job.isActive)
        release.complete(Unit); job.join()
        assertFalse(job.isCancelled)
    }
}
