package yumo.achat.core.live

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import yumo.achat.core.backend.AchatBackendHttpException
import kotlin.coroutines.resumeWithException

interface LiveNotificationGateway {
    fun notificationSignals(streamUrl: String): Flow<Unit>
}

/** Signals trigger authenticated HTTP reconciliation; publication is never media authorization. */
internal object LiveNotifications {
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    suspend fun listen(streamUrl: String, token: String, userId: String, isCurrent: suspend () -> Boolean, signal: () -> Boolean): Unit = coroutineScope {
        val uri = java.net.URI(streamUrl)
        require(uri.scheme == "wss" && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.rawQuery == null && uri.fragment == null)
        val address = streamUrl.trimEnd('/').removeSuffix("/connection/websocket") + "/connection/websocket"
        var socket: WebSocket? = null
        val started = System.nanoTime()
        val lastFrame = java.util.concurrent.atomic.AtomicLong(started)
        val connected = java.util.concurrent.atomic.AtomicBoolean(false)
        val subscribed = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog = launch {
            while (isActive) {
                delay(1000)
                val now=System.nanoTime()
                if (!isCurrent()) { socket?.cancel(); return@launch }
                if ((!subscribed.get() && now-started>10_000_000_000L) || now-lastFrame.get()>60_000_000_000L) socket?.cancel()
            }
        }
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                fun fail(error:Throwable) {if(continuation.isActive)continuation.resumeWithException(error)}
                fun publish(ws:WebSocket) {if(!signal()){ws.cancel();fail(LiveServiceException("LIVE_NOTIFICATION_OVERFLOW"))}}
                val listener=object:WebSocketListener() {
                    override fun onOpen(ws:WebSocket,response:Response) {
                        ws.send(JSONObject().put("id",1).put("connect",JSONObject().put("name","visual-live-client").put("data",JSONObject().put("token",token))).toString())
                    }
                    private fun receive(ws:WebSocket,text:String) {
                        lastFrame.set(System.nanoTime())
                        text.lineSequence().filter{it.isNotBlank()}.forEach { line ->
                            val root=runCatching {JSONObject(line)}.getOrNull()?:return@forEach
                            if(root.length()==0){ws.send("{}");return@forEach}
                            val error=root.optJSONObject("error")
                            if(error!=null){val code=error.optInt("code");ws.cancel();fail(if(code in setOf(109,401,3500,3501)) AchatBackendHttpException(401,"") else LiveServiceException("LIVE_NOTIFICATION_ERROR"));return@forEach}
                            val channel="notify:#$userId"
                            val connect=root.optJSONObject("connect")
                            if(root.optInt("id")==1 && connect!=null && connect.optString("client").isNotBlank()) {
                                connected.set(true)
                                if(connect.optJSONObject("subs")?.has(channel)==true && subscribed.compareAndSet(false,true))publish(ws)
                            }
                            val push=root.optJSONObject("push")?:return@forEach
                            if(push.has("disconnect")){ws.cancel();val code=push.optJSONObject("disconnect")?.optInt("code");fail(if(code in setOf(3500,3501,401,109)) AchatBackendHttpException(401,"") else LiveServiceException("LIVE_NOTIFICATION_DISCONNECTED"));return@forEach}
                            if(push.optString("channel")!=channel)return@forEach
                            if(connected.get() && push.has("subscribe") && subscribed.compareAndSet(false,true))publish(ws)
                            val data=push.optJSONObject("pub")?.optJSONObject("data")?:push.optJSONObject("data")?:return@forEach
                            if(subscribed.get() && (data.optString("type")=="visual_live"||data.optString("message_type")=="visual_live"))publish(ws)
                        }
                    }
                    override fun onMessage(ws:WebSocket,text:String)=receive(ws,text)
                    override fun onMessage(ws:WebSocket,bytes:ByteString)=receive(ws,bytes.utf8())
                    override fun onFailure(ws:WebSocket,t:Throwable,response:Response?) {fail(if(response?.code==401)AchatBackendHttpException(401,"") else LiveServiceException("LIVE_NOTIFICATION_DISCONNECTED"))}
                    override fun onClosed(ws:WebSocket,code:Int,reason:String){fail(if(code in setOf(3500,3501))AchatBackendHttpException(401,"") else LiveServiceException("LIVE_NOTIFICATION_DISCONNECTED"))}
                    override fun onClosing(ws:WebSocket,code:Int,reason:String){ws.close(code,null);onClosed(ws,code,reason)}
                }
                socket=client.newWebSocket(Request.Builder().url(address).build(),listener)
                continuation.invokeOnCancellation {socket?.cancel()}
            }
        } finally {watchdog.cancel();socket?.cancel()}
    }
}
