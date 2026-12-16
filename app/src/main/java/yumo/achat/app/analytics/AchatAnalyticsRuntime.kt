package yumo.achat.app.analytics

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import yumo.achat.app.BuildConfig
import yumo.achat.app.attribution.AchatAttributionRuntime
import yumo.achat.app.ui.imagevideo.achatBackendConfiguration
import yumo.achat.app.config.AppConfigRuntime
import yumo.achat.core.analytics.AnalyticsPolicy
import yumo.achat.core.analytics.AnalyticsSink
import yumo.achat.core.analytics.EventApi
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.AnalyticsScope
import yumo.achat.core.analytics.AnalyticsPlatform
import yumo.achat.core.analytics.ReportEventRequest
import yumo.achat.core.analytics.analyticsParameters
import yumo.achat.core.analytics.businessRevenueParameters
import yumo.achat.core.attribution.AdvertisingIdProvider
import yumo.achat.core.attribution.readOrNull
import yumo.achat.core.backend.AchatSessionStore
import yumo.achat.core.config.ClientIdentity
import yumo.achat.core.integration.thinkingdata.ThinkingDataAnalytics
import yumo.achat.core.integration.thinkingdata.ThinkingDataConfig
import yumo.achat.core.integration.thinkingdata.ThinkingDataAttributionResult
import yumo.achat.core.integration.appsflyer.AppsFlyerAnalytics
import yumo.achat.core.network.ApiResponse
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import retrofit2.Response
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

internal object AchatAnalyticsRuntime {
    @Volatile private var instance: AppAnalyticsHub? = null

    fun get(context: Context): AppAnalyticsHub =
        instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

    private fun create(context: Context): AppAnalyticsHub {
        val consentGranted = AnalyticsConsent.granted(context)
        val backendConfig = achatBackendConfiguration()
        val identity = ClientIdentity(
            packageName = backendConfig.packageName,
            versionName = backendConfig.clientVersion,
            timeoutSeconds = 15,
        )
        val storage = AchatSessionStore(context)
        val productIdentity = SpreadsheetIdentity.get(context)
        val policy = AnalyticsPolicy(
            firebase = consentGranted && BuildConfig.ENABLE_FIREBASE_ANALYTICS,
            appsFlyer = consentGranted && BuildConfig.ENABLE_APPSFLYER,
            thinkingData = consentGranted && BuildConfig.ENABLE_THINKINGDATA,
            backend = consentGranted && BuildConfig.ENABLE_BACKEND_ANALYTICS,
        )
        val attributionRuntime = if (policy.appsFlyer) AchatAttributionRuntime.get(context) else null
        var thinkingDataAttributionSink: ThinkingDataAnalytics? = null
        var firebaseCampaignSink: FirebaseAnalyticsSink? = null
        val eventHeaders = {
            mapOf(
                "X-Package-Name" to identity.packageName,
                "X-App-Version" to identity.versionName,
                "X-Version" to identity.versionName,
                "X-Platform" to "android",
                "X-App-Platform" to "android",
            )
        }
        val eventApi = HttpEventApi(backendConfig.apiBaseUrl, eventHeaders)
        val backendAttributionSink = if (policy.backend) CallbackBackendEventQueue(
            api = eventApi,
            identity = identity,
            capacity = BuildConfig.ANALYTICS_QUEUE_CAPACITY,
            advertisingIds = AdvertisingIdRuntime.get(context),
        ) else null
        val sinks = buildList {
            if (consentGranted && (policy.firebase || BuildConfig.ENABLE_FIREBASE_CRASHLYTICS || BuildConfig.ENABLE_FIREBASE_MESSAGING)) {
                add(
                    FirebaseAnalyticsSink(
                        client = FirebaseSdkClient(
                            context = context,
                            analyticsEnabled = policy.firebase,
                            crashlyticsEnabled = BuildConfig.ENABLE_FIREBASE_CRASHLYTICS,
                            messagingEnabled = BuildConfig.ENABLE_FIREBASE_MESSAGING,
                        ),
                        analyticsEnabled = policy.firebase,
                    ).also { firebaseCampaignSink = it },
                )
            }
            if (policy.thinkingData) add(
                ThinkingDataAnalytics(
                    context = context,
                    config = ThinkingDataConfig(
                        appId = BuildConfig.TD_APP_ID,
                        serverUrl = BuildConfig.TD_SERVER_URL,
                        debugMode = BuildConfig.TD_DEBUG_MODE,
                    ),
                    policy = policy,
                ).also { thinkingDataAttributionSink = it },
            )
            // 数数必须先初始化并开启 AppsFlyer 身份分享，再允许 AF init/start。
            attributionRuntime?.let { add(it.analyticsSink()) }
            if (policy.backend) add(
                BackendHttpAnalyticsSink(
                    api = HttpEventApi(backendConfig.apiBaseUrl) {
                        eventHeaders() + ("X-AF-UID" to AchatAttributionRuntime.get(context).currentId())
                    },
                    identity = identity,
                    deviceId = storage::deviceId,
                    capacity = BuildConfig.ANALYTICS_QUEUE_CAPACITY,
                    store = SharedPreferencesBackendRequestStore(
                        context.getSharedPreferences("${BuildConfig.ANALYTICS_STORAGE_NAME}_backend", Context.MODE_PRIVATE),
                    ),
                    advertisingIds = AdvertisingIdRuntime.get(context),
                ),
            )
        }
        val eventPreferences = context.getSharedPreferences(BuildConfig.ANALYTICS_STORAGE_NAME, Context.MODE_PRIVATE)
        val hub = AppAnalyticsHub(
            queue = BusinessEventQueue(
                capacity = BuildConfig.ANALYTICS_QUEUE_CAPACITY,
                dedupeLimit = BuildConfig.ANALYTICS_DEDUPE_LIMIT,
                dedupeStore = object : EventDedupeStore {
                    override fun read(): List<String> = eventPreferences.getString("dedupe", "")
                        .orEmpty().lineSequence().filter(String::isNotBlank).toList()
                    override fun write(values: List<String>) {
                        eventPreferences.edit().putString("dedupe", values.joinToString("\n")).apply()
                    }
                    override fun writeDurably(values: List<String>): Boolean = eventPreferences.edit()
                        .putString("dedupe", values.joinToString("\n")).commit()
                },
            ),
            sinks = sinks,
            commonParameters = {
                productIdentity.updateSession(storage.readSession())
                productIdentity.parameters() + mapOf(
                    "device_id" to storage.deviceId(),
                    "app_version" to identity.versionName,
                    "platform" to "android",
                    "environment" to BuildConfig.FLAVOR,
                    "device" to android.os.Build.MODEL.orEmpty(),
                    "os" to "android",
                    "channel" to BuildConfig.FLAVOR,
                    "network" to runCatching {
                        val manager=context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                        val capabilities=manager.getNetworkCapabilities(manager.activeNetwork)
                        if(capabilities?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)==true) "wifi" else "unknown"
                    }.getOrDefault("unknown"),
                )
            },
            attributionSnapshots = attributionRuntime?.snapshots(),
            campaignAttributionSink = firebaseCampaignSink,
            thinkingDataAttributionSink = thinkingDataAttributionSink,
            backendAttributionSink = backendAttributionSink,
            purchaseSuccessEnabled = AppConfigRuntime.get(context)::enabled,
            invalidateUserFact = { owner, membership ->
                if (membership) productIdentity.invalidateVip(owner) else productIdentity.invalidateWallet(owner)
            },
            deferInitializationFor = { it is AppsFlyerAnalytics },
        )
        val preferences = eventPreferences
        hub.foregroundAnalytics = ForegroundAnalytics(
            events = hub,
            backgroundTimeoutMs = BuildConfig.ANALYTICS_BACKGROUND_TIMEOUT_MS.toLong(),
            nowElapsed = android.os.SystemClock::elapsedRealtime,
            firstLaunch = {
                val first = !preferences.getBoolean("launched", false)
                if (first) preferences.edit().putBoolean("launched", true).apply()
                first
            },
            newSession = { hub.newSession() },
            schedule = { delayMillis, action ->
                val job: Job = hub.launchDelayed(delayMillis, action)
                val cancel: () -> Unit = { job.cancel() }
                cancel
            },
        )
        return hub
    }
}

internal class AppAnalyticsHub(
    private val queue: BusinessEventQueue,
    private val sinks: List<AnalyticsSink>,
    private val commonParameters: () -> Map<String, Any> = { emptyMap() },
    private val attributionSnapshots: StateFlow<JsonObject?>? = null,
    private val campaignAttributionSink: FirebaseAnalyticsSink? = null,
    private val thinkingDataAttributionSink: ThinkingDataAnalytics? = null,
    private val backendAttributionSink: CallbackBackendEventQueue? = null,
    private val purchaseSuccessEnabled: () -> Boolean = { false },
    private val deferInitializationFor: (AnalyticsSink) -> Boolean = { false },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val invalidateUserFact: (String, Boolean) -> Unit = { _, _ -> },
) : EventTracker {
    internal lateinit var foregroundAnalytics: ForegroundAnalytics
    private val initialized = AtomicBoolean(false)
    @Volatile private var activeUserId: String? = null
    private val sinkLocks = sinks.associateWith { Any() }

    fun initialize() {
        if (!initialized.compareAndSet(false, true)) return
        backendAttributionSink?.initialize()
        sinks.forEach { sink ->
            if (sink is AppsFlyerAnalytics && (thinkingDataAttributionSink != null || backendAttributionSink != null)) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    sink.conversionCallbacks.collect { callback ->
                        val owner = callback.owner ?: return@collect
                        val callbackUserId = owner.userId
                        thinkingDataAttributionSink?.let { thinkingData ->
                            synchronized(sinkLocks.getValue(thinkingData)) {
                                runCatching {
                                    try {
                                        thinkingData.attributionResult(
                                            ThinkingDataAttributionResult(
                                                callbackId = callback.callbackId,
                                                requestAttempt = callback.requestAttempt,
                                                appVersion = BuildConfig.VERSION_NAME,
                                                attributionStatus = callback.attributionStatus,
                                                failureReason = callback.failureReason,
                                            ),
                                            callbackUserId,
                                            eventTime = owner.eventTime,
                                        )
                                    } finally {
                                        thinkingData.identify(activeUserId)
                                    }
                                }
                            }
                        }
                        backendAttributionSink?.let { backend ->
                            runCatching {
                                val parameters = mutableMapOf<String, Any>(
                                    "callback_id" to callback.callbackId,
                                    "request_attempt" to callback.requestAttempt,
                                    "app_version" to BuildConfig.VERSION_NAME,
                                    "platform" to "android",
                                )
                                callback.attributionStatus?.let { parameters["attribution_status"] = it }
                                callback.failureReason?.let { parameters["failure_reason"] = it }
                                backend.enqueue(
                                    if (callback.attributionStatus != null) "attribution_success" else "attribution_failure",
                                    parameters,
                                    owner,
                                )
                            }
                        }
                    }
                }
            }
            if (!deferInitializationFor(sink)) runCatching { sink.initialize() }
        }
        scope.launch {
            queue.events.collect { event ->
                val values = analyticsParameters(
                    event.parameters + mapOf(
                        "event_time" to event.eventTime,
                        "user_id" to if(event.name == "app_active" && event.parameters["login_type"] == "anonymous") "" else event.userId.orEmpty(),
                    ),
                ).let { businessRevenueParameters(event.name, it) }
                val targets = sinks.filter { event.scope == AnalyticsScope.ALL || it.platform in setOf(AnalyticsPlatform.THINKING_DATA, AnalyticsPlatform.BACKEND) }
                var allAccepted = event.name != "activation" || targets.isNotEmpty()
                targets.forEach { sink ->
                    synchronized(sinkLocks.getValue(sink)) {
                        val result = runCatching {
                            sink.identify(if(event.name == "app_active" && event.parameters["login_type"] == "anonymous") null else event.userId)
                            sink.event(event.name, values)
                        }
                        allAccepted = allAccepted && result.isSuccess
                        runCatching { sink.identify(activeUserId) }
                    }
                }
                queue.confirm(event, accepted = allAccepted)
            }
        }
        if (attributionSnapshots != null && campaignAttributionSink != null) scope.launch {
            attributionSnapshots.filterNotNull().collect(campaignAttributionSink::recordCampaignAttribution)
        }
    }

    fun identify(userId: String?) {
        activeUserId = userId
        sinks.forEach { sink -> synchronized(sinkLocks.getValue(sink)) { runCatching { sink.identify(userId) } } }
    }

    fun currentUserId(): String? = activeUserId

    fun mode(value: String) {
        queue.mode = value.takeIf { it == "A" || it == "B" } ?: "unknown"
    }

    fun foreground(value: Boolean) {
        initialize()
        if (value) {
            queue.retryActivationConfirmation()
            sinks.filterIsInstance<BackendHttpAnalyticsSink>().forEach { it.retryPending() }
        }
        if (::foregroundAnalytics.isInitialized) foregroundAnalytics.foreground(value)
    }

    internal fun newSession() {
        queue.sessionId = java.util.UUID.randomUUID().toString()
    }

    internal fun launchDelayed(delayMillis: Long, action: () -> Unit): Job = scope.launch {
        delay(delayMillis)
        action()
    }

    override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = enqueue(name, parameters, userId, onceKey, AnalyticsScope.ALL)
    override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = enqueue(name, parameters, userId, onceKey, AnalyticsScope.PRODUCT)

    private fun enqueue(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?, scope: AnalyticsScope) {
        if (!yumo.achat.core.analytics.SpreadsheetEventCatalog.accepts(name)) return
        val frozenUser = userId ?: activeUserId
        if (frozenUser != null) runCatching {
            if (name in setOf("live_gift_send_success", "live_private_room_enter", "face_swap_gen_submit", "short_ep_unlock_success") ||
                (name == "coin_pay_result" && parameters["pay_result"] == "success")) invalidateUserFact(frozenUser, false)
            if (name == "subscribe_pay_result" && parameters["pay_result"] == "success") invalidateUserFact(frozenUser, true)
        }
        val frozenParameters = try {
            commonParameters() - "af_revenue"
        } catch (_: Exception) {
            // Installation storage failures belong to startup recovery, not telemetry.
            return
        }
        initialize()
        val safeCommon = if(frozenUser != activeUserId) frozenParameters - setOf("login_type","attribution_status","is_ad_traffic","is_ad_attribution","attribution_id","side_type","is_vip","user_coin") else frozenParameters
        val authenticationEvent=name in setOf("app_launch","app_active","app_login","app_register","login_start","login_account_submit","login_account_verify","login_anonymous_start","login_anonymous_success","login_fail","login_cancel","login_switch")
        val values = (safeCommon + parameters - "card_expose_duration" - "af_revenue" - "report_type" - "debit_confirmed").let {
            if(authenticationEvent) it - setOf("attribution_status","is_ad_traffic","is_ad_attribution","attribution_id","side_type") else it
        }
        fun send(n:String,p:Map<String,Any>,key:String?,product:Boolean){
            if(product)queue.trackProduct(n,p,frozenUser,key)else queue.track(n,p,frozenUser,key)
        }
        send(name,values,onceKey,scope==AnalyticsScope.PRODUCT)
        yumo.achat.core.analytics.projectSpreadsheetEvents(name,values).forEach { event ->
            val cash=event.name in setOf("app_pay","app_coin_recharge","app_subscription_pay")
            send(event.name,safeCommon+event.parameters,event.key,!cash)
        }
    }
}

internal class BackendHttpAnalyticsSink(
    private val api: EventApi,
    private val identity: ClientIdentity,
    private val deviceId: () -> String,
    capacity: Int = 256,
    private val store: BackendRequestStore = MemoryBackendRequestStore(),
    private val retryDelay: suspend () -> Unit = { delay(1_000L) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val advertisingIds: AdvertisingIdProvider = AdvertisingIdProvider { null },
) : AnalyticsSink {
    override val platform = AnalyticsPlatform.BACKEND
    @Volatile private var activeUserId: String? = null
    private val maxPending = capacity
    private val pendingLock = Any()
    private val pending = store.read().let { restored ->
        restored.filter { it.eventType.startsWith("z_") && yumo.achat.core.analytics.SpreadsheetEventCatalog.accepts(it.eventType.removePrefix("z_")) }
            .also { cleaned -> if (cleaned.size != restored.size) store.write(cleaned) }
    }.toMutableList()
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val initialized = AtomicBoolean(false)

    override fun initialize() {
        if (!initialized.compareAndSet(false, true)) return
        scope.launch {
            for (ignored in signals) {
                try { drainPending() }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { /* 后续前台信号继续重试持久事件。 */ }
            }
        }
        if (synchronized(pendingLock) { pending.isNotEmpty() }) signals.trySend(Unit)
    }
    override fun identify(userId: String?) {
        activeUserId = userId
    }

    override fun event(name: String, parameters: Map<String, Any>) {
        val request = ReportEventRequest(
            deviceId = parameters["device_id"]?.toString()?.takeIf(String::isNotBlank) ?: deviceId(),
            eventType = yumo.achat.core.analytics.AnalyticsPlatform.BACKEND.eventName(name),
            eventTime = (parameters["event_time"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            userId = activeUserId,
            packageName = identity.packageName,
            appVersion = identity.versionName,
            platform = "android",
            parameters = analyticsParameters(parameters).mapValues { it.value.toString() },
        )
        synchronized(pendingLock) {
            check(pending.size < maxPending) { "Backend analytics outbox is full" }
            pending += request
            check(store.write(pending.toList())) { "Backend analytics outbox persistence failed" }
        }
        signals.trySend(Unit)
    }

    fun retryPending() { signals.trySend(Unit) }

    private suspend fun drainPending() {
        var remaining = synchronized(pendingLock) { pending.size }
        while (remaining-- > 0) {
            val request = synchronized(pendingLock) { pending.firstOrNull() } ?: return
            val gaid = advertisingIds.readOrNull()
            val outbound = request.copy(gaid = gaid)
            var accepted = false
            for (attempt in 0 until 3) {
                accepted = try { api.reportEvent(outbound).let { it.isSuccessful && it.body()?.code == 0 } }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { false }
                if (accepted) break
                if (attempt < 2) retryDelay()
            }
            if (!accepted) {
                synchronized(pendingLock) {
                    if (pending.firstOrNull() == request) {
                        val rotated = pending.drop(1) + request
                        if (store.write(rotated)) {
                            pending.clear()
                            pending.addAll(rotated)
                        }
                    }
                }
                continue
            }
            synchronized(pendingLock) {
                val updated = pending.toMutableList().apply { remove(request) }
                if (store.write(updated)) {
                    pending.clear()
                    pending.addAll(updated)
                }
            }
        }
    }
}

internal interface BackendRequestStore {
    fun read(): List<ReportEventRequest>
    fun write(values: List<ReportEventRequest>): Boolean
}

internal class MemoryBackendRequestStore : BackendRequestStore {
    private var values = emptyList<ReportEventRequest>()
    override fun read(): List<ReportEventRequest> = values
    override fun write(values: List<ReportEventRequest>): Boolean { this.values = values; return true }
}

private class SharedPreferencesBackendRequestStore(
    private val preferences: android.content.SharedPreferences,
) : BackendRequestStore {
    private val serializer = ListSerializer(ReportEventRequest.serializer())
    override fun read(): List<ReportEventRequest> = preferences.getString(KEY, null)?.let {
        runCatching { Json.decodeFromString(serializer, it) }.getOrDefault(emptyList())
    }.orEmpty()
    override fun write(values: List<ReportEventRequest>): Boolean = preferences.edit()
        .putString(KEY, Json.encodeToString(serializer, values))
        .commit()
    private companion object { const val KEY = "pending_requests" }
}

internal class HttpEventApi(
    private val baseUrl: String,
    private val headers: () -> Map<String, String> = { emptyMap() },
) : EventApi {
    override suspend fun reportEvent(request: ReportEventRequest): Response<ApiResponse<Unit>> {
        val body = JSONObject()
            .put("device_id", request.deviceId)
            .put("event_type", request.eventType)
            .put("event_time", request.eventTime)
            .put("package_name", request.packageName)
            .put("app_version", request.appVersion)
            .put("platform", request.platform)
            .put("parameters", JSONObject(request.parameters))
        request.gaid?.let { body.put("gaid", it) }
        request.userId?.let { body.put("user_id", it) }
        val connection = (URL(baseUrl.trimEnd('/') + "/api/v1/events/report").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json")
            headers().forEach { (name, value) ->
                if (!name.equals("X-Device-ID", ignoreCase = true) &&
                    !name.equals("X-APP-USER-ID", ignoreCase = true) && value.isNotBlank()) {
                    setRequestProperty(name, value)
                }
            }
            setRequestProperty("X-Device-ID", request.deviceId)
            request.userId?.takeIf(String::isNotBlank)?.let { setRequestProperty("X-APP-USER-ID", it) }
            doOutput = true
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code in 200..299) {
                val responseBody = connection.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val businessCode = runCatching { JSONObject(responseBody).optInt("code", -1) }.getOrDefault(-1)
                Response.success(ApiResponse<Unit>(businessCode))
            }
            else Response.error(code, (connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()).toResponseBody())
        } finally {
            connection.disconnect()
        }
    }
}
