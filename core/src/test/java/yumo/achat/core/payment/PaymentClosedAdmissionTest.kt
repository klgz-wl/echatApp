package yumo.achat.core.payment

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.auth.*
import yumo.achat.core.network.AuthResponse
import yumo.achat.core.billing.*

class PaymentClosedAdmissionTest {
 private class Store:PaymentStorage {
  var records=emptyList<PaymentRecord>();var prior=emptyList<PaymentRecord>();var failWrite=false;var failPrior=false
  override suspend fun read()=records
  override suspend fun priorOfficialClosures():List<PaymentRecord>{if(failPrior)error("legacy damaged");return prior}
  override suspend fun write(records:List<PaymentRecord>){if(failWrite)error("disk");this.records=records}
 }
 private class Fixture {
  val store=Store();val sessions=SessionCoordinator(MemoryStorage());var creates=0;var probes=0
  var recovered:RecoveredPaymentOrder?=null
  var purchases:List<BillingPurchase>?=emptyList();var backendStatus="pending";var fulfillment:String?=null;var wrongOrder=false
  val statusIds=mutableListOf<String>()
  val api=object:PaymentRepository {
   override suspend fun recover(productId:String,session:Session):RecoveredPaymentOrder?=recovered?.bindAuthenticatedOwner(session.userId)
   override suspend fun createOrder(productId:String,requestId:String,session:Session)=error("factory")
   override suspend fun close(orderId:String,session:Session)=error("no official close")
   override suspend fun initialize(orderId:String,session:Session)=InitializedPayment(orderId,"official","google_play","sdk",PaymentSdkParams("new-sku"))
   override suspend fun status(orderId:String,session:Session):PaymentOrderStatus {statusIds+=orderId;return PaymentOrderStatus(if(wrongOrder)"wrong"else orderId,backendStatus,fulfillment)}
   override suspend fun event(orderId:String,event:PaymentClientEvent,session:Session){}
  }
  suspend fun login(){sessions.saveLogin(AuthResponse("token","refresh","u"))}
  fun engine()=PaymentEngine(store,api,PaymentOrderFactory{_,_,_->PaymentBusinessOrder("new-${++creates}")},sessions,PaymentEventSink{_,_,_,_,_->},PaymentClock{1000},PaymentConfiguration("https://example.test/","test",10,600,3000,100,3,5000),officialClosureProbe=OfficialClosureProbe{probes++;purchases})
 }
 private fun closed(id:String="old")=PaymentRecord("key-$id","u","coins-old","store",orderId=id,initialized=InitializedPayment(id,"official","google_play","sdk",PaymentSdkParams("old-sku")),stage=PaymentStage.CLOSED,quotePrice=1.0,quoteCurrency="USD",productType="diamond")
 private fun purchase(sku:String,state:PurchaseState=PurchaseState.PENDING,type:BillingProductType=BillingProductType.IN_APP)=BillingPurchase(null,sku,"token",1,state,false,signature="",originalJson="",productType=type)
 @Test fun freshEmptyPlayAndEachExactPendingBackendOrderReleaseAllClosedBeforeNewBuy()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed("one"),closed("two"));f.engine().buy("new","store")
  assertEquals(1,f.probes);assertEquals(setOf("one","two"),f.statusIds.toSet());assertEquals(1,f.creates)
  assertTrue(f.store.records.filter{it.orderId in setOf("one","two")}.all{it.locallyReleased})
 }
 @Test fun unknownPlayAndAnyUnknownOrOwnedCredentialNeverRelease()=runBlocking {
  for(evidence in listOf(null,listOf(purchase("old-sku")),listOf(purchase("other",PurchaseState.UNSPECIFIED)),listOf(purchase("",PurchaseState.PURCHASED)),listOf(purchase("other",type=BillingProductType.SUBS)))){
   val f=Fixture();f.login();f.purchases=evidence;f.store.records=listOf(closed());f.engine().buy("new","store")
   assertEquals(0,f.creates);assertFalse(f.store.records.single().locallyReleased)
  }
 }
 @Test fun exactBackendIdentityAndReliableWriteAreRequired()=runBlocking {
  for(mode in listOf("paid","wrong","disk")){
   val f=Fixture();f.login();f.store.records=listOf(closed());f.backendStatus=if(mode=="paid")"paid"else"pending";f.wrongOrder=mode=="wrong";f.store.failWrite=mode=="disk"
   f.engine().buy("new","store");assertEquals(0,f.creates);assertFalse(f.store.records.single().locallyReleased)
  }
 }
 @Test fun sameAppPriorClosedEvidenceIsRecheckedButActiveCurrentRecordIsNeverDowngraded()=runBlocking {
  val f=Fixture();f.login();f.store.prior=listOf(closed().copy(officialCheckoutReleased=true));f.engine().buy("new","store")
  assertEquals(1,f.creates);assertEquals(1,f.probes);assertTrue(f.store.records.any{it.orderId=="old"&&it.locallyReleased})
  val active=Fixture();active.login();active.store.prior=f.store.prior;active.store.records=listOf(closed().copy(stage=PaymentStage.OFFICIAL_LAUNCHED,source="restored"));active.engine().buy("new","store")
  assertEquals(0,active.creates);assertFalse(active.store.records.single().stage==PaymentStage.CLOSED)
 }
 @Test fun releasedHistoricalOrderWithDifferentRecoveredAmountCannotBeSkipped()=runBlocking {
  val f=Fixture();f.login();f.store.prior=listOf(closed().copy(officialCheckoutReleased=true,quoteSource="server_snapshot"))
  f.recovered=RecoveredPaymentOrder("old","coins-old","pending","account","profile",99.0,"USD","google_play","old-sku")
  val engine=f.engine();engine.buy("new","store")
  assertEquals(0,f.creates);assertTrue(engine.state.value.recoveryLookupFailed)
  assertEquals(1.0,f.store.records.single{it.orderId=="old"}.quotePrice!!,0.0)
 }
 @Test fun releasedHistoricalOrderWithDifferentRecoveredCurrencyCannotBeSkipped()=runBlocking {
  val f=Fixture();f.login();f.store.prior=listOf(closed().copy(officialCheckoutReleased=true,quoteSource="server_snapshot"))
  f.recovered=RecoveredPaymentOrder("old","coins-old","pending","account","profile",1.0,"EUR","google_play","old-sku")
  val engine=f.engine();engine.buy("new","store")
  assertEquals(0,f.creates);assertTrue(engine.state.value.recoveryLookupFailed)
  assertEquals("USD",f.store.records.single{it.orderId=="old"}.quoteCurrency)
 }
 @Test fun buyQueuedBeforeAccountSwitchCannotCreateForTheNewAccount()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login("original")
  val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
  val repository=object:PaymentRepository by f.api {
   override suspend fun initialize(orderId:String,session:Session):InitializedPayment {
    entered.complete(Unit);release.await();return f.api.initialize(orderId,session)
   }
  }
  val engine=f.engine(repository)
  val first=async {engine.buy("first","store")};entered.await()
  val queued=async(start=CoroutineStart.UNDISPATCHED){engine.buy("queued","store")}
  f.login("new-owner");release.complete(Unit);first.await();queued.await()
  assertEquals(1,f.orders)
  assertTrue(f.store.records.all{it.userId=="original"})
 }
 @Test fun activeOriginalOrderCanStillBeCheckedWhenLegacyEvidenceIsDamaged()=runBlocking {
  val f=Fixture();f.login();f.store.failPrior=true
  f.store.records=listOf(closed().copy(stage=PaymentStage.OFFICIAL_LAUNCHED,source="restored"))
  f.engine().buy("different-product","store")
  assertEquals(0,f.creates);assertEquals(listOf("old"),f.statusIds)
  assertEquals("coins-old",f.store.records.single().productId)
 }
 @Test fun unknownCreationRetainsOriginalProductAndKeyEvenWhenLegacyEvidenceIsDamaged()=runBlocking {
  val f=Fixture();f.login();f.store.failPrior=true
  f.store.records=listOf(PaymentRecord("original-key","u","original-product","store",stage=PaymentStage.UNCERTAIN,productType="diamond",orderCreationSource="payment_service",orderCreateStarted=true))
  f.engine().buy("different-product","store")
  assertEquals(1,f.creates)
  assertEquals("original-key",f.store.records.single().key)
  assertEquals("original-product",f.store.records.single().productId)
 }
 @Test fun restoredNeverLaunchedOrderStaysReadyButNeedsExplicitOriginalUserAction()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed().copy(stage=PaymentStage.OFFICIAL_READY,openedAt=null))
  val engine=f.engine();engine.restore()
  assertEquals(PaymentStage.OFFICIAL_READY,engine.state.value.record!!.stage)
  assertTrue(engine.state.value.record!!.officialLaunchRequiresUserAction)
  assertNull(engine.claimOfficial("key-old"))
  engine.buy("coins-old","store")
  assertNotNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates);assertEquals(0,f.probes)
 }
 @Test fun selectingDifferentAmountCannotArmAnUnlaunchedOriginalOfficialOrder()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed().copy(stage=PaymentStage.OFFICIAL_READY))
  val engine=f.engine();engine.buy("different-amount","store")
  assertEquals(0,f.creates);assertEquals("coins-old",engine.state.value.record!!.productId)
  assertTrue(engine.state.value.record!!.officialLaunchRequiresUserAction)
  assertNull(engine.claimOfficial("key-old"))
 }
 @Test fun paidClosedCandidateAdvancesToAwaitingFulfillmentWithoutReopeningOrLookupFailure()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed());f.backendStatus="paid"
  val engine=f.engine();engine.buy("new-amount","store")
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertFalse(engine.state.value.recoveryLookupFailed);assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates)
  assertEquals(listOf("old"),f.statusIds)
  engine.retry("key-old")
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates)
 }
 @Test fun paidFulfilledClosedCandidateUsesExistingSuccessBoundaryAndNeverArmsSdk()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed());f.backendStatus="paid";f.fulfillment="fulfilled"
  val engine=f.engine();engine.buy("new-amount","store")
  assertEquals(PaymentStage.SUCCESS,engine.state.value.record!!.stage)
  assertFalse(engine.state.value.recoveryLookupFailed);assertNull(engine.claimOfficial("key-old"))
  assertEquals(0,f.creates);assertEquals(listOf("old"),f.statusIds)
  engine.retry("key-old")
  assertEquals(PaymentStage.SUCCESS,engine.state.value.record!!.stage);assertNull(engine.claimOfficial("key-old"))
 }
 @Test fun sameProductClosedChecksExactOrderAndPaidNeverReopensOfficialCheckout()=runBlocking {
  for(fulfillment in listOf(null,"fulfilled")){
   val f=Fixture();f.login();f.store.records=listOf(closed());f.backendStatus="paid";f.fulfillment=fulfillment
   val engine=f.engine();engine.buy("coins-old","store")
   assertEquals(if(fulfillment=="fulfilled")PaymentStage.SUCCESS else PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
   assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates);assertEquals(listOf("old"),f.statusIds)
  }
 }
 @Test fun sameProductClosedWithWrongExactStatusDoesNotArmSdk()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed());f.wrongOrder=true
  val engine=f.engine();engine.buy("coins-old","store")
  assertEquals(PaymentStage.UNCERTAIN,engine.state.value.record!!.stage)
  assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates)
 }
 @Test fun explicitClosedCheckQueriesOriginalOrderAndAppliesPaidWithoutSdk()=runBlocking {
  for(fulfillment in listOf(null,"fulfilled")){
   val f=Fixture();f.login();f.store.records=listOf(closed());f.backendStatus="paid";f.fulfillment=fulfillment
   val engine=f.engine();engine.checkStatus("key-old")
   assertEquals(listOf("old"),f.statusIds)
   assertEquals(if(fulfillment=="fulfilled")PaymentStage.SUCCESS else PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
   assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates);assertEquals(0,f.probes)
  }
 }
 @Test fun explicitCheckOfClosedReadyOrUnknownPendingNeverArmsOfficialSdk()=runBlocking {
  for(stage in listOf(PaymentStage.CLOSED,PaymentStage.OFFICIAL_READY,PaymentStage.UNCERTAIN)){
   val f=Fixture();f.login();f.store.records=listOf(closed().copy(stage=stage))
   val engine=f.engine();engine.checkStatus("key-old")
   assertEquals(listOf("old"),f.statusIds)
   assertEquals(stage,engine.state.value.record!!.stage)
   if(stage==PaymentStage.OFFICIAL_READY){
    assertTrue(engine.state.value.record!!.officialLaunchRequiresUserAction)
    assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
    assertNotEquals("payment_unconfirmed",engine.state.value.record!!.error)
   }
   assertNull(engine.claimOfficial("key-old"));assertEquals(0,f.creates)
  }
 }
 @Test fun closedPendingCheckPreservesSubsequentFreshReleaseAdmission()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed())
  val engine=f.engine();engine.checkStatus("key-old")
  assertEquals(PaymentStage.CLOSED,engine.state.value.record!!.stage)
  assertFalse(engine.state.value.checkoutVisible)
  engine.buy("new-amount","store")
  assertEquals(1,f.probes);assertEquals(listOf("old","old"),f.statusIds);assertEquals(1,f.creates)
  assertTrue(f.store.records.single{it.orderId=="old"}.locallyReleased)
 }
 @Test fun explicitStatusCheckCannotQueryForeignOwnerOrUnknownOrderId()=runBlocking {
  for(record in listOf(closed().copy(userId="foreign"),closed().copy(orderId=null))){
   val f=Fixture();f.login();f.store.records=listOf(record)
   f.engine().checkStatus("key-old")
   assertTrue(f.statusIds.isEmpty());assertEquals(0,f.creates)
  }
 }
 @Test fun unknownOriginalCreationRecoveryKeepsKeyAndRequiresExplicitReadyContinuation()=runBlocking {
  val f=Fixture();f.login()
  f.store.records=listOf(PaymentRecord("original-key","u","old-product","restored",stage=PaymentStage.UNCERTAIN,
   productType="diamond",orderCreateStarted=true,orderCreationSource="payment_service"))
  val engine=f.engine();engine.retry("original-key")
  assertEquals("original-key",engine.state.value.record!!.key)
  assertEquals(PaymentStage.OFFICIAL_READY,engine.state.value.record!!.stage)
  assertTrue(engine.state.value.record!!.officialLaunchRequiresUserAction)
  assertNull(engine.claimOfficial("original-key"))
 }
 @Test fun explicitReadOnlyCheckThenFreshReleaseKeepsOriginalKeyAndNeverStartsAnotherPurchase()=runBlocking {
  val f=Fixture();f.login();f.store.records=listOf(closed().copy(officialResultUnconfirmed=true))
  val engine=f.engine();engine.checkStatus("key-old")
  assertEquals(PaymentStage.CLOSED,engine.state.value.record!!.stage)
  assertTrue(closedOfficialReleaseEvidence(emptyList(),"old-sku"))
  engine.releaseClosedOfficial("key-old",hasStorePurchase=false,querySucceeded=true)
  assertEquals("key-old",engine.state.value.record!!.key)
  assertTrue(f.store.records.single().locallyReleased)
  assertEquals(listOf("old","old"),f.statusIds);assertEquals(0,f.creates);assertNull(engine.claimOfficial("key-old"))
 }
 @Test fun localCatalogZeroAndGoogleDisplayCurrencyDoNotConflictWithMerchantRecoveryQuote()=runBlocking {
  for((source,amount,currency) in listOf(Triple("catalog_quote",0.0,"USD"),Triple("google_play",3.49,"EUR"))){
   val f=Fixture();f.login()
   val original=closed().copy(officialCheckoutReleased=true,quotePrice=amount,quoteCurrency=currency,quoteSource=source)
   f.store.records=listOf(original)
   f.store.prior=listOf(closed().copy(officialCheckoutReleased=true,quotePrice=3.99,quoteSource="catalog_quote"))
   f.recovered=RecoveredPaymentOrder("old","coins-old","pending","account","profile",3.99,"USD","google_play","old-sku")
   val engine=f.engine();engine.buy("new-user-selection","store")
   assertEquals(1,f.creates)
   val preserved=f.store.records.single{it.key=="key-old"}
   assertEquals(amount,preserved.quotePrice!!,0.0);assertEquals(currency,preserved.quoteCurrency);assertEquals(source,preserved.quoteSource)
  }
 }
 @Test fun closedReleaseEvidenceRejectsIncompleteOrHeldPurchasesAndAllowsOnlyKnownOtherSku(){
  assertFalse(closedOfficialReleaseEvidence(null,"old-sku"))
  assertFalse(closedOfficialReleaseEvidence(emptyList(),""))
  for(evidence in listOf(listOf(purchase("old-sku")),listOf(purchase("old-sku",PurchaseState.PURCHASED)),listOf(purchase("")),listOf(purchase("other",PurchaseState.UNSPECIFIED)),listOf(purchase("other",type=BillingProductType.SUBS))))
   assertFalse(closedOfficialReleaseEvidence(evidence,"old-sku"))
  assertTrue(closedOfficialReleaseEvidence(emptyList(),"old-sku"))
  assertTrue(closedOfficialReleaseEvidence(listOf(purchase("other",PurchaseState.PURCHASED)),"old-sku"))
 }
 @Test fun previousEpochReadOnlyCheckAndClosedReleaseCannotBorrowRenewedSameAccountSession()=runBlocking {
  val f=Fixture();f.login();val originalEpoch=f.sessions.current!!.epoch;f.store.records=listOf(closed())
  f.login();assertNotEquals(originalEpoch,f.sessions.current!!.epoch)
  val engine=f.engine()
  engine.checkStatus("key-old",expectedEpoch=originalEpoch)
  engine.releaseClosedOfficial("key-old",false,true,expectedEpoch=originalEpoch)
  assertTrue(f.statusIds.isEmpty());assertFalse(f.store.records.single().locallyReleased)
 }
 @Test fun freshClosedCheckReleaseClearsWaitFlagsButKeepsOriginalQuoteAndPreparationDiagnostics()=runBlocking {
  val f=Fixture();f.login()
  val original=closed().copy(officialResultUnconfirmed=true,officialPurchasePending=true,officialLaunchRequiresUserAction=true,
   quotePrice=0.0,quoteCurrency="USD",quoteSource="catalog_quote",officialPreparationStage="PRODUCT_QUERY",officialPreparationCode=0)
  f.store.records=listOf(original)
  val engine=f.engine();engine.checkStatus("key-old");engine.releaseClosedOfficial("key-old",false,true)
  val released=f.store.records.single()
  assertTrue(released.locallyReleased);assertFalse(released.officialResultUnconfirmed);assertFalse(released.officialPurchasePending)
  assertFalse(released.officialLaunchRequiresUserAction);assertFalse(released.officialUserCancelled)
  assertEquals(original.quotePrice,released.quotePrice);assertEquals(original.quoteCurrency,released.quoteCurrency);assertEquals(original.quoteSource,released.quoteSource)
  assertEquals(original.officialPreparationStage,released.officialPreparationStage);assertEquals(original.officialPreparationCode,released.officialPreparationCode)
  assertEquals("key-old",released.key);assertEquals(0,f.creates)
 }
 @Test fun priorForeignOwnerOrConflictingQuoteCannotBeAdopted()=runBlocking {
  val f=Fixture();f.login();f.store.prior=listOf(closed().copy(userId="other"));f.engine().buy("new","store")
  assertFalse(f.store.records.any{it.orderId=="old"})
  val conflicting=Fixture();conflicting.login();conflicting.store.records=listOf(closed().copy(quoteSource="server_snapshot"));conflicting.store.prior=listOf(closed().copy(quotePrice=99.0,quoteSource="server_snapshot"));conflicting.engine().buy("new","store")
  assertEquals(0,conflicting.creates);assertFalse(conflicting.store.records.single().locallyReleased)
 }
}
