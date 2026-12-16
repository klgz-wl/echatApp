package yumo.achat.app.analytics

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import yumo.achat.core.analytics.EventTracker
import yumo.achat.core.analytics.AnalyticsScope
import yumo.achat.core.analytics.businessRevenueParameters
import java.util.UUID
import java.security.MessageDigest

internal interface EventDedupeStore {
    fun read(): List<String>
    fun write(values: List<String>)
    fun writeDurably(values: List<String>): Boolean { write(values); return true }
}

private class MemoryEventDedupeStore : EventDedupeStore {
    private var values = emptyList<String>()
    override fun read(): List<String> = values
    override fun write(values: List<String>) { this.values = values }
}

internal data class BusinessEvent(
    val name: String,
    val parameters: Map<String, Any>,
    val userId: String?,
    val eventTime: Long,
    val dedupeKey: String? = null,
    val scope: AnalyticsScope = AnalyticsScope.ALL,
)

internal class BusinessEventQueue(
    capacity: Int,
    private val dedupeLimit: Int = 10_000,
    private val dedupeStore: EventDedupeStore = MemoryEventDedupeStore(),
) : EventTracker {
    private val channel = Channel<BusinessEvent>(capacity)
    val events = channel.receiveAsFlow()
    private val restoredKeys=dedupeStore.read()
    private val registrationKeys=LinkedHashSet(restoredKeys.filter{it.startsWith("registration:")})
    private val activationKeys=LinkedHashSet(restoredKeys.filter{it.startsWith("activation:")})
    private var activationConfirmationDirty=false
    private val onceKeys = LinkedHashSet(restoredKeys.filterNot{it.startsWith("registration:") || it.startsWith("activation:")}.takeLast(dedupeLimit))
    private val inFlightKeys = mutableSetOf<String>()
    private val persistenceLock = Any()
    @Volatile var mode: String = "unknown"
    @Volatile var sessionId: String = UUID.randomUUID().toString()

    override fun track(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = enqueue(name, parameters, userId, onceKey, AnalyticsScope.ALL)
    override fun trackProduct(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?) = enqueue(name, parameters, userId, onceKey, AnalyticsScope.PRODUCT)

    @Synchronized
    private fun enqueue(name: String, parameters: Map<String, Any>, userId: String?, onceKey: String?, scope: AnalyticsScope) {
        if (name.isBlank()) return
        val dedupeKey = if(name=="activation") {
            val installation=parameters["activation_id"]?.toString()?.takeIf(String::isNotBlank) ?: return
            "activation:" + onceKey(null, installation)
        } else onceKey?.let { (if(name=="app_register")"registration:"else"") + onceKey(userId, it) }
        if (dedupeKey != null && (dedupeKey in registrationKeys || dedupeKey in activationKeys || dedupeKey in onceKeys || dedupeKey in inFlightKeys)) return
        val now = System.currentTimeMillis()
        val eventTime = if(name in setOf("app_register","activation"))
            (parameters["event_time"] as? Number)?.toLong()?.takeIf { it > 0 && (name=="activation" || it <= now) } ?: now
        else now
        val originalEventId = if(name=="activation") parameters["event_id"]?.toString()?.takeIf(String::isNotBlank) else null
        val sent = channel.trySend(
            BusinessEvent(
                name = name,
                parameters = businessRevenueParameters(name, parameters) + mapOf(
                    "event_id" to (originalEventId ?: UUID.randomUUID().toString()),
                    "event_time" to eventTime,
                    "timestamp" to eventTime,
                    "session_id" to sessionId,
                    "app_mode" to mode,
                ) + (if (mode in setOf("A", "B")) mapOf("side_type" to "${mode}_side") else emptyMap()),
                userId = userId,
                eventTime = eventTime,
                dedupeKey = dedupeKey,
                scope = scope,
            ),
        ).isSuccess
        if (sent && dedupeKey != null) inFlightKeys += dedupeKey
    }

    /** A disabled purchase is still terminal for this account and order. */
    fun suppress(userId: String?, onceKey: String?) {
        try {
            val key = onceKey?.let { onceKey(userId, it) } ?: return
            synchronized(persistenceLock) {
                val snapshot = synchronized(this) { addOnceKey(key); registrationKeys.toList()+activationKeys.toList()+onceKeys.toList() }
                persist(snapshot)
            }
        } catch (_: Exception) { /* 统计存储不能改变支付结果。 */ }
    }

    fun confirm(event: BusinessEvent, accepted: Boolean) {
        val key = event.dedupeKey ?: return
        synchronized(persistenceLock) {
            val snapshot = synchronized(this) {
                inFlightKeys -= key
                if (accepted && addOnceKey(key)) registrationKeys.toList()+activationKeys.toList()+onceKeys.toList() else null
            }
            if (snapshot != null) {
                val persisted=persist(snapshot)
                if(event.name=="activation" && !persisted) synchronized(this) { activationConfirmationDirty=true }
            }
        }
    }

    fun retryActivationConfirmation() {
        synchronized(persistenceLock) {
            val snapshot=synchronized(this) { if(activationConfirmationDirty) registrationKeys.toList()+activationKeys.toList()+onceKeys.toList() else null }
            if(snapshot!=null)persist(snapshot)
        }
    }

    private fun onceKey(userId: String?, onceKey: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest("${userId.orEmpty()}:$onceKey".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun persist(snapshot: List<String>): Boolean {
        repeat(3) { if (runCatching { dedupeStore.writeDurably(snapshot) }.getOrDefault(false)) {
            synchronized(this) { activationConfirmationDirty=false }
            return true
        } }
        return false
    }

    private fun addOnceKey(key: String): Boolean {
        if(key.startsWith("registration:"))return registrationKeys.add(key)
        if(key.startsWith("activation:"))return activationKeys.add(key)
        if (!onceKeys.add(key)) return false
        if (onceKeys.size > dedupeLimit) {
            val iterator = onceKeys.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
        return true
    }
}
