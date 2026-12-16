package yumo.achat.app.analytics

import org.json.JSONObject
import yumo.achat.core.backend.AuthSession

/** One immutable installation fact; pending storage is not delivery confirmation. */
internal data class ActivationReceipt(
    val id: String, val owner: String, val method: String, val time: Long, val eventId: String,
    val deviceId: String, val appVersion: String,
) {
    fun parameters(): Map<String, Any> = mapOf("activation_id" to id, "event_id" to eventId,
        "event_time" to time, "user_type" to "new", "login_type" to method,
        "device_id" to deviceId, "app_version" to appVersion)
    fun encode(): String = JSONObject().put("id",id).put("owner",owner).put("method",method)
        .put("time",time).put("event_id",eventId).put("device_id",deviceId).put("app_version",appVersion).toString()
    companion object {
        fun decode(value: String): ActivationReceipt = JSONObject(value).let {
            ActivationReceipt(it.getString("id"),it.getString("owner"),it.getString("method"),it.getLong("time"),
                it.getString("event_id"),it.getString("device_id"),it.getString("app_version")).also { fact ->
                require(listOf(fact.id,fact.owner,fact.eventId,fact.deviceId,fact.appVersion).all(String::isNotBlank))
                require(fact.time>0 && fact.method in setOf("anonymous","account_pwd"))
            }
        }
    }
}

internal class InstallationActivation(
    private val newInstallation: Boolean,
    private val legacyId: String?,
    private val read: () -> ActivationReceipt?,
    private val write: (ActivationReceipt) -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val uuid: () -> String = { java.util.UUID.randomUUID().toString() },
) {
    private var candidate: ActivationReceipt? = null
    @Synchronized fun pendingFor(session: AuthSession, deviceId: String, version: String): ActivationReceipt? {
        val saved = read()
        val fact = saved ?: run {
            // Old IDs have no recoverable original owner/time: never bind them to a new account.
            if (!newInstallation || legacyId != null) return null
            val original = candidate ?: ActivationReceipt(uuid(),session.userId,
                if(session.isAnonymous)"anonymous" else "account_pwd",now(),uuid(),deviceId,version).also { candidate=it }
            if (!write(original)) return null
            original
        }
        return fact.takeIf { it.owner == session.userId }
    }
}
