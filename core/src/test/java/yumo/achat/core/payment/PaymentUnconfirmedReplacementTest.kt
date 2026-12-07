package yumo.achat.core.payment
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
class PaymentUnconfirmedReplacementTest {
 @Test fun initializationTransportOrChannelFailureBeforeCheckoutDoesNotLockAmount()=runBlocking {
  for(failure in listOf(java.io.IOException("offline"),PaymentFailure.Http(503,"PAYMENT_CHANNEL_UNAVAILABLE"),PaymentFailure.Http(404,"ORDER_NOT_FOUND"))) {
   val f=PaymentEngineTest.Fixture();f.login();f.api.initializeFailure=failure
   val engine=f.engine();engine.buy("coins","main");val old=engine.state.value.record!!
   assertEquals(PaymentStage.INITIALIZING,old.stage);assertNull(old.initialized)
   assertTrue(allowsUnconfirmedPaymentReplacement(engine.state.value))
   engine.buy("other","main");assertEquals(2,f.orders)
   assertEquals("other",engine.state.value.record!!.productId)
   assertTrue(f.store.records.single{it.key==old.key}.selectionReleased)
  }
 }
 @Test fun dismissedThirdPartyCanSwitchAndRestoredReadyNeedsNoErrorString()=runBlocking {
  for(stage in listOf(PaymentStage.CLOSED,PaymentStage.TIMED_OUT,PaymentStage.OFFICIAL_READY)) {
   val f=PaymentEngineTest.Fixture();f.login();f.api.official=stage==PaymentStage.OFFICIAL_READY
   val engine=f.engine();engine.buy("coins","main");val old=engine.state.value.record!!
   f.store.records=f.store.records.map{it.copy(stage=stage,officialLaunchRequiresUserAction=stage==PaymentStage.OFFICIAL_READY)}
   val restored=f.engine();restored.restore()
   restored.buy("other","main")
   assertEquals("stage=$stage",2,f.orders)
   assertEquals("other",restored.state.value.record!!.productId)
   assertTrue(f.store.records.single{it.key==old.key}.selectionReleased)
  }
 }
 @Test fun `different amount starts fresh order and late old success cannot replace it`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val old=engine.state.value.record!!
  engine.claimOfficial(old.key);engine.officialResultUnconfirmed(old.key)
  engine.buy("other","main")
  assertEquals(2,f.orders);val newer=engine.state.value.record!!
  assertEquals("other",newer.productId);assertNotEquals(old.key,newer.key)
  assertTrue(f.store.records.first{it.key==old.key}.unresolved)
  f.api.status="paid";f.api.fulfillment="fulfilled";engine.recharge(old.orderId)
  assertEquals(newer.key,engine.state.value.record!!.key)
  val restarted=f.engine();restarted.restore()
  assertEquals(newer.key,restarted.state.value.record!!.key)
 }
 @Test fun `cold start clears old unknown binding and allows fresh same amount`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  var engine=f.engine();engine.buy("coins","main");val old=engine.state.value.record!!
  engine.claimOfficial(old.key);engine.officialResultUnconfirmed(old.key)
  engine=f.engine();engine.restore();assertNull(engine.state.value.record)
  engine.buy("coins","main")
  assertEquals(2,f.orders);assertNotEquals(old.key,engine.state.value.record!!.key)
  assertTrue(f.store.records.first{it.key==old.key}.unresolved)
 }
 @Test fun `switching amount detaches foreground key and server recovery cannot rebind it`() = runBlocking {
  val f = PaymentEngineTest.Fixture(); f.login(); f.api.official = true
  val engine = f.engine(); engine.buy("coins", "main")
  val old = engine.state.value.record!!
  engine.claimOfficial(old.key); engine.officialResultUnconfirmed(old.key)

  assertTrue(engine.releaseUnconfirmedSelection(old.key, f.sessions.current!!.epoch))
  assertNull(engine.state.value.record)
  f.api.recovered = RecoveredPaymentOrder(
   old.orderId!!, old.productId, "pending", "account-hash", "profile-hash",
   1.99, "USD", "google_play", old.initialized!!.sdkParams!!.productId,
  )
  engine.buy("other", "main")
  assertEquals(2, f.orders)
  val newer = engine.state.value.record!!
  assertEquals("other", newer.productId)
  assertNotEquals(old.key, newer.key)

  f.api.status = "paid"; f.api.fulfillment = "fulfilled"
  assertTrue(engine.pollReleasedOrders())
  assertEquals(newer.key, engine.state.value.record!!.key)
  assertEquals(PaymentStage.SUCCESS, f.store.records.single { it.key == old.key }.stage)
  assertFalse(engine.pollReleasedOrders())
 }
 @Test fun `real pending and purchased orders retain their live confirmation operation`()=runBlocking {
  for(purchased in listOf(false,true)) {
   val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
   val engine=f.engine();engine.buy("coins","main");val old=engine.state.value.record!!
   engine.claimOfficial(old.key);engine.officialResult(old.key,false,purchased=purchased,pendingStorePurchase=!purchased)
   engine.buy("other","main");assertEquals(1,f.orders);assertEquals(old.key,engine.state.value.record!!.key)
  }
 }
}
