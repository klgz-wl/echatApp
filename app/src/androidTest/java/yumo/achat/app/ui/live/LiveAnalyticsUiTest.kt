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
    @Test fun actualLiveSheetWaitsForCatalogAndDedupesRecomposition() {
        val events=Events();val sheet=mutableStateOf<String?>(null);val ready=mutableStateOf(false);val redraw=mutableIntStateOf(0)
        compose.setContent {
            Text("${redraw.intValue}")
            TrackLiveSheetExposure(sheet.value,events,"owner",ready=ready.value)
        }
        compose.runOnIdle { assertTrue(events.product.isEmpty());sheet.value="first" }
        compose.waitForIdle()
        compose.runOnIdle {assertTrue(events.product.isEmpty());ready.value=true}
        compose.waitUntil(5000) {events.product.size==1}
        compose.runOnIdle {redraw.intValue++}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(1,events.product.size);sheet.value=null}
        compose.waitForIdle()
        compose.runOnIdle {sheet.value="second"}
        compose.waitUntil(5000) {events.product.size==2}
        compose.runOnIdle {
            assertTrue(events.all.isEmpty())
            events.product.forEach { (name,p) ->
                assertEquals("coin_purchase_view",name);assertEquals("live_room",p["source"])
                assertEquals("coin_purchase",p["page_name"]);assertTrue((p["load_duration"] as Long)>=0)
            }
        }
    }
    @Test fun renderedRoomOwnsCanonicalViewAndSharedPageTrackerDoesNotDuplicateIt() {
        val events=Events()
        val api=object:yumo.achat.core.live.LiveGateway {
            override suspend fun request(method:String,path:String,body:org.json.JSONObject?):org.json.JSONObject = when {
                path.endsWith("/visits")->org.json.JSONObject().put("visit_id","visit").put("room_id","real-room").put("client_instance_id",body!!.getString("client_instance_id")).put("server_time","2026-11-27T00:00:00Z").put("routine_assets",org.json.JSONArray())
                path.endsWith("/heartbeat")->org.json.JSONObject().put("client_instance_id",body!!.getString("client_instance_id")).put("visit_status","active").put("server_time","2026-11-27T00:00:00Z")
                path.contains("/snapshot?")->org.json.JSONObject().put("next_seq",1).put("events",org.json.JSONArray()).put("routine_revision",0).put("routine_assets",org.json.JSONArray())
                path.contains("/action-queue?")->org.json.JSONObject().put("generation","123e4567-e89b-12d3-a456-426614174000").put("revision",0).put("prepare",org.json.JSONArray())
                path.endsWith("/leave")->org.json.JSONObject().put("status","closed")
                else->error("Unexpected request")
            }
        }
        compose.setContent {
            val scope=rememberCoroutineScope()
            val analytics=remember {LiveAnalytics(events,{"owner"})}
            val controller=remember {LiveRoomController(api,scope,MemoryLiveOperationStore(),"anchor","Name",null,analytics=analytics)}
            LaunchedEffect(controller){controller.enter()}
            CompositionLocalProvider(LocalLiveAnalytics provides analytics) {
                TrackAnalyticsPage("live_room",events,"owner",mapOf("source" to "live_home_feed"),product=true)
                LiveRoomRoute(controller,onLeave={},onRecharge={},rechargeVisible=false)
            }
        }
        compose.waitUntil(5000){events.product.any{it.first=="live_room_view"}}
        compose.runOnIdle {
            assertTrue(events.all.isEmpty())
            assertEquals(1,events.product.count{it.first=="live_room_view"})
            val p=events.product.single{it.first=="live_room_view"}.second
            assertEquals("real-room",p["room_id"]);assertEquals("public",p["room_type"])
            assertEquals("anchor",p["anchor_id"]);assertFalse(p.containsKey("session_id"))
            assertTrue(events.product.all{yumo.achat.core.analytics.SpreadsheetEventCatalog.accepts(it.first)})
        }
    }
}
