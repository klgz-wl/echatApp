package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import yumo.achat.core.wallet.WalletDebitSnapshot

class WalletBalanceFallbackTest {
    private fun wallet(balance:Long?=100):WalletBalanceFallback=WalletBalanceFallback("owner","epoch").also { w-> balance?.let {assertTrue(w.accept(it,w.beginQuery()))} }
    @Test fun `fresh transaction after balance wins and confirmed credit is counted once across rebase`() {
        val w=wallet()
        w.begin("gen:r");w.debit("gen:r","task:t",WalletDebitSnapshot.fromFields(100,15,85))
        assertEquals(85,w.available())
        w.begin("temporary");w.rename("temporary","pay:order",true);w.credit("pay:order",20)
        assertEquals(105,w.available())
        assertTrue(w.accept(105,w.beginQuery()))
        w.credit("pay:order",20)
        assertEquals(105,w.available())
        w.begin("gen:replay");w.debit("gen:replay","task:t",WalletDebitSnapshot.fromFields(100,15,85))
        assertEquals(105,w.available())
    }
    @Test fun `unknown anchor cannot be invented from credit and real zero remains usable`() {
        val w=wallet(null);w.begin("pay:order");w.credit("pay:order",20);assertNull(w.available())
        assertTrue(w.accept(0,w.beginQuery()));assertEquals(0,w.available())
        w.begin("gen:r");w.debit("gen:r","task:t",WalletDebitSnapshot.fromFields(0,0,0));assertEquals(0,w.available())
    }
    @Test fun `missing amount unknown changes overflow and out of UI range never become zero`() {
        val missing=wallet();missing.begin("pay:o");missing.credit("pay:o",null);assertNull(missing.available())
        val debit=wallet();debit.begin("gen:r");debit.debit("gen:r","task:t",null);assertNull(debit.available())
        val large=wallet(Int.MAX_VALUE.toLong());large.begin("pay:o");large.credit("pay:o",Long.MAX_VALUE);assertNull(large.available())
        val opaque=wallet();opaque.externalChange();assertNull(opaque.available());assertTrue(opaque.accept(47,opaque.beginQuery()));assertEquals(47,opaque.available())
        assertFalse(opaque.accept(-1,opaque.beginQuery()));assertFalse(opaque.accept(Int.MAX_VALUE.toLong()+1,opaque.beginQuery()))
    }
    @Test fun `query overlaps pending transactions or newer query cannot replace the calculation`() {
        val w=wallet();val old=w.beginQuery();w.begin("gen:r");assertFalse(w.accept(100,old))
        val pending=w.beginQuery();assertFalse(w.accept(100,pending))
        w.debit("gen:r","task:t",WalletDebitSnapshot.fromFields(100,15,85));assertFalse(w.accept(100,pending));assertEquals(85,w.available())
        val first=w.beginQuery();val newest=w.beginQuery();assertFalse(w.accept(999,first));assertTrue(w.accept(85,newest))
    }
    @Test fun `unknown retry and historical snapshot cannot overwrite a new baseline`() {
        val w=wallet();w.begin("gen:r");w.failed("gen:r",false);assertNull(w.available())
        assertTrue(w.accept(150,w.beginQuery()))
        w.begin("gen:r",fresh=false);w.debit("gen:r","task:old",WalletDebitSnapshot.fromFields(100,15,85));assertNull(w.available())
        assertTrue(w.accept(150,w.beginQuery()));assertEquals(150,w.available())
        w.begin("restored-purchase");w.rename("restored-purchase","pay:old",false);w.credit("pay:old",20);assertNull(w.available())
    }
    @Test fun `concurrent external facts invalidate older responses and owner replacement closes old cache`() {
        val w=wallet();w.begin("gen:r");w.externalChange();w.debit("gen:r","task:t",WalletDebitSnapshot.fromFields(100,15,85));assertNull(w.available())
        assertTrue(w.accept(85,w.beginQuery()));w.close();w.begin("pay:o");w.credit("pay:o",20);assertNull(w.available());assertFalse(w.accept(100,w.beginQuery()))
        assertNull(WalletBalanceFallback("other","new-epoch").available())
    }
    @Test fun `definite no charge rejection preserves original anchor but unknown cancellation does not`() {
        val w=wallet();w.begin("gen:r");w.failed("gen:r",true);assertEquals(100,w.available())
        w.begin("gen:r",fresh=false);w.debit("gen:r","task:t",WalletDebitSnapshot.fromFields(100,15,85));assertEquals(85,w.available())
        w.begin("pay:o");w.failed("pay:o",false);assertNull(w.available())
    }
    @Test fun `original confirmed debit amount computes without after but never clamps an impossible debit`() {
        val w=wallet();w.begin("gen:r");w.debit("gen:r","task:t",null,15);assertEquals(85,w.available())
        w.begin("pay:o");w.credit("pay:o",20);assertEquals(105,w.available())
        w.begin("gen:big");w.debit("gen:big","task:big",null,106);assertNull(w.available())
    }
    @Test fun `async fresh order binds after dispatch before cleanup and credits only once`() = runBlocking {
        val w=wallet();val create=CompletableDeferred<Unit>();val finish=CompletableDeferred<Unit>()
        var record:yumo.achat.core.payment.PaymentRecord?=null
        w.begin("temporary")
        val process=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        try {
            val job=process.launch {create.await();record=yumo.achat.core.payment.PaymentRecord("order","owner","coins","profile_coin",creationProcessId=yumo.achat.core.payment.PaymentProcessEvidence.id,creationNanos=200);finish.await();record=record!!.copy(stage=yumo.achat.core.payment.PaymentStage.SUCCESS,productType="diamond",originalCoinAmount=20)}
            val waiter=launch(start=CoroutineStart.UNDISPATCHED) {
                job.join()
                val bound=w.bindPaymentPreparation("temporary",null,100,record)
                if(bound && record?.stage==yumo.achat.core.payment.PaymentStage.SUCCESS)w.credit("pay:order",record?.fulfilledCoinAmount)
                if(!bound)w.failed("temporary",false)
            }
            assertNull(w.available());create.complete(Unit);assertNull(w.available())
            finish.complete(Unit);waiter.join();assertEquals(120,w.available())
            w.credit("pay:order",20);assertEquals(120,w.available())
        }finally{process.cancel()}
    }
    @Test fun `choosing an unsubmitted generation key at a local gate does not taint the actual first create`() {
        val w=wallet();var submitted:GenerationSubmissionKey?=null
        nextGenerationSubmissionKey(submitted,"template","fast","photo"){"preflight"} // Local reject: nothing was committed or sent.
        val actual=nextGenerationSubmissionKey(submitted,"template","fast","photo"){"actual"}
        val fresh=submitted?.idempotencyKey!=actual.idempotencyKey
        submitted=actual;w.begin("gen:${submitted.idempotencyKey}",fresh)
        w.debit("gen:actual","task:new",WalletDebitSnapshot.fromFields(100,15,85))
        assertEquals(85,w.available())
    }
}
