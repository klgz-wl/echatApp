package yumo.achat.app.analytics

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.AuthSession
import yumo.achat.core.backend.RegistrationReceipt

class LoginRegistrationEvidenceTest {
    @Test fun `retained creation Boolean without original receipt never registers`() {
        for (anonymous in listOf(true, false)) {
            for (evidence in listOf(true, false, null)) {
                val session = AuthSession("user", "t", "r", "s", anonymous, isNewUser = evidence)
                assertNull(registrationFact(session, null))
            }
        }
    }
    @Test fun `restored original receipt keeps owner key method source and time across later logins`() {
        val receipt = RegistrationReceipt("u", "anonymous", "login", 1234L)
        val restored = AuthSession("u", "t", "r", "s", false, isNewUser = false)
        assertEquals("auth_register:u", registrationFact(restored, receipt))
        assertEquals(registrationFact(restored, receipt), registrationFact(restored.copy(epoch = "next"), receipt))
        assertNull(registrationFact(restored.copy(userId = "other"), receipt))
        assertEquals("anonymous", receipt.method)
        assertEquals("login", receipt.source)
        assertEquals(1234L, receipt.eventTime)
    }
    @Test fun `explicit new and existing account responses classify deferred submit`() {
        for ((isNew, expected) in listOf(true to "new_user", false to "exist_user")) {
            val session=AuthSession("user","t","r","s",false,isNewUser=isNew)
            assertEquals(mapOf("account_input_type" to expected, "submit_result" to "ready"),accountSubmitParameters(session,true))
        }
    }
    @Test fun `missing response flag never fabricates account submission classification`() {
        val session=AuthSession("user","t","r","s",false,isNewUser=null)
        assertNull(accountSubmitParameters(session,true))
    }
    @Test fun `anonymous and restored sessions never create account submit events`() {
        for (isNew in listOf(true,false,null)) {
            val session=AuthSession("user","t","r","s",true,isNewUser=isNew)
            assertNull(accountSubmitParameters(session,true))
            assertNull(accountSubmitParameters(session,false))
            assertNull(accountSubmitParameters(session.copy(isAnonymous=false),false))
        }
    }
}
