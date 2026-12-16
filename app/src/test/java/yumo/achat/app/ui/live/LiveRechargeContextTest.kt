package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LiveRechargeContextTest {
 @Test fun allScenesUseRealSnapshotAndQuoteWithoutClaimingDebit() {
  listOf("public_gift","private_gift","enter_private_room").forEach { scene ->
   val c=LiveRechargeContext(scene,15,4)
   assertEquals("insufficient",c.check()!!["coin_balance_status"])
   assertEquals(4L,c.check()!!["user_coin"])
   assertEquals(11L,c.redirect()["gap_coin"])
   assertEquals(scene,c.redirect()["scene_type"])
   assertFalse(c.redirect().containsKey("cost_coin"))
  }
 }
 @Test fun unknownWalletAndServerRaceDoNotInventGapOrBalance() {
  val unknown=LiveRechargeContext("public_gift",5,null)
  assertNull(unknown.check());assertFalse(unknown.redirect().containsKey("gap_coin"))
  val sufficient=LiveRechargeContext("private_gift",5,10)
  assertEquals("sufficient",sufficient.check()!!["coin_balance_status"])
  assertFalse(sufficient.redirect().containsKey("gap_coin"))
 }
}
