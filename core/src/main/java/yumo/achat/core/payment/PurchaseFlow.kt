package yumo.achat.core.payment

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

enum class PurchaseFlow { SERVICE, LEGACY }
data class PurchaseFlowConfiguration(val flow: PurchaseFlow)

/** Shared occupancy includes queued owned-order work and durable execution finalization. */
@Singleton
class PurchaseFlowDispatcher @Inject constructor(private val config: PurchaseFlowConfiguration) {
    private val lock = Mutex()
    private val monitor = Any()
    private var operations = 0
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()

    private inner class Admission {
        private val closed = AtomicBoolean(false)
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            synchronized(monitor) {
                check(operations > 0)
                operations--
                mutableBusy.value = operations > 0
            }
        }
    }
    private fun admit(newPurchase:Boolean):Admission? = synchronized(monitor) {
        if (newPurchase && operations > 0) return@synchronized null
        operations++
        mutableBusy.value = true
        Admission()
    }
    private suspend fun execute(admission:Admission,action:suspend ()->Unit) {
        try {
            // withLock owns cancellation during wait and mutex handoff; outer finally owns occupancy.
            lock.withLock {
                currentCoroutineContext().ensureActive()
                action()
            }
        } finally { admission.close() }
    }
    suspend fun resumeOwnedOrder(action:suspend ()->Unit) = execute(checkNotNull(admit(false)),action)

    suspend fun dispatch(service:suspend ()->Unit,legacy:suspend ()->Unit) {
        val admission=admit(true)?:return
        execute(admission) { if(config.flow==PurchaseFlow.SERVICE)service()else legacy() }
    }

    /** Reserve before launching: a second click cannot enter the scheduling gap. */
    fun dispatch(scope:CoroutineScope,service:suspend ()->Unit,legacy:suspend ()->Unit):Boolean = dispatchJob(scope,service,legacy)!=null
    fun dispatchJob(scope:CoroutineScope,service:suspend ()->Unit,legacy:suspend ()->Unit):Job? {
        val admission=admit(true)?:return null
        try {
            val job:Job=scope.launch { execute(admission) { if(config.flow==PurchaseFlow.SERVICE)service()else legacy() } }
            job.invokeOnCompletion { admission.close() }
            return job
        } catch (failure:Throwable) { admission.close();throw failure }
    }
}
