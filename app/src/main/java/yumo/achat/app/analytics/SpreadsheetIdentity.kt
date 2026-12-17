package yumo.achat.app.analytics

import android.content.Context
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.AchatSessionStore

/** Installation classification freezes before this process can activate. */
internal class SpreadsheetIdentity private constructor(context: Context) {
    private val contextApp=context.applicationContext
    private val prefs=context.getSharedPreferences("spreadsheet_identity",Context.MODE_PRIVATE)
    private val historical= prefs.getBoolean("activated",false) || prefs.contains("activation_id") || AchatSessionStore(context).readSession()!=null
    private val userType=if(historical)"old" else "new"
    private val current=SpreadsheetSessionContext(userType)
    fun updateSession(value:AuthSession?)=current.updateSession(value)
    fun updateAttribution(owner:String,status:String,campaign:String?=null,side:String?=null)=current.updateAttribution(owner,status,campaign,side)
    fun updateSide(owner:String,isB:Boolean?)=current.updateSide(owner,isB)
    @Volatile private var region: String? = null
    fun updateRegion(country: String?) { region = country?.trim()?.uppercase(java.util.Locale.ROOT)?.takeIf { it in java.util.Locale.getISOCountries() } }
    fun vipRevision(owner:String,epoch:String): Long? = current.vipRevision(owner,epoch)
    fun walletRevision(owner:String,epoch:String): Long? = current.walletRevision(owner,epoch)
    fun knownWallet(owner:String,epoch:String):Long? = current.knownWallet(owner,epoch)
    fun updateVip(owner: String, epoch: String, value: Boolean?, revision:Long?=null) = current.updateVip(owner, epoch, value, revision)
    fun updateWallet(owner: String, epoch: String, value: Long?, revision:Long?=null) = current.updateWallet(owner, epoch, value, revision)
    fun invalidateWallet(owner: String, epoch:String?=null) = current.invalidateWallet(owner,epoch)
    fun invalidateVip(owner: String) = current.invalidateVip(owner)
    fun parameters():Map<String,Any> = current.parameters() + (region?.let { mapOf("region" to it) } ?: emptyMap())
    private val activationStore=AchatSessionStore(contextApp)
    private val activationEligible=runCatching {
        activationStore.prepareActivationEligibility(!historical,yumo.achat.app.ui.imagevideo.achatBackendConfiguration().clientVersion)
    }.getOrDefault(false)
    private val activation = InstallationActivation(activationEligible, prefs.getString("activation_id",null),
        read = { prefs.getString("activation_receipt",null)?.let(ActivationReceipt::decode) ?: activationStore.activationFact()?.let {
            ActivationReceipt(it.id,it.owner,it.method,it.time,it.eventId,it.deviceId,it.appVersion)
        } },
        write = { fact -> prefs.edit().putString("activation_id",fact.id).putString("activation_receipt",fact.encode()).commit() })
    fun activationReceipt(session: AuthSession): ActivationReceipt? = runCatching {
        activation.pendingFor(session, AchatSessionStore(contextApp).deviceId(),
            yumo.achat.app.ui.imagevideo.achatBackendConfiguration().clientVersion)
    }.getOrNull()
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
    private var vip: Boolean? = null
    private var wallet: Long? = null
    private var vipVersion=0L
    private var walletVersion=0L
    @Synchronized fun updateSession(value:AuthSession?) {
        if(session?.userId!=value?.userId) { attribution=emptyMap();side=null }
        if(session?.userId!=value?.userId || session?.epoch!=value?.epoch) { vip=null;wallet=null;vipVersion++;walletVersion++ }
        session=value
    }
    @Synchronized fun knownWallet(owner:String,epoch:String):Long? = wallet.takeIf {session?.userId==owner && session?.epoch==epoch}
    @Synchronized fun vipRevision(owner:String,epoch:String):Long? = vipVersion.takeIf {session?.userId==owner && session?.epoch==epoch}
    @Synchronized fun walletRevision(owner:String,epoch:String):Long? = walletVersion.takeIf {session?.userId==owner && session?.epoch==epoch}
    @Synchronized fun updateVip(owner:String,epoch:String,value:Boolean?,revision:Long?=null) { if(session?.userId==owner && session?.epoch==epoch && (revision==null || revision==vipVersion))vip=value }
    @Synchronized fun updateWallet(owner:String,epoch:String,value:Long?,revision:Long?=null) { if(session?.userId==owner && session?.epoch==epoch && (revision==null || revision==walletVersion))wallet=value?.takeIf {it>=0} }
    @Synchronized fun invalidateWallet(owner:String,epoch:String?=null) { if(session?.userId==owner && (epoch==null || session?.epoch==epoch)){wallet=null;walletVersion++} }
    @Synchronized fun invalidateVip(owner:String) { if(session?.userId==owner){vip=null;vipVersion++} }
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
        vip?.let {put("is_vip",it)}
        wallet?.let {put("user_coin",it)}
        session?.let {put("login_type",if(it.isAnonymous)"anonymous" else "account_pwd");putAll(attribution);side?.let {s->put("side_type",s)}}
    }
}
