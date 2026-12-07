package yumo.achat.app.ui.imagevideo
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.app.R
import yumo.achat.core.billing.*
import yumo.achat.core.payment.*
class PlayPreparationPresentationTest {
 @Test fun realPlayPendingCannotBeBypassedByReadyConnectionError() {
  val record=yumo.achat.core.payment.PaymentRecord("old","user","coins","main",orderId="order",productType="diamond",
   initialized=yumo.achat.core.payment.InitializedPayment("order","official","google_play","sdk"),
   stage=yumo.achat.core.payment.PaymentStage.OFFICIAL_READY,error="official_preparation_failed",officialLaunchRequiresUserAction=true)
  val state=yumo.achat.core.payment.PaymentViewState("e",record)
  org.junit.Assert.assertTrue(locksTopUpProductSelection(state,CoinPurchaseState("e",CoinPurchaseStatus.PENDING,orderId="order"),"user"))
 }
 @Test fun connectionCodeThreeAllowsAmountSelectionAndKeepsRetryDiagnostic() {
  val record=yumo.achat.core.payment.PaymentRecord("old","user","coins","main",orderId="order",productType="diamond",
   initialized=yumo.achat.core.payment.InitializedPayment("order","official","google_play","sdk"),
   stage=yumo.achat.core.payment.PaymentStage.OFFICIAL_READY,error="official_preparation_failed",
   officialLaunchRequiresUserAction=true,officialPreparationStage="BILLING_INITIALIZATION",officialPreparationCode=3)
  val state=yumo.achat.core.payment.PaymentViewState("e",record)
  org.junit.Assert.assertFalse(locksTopUpProductSelection(state,CoinPurchaseState(),"user"))
  org.junit.Assert.assertFalse(topUpOperationBusy(false,false,state,CoinPurchaseState(),yumo.achat.core.auth.Session("t","r","user","e"),true))
  val checkout=state.toTopUpCheckoutState(CoinPurchaseState()) as TopUpCheckoutState.Failed
  org.junit.Assert.assertEquals(listOf(3),checkout.messageArgs)
  org.junit.Assert.assertNull(visibleTopUpPaymentState(state,"other").record)
 }
 @Test fun stageAndSafeNumberHavePriorityOverOldUnconfirmedMessage(){
  val record=ready().copy(stage=PaymentStage.UNCERTAIN,error="payment_unconfirmed",officialResultUnconfirmed=true,
   officialPreparationStage="BILLING_INITIALIZATION",officialPreparationCode=-1)
  val result=PaymentViewState("e",record).toTopUpCheckoutState(CoinPurchaseState()) as TopUpCheckoutState.Failed
  assertEquals(R.string.top_up_play_connection_failed_code,result.messageRes)
  assertEquals(listOf(-1),result.messageArgs)
  assertEquals(R.string.top_up_check_payment_status,result.actionRes)
 }
 @Test fun coinSnapshotCannotInventDurableUserCancellationForServiceOrder(){
  val state=PaymentViewState("e",ready().copy(stage=PaymentStage.OFFICIAL_LAUNCHED,officialLaunchRequiresUserAction=false))
  for(accepted in listOf(false,true)){
   val coin=CoinPurchaseState("e",CoinPurchaseStatus.CANCELLED,revision=2,sdkLaunchAccepted=accepted)
   assertFalse(state.toTopUpCheckoutState(coin) is TopUpCheckoutState.UserCancelled)
  }
 }
 @Test fun successfulProductProbeDoesNotMasqueradeAsProductFailureWithCodeZero(){
  assertNull(playPreparationPresentation("PRODUCT_READY",0,false))
 }
 @Test fun acceptedCheckoutIsNotDowngradedByLaterConnectionOrProductProbe(){
  assertNull(playPreparationPresentation("BILLING_INITIALIZATION",-1,true))
  assertNull(playPreparationPresentation("PRODUCT_QUERY",4,true))
  assertNull(playPreparationPresentation("NO_ATTEMPT",null,true))
 }
 @Test fun successfulSdkResponseWithNoPurchasableProductRemainsBusinessPreparationFailure(){
  val result=playPreparationPresentation("PRODUCT_QUERY",0,false)!!
  assertEquals(R.string.top_up_play_product_failed_code,result.messageRes)
  assertEquals(listOf(0),result.args)
 }
 @Test fun productUnavailableWithoutCodeNeverFabricatesCode(){
  val result=playPreparationPresentation("PRODUCT_QUERY",null,false)!!
  assertEquals(R.string.top_up_play_product_failed,result.messageRes)
  assertTrue(result.args.isEmpty())
 }
 @Test fun rejectedLaunchCanBeExplainedButAcceptedLaunchNeverLooksLikePrelaunchFailure(){
  assertEquals(R.string.top_up_play_launch_failed_code,playPreparationPresentation("PURCHASE",3,false)?.messageRes)
  assertNull(playPreparationPresentation("PURCHASE",3,true))
 }
 @Test fun noAttemptAndUnknownStageNeverExposeRawStage(){
  assertEquals(R.string.top_up_play_prepare_incomplete,playPreparationPresentation("NO_ATTEMPT",null,false)?.messageRes)
  assertNull(playPreparationPresentation("raw-token-or-debug",123,false))
 }
 @Test fun successfulOrPendingFulfillmentOrderCannotBeDowngradedByPreparationDiagnostic(){
  val failed=ready().copy(officialPreparationStage="PRODUCT_QUERY",officialPreparationCode=4)
  assertTrue(PaymentViewState("e",failed.copy(stage=PaymentStage.SUCCESS)).toTopUpCheckoutState(CoinPurchaseState()) is TopUpCheckoutState.Succeeded)
  assertTrue(PaymentViewState("e",failed.copy(stage=PaymentStage.AWAITING_FULFILLMENT)).toTopUpCheckoutState(CoinPurchaseState()) is TopUpCheckoutState.AwaitingPayment)
 }
 @Test fun proofReleasedProductQueryZeroShowsActualPreparationIssueNotHumanCancellation(){
  val record=ready().copy(stage=PaymentStage.CLOSED,officialCheckoutReleased=true,officialUserCancelled=false,
   officialResultUnconfirmed=true,officialPreparationStage="PRODUCT_QUERY",officialPreparationCode=0)
  val result=PaymentViewState("e",record).toTopUpCheckoutState(CoinPurchaseState()) as TopUpCheckoutState.Failed
  assertEquals(R.string.top_up_play_product_failed_code,result.messageRes)
  assertEquals(listOf(0),result.messageArgs)
  assertEquals(R.string.top_up_try_again,result.actionRes)
 }
 @Test fun nativeHumanCancellationHasPriorityOverOlderPreparationDiagnostics(){
  val record=ready().copy(stage=PaymentStage.CLOSED,officialCheckoutReleased=true,officialUserCancelled=true,
   officialPreparationStage="PRODUCT_QUERY",officialPreparationCode=0)
  assertTrue(PaymentViewState("e",record).toTopUpCheckoutState(CoinPurchaseState()) is TopUpCheckoutState.UserCancelled)
 }
 @Test fun proofReleaseWithoutPreparationIssueIsNeutralCancellation(){
  val record=ready().copy(stage=PaymentStage.CLOSED,officialCheckoutReleased=true,officialUserCancelled=false)
  assertTrue(PaymentViewState("e",record).toTopUpCheckoutState(CoinPurchaseState()) is TopUpCheckoutState.Cancelled)
 }
 @Test fun sameEpochOldCoinDiagnosticCannotReplaceAnotherServiceOrder(){
  val state=PaymentViewState("e",ready().copy(error="payment_unconfirmed",officialResultUnconfirmed=true))
  val old=CoinPurchaseState("e",CoinPurchaseStatus.FAILED,failureStage=ConsumablePurchaseStage.PRODUCT_QUERY,failureCode=4)
  val result=state.toTopUpCheckoutState(old) as TopUpCheckoutState.Failed
  assertEquals(R.string.top_up_previous_payment_unconfirmed,result.messageRes)
 }
 @Test fun legacyPreparationHasCurrentEpochDiagnosticWithoutAServiceRecord(){
  val purchase=CoinPurchaseState("e",CoinPurchaseStatus.FAILED,failureStage=ConsumablePurchaseStage.BILLING_INITIALIZATION,failureCode=-1)
  val result=PaymentViewState("e").toTopUpCheckoutState(purchase) as TopUpCheckoutState.Failed
  assertEquals(R.string.top_up_play_connection_failed_code,result.messageRes)
  assertEquals(listOf(-1),result.messageArgs)
  assertTrue(PaymentViewState("new").toTopUpCheckoutState(purchase) is TopUpCheckoutState.Idle)
 }
 @Test fun foreignPlaySnapshotCannotReplaceCurrentOrderError(){
  val state=PaymentViewState("e",ready().copy(error="payment_unconfirmed",officialResultUnconfirmed=true))
  val foreign=CoinPurchaseState("old",CoinPurchaseStatus.FAILED,failureStage=ConsumablePurchaseStage.PRODUCT_QUERY,failureCode=4)
  val result=state.toTopUpCheckoutState(foreign) as TopUpCheckoutState.Failed
  assertEquals(R.string.top_up_previous_payment_unconfirmed,result.messageRes)
 }
 private fun ready()=PaymentRecord("k","u","p","main",orderId="order",stage=PaymentStage.OFFICIAL_READY,
  officialLaunchRequiresUserAction=true,initialized=InitializedPayment("order","official","google_play","sdk"))
}
