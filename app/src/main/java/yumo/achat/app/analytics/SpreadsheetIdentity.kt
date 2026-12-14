package yumo.achat.app.analytics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import yumo.achat.app.BuildConfig
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Installation classification is frozen for this process before activation is persisted. */
internal class SpreadsheetIdentity(private val context: Context) {
    private val preferences = context.getSharedPreferences("spreadsheet_analytics_identity", Context.MODE_PRIVATE)
    private val newInstallation = !preferences.getBoolean("activated", false) &&
        runCatching { yumo.achat.core.backend.AchatSessionStore(context).readSession() == null }.getOrDefault(false)
    fun parameters(snapshot: JsonObject? = null): Map<String, Any> = buildMap {
        put("user_type", if (newInstallation) "new" else "old")
        put("login_type", preferences.getString("login_type", "unknown").orEmpty())
        put("device", Build.MODEL.orEmpty()); put("os", "android")
        put("channel", BuildConfig.FLAVOR)
        put("network", runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) "wifi" else "unknown"
        }.getOrDefault("unknown"))
        val status = snapshot?.get("af_status")?.jsonPrimitive?.contentOrNull?.lowercase(java.util.Locale.ROOT)
        when (status) {
            "organic" -> { put("is_ad_traffic", 0); put("is_ad_attribution", 0) }
            "non-organic", "non_organic" -> { put("is_ad_traffic", 1); put("is_ad_attribution", 1) }
        }
        snapshot?.get("campaign_id")?.jsonPrimitive?.contentOrNull?.let { put("attribution_id", it) }
        preferences.getString("attribution_id", null)?.let { put("attribution_id", it) }
        preferences.getString("side_type", null)?.let { put("side_type", it) }
    }
    fun loginMethod(method: String) { preferences.edit().putString("login_type", method).apply() }
    fun activated(owner: String): String? = synchronized(lock) {
        if (!newInstallation) { preferences.edit().putBoolean("activated", true).apply(); return@synchronized null }
        if (preferences.getBoolean("activated", false)) null else {
            val id = java.util.UUID.randomUUID().toString()
            if (preferences.edit().putBoolean("activated", true).putString("activation_id", id).commit()) id else null
        }
    }
    fun launchSource(): String = preferences.getString("launch_source", "unknown").orEmpty()
    fun recordLaunch(intent: android.content.Intent?) {
        val source = when {
            intent?.action in setOf(android.content.Intent.ACTION_SEND, android.content.Intent.ACTION_SEND_MULTIPLE) -> "share"
            intent?.data != null -> "deep_link"
            intent?.action == android.content.Intent.ACTION_MAIN && intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER) -> "icon_open"
            else -> "unknown"
        }
        preferences.edit().putString("launch_source", source).apply()
    }
    companion object { private val lock = Any() }
}
