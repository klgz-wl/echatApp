package yumo.achat.core.live

import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

interface LiveGateway {
    /** Authenticated first-party API only. Path is relative to /api/v1, never a media URL. */
    suspend fun request(method: String, path: String, body: JSONObject? = null): JSONObject
}
class LiveServiceException(val code: String, val httpStatus: Int = 0) : IllegalStateException(code)
data class LivePersona(val id:String,val name:String,val avatarUrl:String?=null,val description:String?=null,val badge:String?=null,val categoryId:String?=null,val rating:Double?=null,val ratingCount:Long?=null,val previewVideoUrl:String?=null)
data class LivePersonaPage(val items:List<LivePersona>,val page:Int,val pageSize:Int,val total:Long) { val hasMore get()=page.toLong()*pageSize<total }
data class LiveGift(val id:String,val name:String,val price:Long,val scope:String,val icon:String?=null)
data class LiveQuote(val quoteId:String,val revision:Long,val minutePrice:Long,val initialMinutes:Int,val timeCost:Long,val total:Long,val expiresAt:String)
data class LiveSession(val id:String,val status:String,val paidUntil:String,val minutePrice:Long,val initialMinutes:Int,val serverTime:String,val routineAssets:List<JSONObject>,val reason:String="")
data class LiveIntent(val intentId:String,val status:String,val expiresAt:String,val shortfall:Long,val session:LiveSession?)

object LiveParsers {
    fun strictBoolean(json:JSONObject,key:String):Boolean?=json.opt(key) as? Boolean
    fun envelope(raw:String):JSONObject {
        val root=try {JSONObject(raw)} catch(_:Exception) {throw LiveServiceException("INVALID_LIVE_RESPONSE")}
        val code=root.opt("code")
        val success=code==null || code==JSONObject.NULL || code==0 || code=="0" || code=="ok" || code=="success"
        if(!success) throw LiveServiceException((code as? String)?.takeIf {Regex("[A-Z][A-Z0-9_]{0,79}").matches(it)}?:"LIVE_BUSINESS_ERROR")
        return root.optJSONObject("data")?:throw LiveServiceException("INVALID_LIVE_RESPONSE")
    }
    fun string(json:JSONObject,key:String):String=(json.opt(key) as? String)?.takeIf{it.isNotBlank()}?:throw IllegalArgumentException("Invalid $key")
    fun optionalString(json:JSONObject,key:String):String?=(json.opt(key) as? String)?.takeIf{it.isNotBlank()}
    fun number(json:JSONObject,key:String):Long {
        val n=json.opt(key)
        require(n is Int || n is Long) {"Invalid $key"}
        return (n as Number).toLong().also{require(it>=0){"Invalid $key"}}
    }
    fun timestamp(value:String):Long {
        require(Regex("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?(Z|[+-]\\d{2}:\\d{2})").matches(value))
        val normalized=value.replace(Regex("\\.(\\d{1,9})")){"."+it.groupValues[1].padEnd(3,'0').take(3)}.replace("Z","+0000").replace(Regex("([+-]\\d{2}):(\\d{2})$"),"$1$2")
        val format=SimpleDateFormat(if(normalized.contains('.')) "yyyy-MM-dd'T'HH:mm:ss.SSSZ" else "yyyy-MM-dd'T'HH:mm:ssZ",Locale.US).apply{isLenient=false;timeZone=TimeZone.getTimeZone("UTC")}
        return requireNotNull(format.parse(normalized)).time
    }
    fun https(value:String):String=value.also {val uri=URI(it);require(uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null)}
    private fun array(json:JSONObject,key:String):List<JSONObject> {val a=json.optJSONArray(key)?:throw IllegalArgumentException("Invalid $key");return (0 until a.length()).map {a.getJSONObject(it)}}
    fun personas(data:JSONObject,page:Int,pageSize:Int):LivePersonaPage {
        require(page>0&&pageSize>0&&number(data,"page")==page.toLong()&&number(data,"page_size")==pageSize.toLong())
        val total=number(data,"total")
        val items=array(data,"items").map {p->LivePersona(string(p,"id"),string(p,"name"),optionalString(p,"avatar_url"),optionalString(p,"description"),optionalString(p,"badge"),optionalString(p,"category_id"),(p.opt("rating") as? Number)?.toDouble()?.takeIf{it.isFinite()&&it>=0},(p.opt("rating_count") as? Number)?.toLong()?.takeIf{it>=0},optionalString(p,"preview_video_url")?.let{runCatching{https(it)}.getOrNull()})}
        require(items.size<=pageSize&&total>=items.size&&items.distinctBy{it.id}.size==items.size)
        require(items.isNotEmpty()||(page-1L)*pageSize>=total)
        return LivePersonaPage(items,page,pageSize,total)
    }
    fun gifts(data:JSONObject,scope:String):List<LiveGift> {
        require(scope in setOf("public","private"))
        return array(data,"gifts").map {g->require(string(g,"scope")==scope);LiveGift(string(g,"id"),string(g,"name"),number(g,"price"),scope,optionalString(g,"icon"))}.also {require(it.distinctBy{g->g.id}.size==it.size)}
    }
    fun quote(data:JSONObject):LiveQuote {
        val minutes=number(data,"initial_minutes");require(minutes in 1..Int.MAX_VALUE.toLong())
        val total=number(data,"total");val cost=number(data,"time_cost");require(total==cost&&number(data,"gift_cost")==0L)
        val expiry=string(data,"expires_at");timestamp(expiry)
        return LiveQuote(string(data,"quote_id"),number(data,"revision"),number(data,"minute_price"),minutes.toInt(),cost,total,expiry)
    }
    fun session(data:JSONObject):LiveSession {
        val status=string(data,"status");require(status in setOf("active","disconnected","ended"))
        val paid=string(data,"paid_until");timestamp(paid);val time=string(data,"server_time");timestamp(time)
        val minutes=number(data,"initial_minutes");require(minutes in 1..Int.MAX_VALUE.toLong())
        val routine=if(data.has("routine_assets")) array(data,"routine_assets") else emptyList()
        routine.forEach {string(it,"asset_version_id");require(number(it,"duration_ms")>0)}
        return LiveSession(string(data,"id"),status,paid,number(data,"minute_price"),minutes.toInt(),time,routine,optionalString(data,"reason").orEmpty())
    }
    fun intent(data:JSONObject):LiveIntent {
        val status=string(data,"status");require(status in setOf("completed","waiting_funds","cancelled","expired"))
        val session=data.optJSONObject("session")?.let(::session);require(status!="completed"||session!=null)
        val expires=string(data,"expires_at");timestamp(expires)
        return LiveIntent(string(data,"intent_id"),status,expires,if(data.has("shortfall"))number(data,"shortfall")else 0,session)
    }
}
object LivePaths {
    fun segment(id:String):String {require(id.isNotBlank()&&id!="."&&id!="..");return URLEncoder.encode(id,"UTF-8").replace("+","%20")}
    fun personas(page:Int=1,pageSize:Int=20):String {require(page>0&&pageSize>0);return "/visual-live/personas?sort=hot&page=$page&page_size=$pageSize"}
    fun gifts(personaId:String,scope:String):String {require(scope in setOf("public","private"));return "/visual-live/personas/${segment(personaId)}/gifts?scope=$scope"}
}
