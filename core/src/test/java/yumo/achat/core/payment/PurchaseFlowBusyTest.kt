package yumo.achat.core.payment

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class PurchaseFlowBusyTest {
    private fun dispatcher()=PurchaseFlowDispatcher(PurchaseFlowConfiguration(PurchaseFlow.SERVICE))
    private class Queue:CoroutineDispatcher() {
        val tasks=ArrayDeque<Runnable>()
        override fun dispatch(context:CoroutineContext,block:Runnable){tasks.addLast(block)}
        fun next(){tasks.removeFirst().run()}
        fun drain(){while(tasks.isNotEmpty())next()}
    }
    @Test fun dispatcherPublishesProcessWideBusyState()=runBlocking {
        val d=dispatcher();val finish=CompletableDeferred<Unit>()
        assertFalse(d.busy.value)
        val work=launch(start=CoroutineStart.UNDISPATCHED){d.dispatch(service={finish.await()},legacy={fail()})}
        assertTrue(d.busy.value);finish.complete(Unit);work.join();assertFalse(d.busy.value)
    }
    @Test fun synchronousReservationMergesClicksBeforeCoroutineStarts() {
        val queue=Queue();val scope=CoroutineScope(SupervisorJob()+queue);val d=dispatcher();var calls=0
        try {
            assertTrue(d.dispatch(scope,{calls++},{fail()}));assertTrue(d.busy.value)
            assertFalse(d.dispatch(scope,{calls++},{fail()}))
            assertEquals(0,calls);queue.drain();assertEquals(1,calls);assertFalse(d.busy.value)
        }finally{scope.cancel();queue.drain()}
    }
    @Test fun queuedOwnedOperationKeepsBusyAfterFirstExecutionFinishes()=runBlocking {
        val d=dispatcher();val first=CompletableDeferred<Unit>();val second=CompletableDeferred<Unit>()
        val a=launch(start=CoroutineStart.UNDISPATCHED){d.resumeOwnedOrder{first.await()}}
        val b=launch(start=CoroutineStart.UNDISPATCHED){d.resumeOwnedOrder{second.await()}}
        first.complete(Unit);a.join();assertTrue(d.busy.value)
        second.complete(Unit);b.join();assertFalse(d.busy.value)
    }
    @Test fun cancellingWaiterDoesNotClearAnotherOperationsBusy()=runBlocking {
        val d=dispatcher();val first=CompletableDeferred<Unit>()
        val a=launch(start=CoroutineStart.UNDISPATCHED){d.resumeOwnedOrder{first.await()}}
        val b=launch(start=CoroutineStart.UNDISPATCHED){d.resumeOwnedOrder{fail("cancelled waiter ran")}}
        b.cancelAndJoin();assertTrue(d.busy.value);first.complete(Unit);a.join();assertFalse(d.busy.value)
    }
    @Test fun cancellationAfterMutexHandoffDoesNotLeakBusyOrLock() {
        val queue=Queue();val scope=CoroutineScope(SupervisorJob()+queue);val d=dispatcher();val finish=CompletableDeferred<Unit>()
        try {
            scope.launch{d.resumeOwnedOrder{finish.await()}};queue.next()
            val waiter=scope.launch{d.resumeOwnedOrder{fail("Cancelled handoff executed")}};queue.next()
            finish.complete(Unit);queue.next() // Unlock and hand off, but do not resume the waiter yet.
            waiter.cancel();queue.drain();assertFalse(d.busy.value)
            var ran=false;d.dispatch(scope,{ran=true},{fail()});queue.drain();assertTrue(ran)
        }finally{scope.cancel();queue.drain()}
    }
    @Test fun alreadyCancelledScopeCannotLeakSynchronousReservation() {
        val queue=Queue();val scope=CoroutineScope(SupervisorJob()+queue);scope.cancel();val d=dispatcher()
        d.dispatch(scope,{fail("Cancelled scope executed")},{fail()});queue.drain();assertFalse(d.busy.value)
    }
    @Test fun failingOwnedOperationAlwaysReleasesBusy()=runBlocking {
        val d=dispatcher()
        try{d.resumeOwnedOrder{error("operation failed")};fail()}catch(_:IllegalStateException){assertFalse(d.busy.value)}
        var ran=false;d.dispatch(service={ran=true},legacy={fail()});assertTrue(ran)
    }
    @Test fun processOwnedDispatchJobCanBeAwaitedWithoutEndingBeforeItsWork()=runBlocking {
        val d=dispatcher();val release=CompletableDeferred<Unit>();val process=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val job=checkNotNull(d.dispatchJob(process,{release.await()},{fail()}))
            var finished=false
            val waiter=launch(start=CoroutineStart.UNDISPATCHED){job.join();finished=true}
            assertFalse(finished);assertTrue(d.busy.value)
            release.complete(Unit);waiter.join();assertTrue(finished);assertFalse(d.busy.value)
        }finally{process.cancel()}
    }
    @Test fun cancellingUiAwaiterDoesNotCancelProcessPayment()=runBlocking {
        val d=dispatcher();val release=CompletableDeferred<Unit>();val process=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val job=checkNotNull(d.dispatchJob(process,{release.await()},{fail()}))
            val waiter=launch(start=CoroutineStart.UNDISPATCHED){job.join()}
            waiter.cancelAndJoin();assertTrue(job.isActive);assertTrue(d.busy.value)
            release.complete(Unit);job.join();assertFalse(d.busy.value)
        }finally{process.cancel()}
    }
}
