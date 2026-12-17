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
    @Test fun liveFactsKeepFalseAndZeroButNeverCrossAccountOrSessionEpoch() {
        val state=SpreadsheetSessionContext("old");val first=session("user",false)
        state.updateSession(first);state.updateVip("user",first.epoch,false);state.updateWallet("user",first.epoch,0)
        assertEquals(false,state.parameters()["is_vip"]);assertEquals(0L,state.parameters()["user_coin"])
        val next=first.copy(epoch="new-session");state.updateSession(next)
        assertFalse(state.parameters().containsKey("is_vip"));assertFalse(state.parameters().containsKey("user_coin"))
        state.updateWallet("user",first.epoch,999);assertFalse(state.parameters().containsKey("user_coin"))
        state.updateVip("user",next.epoch,true);state.updateWallet("user",next.epoch,50)
        state.invalidateWallet("other");assertEquals(50L,state.parameters()["user_coin"])
        state.invalidateWallet("user");assertFalse(state.parameters().containsKey("user_coin"))
        state.invalidateVip("user");assertFalse(state.parameters().containsKey("is_vip"))
        state.updateSession(null);assertFalse(state.parameters().containsKey("user_coin"))
    }
    @Test fun inFlightResponsesCannotResurrectFactsInvalidatedByFinancialEvents() {
        val state=SpreadsheetSessionContext("old");val user=session("owner",false);state.updateSession(user)
        val oldWallet=state.walletRevision(user.userId,user.epoch);val oldVip=state.vipRevision(user.userId,user.epoch)
        state.invalidateWallet(user.userId);state.invalidateVip(user.userId)
        state.updateWallet(user.userId,user.epoch,100,oldWallet);state.updateVip(user.userId,user.epoch,false,oldVip)
        assertFalse(state.parameters().containsKey("user_coin"));assertFalse(state.parameters().containsKey("is_vip"))
        state.updateWallet(user.userId,user.epoch,0,state.walletRevision(user.userId,user.epoch))
        state.updateVip(user.userId,user.epoch,true,state.vipRevision(user.userId,user.epoch))
        assertEquals(0L,state.parameters()["user_coin"]);assertEquals(true,state.parameters()["is_vip"])
    }
    @Test fun walletInvalidationFromOldEpochCannotClearReplacementSession() {
        val state=SpreadsheetSessionContext("old");val old=session("user",false)
        state.updateSession(old)
        val next=old.copy(epoch="next");state.updateSession(next);state.updateWallet("user",next.epoch,50)
        val version=state.walletRevision("user",next.epoch)
        state.invalidateWallet("user",old.epoch)
        assertEquals(50L,state.knownWallet("user",next.epoch));assertEquals(version,state.walletRevision("user",next.epoch))
        state.invalidateWallet("user",next.epoch)
        assertNull(state.knownWallet("user",next.epoch))
        state.updateWallet("user",next.epoch,100,version)
        assertNull(state.knownWallet("user",next.epoch))
    }

}
