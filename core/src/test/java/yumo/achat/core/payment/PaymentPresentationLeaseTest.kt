package yumo.achat.core.payment
import org.junit.Assert.*
import org.junit.Test
class PaymentPresentationLeaseTest {
 @Test fun revokedLeaseCannotBeResurrectedByReopeningSameSheet() {
  val old=PaymentPresentationLease("same") {true};assertTrue(old.allowed());old.revoke()
  val fresh=PaymentPresentationLease("same") {true};assertFalse(old.allowed());assertTrue(fresh.allowed())
 }
 @Test fun ownerValidityIsCheckedAtUseTime() {var valid=true;val lease=PaymentPresentationLease("s"){valid};valid=false;assertFalse(lease.allowed())}
}
