package yumo.achat.core.wallet

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WalletDebitSnapshotTest {
 @Test fun exactOriginalTransactionPreservesZeroAndRoundTrips() {
  val snapshot=WalletDebitSnapshot.fromJson(JSONObject("""{"balance_before":30,"charged_amount":30,"balance_after":0}"""))!!
  assertEquals(30L,snapshot.chargedAmount);assertEquals(0L,snapshot.balanceAfter)
  assertEquals(snapshot,WalletDebitSnapshot.fromJson(snapshot.toJson()))
 }
 @Test fun absentPartialMalformedInconsistentAndOverflowAreUnknownNotZero() {
  listOf("{}","""{"balance_before":30,"charged_amount":30}""",
   """{"balance_before":30,"charged_amount":"30","balance_after":0}""",
   """{"balance_before":30,"charged_amount":30.5,"balance_after":0}""",
   """{"balance_before":30,"charged_amount":10,"balance_after":0}""",
   """{"balance_before":30,"charged_amount":31,"balance_after":-1}""",
   """{"balance_before":9223372036854775808,"charged_amount":1,"balance_after":0}"""
  ).forEach{assertNull(it,WalletDebitSnapshot.fromJson(JSONObject(it)))}
 }
 @Test fun zeroChargeAndLargeValidIntegersRemainExact() {
  assertEquals(0L,WalletDebitSnapshot.fromFields(0,0,0)!!.chargedAmount)
  assertEquals(Long.MAX_VALUE-1,WalletDebitSnapshot.fromFields(Long.MAX_VALUE,1,Long.MAX_VALUE-1)!!.balanceAfter)
 }
}
