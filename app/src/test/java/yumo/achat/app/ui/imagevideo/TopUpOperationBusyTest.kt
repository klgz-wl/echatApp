package yumo.achat.app.ui.imagevideo
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.auth.Session
import yumo.achat.core.billing.*
import yumo.achat.core.payment.*
class TopUpOperationBusyTest {
 private val session=Session("t","r","user","epoch")
 @Test fun globalQueueBusySurvivesAccountSwitchAndSnapshotReset(){
  assertTrue(topUpOperationBusy(true,false,PaymentViewState(),CoinPurchaseState(),session,true))
  assertTrue(topUpOperationBusy(true,false,PaymentViewState(),CoinPurchaseState(),null,false))
  assertFalse(topUpOperationBusy(false,false,PaymentViewState(),CoinPurchaseState(),session,true))
 }
 @Test fun playBusyBelongsOnlyToCurrentEpoch(){
  assertTrue(topUpOperationBusy(false,false,PaymentViewState(),CoinPurchaseState("epoch",CoinPurchaseStatus.BUSY),session,true))
  assertFalse(topUpOperationBusy(false,false,PaymentViewState(),CoinPurchaseState("old",CoinPurchaseStatus.BUSY),session,true))
 }
 @Test fun localAdmissionLocksSynchronouslyAndReleasesAfterWork(){
  assertTrue(topUpOperationBusy(false,true,PaymentViewState(),CoinPurchaseState(),session,true))
  assertFalse(topUpOperationBusy(false,false,PaymentViewState(),CoinPurchaseState(),session,true))
 }
 @Test fun foreignSnapshotNeverLocksCurrentAccountButLiveOfficialAuthorizationDoes(){
  val ready=PaymentViewState("epoch",PaymentRecord("k","user","pack","live",stage=PaymentStage.OFFICIAL_READY))
  assertTrue(topUpOperationBusy(false,false,ready,CoinPurchaseState(),session,true))
  assertFalse(topUpOperationBusy(false,false,ready,CoinPurchaseState(),session,false))
  assertFalse(topUpOperationBusy(false,false,ready.copy(epoch="old",busy=true,checkoutVisible=true),CoinPurchaseState(),session,true))
  assertFalse(topUpOperationBusy(false,false,ready.copy(record=ready.record!!.copy(userId="other"),busy=true),CoinPurchaseState(),session,true))
 }
 @Test fun revokedLeaseAndPendingOrdersPermitOnlyReadOnlyRetry(){
  val record=PaymentRecord("k","user","pack","live",orderId="order",stage=PaymentStage.UNCERTAIN)
  assertTrue(topUpRetryIsReadOnly(record,CoinPurchaseState(),"epoch",false))
  assertTrue(topUpRetryIsReadOnly(record.copy(officialResultUnconfirmed=true),CoinPurchaseState(),"epoch",true))
  assertTrue(topUpRetryIsReadOnly(record,CoinPurchaseState("epoch",CoinPurchaseStatus.PENDING),"epoch",true))
  assertFalse(topUpRetryIsReadOnly(record,CoinPurchaseState("old",CoinPurchaseStatus.PENDING),"epoch",true))
 }
 @Test fun restoredReadyRequiresExplicitActionButDoesNotStayBusy(){
  val record=PaymentRecord("k","user","pack","live",stage=PaymentStage.OFFICIAL_READY,officialLaunchRequiresUserAction=true)
  val state=PaymentViewState("epoch",record)
  assertFalse(topUpOperationBusy(false,false,state,CoinPurchaseState(),session,true))
  assertTrue(corePaymentPresentation(state).canRetry)
  assertFalse(corePaymentPresentation(state).canStartPurchase)
  assertTrue(topUpOperationBusy(true,false,state,CoinPurchaseState(),session,true))
 }
 @Test fun pendingOrderIsReadOnlyEvenWhenNoRecoveryErrorAllowsRetry(){
  val record=PaymentRecord("k","user","pack","live",orderId="order",stage=PaymentStage.AWAITING_FULFILLMENT)
  val state=PaymentViewState("epoch",record)
  assertFalse(corePaymentPresentation(state).canRetry)
  assertTrue(topUpRetryIsReadOnly(record,CoinPurchaseState("epoch",CoinPurchaseStatus.PENDING),"epoch",true))
 }
 @Test fun explicitReadyResumeRequiresFreshLeaseSameProductAndCurrentAccount(){
  val record=PaymentRecord("k","user","pack","live",stage=PaymentStage.OFFICIAL_READY,
   officialLaunchRequiresUserAction=true,initialized=InitializedPayment("order","official","google_play","sdk"))
  val state=PaymentViewState("epoch",record)
  assertTrue(canExplicitlyResumeOfficial(state,session,"pack",true))
  assertFalse(canExplicitlyResumeOfficial(state,session,"different",true))
  assertFalse(canExplicitlyResumeOfficial(state,session,"pack",false))
  assertFalse(canExplicitlyResumeOfficial(state.copy(epoch="old"),session,"pack",true))
  assertFalse(canExplicitlyResumeOfficial(state.copy(record=record.copy(stage=PaymentStage.CHECKOUT)),session,"pack",true))
 }
 @Test fun knownOfficialQueryableOrderDoesNotNeedPlayInMemoryState(){
  val base=PaymentRecord("k","user","pack","live",orderId="order",stage=PaymentStage.OFFICIAL_LAUNCHED,
   initialized=InitializedPayment("order","official","google_play","sdk"))
  for(stage in listOf(PaymentStage.OFFICIAL_LAUNCHED,PaymentStage.AWAITING_FULFILLMENT,PaymentStage.UNCERTAIN))
   assertTrue(topUpRetryIsReadOnly(base.copy(stage=stage),CoinPurchaseState(),"epoch",true))
 }
 @Test fun unknownCreationWithoutOrderIdMustRecoverOriginalRequestNotPoll(){
  val record=PaymentRecord("k","user","pack","live",stage=PaymentStage.UNCERTAIN,error="network_error")
  assertFalse(topUpRetryIsReadOnly(record,CoinPurchaseState(),"epoch",false))
  assertFalse(topUpRetryIsReadOnly(record,CoinPurchaseState("epoch",CoinPurchaseStatus.PENDING),"epoch",true))
 }
 @Test fun proofReleasedRecordCannotReenterReadOnlyLoopWithStaleUnknownFlag(){
  val record=PaymentRecord("k","user","pack","live",orderId="order",stage=PaymentStage.CLOSED,
   officialCheckoutReleased=true,officialResultUnconfirmed=true,
   initialized=InitializedPayment("order","official","google_play","sdk"))
  assertTrue(record.locallyReleased)
  assertFalse(topUpRetryIsReadOnly(record,CoinPurchaseState("epoch",CoinPurchaseStatus.PENDING),"epoch",false))
  assertFalse(corePaymentPresentation(PaymentViewState("epoch",record)).canRetry)
  assertTrue(corePaymentPresentation(PaymentViewState("epoch",record)).canStartPurchase)
 }
 @Test fun serviceBusyAndVisibleCheckoutRemainBusyWithoutGlobalQueue(){
  assertTrue(topUpOperationBusy(false,false,PaymentViewState("epoch",busy=true),CoinPurchaseState(),session,true))
  assertTrue(topUpOperationBusy(false,false,PaymentViewState("epoch",checkoutVisible=true),CoinPurchaseState(),session,true))
 }
}
