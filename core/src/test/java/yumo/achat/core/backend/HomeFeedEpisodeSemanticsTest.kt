package yumo.achat.core.backend

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HomeFeedEpisodeSemanticsTest {
    private fun parse(extra: String = "") = HomeFeedParsers.drama(JSONObject("""{"drama_id":"d","title":"D","episodes":[{"episode_id":"e","episode_number":1,"amount":5,"vip":true,"can_play":false,"access_reason":"EPISODE_LOCKED"$extra}]}""")).episodes.single()
    @Test fun nullableFieldsPreserveUnknownAndActualRights() {
        assertNull(parse().isFree)
        assertNull(parse().isUnlocked)
        assertNull(parse().currency)
        assertNull(parse().durationSeconds)
        val e = parse(",\"is_free\":false,\"is_unlocked\":true,\"currency\":\"coins\",\"duration_seconds\":95")
        assertEquals(false, e.isFree)
        assertEquals(true, e.isUnlocked)
        assertEquals("coins", e.currency)
        assertEquals(95, e.durationSeconds)
    }
    @Test fun malformedNullableBooleansRejectInsteadOfFalse() {
        for (field in listOf("is_free", "is_unlocked")) {
            for (value in listOf("\"false\"", "0", "{}")) {
                assertTrue(runCatching { parse(",\"$field\":$value") }.isFailure)
            }
            assertNull(parse(",\"$field\":null").let { if (field == "is_free") it.isFree else it.isUnlocked })
        }
    }
}
