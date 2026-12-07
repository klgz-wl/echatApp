package yumo.achat.core.payment

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.billing.*

class OfficialPreparationEvidenceTest {
 @Test fun provenConnectionFailureCanSwitchAmountWithoutReusingOriginalOrder()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","store");val original=engine.state.value.record!!
  engine.claimOfficial(original.key);engine.officialPreparationNotLaunched(original.key,"BILLING_INITIALIZATION",3)
  assertTrue(allowsUnconfirmedPaymentReplacement(engine.state.value))
  engine.buy("other","store")
  assertEquals(2,f.orders);assertEquals("other",engine.state.value.record!!.productId)
  assertNotEquals(original.key,engine.state.value.record!!.key)
  val old=f.store.records.single{it.key==original.key}
  assertTrue(old.selectionReleased);assertFalse(old.officialUserCancelled)
 }
 @Test fun coldStartReleasesProvenNoLaunchButNotAcceptedReadyDiagnostic()=runBlocking {
  for(accepted in listOf(false,true)){
   val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
   val engine=f.engine();engine.buy("coins","store");val key=engine.state.value.record!!.key
   engine.claimOfficial(key);engine.officialPreparationNotLaunched(key,"BILLING_INITIALIZATION",3)
   f.store.records=f.store.records.map{it.copy(officialSdkLaunchAccepted=accepted)}
   val restored=f.engine();restored.restore()
   assertEquals(!accepted,f.store.records.single().selectionReleased)
   if(!accepted)assertNull(restored.state.value.record) else assertNotNull(restored.state.value.record)
  }
 }
 @Test fun initializationProductAndRejectedLaunchPreserveOriginalReadyWithoutFalsePaymentUnknown()=runBlocking {
  for((stage,code) in listOf("BILLING_INITIALIZATION" to 3,"PRODUCT_QUERY" to 4,"ORDER_CREATION" to null,"PURCHASE" to 3,"NO_ATTEMPT" to null)){
   val f=PaymentEngineTest.Fixture();f.login();f.api.official=true;val engine=f.engine();engine.buy("coins","store");val key=engine.state.value.record!!.key;engine.claimOfficial(key)
   engine.officialPreparationNotLaunched(key,stage,code)
   val record=engine.state.value.record!!
   assertEquals(key,record.key);assertEquals(PaymentStage.OFFICIAL_READY,record.stage)
   assertTrue(record.canReleaseUnconfirmedSelection())
   assertTrue(record.officialLaunchRequiresUserAction);assertFalse(record.officialResultUnconfirmed);assertFalse(record.officialCheckoutReleased);assertFalse(record.officialUserCancelled)
   assertEquals(stage,record.officialPreparationStage);assertEquals(code,record.officialPreparationCode);assertNull(engine.claimOfficial(key))
  }
 }
 @Test fun noLaunchPreparationClearsOnlyItsClaimTimerSoExplicitRetryGetsFreshCallbackWindow()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","store");val key=engine.state.value.record!!.key
  engine.claimOfficial(key);assertNotNull(engine.state.value.record!!.openedAt)
  engine.officialPreparationNotLaunched(key,"PRODUCT_QUERY",4)
  assertNull(engine.state.value.record!!.openedAt);assertNull(engine.state.value.record!!.deadline)
  f.now+=180_000;engine.retry(key);engine.claimOfficial(key)
  assertEquals(f.now,engine.state.value.record!!.openedAt)
  assertTrue(engine.state.value.record!!.deadline!!>f.now)
  assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
 }
 @Test fun readonlyProductSuccessCannotEraseActualLaunchFailureUntilANewAttempt()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true;val engine=f.engine()
  engine.buy("coins","store");val key=engine.state.value.record!!.key;engine.claimOfficial(key)
  engine.officialPreparationNotLaunched(key,"PURCHASE",5)
  engine.officialPreparationDiagnostic(key,"PRODUCT_READY",0)
  assertEquals("PURCHASE",engine.state.value.record!!.officialPreparationStage)
  assertEquals(5,engine.state.value.record!!.officialPreparationCode)
  engine.retry(key);engine.claimOfficial(key)
  assertNull(engine.state.value.record!!.officialPreparationStage)
  assertNull(engine.state.value.record!!.officialPreparationCode)
 }
 @Test fun cancellationWithoutSdkAcceptanceIsPreparationFailureButAcceptedCancellationIsRealCancellation() {
  val cancelled=CoinPurchaseState(epoch="epoch",status=CoinPurchaseStatus.CANCELLED,failureStage=ConsumablePurchaseStage.PURCHASE,revision=2,failureCode=BillingResponseCode.CANCELLED)
  assertTrue(isProvenOfficialPreparationFailure(cancelled,1))
  assertFalse(isProvenOfficialPreparationFailure(cancelled.copy(sdkLaunchAccepted=true),1))
  assertFalse(isProvenOfficialPreparationFailure(cancelled.copy(failureCode=null),1))
 }
 @Test fun latePreparationFailureCannotDowngradePaidOrPendingStoreEvidence()=runBlocking {
  for(terminal in listOf(PaymentStage.SUCCESS,PaymentStage.AWAITING_FULFILLMENT,PaymentStage.OFFICIAL_CONSUMED)){
   val f=PaymentEngineTest.Fixture();f.login();f.store.records=listOf(PaymentRecord("key","user","coins","store",orderId="order",initialized=InitializedPayment("order","official","google_play","sdk",PaymentSdkParams("sku")),stage=terminal,productType="diamond"))
   val engine=f.engine();engine.restore();engine.officialPreparationNotLaunched("key","PRODUCT_QUERY",4)
   assertEquals(terminal,f.store.records.single().stage)
  }
 }
 @Test fun pendingOrAcceptedEvidenceCannotBeDowngradedByLateNoLaunchFailure()=runBlocking {
  for(record in listOf(
   PaymentRecord("key","user","coins","store",orderId="order",initialized=InitializedPayment("order","official","google_play","sdk",PaymentSdkParams("sku")),stage=PaymentStage.OFFICIAL_LAUNCHED,productType="diamond",officialPurchasePending=true),
   PaymentRecord("key","user","coins","store",orderId="order",initialized=InitializedPayment("order","official","google_play","sdk",PaymentSdkParams("sku")),stage=PaymentStage.UNCERTAIN,productType="diamond",officialSdkLaunchAccepted=true)
  )){
   val f=PaymentEngineTest.Fixture();f.login();f.store.records=listOf(record)
   val engine=f.engine();engine.officialPreparationNotLaunched("key","PRODUCT_QUERY",4)
   assertEquals(record,f.store.records.single())
  }
 }
 @Test fun emptySuccessfulProductQueryIsUnavailableAndNeverProducesZeroQuote(){
  val empty=BillingResult.success(emptyList<BillingProduct>())
  assertNull(matchingConsumableProduct(empty,"sku"))
  assertEquals(BillingResponseCode.ITEM_UNAVAILABLE,missingConsumableProductCode(empty))
  val noOffer=BillingProduct("sku",title="SKU",description="",price="",priceAmountMicros=0,currencyCode="",productType=BillingProductType.IN_APP)
  assertNull(matchingConsumableProduct(BillingResult.success(listOf(noOffer)),"sku"))
 }
 @Test fun actualAcceptedCancellationReleasesButUnacceptedCancellationDoesNot()=runBlocking {
  for(accepted in listOf(false,true)){
   val f=PaymentEngineTest.Fixture();f.login();f.api.official=true;val engine=f.engine();engine.buy("coins","store");val key=engine.state.value.record!!.key;engine.claimOfficial(key)
   if(!accepted)engine.officialPreparationNotLaunched(key,"PURCHASE",BillingResponseCode.CANCELLED)
   else engine.officialResult(key,cancelledOrUnavailable=true,userCancelled=true,sdkLaunchAccepted=true)
   val record=engine.state.value.record!!
   assertEquals(accepted,record.officialCheckoutReleased);assertEquals(accepted,record.officialUserCancelled)
   assertEquals(if(accepted)PaymentStage.CLOSED else PaymentStage.OFFICIAL_READY,record.stage)
  }
 }
}
