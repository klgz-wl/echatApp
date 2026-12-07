package yumo.achat.core.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveParsersTest {
    @Test fun catalogPreviewIsOptionalAndRejectsUnsafeUrlsWithoutFailingList() {
        for(url in listOf(null,"https://media.example/preview.mp4","http://media.example/x","https://user:pass@media.example/x","broken")) {
            val item=JSONObject().put("id","p").put("name","Person")
            if(url!=null)item.put("preview_video_url",url)
            val data=JSONObject().put("items",org.json.JSONArray().put(item)).put("page",1).put("page_size",20).put("total",1)
            assertEquals(if(url=="https://media.example/preview.mp4")url else null,LiveParsers.personas(data,1,20).items.single().previewVideoUrl)
        }
    }
    @Test fun rejectsStringBooleanAndUnknownBusinessCode() {
        assertNull(LiveParsers.strictBoolean(JSONObject("{\"is_new\":\"true\"}"), "is_new"))
        assertEquals(true, LiveParsers.strictBoolean(JSONObject("{\"is_new\":true}"), "is_new"))
        assertThrows(LiveServiceException::class.java) { LiveParsers.envelope("{\"code\":\"NO\",\"data\":{}}") }
    }
    @Test fun validatesCatalogPageIdentityAndDuplicates() {
        val data=JSONObject("""{"items":[{"id":"p","name":"Person"}],"page":1,"page_size":20,"total":1}""")
        assertEquals("p",LiveParsers.personas(data,1,20).items.single().id)
        assertThrows(IllegalArgumentException::class.java) { LiveParsers.personas(data,2,20) }
        data.getJSONArray("items").put(data.getJSONArray("items").getJSONObject(0))
        assertThrows(IllegalArgumentException::class.java) { LiveParsers.personas(data,1,20) }
    }
    @Test fun completedIntentRequiresSessionAndGiftRequiresCorrectScope() {
        assertThrows(IllegalArgumentException::class.java) { LiveParsers.intent(JSONObject("""{"intent_id":"i","status":"completed","expires_at":"2026-11-27T08:00:00Z"}""")) }
        assertThrows(IllegalArgumentException::class.java) { LiveParsers.gifts(JSONObject("""{"gifts":[{"id":"g","name":"Gift","price":3,"scope":"public"}]}"""),"private") }
    }
    @Test fun quoteDoesNotAllowHiddenGiftOrMissingPrice() {
        val q=JSONObject("""{"quote_id":"q","revision":1,"minute_price":2,"initial_minutes":3,"time_cost":6,"gift_cost":0,"total":6,"expires_at":"2026-11-27T08:00:00Z"}""")
        assertEquals(6L,LiveParsers.quote(q).total)
        q.put("gift_cost",3)
        assertThrows(IllegalArgumentException::class.java) { LiveParsers.quote(q) }
    }
}
