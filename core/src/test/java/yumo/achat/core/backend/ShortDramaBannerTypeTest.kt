package yumo.achat.core.backend

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ShortDramaBannerTypeTest {
    private fun ad(extra: String = "") = HomeFeedParsers.ads(JSONObject("""{"items":[{"ad_id":"a","drama_id":"d","title":"new_drama","copy":"activity","button_text":"VIP free","button_action":"vip_free_drama"$extra}]}""")).single()

    @Test fun explicitConfiguredTypesSurviveParsing() {
        for (type in listOf("new_drama", "vip_free_drama", "all_free_drama", "activity")) {
            assertEquals(type, ad(",\"banner_type\":\"$type\"").bannerType)
        }
    }

    @Test fun absentNullMalformedAndUnknownNeverInferTypeFromContent() {
        assertNull(ad().bannerType)
        for (value in listOf("null", "42", "true", "{}", "[]", "\"unknown\"", "\"\"", "\"ACTIVITY\"")) {
            assertNull(ad(",\"banner_type\":$value").bannerType)
        }
    }
}
