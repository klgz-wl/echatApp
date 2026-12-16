package yumo.achat.core.visual

import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class VisualTaskDebitSnapshotTest {
    private fun decode(fields: String = ""): VisualTask = Json.decodeFromString("""{"task_id":"t","status":"processing","modality":"image","quality":"fast","template_id":"template","diamond_cost":99,"created_at":"2026-12-16T00:00:00Z"$fields}""")

    @Test fun `optional snapshot malformed absent or partial never rejects accepted task`() {
        for (fields in listOf("", ",\"balance_before\":10", ",\"balance_before\":10,\"charged_amount\":7,\"balance_after\":2", ",\"balance_before\":\"10\",\"charged_amount\":7,\"balance_after\":3", ",\"balance_before\":{},\"charged_amount\":7,\"balance_after\":3")) {
            val task = decode(fields)
            assertEquals("t", task.taskId)
            assertNull(task.debitSnapshot)
        }
    }

    @Test fun `original response and restored cache keep original debit through omitted or changed polls and refunds`() {
        val original = decode(",\"balance_before\":7,\"charged_amount\":7,\"balance_after\":0")
        assertEquals(0L, original.debitSnapshot!!.balanceAfter)
        val restored = Json.decodeFromString<VisualTask>(Json.encodeToString(original))
        for (polled in listOf(decode(), decode(",\"balance_before\":100,\"charged_amount\":7,\"balance_after\":93"))) {
            val failed = polled.copy(status = "failed", refunded = true, refundAmount = 7)
            assertEquals(original.debitSnapshot, GenerationRequestRepository.reconcile(restored, failed).debitSnapshot)
        }
    }
}
