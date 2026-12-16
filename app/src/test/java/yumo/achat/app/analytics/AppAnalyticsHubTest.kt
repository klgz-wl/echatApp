package yumo.achat.app.analytics

import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import yumo.achat.core.analytics.AnalyticsSink
import yumo.achat.core.analytics.EventApi
import yumo.achat.core.analytics.ReportEventRequest
import yumo.achat.core.config.ClientIdentity
import yumo.achat.core.network.ApiResponse
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import retrofit2.Response

class AppAnalyticsHubTest {
    @Test fun `restored legacy custom events are retired without replaying and canonical outbox survives`() {
        val store=MemoryBackendRequestStore()
        store.write(listOf(
            ReportEventRequest("device","z_page_view",1L,"owner","test.package","1","android",emptyMap()),
            ReportEventRequest("device","z_coin_pay_result",2L,"owner","test.package","1","android",emptyMap()),
        ))
        BackendHttpAnalyticsSink(object:EventApi {
            override suspend fun reportEvent(request:ReportEventRequest):Response<ApiResponse<Unit>> = error("No network before initialize")
        },ClientIdentity("test.package","1",30),{"device"},store=store)
        assertEquals(listOf("z_coin_pay_result"),store.read().map{it.eventType})
    }
    @Test fun `product events only reach explicit product platforms while all remains unchanged`() {
        val sinks = (yumo.achat.core.analytics.AnalyticsPlatform.entries.toList() + listOf(null)).map { candidate ->
            object : AnalyticsSink {
                override val platform: yumo.achat.core.analytics.AnalyticsPlatform? = candidate
                val names = mutableListOf<String>()
                override fun initialize() = Unit
                override fun identify(userId: String?) = Unit
                override fun event(name: String, parameters: Map<String, Any>) { names += name }
            }
        }
        val hub = AppAnalyticsHub(BusinessEventQueue(8), sinks, scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        hub.trackProduct("feed_home_view", userId = "owner")
        hub.track("coin_pay_start", userId = "owner")
        sinks.forEach { sink ->
            val expected = if (sink.platform in setOf(yumo.achat.core.analytics.AnalyticsPlatform.THINKING_DATA, yumo.achat.core.analytics.AnalyticsPlatform.BACKEND)) listOf("feed_home_view", "coin_pay_start") else listOf("coin_pay_start")
            assertEquals(expected, sink.names)
        }
    }

    @Test fun `failed frozen identity read skips event without inventing identity or consuming dedupe key`() {
        var storageFailed = true
        val sink = CountingSink()
        val hub = AppAnalyticsHub(
            queue = BusinessEventQueue(8),
            sinks = listOf(sink),
            commonParameters = {
                if (storageFailed) error("installation storage migration failed")
                mapOf("device_id" to "restored-install")
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )

        hub.track("feed_home_view", userId = "user", onceKey = "same-event")
        assertTrue(sink.names.isEmpty())
        assertEquals(0, sink.initializeCount.get())

        storageFailed = false
        hub.track("feed_home_view", userId = "user", onceKey = "same-event")
        assertEquals(listOf("feed_home_view"), sink.names)
        assertEquals("restored-install", sink.parameters.single()["device_id"])
    }

    @Test fun `foreground launch and scheduled exit survive unavailable installation identity`() {
        var storageFailed = true
        var pendingExit: (() -> Unit)? = null
        val sink = CountingSink()
        val hub = AppAnalyticsHub(
            queue = BusinessEventQueue(8),
            sinks = listOf(sink),
            commonParameters = {
                if (storageFailed) throw java.io.IOException("installation storage unavailable")
                mapOf("device_id" to "restored-install")
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        hub.foregroundAnalytics = ForegroundAnalytics(
            events = hub,
            backgroundTimeoutMs = 30_000,
            nowElapsed = { 100L },
            firstLaunch = { true },
            newSession = hub::newSession,
            schedule = { _, action -> pendingExit = action; {} },
        )

        hub.foreground(true)
        hub.foreground(false)
        requireNotNull(pendingExit).invoke()
        assertTrue(sink.names.isEmpty())

        storageFailed = false
        hub.foreground(true)
        assertEquals(listOf("app_launch","app_active"), sink.names)
        assertEquals("restored-install", sink.parameters.first()["device_id"])
        assertEquals("warm", sink.parameters.first()["launch_type"])
    }

    @Test fun `legacy ingress is rejected and canonical fulfillment ignores legacy switch`() {
        val sink=CountingSink()
        val hub=AppAnalyticsHub(BusinessEventQueue(8),listOf(sink),purchaseSuccessEnabled={false},scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        listOf("purchase_success","page_view","feature_click","initiate_pay").forEach { hub.track(it,userId="owner") }
        assertTrue(sink.names.isEmpty())
        hub.track("coin_pay_result",mapOf("pay_id" to "order-1","pay_result" to "success","price" to 2.99,"currency" to "EUR","source" to "profile_coin"),"owner","order-1:success")
        assertEquals(listOf("coin_pay_result","app_pay","app_coin_recharge"),sink.names)
        assertEquals("EUR",sink.parameters[1]["currency"])
        assertEquals(2.99,sink.parameters[1]["pay_amount"])
    }

    @Test fun `GAID lookup failure still sends original backend event`() {
        val captured = java.util.concurrent.atomic.AtomicReference<ReportEventRequest>()
        val sent = CountDownLatch(1)
        val sink = BackendHttpAnalyticsSink(
            api = object : EventApi {
                override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> {
                    captured.set(request); sent.countDown(); return Response.success(ApiResponse(0))
                }
            },
            identity = ClientIdentity("test.package", "1", 30), deviceId = { "device" },
            advertisingIds = yumo.achat.core.attribution.AdvertisingIdProvider { error("unavailable") },
        )
        sink.initialize()
        sink.identify("original")
        sink.event("feed_home_view", mapOf("event_time" to 123L))
        assertTrue(sent.await(2, TimeUnit.SECONDS))
        assertEquals("original", captured.get().userId)
        assertEquals(123L, captured.get().eventTime)
        assertNull(captured.get().gaid)
    }
    @Test fun `backend outbox adds GAID asynchronously while keeping original event time and user`() {
        val captured = java.util.concurrent.atomic.AtomicReference<ReportEventRequest>()
        val sent = CountDownLatch(1)
        val store = MemoryBackendRequestStore()
        val sink = BackendHttpAnalyticsSink(
            api = object : EventApi {
                override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> {
                    captured.set(request); sent.countDown()
                    return Response.success(ApiResponse(0))
                }
            },
            identity = ClientIdentity("test.package", "1", 30),
            deviceId = { "install-device" },
            store = store,
            advertisingIds = yumo.achat.core.attribution.AdvertisingIdProvider { "12345678-1234-4234-8234-123456789abc" },
        )
        sink.identify("original-user")
        sink.event("feed_home_view", mapOf("event_time" to 123L))
        assertEquals("original-user", store.read().single().userId)
        assertEquals(123L, store.read().single().eventTime)
        assertNull(store.read().single().gaid)
        sink.identify("later-user")
        sink.initialize()
        assertTrue(sent.await(2, TimeUnit.SECONDS))
        assertEquals("original-user", captured.get().userId)
        assertEquals(123L, captured.get().eventTime)
        assertEquals("12345678-1234-4234-8234-123456789abc", captured.get().gaid)
    }
    @Test fun `pending then success append correlated order facts and duplicate callbacks are suppressed`() {
        val sinks=List(4){CountingSink()}
        val hub=AppAnalyticsHub(BusinessEventQueue(32),sinks,commonParameters={mapOf("af_revenue" to 99.0)},scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        val values=mapOf<String,Any>("pay_id" to "order-1","price" to 2.99,"currency" to "GBP","source" to "profile_coin","coin_amount" to 300)
        listOf("pending","success","success").forEach { result -> hub.track("coin_pay_result",values+mapOf("pay_result" to result,"af_revenue" to 50.0),"owner","order-1:$result") }
        sinks.forEach { sink ->
            assertEquals(listOf("coin_pay_result","app_pay","app_coin_recharge","coin_pay_result","app_pay","app_coin_recharge"),sink.names)
            val totals=sink.names.zip(sink.parameters).filter {it.first=="app_pay"}.map{it.second}
            assertEquals(listOf("pending","success"),totals.map{it["pay_result"]})
            assertEquals(setOf("order-1"),totals.map{it["pay_id"]}.toSet())
            assertTrue(sink.parameters.all { "af_revenue" !in it })
            assertEquals(listOf("GBP","GBP"),totals.map{it["currency"]})
        }
    }

    @Test
    fun `backend sink returns without waiting for network`() {
        val sink = BackendHttpAnalyticsSink(
            api = object : EventApi {
                override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> = awaitCancellation()
            },
            identity = ClientIdentity("test.package", "1", 30),
            deviceId = { "device" },
        )
        val call = Thread { sink.event("feed_home_view", mapOf("page_name" to "video")) }.apply {
            isDaemon = true
            start()
        }

        call.join(250)

        assertTrue("backend event must enqueue without blocking the caller", !call.isAlive)
    }

    @Test
    fun `backend request survives failed worker and is replayed by recreated sink`() {
        val store = MemoryBackendRequestStore()
        val rejectedApi = object : EventApi {
            override suspend fun reportEvent(request: ReportEventRequest) = Response.success(ApiResponse<Unit>(1))
        }
        BackendHttpAnalyticsSink(
            api = rejectedApi,
            identity = ClientIdentity("test.package", "1", 30),
            deviceId = { "device" },
            store = store,
            retryDelay = {},
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        ).apply {
            initialize()
            identify("user-1")
            event("video_home_view", mapOf("event_time" to 1L))
        }
        assertEquals(1, store.read().size)

        val accepted = AtomicInteger()
        val acceptedApi = object : EventApi {
            override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> {
                accepted.incrementAndGet()
                return Response.success(ApiResponse<Unit>(0))
            }
        }
        BackendHttpAnalyticsSink(
            api = acceptedApi,
            identity = ClientIdentity("test.package", "1", 30),
            deviceId = { "device" },
            store = store,
            retryDelay = {},
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        ).initialize()

        assertEquals(1, accepted.get())
        assertEquals(0, store.read().size)
    }

    @Test
    fun `poison backend request does not block a later valid request`() {
        val store = MemoryBackendRequestStore()
        val acceptedNames = mutableListOf<String>()
        val api = object : EventApi {
            override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> {
                if (request.eventType.endsWith("poison")) return Response.success(ApiResponse<Unit>(1))
                acceptedNames += request.eventType
                return Response.success(ApiResponse<Unit>(0))
            }
        }
        val sink = BackendHttpAnalyticsSink(
            api = api,
            identity = ClientIdentity("test.package", "1", 30),
            deviceId = { "device" },
            store = store,
            retryDelay = {},
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        sink.initialize()

        sink.event("poison", emptyMap())
        sink.event("valid", emptyMap())

        assertEquals(listOf("z_valid"), acceptedNames)
        assertEquals(listOf("z_poison"), store.read().map { it.eventType })
    }

    @Test
    fun `concurrent initialize initializes sink once`() {
        val sink = CountingSink()
        val hub = AppAnalyticsHub(BusinessEventQueue(8), listOf(sink))
        val barrier = CyclicBarrier(16)
        val threads = List(16) {
            Thread {
                barrier.await()
                hub.initialize()
            }.apply { start() }
        }

        threads.forEach(Thread::join)

        assertEquals(1, sink.initializeCount.get())
    }

    @Test
    fun `event tracked before explicit initialize reaches sink`() {
        val sink = CountingSink(expectedEvents = 1)
        val hub = AppAnalyticsHub(
            BusinessEventQueue(8),
            listOf(sink),
            commonParameters = { mapOf("device_id" to "device-1", "app_version" to "1", "platform" to "android") },
        )

        hub.track("feed_home_view", mapOf("page_name" to "video"), "user-1")

        assertTrue(sink.eventLatch.await(1, TimeUnit.SECONDS))
        assertEquals(listOf("feed_home_view"), sink.names)
        assertEquals("device-1", sink.parameters.single()["device_id"])
        assertEquals("user-1", sink.parameters.single()["user_id"])
    }

    @Test
    fun `terminal dedupe is not persisted when any sink rejects the event`() {
        val store = RecordingDedupeStore()
        val rejected = CountDownLatch(1)
        val hub = AppAnalyticsHub(
            BusinessEventQueue(8, dedupeStore = store),
            listOf(object : AnalyticsSink {
                override fun initialize() = Unit
                override fun identify(userId: String?) = Unit
                override fun event(name: String, parameters: Map<String, Any>) {
                    rejected.countDown()
                    error("sink rejected")
                }
            }),
        )

        hub.track("video_home_view", userId = "user-1", onceKey = "task-1")
        assertTrue(rejected.await(1, TimeUnit.SECONDS))

        val retryQueue = BusinessEventQueue(8, dedupeStore = store)
        retryQueue.track("video_home_view", userId = "user-1", onceKey = "task-1")
        assertEquals("video_home_view", kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(1_000) { retryQueue.events.first().name }
        })
    }

    @Test
    fun `attribution state flow reaches firebase campaign sink`() {
        val event = CountDownLatch(1)
        val client = object : FirebaseClient {
            override fun initialize() = Unit
            override fun identify(userId: String?) = Unit
            override fun setUserProperty(name: String, value: String?) = Unit
            override fun event(name: String, parameters: Map<String, Any>) {
                if (name == "campaign_details") event.countDown()
            }
        }
        val sink = FirebaseAnalyticsSink(client)
        val snapshots = MutableStateFlow<JsonObject?>(null)
        val hub = AppAnalyticsHub(
            BusinessEventQueue(8),
            listOf(sink),
            attributionSnapshots = snapshots,
            campaignAttributionSink = sink,
        )
        hub.initialize()

        snapshots.value = buildJsonObject { put("af_status", "Organic") }

        assertTrue(event.await(1, TimeUnit.SECONDS))
    }

    @Test fun `ordinary analytics initialization defers login attribution source`() {
        val attribution = CountingSink()
        val backend = CountingSink()
        val hub = AppAnalyticsHub(
            queue = BusinessEventQueue(8),
            sinks = listOf(attribution, backend),
            deferInitializationFor = { it === attribution },
        )

        hub.initialize()

        assertEquals(0, attribution.initializeCount.get())
        assertEquals(1, backend.initializeCount.get())
    }

    @Test fun `queued event retains device identity from creation time`() {
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val release = CountDownLatch(1)
        var deviceId = "old-device"
        val sink = CountingSink(expectedEvents = 1)
        try {
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            scope.launch { release.await() }
            val hub = AppAnalyticsHub(
                queue = BusinessEventQueue(8),
                sinks = listOf(sink),
                commonParameters = { mapOf("device_id" to deviceId) },
                scope = scope,
            )

            hub.track("feed_home_view", emptyMap(), "old-user")
            deviceId = "new-device"
            release.countDown()

            assertTrue(sink.eventLatch.await(2, TimeUnit.SECONDS))
            assertEquals("old-device", sink.parameters.single()["device_id"])
        } finally {
            release.countDown()
            dispatcher.close()
        }
    }

    @Test fun `guest activation envelope uses device fallback while ordinary facts preserve guest identity`() {
        val sink=CountingSink()
        val hub=AppAnalyticsHub(BusinessEventQueue(8),listOf(sink),commonParameters={mapOf("login_type" to "anonymous","device_id" to "device")},scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        hub.identify("guest")
        hub.trackProduct("app_active",userId="guest")
        hub.trackProduct("feed_home_view",userId="guest")
        assertEquals("",sink.parameters[0]["user_id"])
        assertEquals("device",sink.parameters[0]["device_id"])
        assertEquals("guest",sink.parameters[1]["user_id"])
    }
    @Test fun `delayed original owner event does not acquire replacement identity attributes`() {
        val sink=CountingSink()
        val hub=AppAnalyticsHub(BusinessEventQueue(8),listOf(sink),commonParameters={mapOf("login_type" to "account_pwd","side_type" to "B_side","is_ad_traffic" to 1,"device_id" to "installation")},scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        hub.identify("replacement")
        hub.trackProduct("video_home_view",userId="original")
        val fact=sink.parameters.single()
        assertEquals("original",fact["user_id"])
        assertEquals("installation",fact["device_id"])
        assertTrue("login_type" !in fact && "side_type" !in fact && "is_ad_traffic" !in fact)
    }

    private class CountingSink(expectedEvents: Int = 0) : AnalyticsSink {
        override val platform = yumo.achat.core.analytics.AnalyticsPlatform.BACKEND
        val initializeCount = AtomicInteger()
        val eventLatch = CountDownLatch(expectedEvents)
        val names = java.util.Collections.synchronizedList(mutableListOf<String>())
        val parameters = java.util.Collections.synchronizedList(mutableListOf<Map<String, Any>>())
        override fun initialize() {
            initializeCount.incrementAndGet()
            Thread.sleep(10)
        }
        override fun identify(userId: String?) = Unit
        override fun event(name: String, parameters: Map<String, Any>) {
            names += name
            this.parameters += parameters
            eventLatch.countDown()
        }
    }

    private class RecordingDedupeStore : EventDedupeStore {
        private var values = emptyList<String>()
        override fun read(): List<String> = values
        override fun write(values: List<String>) { this.values = values }
    }
    @Test fun `activation with no product route is not durably confirmed`() {
        var disk=emptyList<String>()
        val store=object:EventDedupeStore {
            override fun read()=disk
            override fun write(values:List<String>){disk=values}
        }
        val hub=AppAnalyticsHub(BusinessEventQueue(8,dedupeStore=store),emptyList(),scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        hub.trackProduct("activation",mapOf("activation_id" to "install","event_id" to "stable","event_time" to 1234L),"owner","activation:install")
        assertTrue(disk.isEmpty())
    }
    @Test fun `live common facts preserve explicit action wallet and never cross account owner`() {
        val captured=mutableListOf<Map<String,Any>>()
        val sink=object:AnalyticsSink {
            override val platform=yumo.achat.core.analytics.AnalyticsPlatform.THINKING_DATA
            override fun initialize()=Unit
            override fun identify(userId:String?)=Unit
            override fun event(name:String,parameters:Map<String,Any>){captured+=parameters}
        }
        val hub=AppAnalyticsHub(BusinessEventQueue(8),listOf(sink),commonParameters={mapOf("is_vip" to false,"user_coin" to 100L,"region" to "US")},scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined))
        hub.identify("owner")
        hub.trackProduct("live_home_view",userId="owner")
        hub.trackProduct("live_public_gift_click",mapOf("user_coin" to 0L),"owner")
        hub.trackProduct("live_home_view",userId="other")
        assertEquals(0L,captured[0]["is_vip"]);assertEquals(100L,captured[0]["user_coin"])
        assertEquals(0L,captured[1]["user_coin"])
        assertFalse(captured[2].containsKey("is_vip"));assertFalse(captured[2].containsKey("user_coin"))
        assertEquals("US",captured[2]["region"])
    }
}
