package yumo.achat.app.ui.imagevideo

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.DramaPage

class DramaDiscoveryAnalyticsTest {
 @Test fun areaMustReachHalfInBothDimensions() {
  assertFalse(dramaHalfVisible(49f,100f,100,100))
  assertFalse(dramaHalfVisible(70f,70f,100,100))
  assertTrue(dramaHalfVisible(50f,100f,100,100))
  assertFalse(dramaHalfVisible(100f,100f,0,100))
 }
 @Test fun retryPreservesOperationAndIgnoresCancelledResults() {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  val events=mutableListOf<Map<String,Any>>()
  var fail=true
  val c=DramaPageController(scope,{it:String->it},onResult={events+=it}) { page ->
   if(fail)error("private error")
   DramaPage(listOf("a"),1,page,20)
  }
  c.reload();fail=false;c.more()
  assertEquals(false,events[0]["is_success"])
  assertEquals(true,events[1]["is_retry"])
  assertEquals("initial",events[1]["operation"])
  assertEquals(true,events[1]["is_success"])
  c.close();scope.cancel()
 }
 @Test fun disposedPageDoesNotReportLateSuccessOrFailure() = runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  val release=CompletableDeferred<Unit>()
  val events=mutableListOf<Map<String,Any>>()
  val c=DramaPageController(scope,{it:String->it},onResult={events+=it}) { page ->
   withContext(NonCancellable){release.await()}
   DramaPage(listOf("stale"),1,page,20)
  }
  c.reload();c.close();release.complete(Unit);yield()
  assertTrue(events.isEmpty())
  scope.cancel()
 }

}
