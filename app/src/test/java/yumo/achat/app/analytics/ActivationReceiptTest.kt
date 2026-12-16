package yumo.achat.app.analytics

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.AuthSession

class ActivationReceiptTest {
    private fun session(id: String)=AuthSession(id,"token","refresh","session",true)
    @Test fun `activation freezes first owner and identity and never binds legacy ids to replacement users`() {
        var disk:ActivationReceipt?=null
        val activation=InstallationActivation(true,null,{disk},{disk=it;true},{1234L},{"uuid"})
        val fact=activation.pendingFor(session("guest"),"original-device","1")!!
        assertEquals(fact,activation.pendingFor(session("guest"),"replacement-device","2"))
        assertNull(activation.pendingFor(session("account"),"device","1"))
        val restored=InstallationActivation(false,"uuid",{disk},{error("must not rewrite")})
        assertEquals(fact,restored.pendingFor(session("guest"),"device","2"))
        assertNull(InstallationActivation(false,"old-id",{null},{error("legacy has no owner")}).pendingFor(session("account"),"device","1"))
        assertEquals(fact,ActivationReceipt.decode(fact.encode()))
        assertEquals(1234L,fact.parameters()["event_time"])
        assertEquals("new",fact.parameters()["user_type"])
    }
    @Test fun `failed receipt persistence never allows sending or replaces original pending owner`() {
        var saved:ActivationReceipt?=null;var fail=true
        val activation=InstallationActivation(true,null,{saved},{if(fail)false else {saved=it;true}},{1234L},{"id"})
        assertNull(activation.pendingFor(session("first"),"device","1"))
        fail=false
        assertNull(activation.pendingFor(session("second"),"device","1"))
        assertEquals("first",saved!!.owner)
        assertEquals("first",activation.pendingFor(session("first"),"device","1")!!.owner)
    }
    @Test fun `confirmed activation is installation scoped and survives normal LRU eviction and restart`() = runBlocking {
        val store=Store();var queue=BusinessEventQueue(8,dedupeLimit=1,dedupeStore=store)
        val fields=mapOf<String,Any>("activation_id" to "install","event_id" to "stable","event_time" to 1234L)
        queue.trackProduct("activation",fields,"guest","activation:install")
        val original=queue.events.first();assertEquals("stable",original.parameters["event_id"]);assertEquals(1234L,original.eventTime)
        queue.confirm(original,true)
        repeat(3){queue.trackProduct("feed_home_view",userId="guest",onceKey="normal:$it");queue.confirm(queue.events.first(),true)}
        queue=BusinessEventQueue(8,dedupeLimit=1,dedupeStore=store)
        queue.trackProduct("activation",fields,"account","activation:install")
        queue.trackProduct("feed_leave",userId="account")
        assertEquals("feed_leave",queue.events.first().name)
        assertEquals(1,store.values.count{it.startsWith("activation:")})
    }
    @Test fun `sink failure keeps pending stable and confirmation disk failures retry without another delivery`() = runBlocking {
        val store=Store();val queue=BusinessEventQueue(8,dedupeStore=store)
        val fields=mapOf<String,Any>("activation_id" to "install","event_id" to "stable","event_time" to 1234L)
        queue.trackProduct("activation",fields,"guest","activation:install")
        queue.confirm(queue.events.first(),false)
        queue.trackProduct("activation",fields,"guest","activation:install")
        val retry=queue.events.first();assertEquals("stable",retry.parameters["event_id"])
        store.fail=true;queue.confirm(retry,true);assertTrue(store.values.isEmpty())
        store.fail=false;queue.retryActivationConfirmation();assertEquals(1,store.values.size)
        val restored=BusinessEventQueue(8,dedupeStore=store)
        restored.trackProduct("activation",fields,"replacement","activation:install")
        restored.trackProduct("feed_leave")
        assertEquals("feed_leave",restored.events.first().name)
    }
    private class Store:EventDedupeStore {
        var values=emptyList<String>();var fail=false
        override fun read()=values
        override fun write(values:List<String>){this.values=values}
        override fun writeDurably(values:List<String>):Boolean {if(fail)return false;this.values=values;return true}
    }
}
