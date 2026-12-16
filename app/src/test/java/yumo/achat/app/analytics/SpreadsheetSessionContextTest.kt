package yumo.achat.app.analytics

import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.backend.AuthSession

class SpreadsheetSessionContextTest {
    private fun session(id:String,anonymous:Boolean)=AuthSession(id,"token","refresh","session",anonymous)
    @Test fun installationClassificationStaysFrozenAndRestoreUsesRealMethod() {
        val state=SpreadsheetSessionContext("new")
        assertEquals(mapOf<String,Any>("user_type" to "new"),state.parameters())
        state.updateSession(session("guest",true))
        assertEquals("anonymous",state.parameters()["login_type"])
        state.updateSession(session("account",false))
        assertEquals("account_pwd",state.parameters()["login_type"])
        assertEquals("new",state.parameters()["user_type"])
        assertFalse(state.parameters().containsKey("source"))
        assertFalse(state.parameters().containsKey("is_ad_traffic"))
    }
    @Test fun oldOwnerCannotAttachAttributionAndWaitingNeverLooksOrganic() {
        val state=SpreadsheetSessionContext("old")
        state.updateSession(session("new-owner",true))
        state.updateAttribution("old-owner","success","campaign")
        assertFalse(state.parameters().containsKey("attribution_status"))
        state.updateAttribution("new-owner","pending")
        assertFalse(state.parameters().containsKey("is_ad_traffic"))
        state.updateAttribution("new-owner","skip")
        assertEquals(0,state.parameters()["is_ad_traffic"])
        state.updateSession(null)
        assertEquals(mapOf<String,Any>("user_type" to "old"),state.parameters())
    }
    @Test fun actualProfileSideIsIndependentAndLateFailureCannotDowngradePaidEvidence() {
        val state=SpreadsheetSessionContext("new")
        state.updateSession(session("owner",false))
        state.updateAttribution("owner","success","campaign")
        state.updateSide("owner",false)
        state.updateAttribution("owner","fail")
        assertEquals("success",state.parameters()["attribution_status"])
        assertEquals("A_side",state.parameters()["side_type"])
        assertEquals(1,state.parameters()["is_ad_traffic"])
        state.updateSession(session("another",true))
        assertFalse(state.parameters().containsKey("side_type"))
        assertFalse(state.parameters().containsKey("attribution_id"))
    }
}
