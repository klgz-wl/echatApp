package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LivePrivateAmountFactsTest {
    @Test fun originalUpfrontDebitHasFullTotalAndStableRetryIdentity() {
        val facts=LivePrivateAmountFacts("session",liveRequestId("original"),75,snapshot=yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(75,75,0))
        val pending=facts.pending().single()
        assertEquals(0L,pending["minute_index"])
        assertEquals(75L,pending["charge_coin"])
        assertEquals(75L,pending["cost_coin"])
        assertEquals(0L,pending["balance_after"])
        assertEquals(pending,LivePrivateAmountFacts.restore(facts.dump(),"session")!!.pending().single())
        assertEquals(liveRequestId("${facts.requestId}:session:prepay"),pending["consume_id"])
        facts.acknowledge()
        assertTrue(facts.pending().isEmpty())
        assertTrue(LivePrivateAmountFacts.restore(facts.dump(),"session")!!.pending().isEmpty())
        assertNull(LivePrivateAmountFacts.restore(facts.dump(),"foreign"))
    }
    @Test fun legacyMinuteLedgerNeverBecomesUpfrontReceipt() {
        val legacy="""{"session":"s","request":"r","prepay":75,"price":25,"initial":3,"baseline":180000,"renewed":2,"ordinals_known":true}"""
        assertNull(LivePrivateAmountFacts.restore(legacy,"s"))
    }
    @Test fun zeroPriceIsKnownAndRunoutRequiresExplicitServerReason() {
        assertEquals(0L,LivePrivateAmountFacts("s","r",0,snapshot=yumo.achat.core.wallet.WalletDebitSnapshot.fromFields(0,0,0)).pending().single()["charge_coin"])
        listOf("insufficient_funds","insufficient_balance","balance_insufficient").forEach{assertTrue(liveBalanceRunout(it))}
        listOf("expired","disconnected_timeout","user_exit","").forEach{assertFalse(liveBalanceRunout(it))}
    }
}
