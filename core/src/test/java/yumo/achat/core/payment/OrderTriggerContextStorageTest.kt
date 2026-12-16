package yumo.achat.core.payment

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class OrderTriggerContextStorageTest {
    @Test fun originalContextSurvivesPersistenceAndSourceChange() {
        val record = PaymentRecord("key", "user", "product", "live_room", orderCreationTrigger = "live_room",
            orderTriggerContext = mapOf("room_id" to "original-room"))
        val restored = Json.decodeFromString<PaymentRecord>(Json.encodeToString(record)).copy(source = "restored")
        assertEquals("original-room", restored.orderTriggerContext?.get("room_id"))
        assertEquals("live_room", restored.orderCreationTrigger)
    }
    @Test fun historicalRecordWithoutContextRemainsReadable() {
        val record = Json.decodeFromString<PaymentRecord>("""{"key":"key","userId":"user","productId":"product","source":"main"}""")
        assertNull(record.orderTriggerContext)
    }
}
