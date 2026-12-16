package yumo.achat.app.analytics

import android.content.Context
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.AchatSessionStore
import yumo.achat.core.backend.RegistrationReceipt

internal class LoginTelemetry(context:Context) {
    private val app=context.applicationContext
    private val identity=SpreadsheetIdentity.get(app)
    private val tracker get()=AchatAnalyticsRuntime.get(app)
    fun event(name:String,method:String?,fields:Map<String,Any> = emptyMap(),owner:String?=null,key:String?=null) {
        try { tracker.trackProduct(name,mapOf("page_name" to "login","page_variant" to "login_normal") + (method?.let {mapOf("login_type" to it)} ?: emptyMap()) + fields,owner,key) } catch (_:Exception) { /* Observation never owns authentication. */ }
    }
    fun authenticated(session:AuthSession,interactive:Boolean) {
        identity.updateSession(session)
        val method=if(session.isAnonymous)"anonymous" else "account_pwd"
        // Retry the durable original fact, never derive creation from a retained session flag.
        runCatching { AchatSessionStore(app).registrationReceipt(session.userId) }.getOrNull()?.let { receipt ->
            registrationFact(session, receipt)?.let { key ->
                event("app_register",receipt.method,mapOf("register_method" to receipt.method,"register_result" to "success","source" to receipt.source,"event_time" to receipt.eventTime),receipt.userId,key)
            }
        }
        accountSubmitParameters(session, interactive)?.let { fields ->
            event("login_account_submit", "account_pwd", fields, session.userId, "auth_submit:${session.epoch}")
        }
        if(interactive) {
            event(if(session.isAnonymous)"login_anonymous_success" else "login_account_verify",method,if(session.isAnonymous)emptyMap() else mapOf("login_result" to "success"),session.userId,"auth_verify:${session.epoch}")
            event("app_login",method,mapOf("login_method" to method,"login_result" to "success","source" to "login"),session.userId,"auth_login:${session.epoch}")
        }
        if(runCatching { identity.needsActivation() }.getOrDefault(false)) {
            val id=identity.activationId()
            // Stable durable queue key retries delivery on every authenticated entry; no early ack.
            if(id!=null && AnalyticsConsent.granted(app))event("activation",method,mapOf("activation_id" to id),session.userId,"activation:$id")
        }
    }
    fun entered(session:AuthSession,isB:Boolean?) {
        identity.updateSide(session.userId,isB)
        if(isB!=null)event("login_enter_side",if(session.isAnonymous)"anonymous" else "account_pwd",mapOf("side_type" to if(isB)"B_side" else "A_side"),session.userId,"enter_side:${session.epoch}")
    }
}

/** Restores retry only the original persisted receipt, fenced to the authenticated owner. */
internal fun registrationFact(session: AuthSession, receipt: RegistrationReceipt?): String? =
    receipt?.takeIf { it.userId == session.userId }?.onceKey

/** Only a fresh explicit account response can classify this submission. */
internal fun accountSubmitParameters(session: AuthSession, interactive: Boolean): Map<String, Any>? {
    if (!interactive || session.isAnonymous) return null
    val isNew = session.isNewUser ?: return null
    return mapOf("account_input_type" to if (isNew) "new_user" else "exist_user", "submit_result" to "ready")
}
