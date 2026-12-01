package yumo.achat.app.ui.live

import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.ui.imagevideo.TrackLiveSheetExposure
import yumo.achat.app.ui.imagevideo.TrackAnalyticsPage
import yumo.achat.core.analytics.EventTracker
import java.util.concurrent.CopyOnWriteArrayList

class LiveAnalyticsUiTest {
    @get:Rule val compose=createComposeRule()
    private class Events:EventTracker {
        val all=CopyOnWriteArrayList<Pair<String,Map<String,Any>>>()
        val product=CopyOnWriteArrayList<Pair<String,Map<String,Any>>>()
        override fun track(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) { all.add(name to parameters) }
        override fun trackProduct(name:String,parameters:Map<String,Any>,userId:String?,onceKey:String?) { product.add(name to parameters) }
    }
    @Test fun actualLiveSheetOpensUseCashScopeWithoutRecompositionDuplicates() {
        val events=Events();val sheet=mutableStateOf<String?>(null);val redraw=mutableIntStateOf(0)
        compose.setContent {
            Text("${redraw.intValue}")
            TrackLiveSheetExposure(sheet.value,events,"owner")
        }
        compose.runOnIdle { assertTrue(events.all.isEmpty());sheet.value="first" }
        compose.waitUntil(5000) {events.all.size==1}
        compose.runOnIdle {redraw.intValue++}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(1,events.all.size);sheet.value=null}
        compose.waitForIdle()
        compose.runOnIdle {sheet.value="second"}
        compose.waitUntil(5000) {events.all.size==2}
        compose.runOnIdle {
            assertTrue(events.product.isEmpty())
            events.all.forEach { (name,p) ->
                assertEquals("view_store",name);assertEquals("live_gift",p["entry_source"]);assertEquals("live_sheet",p["store_surface"])
            }
        }
    }
    @Test fun roomPageUsesProductScopeAndSeparatePrivateSessionIdentity() {
        val events=Events()
        compose.setContent {
            TrackAnalyticsPage("live_room",events,"owner", mapOf("source" to "home","page_variant" to "live_room","persona_id" to "p","visit_id" to "v","room_mode" to "private","live_session_id" to "private-session"),product=true)
        }
        compose.waitUntil(5000){events.product.size==1}
        compose.runOnIdle {
            assertTrue(events.all.isEmpty())
            val p=events.product.single().second
            assertEquals("live_room",p["page_name"]);assertEquals("home",p["source"])
            assertEquals("private-session",p["live_session_id"]);assertFalse(p.containsKey("session_id"))
        }
    }
}
