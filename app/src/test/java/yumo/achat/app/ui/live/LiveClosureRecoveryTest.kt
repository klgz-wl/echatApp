package yumo.achat.app.ui.live

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.live.LiveGateway
import java.io.IOException

class LiveClosureRecoveryTest {
 private val prefix="room:p:original-client"
 private fun entries()=JSONArray().put(JSONObject().put("seq",1).put("play_instance_id","instance").put("started_at","2026-11-27T00:00:00Z"))
 private fun ack()=JSONObject().put("session_id","session").put("accepted_through",1).put("next_expected_seq",2).put("highest_received_seq",1).put("unknown_tail",false).put("missing_seq_ranges",JSONArray())
 @Test fun reportSuspensionCannotPostponeEndOrExactEndedVerification()=runBlocking {
  val store=MemoryLiveOperationStore();store.save("$prefix:session","session")
  val gate=CompletableDeferred<Unit>();val order=mutableListOf<String>()
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
    order+="$method:$path"
    if(path.endsWith("/playback")){gate.await();return ack()}
    return JSONObject().put("id","session").put("status","ended")
   }
  }
  val closing=launch(start=CoroutineStart.UNDISPATCHED){finishLiveClosure(gateway,store,prefix,"session",entries())}
  assertEquals(listOf("POST:/visual-live/private/sessions/session/end","GET:/visual-live/private/sessions/session"),order.take(2))
  assertTrue(JSONObject(store.read("$prefix:closure")!!).getBoolean("ended"))
  gate.complete(Unit);closing.join()
 }
 @Test fun acknowledgedFinalTailSurvivesUnknownEndAndColdRecoveryDoesNotResendOrInventZeroTail()=runBlocking {
  val store=MemoryLiveOperationStore();store.save("$prefix:session","session");store.save("$prefix:entries",entries().toString())
  var reports=0;var endSucceeds=false
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
    if(path.endsWith("/playback")){reports++;assertEquals(1,body!!.getInt("last_started_seq"));return ack()}
    if(!endSucceeds)throw IOException("end unknown")
    return JSONObject().put("id","session").put("status","ended")
   }
  }
  try{finishLiveClosure(gateway,store,prefix,"session",entries());fail("end must remain unknown")}catch(_:IOException){}
  val proof=JSONObject(store.read("$prefix:closure")!!)
  assertTrue(proof.getBoolean("final_ack"));assertEquals(1,proof.getInt("final_tail"));assertEquals(1,proof.getJSONArray("entries").length())
  endSucceeds=true;recoverLiveOperations(gateway,store)
  assertEquals(1,reports);assertNull(store.read("$prefix:session"));assertNull(store.read("$prefix:closure"))
 }
 @Test fun confirmedEndAndOriginalFactsSurviveReportFailureWithoutRepeatingEnd()=runBlocking {
  val store=MemoryLiveOperationStore();store.save("$prefix:session","session")
  var reportSucceeds=false;var ends=0
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
    if(path.endsWith("/playback")){if(!reportSucceeds)throw IOException("report unknown");assertEquals(1,body!!.getInt("last_started_seq"));return ack()}
    if(method=="POST")ends++;return JSONObject().put("id","session").put("status","ended")
   }
  }
  try{finishLiveClosure(gateway,store,prefix,"session",entries());fail("report remains unknown")}catch(_:IOException){}
  assertTrue(JSONObject(store.read("$prefix:closure")!!).getBoolean("ended"))
  reportSucceeds=true;recoverLiveOperations(gateway,store)
  assertEquals(1,ends);assertNull(store.read("$prefix:closure"))
 }
 @Test fun oldTerminalWorkerCannotRemoveSequentialNewSessionUsingSameVisitPrefix()=runBlocking {
  val store=MemoryLiveOperationStore();store.save("$prefix:session","session")
  var network=0
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {network++;return if(path.endsWith("/playback"))ack()else JSONObject().put("id","session").put("status","ended")}
  }
  finishLiveClosure(gateway,store,prefix,"session",entries())
  store.save("$prefix:session","new-session");store.save("$prefix:entries",entries().toString())
  finishLiveClosure(gateway,store,prefix,"session",entries())
  assertEquals(3,network)
  assertEquals("new-session",store.read("$prefix:session"));assertEquals(1,JSONArray(store.read("$prefix:entries")!!).length())
 }
 @Test fun oldTerminalWorkerDoesNotEraseNewQuoteOrConfirmationBeforeNewSessionExists()=runBlocking {
  val store=MemoryLiveOperationStore();store.save("$prefix:session","session")
  var network=0
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {network++;return if(path.endsWith("/playback"))ack()else JSONObject().put("id","session").put("status","ended")}
  }
  finishLiveClosure(gateway,store,prefix,"session",entries())
  store.save("$prefix:quote","new-quote");store.save("$prefix:confirm","new-confirm")
  finishLiveClosure(gateway,store,prefix,"session",entries())
  assertEquals("new-quote",store.read("$prefix:quote"));assertEquals("new-confirm",store.read("$prefix:confirm"));assertEquals(3,network)
 }
 @Test fun knownEndedSessionFinishesUnackedFactsWithoutRepostingResidualIntent()=runBlocking {
  val store=MemoryLiveOperationStore()
  store.save("$prefix:session","session");store.save("$prefix:confirm",JSONObject().put("idempotency_key","old-intent").toString())
  store.save("$prefix:closure",JSONObject().put("session_id","session").put("entries",entries()).put("final_tail",1).put("final_ack",false).put("ended",true).toString())
  val paths=mutableListOf<String>()
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {
    paths+=path
    check(path.endsWith("/playback")){"Known ended session must not replay old intent or end"}
    return ack()
   }
  }
  recoverLiveOperations(gateway,store)
  assertEquals(listOf("/visual-live/private/sessions/session/playback"),paths)
  assertNull(store.read("$prefix:confirm"));assertNull(store.read("$prefix:closure"))
 }
 @Test fun terminalProofPersistsThroughCleanupFailureAndCannotEraseAnotherVisitLedger()=runBlocking {
  val memory=MemoryLiveOperationStore();memory.save("$prefix:session","session")
  val next="room:p:new-client";memory.save("$next:session","new-session");memory.save("$next:entries",entries().toString())
  var failCleanup=true;var network=0
  val store=object:LiveOperationStore by memory {
   override fun remove(key:String){if(key=="$prefix:entries"&&failCleanup){failCleanup=false;throw IOException("cleanup")};memory.remove(key)}
  }
  val gateway=object:LiveGateway {
   override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject {network++;return if(path.endsWith("/playback"))ack()else JSONObject().put("id","session").put("status","ended")}
  }
  try{finishLiveClosure(gateway,store,prefix,"session",entries())}catch(_:IOException){}
  val proof=JSONObject(memory.read("$prefix:closure")!!);assertTrue(proof.getBoolean("final_ack")&&proof.getBoolean("ended"))
  finishLiveClosure(gateway,store,prefix,"session",entries())
  assertEquals(3,network);assertEquals("new-session",memory.read("$next:session"));assertNotNull(memory.read("$next:entries"))
 }
}
