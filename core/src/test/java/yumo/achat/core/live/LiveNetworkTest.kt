package yumo.achat.core.live

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.AchatBackendClient
import yumo.achat.core.backend.AchatBackendConfiguration
import yumo.achat.core.backend.AchatBackendHttpException

class LiveNetworkTest {
    @Test fun preservesHeadersFrozenBodyAndHttpAuthenticationStatus() = runBlocking {
        val seen=AtomicReference<String>()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/api/v1/visual-live/private/intents") {ex->
            assertEquals("POST",ex.requestMethod)
            assertEquals("Bearer t",ex.requestHeaders.getFirst("Authorization"))
            assertEquals("u",ex.requestHeaders.getFirst("X-APP-USER-ID"))
            assertEquals("d",ex.requestHeaders.getFirst("X-Device-ID"))
            assertEquals("af",ex.requestHeaders.getFirst("X-AF-UID"))
            seen.set(ex.requestBody.bufferedReader().readText())
            val bytes="{\"code\":\"success\",\"data\":{\"intent_id\":\"i\"}}".toByteArray()
            ex.sendResponseHeaders(200,bytes.size.toLong());ex.responseBody.use{it.write(bytes)}
        }
        server.createContext("/api/v1/visual-live/replays") {ex->ex.sendResponseHeaders(401,-1);ex.close()}
        server.createContext("/api/v1/visual-live/insufficient") {ex->
            val bytes="{\"code\":\"INSUFFICIENT_BALANCE\"}".toByteArray()
            ex.sendResponseHeaders(402,bytes.size.toLong());ex.responseBody.use{it.write(bytes)}
        }
        server.start()
        try {
            val client=AchatBackendClient(AchatBackendConfiguration("http://127.0.0.1:${server.address.port}","p","v"))
            val body=JSONObject().put("idempotency_key","original").put("confirmed",true)
            assertEquals("i",client.liveRequest("t","u","d","af","POST","/visual-live/private/intents",body).getString("intent_id"))
            assertEquals("original",JSONObject(seen.get()).getString("idempotency_key"))
            assertTrue(JSONObject(seen.get()).get("confirmed") is Boolean)
            try {client.liveRequest("t","u","d",null,"GET","/visual-live/insufficient");fail()} catch(e:LiveServiceException) {assertEquals(402,e.httpStatus);assertEquals("INSUFFICIENT_BALANCE",e.code)}
            try {client.liveRequest("t","u","d",null,"GET","/visual-live/replays");fail()} catch(e:AchatBackendHttpException) {assertEquals(401,e.statusCode)}
        } finally {server.stop(0)}
    }
}
