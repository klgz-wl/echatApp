package yumo.achat.app.ui.imagevideo
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.DramaPage
class DramaListRefreshTest {
 @Test fun refreshPreservesRowsAndPaginationUntilAccepted() = runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  var hold:CompletableDeferred<Unit>?=null;var fail=false
  val c=DramaPageController(scope,{it:String->it}) {page->hold?.await();if(fail)error("offline");DramaPage(listOf("p$page"),40,page,20)}
  c.reload();c.more();assertEquals(listOf("p1","p2"),c.items)
  hold=CompletableDeferred();c.reload()
  assertTrue(c.refreshing);assertEquals(listOf("p1","p2"),c.items)
  fail=true;hold!!.complete(Unit);yield();assertTrue(c.failed);assertEquals(listOf("p1","p2"),c.items)
  hold=null;fail=false;c.more();assertEquals(listOf("p1"),c.items);assertEquals(2L,c.refreshRevision)
  c.close();scope.cancel()
 }
 @Test fun tailIdentityDependsOnStableIdRatherThanChangedMetadata() {
  data class Row(val id:String,val label:String)
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
  var label="before"
  val c=DramaPageController(scope,{it:Row->it.id}) {page->DramaPage(listOf(Row("same-id",label)),1,page,20)}
  c.reload();val tail=c.tailIdentity
  label="after";c.reload()
  assertEquals("same-id",tail);assertEquals(tail,c.tailIdentity)
  c.close();scope.cancel()
 }

}
