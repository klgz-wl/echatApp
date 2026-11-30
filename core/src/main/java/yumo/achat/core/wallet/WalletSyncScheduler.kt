package yumo.achat.core.wallet

import kotlinx.coroutines.*
import yumo.achat.core.auth.Session

/** Process-owned refresh work; never inherits purchase or Billing initialization cancellation/locks. */
internal class WalletSyncScheduler(
    private val current: () -> Session?,
    private val sync: suspend (Session) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    fun schedule(owner: Session): Job = scope.launch {
        if (!sameWalletOwner(current(), owner)) return@launch
        try { sync(owner) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Preserve last genuine snapshot; foreground/manual retry is independent. */ }
    }
}
internal fun sameWalletOwner(current: Session?, owner: Session): Boolean =
    current?.epoch == owner.epoch && current.userId == owner.userId
