package yumo.achat.app.ui.live

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.live.LiveGateway
import yumo.achat.core.live.LiveServiceException

class PrivateRoomAvailabilityTest {
    private fun body()=JSONObject().put("quote_id","quote-a").put("visit_id","visit-a")
        .put("client_instance_id","client-a").put("confirmed",true)
        .put("idempotency_key","123e4567-e89b-12d3-a456-426614174000")

    @Test fun coldRecoveryUsesSavedRejectionWithoutResubmittingConfirmation()=runBlocking {
        val store=MemoryLiveOperationStore();val original=body();val prefix="room:persona-a"
        store.save("$prefix:confirm",original.toString())
        savePrivateUnavailable(store,prefix,original)
        val gateway=object:LiveGateway {
            override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject=error("No request is allowed for a saved rejection")
        }
        recoverLiveOperations(gateway,store)
        assertNull(store.read("$prefix:confirm"))
        assertNotNull(store.read(privateUnavailableReceiptKey(prefix,original)))
    }

    @Test fun savedRejectionSurvivesFailedCleanupAndColdRecoveryDoesNotPost()=runBlocking {
        val memory=MemoryLiveOperationStore();val original=body();val prefix="room:persona-a"
        memory.save("$prefix:confirm",original.toString());savePrivateUnavailable(memory,prefix,original)
        var failed=false
        val store=object:LiveOperationStore by memory {
            override fun remove(key:String){
                if(key=="$prefix:confirm"&&!failed){failed=true;error("Cleanup commit failed")}
                memory.remove(key)
            }
        }
        assertThrows(IllegalStateException::class.java){releasePrivateUnavailable(store,prefix,original)}
        assertNotNull(memory.read("$prefix:confirm"))
        val gateway=object:LiveGateway {
            override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject=error("Must not post an already rejected request")
        }
        recoverLiveOperations(gateway,store)
        assertNull(memory.read("$prefix:confirm"))
        assertNotNull(memory.read(privateUnavailableReceiptKey(prefix,original)))
    }

    @Test fun rejectionCannotClearAnotherConfirmationOrKnownSession() {
        val store=MemoryLiveOperationStore();val original=body();val prefix="room:persona-a"
        savePrivateUnavailable(store,prefix,original)
        val newer=body().put("idempotency_key","123e4567-e89b-12d3-a456-426614174001")
        store.save("$prefix:confirm",newer.toString())
        assertThrows(IllegalStateException::class.java){releasePrivateUnavailable(store,prefix,original)}
        assertEquals(newer.toString(),store.read("$prefix:confirm"))
        store.save("$prefix:confirm",original.toString());store.save("$prefix:session","known-session")
        assertThrows(IllegalStateException::class.java){releasePrivateUnavailable(store,prefix,original)}
        assertEquals("known-session",store.read("$prefix:session"))
        assertEquals(original.toString(),store.read("$prefix:confirm"))
    }

    @Test fun coldUnknownConfirmationRemainsUnknownOnUnconfiguredResponse()=runBlocking {
        val store=MemoryLiveOperationStore();val original=body();val prefix="room:persona-a"
        store.save("$prefix:confirm",original.toString())
        val gateway=object:LiveGateway {
            override suspend fun request(method:String,path:String,body:JSONObject?):JSONObject=throw LiveServiceException("LIVE_UNCONFIGURED",409)
        }
        try { recoverLiveOperations(gateway,store);fail("Unknown original operation must remain unresolved") }
        catch(_:LiveServiceException){assertEquals(original.toString(),store.read("$prefix:confirm"))}
        assertNull(store.read(privateUnavailableReceiptKey(prefix,original)))
    }
}
