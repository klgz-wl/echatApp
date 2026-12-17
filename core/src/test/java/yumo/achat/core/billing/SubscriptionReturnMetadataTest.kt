package yumo.achat.core.billing

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SubscriptionReturnMetadataTest {
    private val json=Json { ignoreUnknownKeys=true }
    @Test fun legacyOrderHasNoVisitAndCannotBeReboundByDecoding() {
        val old="""{"owner":"user","productId":"membership","sku":"sku","period":"P1M","requestId":"request","orderId":"order","fulfilled":true}"""
        val restored=json.decodeFromString<SubscriptionOrder>(old)
        assertNull(restored.analyticsReturnVisitId)
        assertEquals("order",restored.orderId);assertTrue(restored.fulfilled)
        assertNull(json.decodeFromString<SubscriptionOrder>(json.encodeToString(restored)).analyticsReturnVisitId)
    }
    @Test fun originalVisitSurvivesSaveRetryAndFulfillmentWithoutChangingBusinessFields() {
        val original=SubscriptionOrder("user","membership","sku","P1M","request",trigger="short_drama_vip",
            triggerContext=mapOf("module_name" to "shortdrama","drama_id" to "drama"),analyticsReturnVisitId="original-visit")
        val saved=json.decodeFromString<SubscriptionOrder>(json.encodeToString(original))
        val fulfilled=saved.copy(orderId="order",fulfilled=true)
        val restored=json.decodeFromString<SubscriptionOrder>(json.encodeToString(fulfilled))
        assertEquals("original-visit",restored.analyticsReturnVisitId)
        assertEquals(original.requestId,restored.requestId);assertEquals(original.trigger,restored.trigger)
        assertEquals(original.triggerContext,restored.triggerContext)
        assertFalse(restored.triggerContext!!.containsKey("analyticsReturnVisitId"))
    }
}
