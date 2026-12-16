package yumo.achat.core.payment

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.auth.Session

class PaymentOfficialReceiptTest {
 @Test fun `Play purchased persists awaiting fulfillment before pending lookup`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
  val api=object:PaymentRepository by f.api {
   override suspend fun status(orderId:String,session:Session):PaymentOrderStatus {
    entered.complete(Unit);release.await();return PaymentOrderStatus(orderId,"pending","pending")
   }
  }
  val engine=f.engine(api);engine.buy("coins","main");val key=engine.state.value.record!!.key
  engine.claimOfficial(key)
  val result=async {engine.officialResult(key,false,purchased=true)}
  entered.await()
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,f.store.records.single().stage)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  release.complete(Unit);assertFalse(result.await())
  engine.officialResultUnconfirmed(key)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertNull(engine.state.value.record!!.error)
 }
 @Test fun `Play receipt clears transient unknown and survives pending network late result and restart`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  var engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
  engine.claimOfficial(key);engine.officialResultUnconfirmed(key)
  f.api.queryFailure=true;engine.officialResult(key,false,purchased=true)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
  assertFalse(engine.state.value.record!!.officialPurchasePending)
  assertNull(engine.state.value.record!!.error)
  engine=f.engine();engine.restore();engine.officialResultUnconfirmed(key)
  engine.officialResult(key,true,failed=true);engine.poll(key)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertNull(engine.state.value.record!!.error)
  f.api.queryFailure=false;engine.poll(key);engine.buy("different","main")
  assertEquals(key,engine.state.value.record!!.key);assertEquals(1,f.orders)
  assertFalse(f.tracker.events.any{it.name=="coin_pay_result" && it.values["pay_result"]=="success"})
  f.api.status="paid";f.api.fulfillment="fulfilled";engine.poll(key)
  assertEquals(PaymentStage.SUCCESS,engine.state.value.record!!.stage)
  assertEquals(1,f.tracker.events.count{it.name=="coin_pay_result" && it.values["pay_result"]=="success"})
 }
 @Test fun `receipt evidence cannot update another account original order`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
  engine.claimOfficial(key);f.login("other");engine.restore()
  assertFalse(engine.officialResult(key,false,purchased=true))
  assertNull(engine.state.value.record)
  assertEquals(PaymentStage.OFFICIAL_LAUNCHED,f.store.records.single().stage)
 }
 @Test fun `checkout return after old grace period checks original order without manufacturing unknown`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
  engine.claimOfficial(key);val original=engine.state.value.record!!;f.now+=2_000
  reconcileReturnedOfficialOrder(engine,f.sessions.current!!.epoch,key){f.sessions.current?.epoch}
  assertEquals(PaymentStage.OFFICIAL_LAUNCHED,engine.state.value.record!!.stage)
  assertNull(engine.state.value.record!!.error);assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
  assertEquals(original.key,engine.state.value.record!!.key);assertEquals(1,f.orders)
  assertEquals(1,f.api.initialized.size)
  val statusCalls=f.api.statusCalls
  reconcileReturnedOfficialOrder(engine,"old-epoch",key){f.sessions.current?.epoch}
  assertEquals(statusCalls,f.api.statusCalls)
  engine.officialResult(key,false,purchased=true)
  reconcileReturnedOfficialOrder(engine,f.sessions.current!!.epoch,key){f.sessions.current?.epoch}
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
 }
 @Test fun `exact tracked Play recovery persists receipt while backend is pending or offline`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val original=engine.state.value.record!!
  engine.claimOfficial(original.key);engine.officialResultUnconfirmed(original.key)
  f.api.queryFailure=true;engine.recharge(original.orderId,confirmedStorePurchase=true)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertNull(engine.state.value.record!!.error);assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
  f.api.queryFailure=false;engine.recharge(original.orderId,confirmedStorePurchase=true)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record!!.stage)
  assertFalse(f.tracker.events.any{it.name=="coin_pay_result" && it.values["pay_result"]=="success"});assertEquals(1,f.orders)
 }
 @Test fun `unmatched null legacy or foreign recovered receipt cannot lend evidence to current order`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
  engine.claimOfficial(key);engine.officialResultUnconfirmed(key)
  val before=f.store.records.toList();val statusCalls=f.api.statusCalls
  assertFalse(engine.recharge("other-order",confirmedStorePurchase=true))
  assertFalse(engine.recharge(null,confirmedStorePurchase=true))
  assertEquals(before,f.store.records);assertEquals(statusCalls,f.api.statusCalls)
  f.login("different-user");engine.restore()
  assertFalse(engine.recharge(before.single().orderId,confirmedStorePurchase=true))
  assertEquals(before,f.store.records)
  val legacy=PaymentEngineTest.Fixture();legacy.login();val legacyEngine=legacy.engine();legacyEngine.buy("coins","main")
  val thirdParty=legacyEngine.state.value.record!!
  assertFalse(legacyEngine.recharge(thirdParty.orderId,confirmedStorePurchase=true))
  assertEquals(PaymentStage.CHECKOUT,legacyEngine.state.value.record!!.stage)
 }
 @Test fun `lifecycle checks never mutate or query a prepared unlaunched order`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val before=engine.state.value.record!!
  val queries=f.api.statusCalls
  reconcileReturnedOfficialOrder(engine,f.sessions.current!!.epoch,before.key){f.sessions.current?.epoch}
  assertEquals(queries,f.api.statusCalls)
  assertEquals(before,engine.state.value.record)
  assertNotNull(engine.claimOfficial(before.key))
 }
 @Test fun `late callback for recovered older receipt cannot replace another visible checkout`()=runBlocking {
  val f=PaymentEngineTest.Fixture();f.login();f.api.official=true
  val engine=f.engine();engine.buy("coins","main");val original=engine.state.value.record!!
  engine.claimOfficial(original.key);engine.officialResult(original.key,false,consumed=true)
  engine.buy("different","main");val visible=engine.state.value.record!!
  assertNotEquals(original.key,visible.key)
  engine.recharge(original.orderId,confirmedStorePurchase=true)
  assertEquals(visible.key,engine.state.value.record!!.key)
  assertEquals(PaymentStage.AWAITING_FULFILLMENT,f.store.records.single{it.key==original.key}.stage)
  engine.officialResult(original.key,true,userCancelled=true)
  assertEquals(visible.key,engine.state.value.record!!.key)
  assertEquals(PaymentStage.OFFICIAL_READY,engine.state.value.record!!.stage)
 }
}
