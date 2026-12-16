package yumo.achat.app.analytics

import android.content.Context
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.AchatSessionStore

/** Installation classification freezes before this process can activate. */
internal class SpreadsheetIdentity private constructor(context: Context) {
    private val prefs=context.getSharedPreferences("spreadsheet_identity",Context.MODE_PRIVATE)
    private val historical= prefs.getBoolean("activated",false) || prefs.contains("activation_id") || AchatSessionStore(context).readSession()!=null
    private val userType=if(historical)"old" else "new"
    private val current=SpreadsheetSessionContext(userType)
    fun updateSession(value:AuthSession?)=current.updateSession(value)
    fun updateAttribution(owner:String,status:String,campaign:String?=null,side:String?=null)=current.updateAttribution(owner,status,campaign,side)
    fun updateSide(owner:String,isB:Boolean?)=current.updateSide(owner,isB)
    fun parameters():Map<String,Any> = current.parameters()
    fun activationId():String? = runCatching { synchronized(this) {
        prefs.getString("activation_id",null) ?: java.util.UUID.randomUUID().toString().let { id ->
            id.takeIf { prefs.edit().putString("activation_id",id).commit() }
        }
    } }.getOrNull()
    fun needsActivation()=prefs.contains("activation_id") || !historical
    companion object {
        @Volatile private var instance:SpreadsheetIdentity?=null
        fun get(context:Context):SpreadsheetIdentity=instance ?: synchronized(this) {instance ?: SpreadsheetIdentity(context.applicationContext).also {instance=it}}
    }
}

/** Pure owner-fenced context shared by the runtime and authentication boundary. */
internal class SpreadsheetSessionContext(private val userType:String) {
    private var session:AuthSession?=null
    private var attribution:Map<String,Any> = emptyMap()
    private var side:String?=null
    @Synchronized fun updateSession(value:AuthSession?) {
        if(session?.userId!=value?.userId) { attribution=emptyMap();side=null }
        session=value
    }
    @Synchronized fun updateAttribution(owner:String,status:String,campaign:String?=null,side:String?=null) {
        if(session?.userId!=owner || status !in setOf("success","skip","fail"))return
        if(attribution["attribution_status"]=="success" && status!="success")return
        attribution=buildMap {
            put("attribution_status",status)
            if(status!="fail") { put("is_ad_traffic",if(status=="success")1 else 0);put("is_ad_attribution",if(status=="success")1 else 0) }
            campaign?.takeIf(String::isNotBlank)?.let {put("attribution_id",it)}
        }
        side?.takeIf {it in setOf("A_side","B_side")}?.let {this.side=it}
    }
    @Synchronized fun updateSide(owner:String,isB:Boolean?) { if(session?.userId==owner && isB!=null)side=if(isB)"B_side" else "A_side" }
    @Synchronized fun parameters():Map<String,Any> = buildMap {
        put("user_type",userType)
        session?.let {put("login_type",if(it.isAnonymous)"anonymous" else "account_pwd");putAll(attribution);side?.let {s->put("side_type",s)}}
    }
}
