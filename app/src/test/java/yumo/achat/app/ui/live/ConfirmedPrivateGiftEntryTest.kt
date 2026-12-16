package yumo.achat.app.ui.live

import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.live.LiveGateway

class ConfirmedPrivateGiftEntryTest {
    private class Api : LiveGateway {
        val requests = mutableListOf<Pair<String, String>>()
        override suspend fun request(method: String, path: String, body: JSONObject?): JSONObject {
            requests += method to path
            val asset = JSONObject().put("asset_version_id", "asset").put("duration_ms", 8000).put("media_url", "https://media.example/routine")
            return when {
                path.endsWith("/visits") -> JSONObject().put("visit_id", "visit").put("room_id", "room").put("client_instance_id", body!!.getString("client_instance_id")).put("server_time", "2026-11-27T00:00:00Z").put("routine_assets", JSONArray().put(asset))
                path.endsWith("/heartbeat") -> JSONObject().put("client_instance_id", body!!.getString("client_instance_id")).put("visit_status", "active").put("server_time", "2026-11-27T00:00:00Z")
                path.contains("/snapshot?") -> JSONObject().put("next_seq", 1).put("events", JSONArray()).put("routine_revision", 0).put("routine_assets", JSONArray().put(asset))
                path.contains("/action-queue?") -> JSONObject().put("generation", "123e4567-e89b-12d3-a456-426614174000").put("revision", 0).put("prepare", JSONArray())
                path.contains("/gifts?scope=") -> {
                    val scope = path.substringAfter("scope=")
                    JSONObject().put("gifts", JSONArray().put(JSONObject().put("id", scope).put("name", scope).put("price", 5).put("scope", scope)))
                }
                path.endsWith("/quotes") -> JSONObject().put("quote_id", "quote").put("revision", 1).put("minute_price", 5).put("initial_minutes", 3).put("time_cost", 15).put("gift_cost", 0).put("total", 15).put("expires_at", "2030-01-01T00:00:00Z")
                else -> error("Unexpected request: $method $path")
            }
        }
    }

    @Test fun privateGiftInPublicRoomOnlyQuotesEntryAndDoesNotCheckGiftBalanceOrSend() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val api = Api()
            val events = mutableListOf<String>()
            val tracker = object : EventTracker {
                override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) { events += name }
            }
            val room = LiveRoomController(api, scope, MemoryLiveOperationStore(), "persona", "Name", null, elapsedMillis = { 100L }, analytics = LiveAnalytics(tracker, { "user" }))
            room.enter()
            assertEquals(LiveRoomPhase.PUBLIC, room.state.phase)
            room.openGifts(false)
            assertEquals(listOf("public", "private"), room.state.gifts.map { it.scope })
            room.giftSelected("private", 100)
            // Controller defense also enforces entry-only behavior for callers outside the UI.
            room.sendGift("private")
            assertEquals(LiveRoomPhase.QUOTE, room.state.phase)
            assertEquals(15L, room.state.quote?.total)
            assertEquals(1, api.requests.count { it.first == "POST" && it.second.endsWith("/quotes") })
            assertTrue(api.requests.none { it.first == "POST" && (it.second.endsWith("/gifts") || it.second.endsWith("/intents")) })
            assertEquals(1, events.count { it == "live_private_gift_click_normal_room" })
            assertTrue(events.none { it == "live_balance_check" || it.startsWith("live_gift_send") })
            assertFalse(room.state.privateActive)
        } finally { scope.cancel() }
    }
}
