package yumo.achat.core.backend

import org.junit.Assert.*
import org.junit.Test

class GenerationDebitSnapshotTest {
    private fun response(extra: String) = """{"code":0,"data":{"task_id":"original","status":"processing","modality":"image","quality":"fast","template_id":"t","diamond_cost":99$extra}}"""

    @Test fun `create and query parse original debit independently of business amount`() {
        val payload = response(",\"balance_before\":7,\"charged_amount\":7,\"balance_after\":0")
        val created = AchatBackendParsers.parseVisualGenerationCreation(payload)
        val queried = AchatBackendParsers.parseVisualGenerationTask(payload)
        assertEquals(99, created.diamondCost)
        assertEquals(7L, created.debitSnapshot!!.chargedAmount)
        assertEquals(0L, created.debitSnapshot!!.balanceAfter)
        assertEquals(created.debitSnapshot, queried.debitSnapshot)
    }

    @Test fun `missing partial malformed snapshots preserve business success without inventing zero`() {
        for (extra in listOf("", ",\"balance_before\":7", ",\"balance_before\":7,\"charged_amount\":7,\"balance_after\":1", ",\"balance_before\":\"7\",\"charged_amount\":7,\"balance_after\":0")) {
            val task = AchatBackendParsers.parseVisualGenerationCreation(response(extra))
            assertEquals("original", task.taskId)
            assertNull(task.debitSnapshot)
        }
    }
    @Test fun `explicit charge alone is available for estimation but not quote or contradictory triples`() {
        val charged=AchatBackendParsers.parseVisualGenerationCreation(response(",\"charged_amount\":7"))
        assertNull(charged.debitSnapshot);assertEquals(7L,charged.confirmedChargedAmount);assertEquals(99,charged.diamondCost)
        for(extra in listOf("",",\"charged_amount\":-1",",\"charged_amount\":7.5",",\"charged_amount\":\"7\"",",\"balance_before\":7,\"charged_amount\":7",",\"balance_before\":7,\"charged_amount\":7,\"balance_after\":1")) {
            assertNull(AchatBackendParsers.parseVisualGenerationCreation(response(extra)).confirmedChargedAmount)
        }
    }
}
