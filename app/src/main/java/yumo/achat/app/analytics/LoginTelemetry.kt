package yumo.achat.app.analytics

import android.content.Context
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal class LoginTelemetry(context: Context) {
    private val tracker = AchatAnalyticsRuntime.get(context)
    private val identity = SpreadsheetIdentity(context)
    private var method = "anonymous"
    fun event(name: String, extra: Map<String, Any> = emptyMap(), owner: String? = null) {
        runCatching { tracker.trackProduct(name, mapOf("page_name" to "login", "page_variant" to "login_normal",
            "source" to identity.launchSource(), "login_type" to method) + extra, owner) }
    }
    fun start(anonymous: Boolean) {
        method = if (anonymous) "anonymous" else "account_pwd"
        event("login_start")
        if (anonymous) event("login_anonymous_start")
        else event("login_account_submit", mapOf("account_input_type" to "new_user", "submit_result" to "ready"))
    }
    fun success(owner: String, anonymous: Boolean) {
        identity.loginMethod(method)
        event(if (anonymous) "login_anonymous_success" else "login_account_verify", mapOf("login_result" to "success"), owner)
        event("app_login", mapOf("login_method" to method, "login_result" to "success"), owner)
        // Current account endpoint registers using a password; never call it Google/Apple.
        if (!anonymous) event("app_register", mapOf("register_method" to "account_pwd", "register_result" to "success"), owner)
        identity.activated(owner)?.let { id ->
            runCatching { tracker.trackProduct("activation", mapOf("activation_id" to id, "source" to identity.launchSource()), owner, "activation:$id") }
        }
        event("attribution_start", owner = owner)
    }
    fun failure(error: Exception, anonymous: Boolean) {
        val reason = if (error is java.io.IOException) "network" else "authentication_failed"
        val fields = mapOf<String, Any>("login_result" to "fail", "fail_reason" to reason,
            "fail_code" to reason, "fail_msg" to reason)
        if (!anonymous) event("login_account_verify", fields)
        event("login_fail", fields)
        event("app_login", fields + mapOf("login_method" to method))
        if (!anonymous) event("app_register", mapOf("register_method" to "account_pwd", "register_result" to "fail"))
    }
    fun entered(owner: String, snapshot: JsonObject?, completed: Boolean, isBSide: Boolean?) {
        val status = snapshot?.get("af_status")?.jsonPrimitive?.contentOrNull
        val result = when (status?.lowercase(java.util.Locale.ROOT)) {
            "organic" -> "skip"
            "non-organic", "non_organic" -> if (completed) "success" else "fail"
            else -> null
        }
        val fields = buildMap<String, Any> {
            result?.let { put("attribution_status", it) }
            isBSide?.let { put("side_type", if (it) "B_side" else "A_side") }
            snapshot?.get("campaign_id")?.jsonPrimitive?.contentOrNull?.let { put("attribution_id", it) }
        }
        if (result != null) event("attribution_result", fields, owner)
        event("login_enter_side", fields, owner)
    }
}
