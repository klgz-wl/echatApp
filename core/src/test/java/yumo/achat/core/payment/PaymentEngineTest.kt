package yumo.achat.core.payment

import yumo.achat.core.auth.*
import yumo.achat.core.network.AuthResponse
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import yumo.achat.core.wallet.CoinProduct

class PaymentEngineTest {
    private fun walletIncome(orderId: String, userId: String, amount: Int = 125) =
        yumo.achat.core.backend.WalletTransaction("tx", "income", amount, null, "purchase", "old", 999,
            orderId, "payment_order", userId = userId)

    @Test fun `exact wallet income enriches legacy quantity before fulfilled success only`() = runBlocking {
        val f = Fixture(); f.login(); var engine = f.engine()
        engine.buy("coins", "store")
        val record = f.store.records.single()
        val row = walletIncome(record.orderId!!, record.userId)
        engine.reconcileWalletQuantities(listOf(row), complete = true)
        assertEquals(125L, f.store.records.single().originalCoinAmount)
        assertNotEquals(PaymentStage.SUCCESS, f.store.records.single().stage)
        assertFalse(f.tracker.events.any { it.values["pay_result"] == "success" })
        engine = f.engine(); engine.restore()
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"; engine.poll(record.key)
        assertEquals(125L, f.store.records.single().fulfilledCoinAmount)
        val count = f.tracker.events.size
        engine.reconcileWalletQuantities(listOf(row.copy(amount = 500)), complete = true)
        assertEquals(125L, f.store.records.single().fulfilledCoinAmount)
        assertEquals(count, f.tracker.events.size)
    }

    @Test fun `wallet enrichment rejects partial foreign signed ambiguous and already successful facts`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine(); engine.buy("coins", "store")
        val record = f.store.records.single(); val row = walletIncome(record.orderId!!, record.userId)
        engine.reconcileWalletQuantities(listOf(row), complete = false)
        listOf(
            listOf(row.copy(userId = "foreign")), listOf(row.copy(amount = -125)),
            listOf(row.copy(amount = 0)), listOf(row.copy(type = "expense")),
            listOf(row.copy(category = "reward")), listOf(row, row.copy(id = "another")),
        ).forEach { engine.reconcileWalletQuantities(it, complete = true) }
        assertNull(f.store.records.single().originalCoinAmount)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"; engine.poll(record.key)
        val success = f.store.records.single()
        val count = f.tracker.events.size
        engine.reconcileWalletQuantities(listOf(row), complete = true)
        assertEquals(success, f.store.records.single())
        assertEquals(count, f.tracker.events.size)
    }

    @Test fun `original eligible coin quantity survives catalog changes retry restart and repeated fulfillment`() = runBlocking {
        val f = Fixture(); f.login()
        var engine = f.engine()
        val original = CoinProduct("coins", "diamond", "Coins", 2.99, coins = 100,
            bonus = 10, firstBuyPromotion = true, firstBuyBonus = 80, originalPrice = 2.99)
        engine.buy("coins", "store", original)
        val key = engine.state.value.record!!.key
        assertEquals(180L, f.store.records.single().originalCoinAmount)
        val originalRecord = f.store.records.single()
        engine.reconcileWalletQuantities(listOf(walletIncome(originalRecord.orderId!!, originalRecord.userId, 999)), complete = true)
        assertEquals(180L, f.store.records.single().originalCoinAmount)
        assertNull(f.store.records.single().fulfilledCoinAmount)
        engine.buy("coins", "store", original.copy(coins = 900, firstBuyPromotion = false))
        assertEquals(180L, f.store.records.single().originalCoinAmount)
        engine = f.engine(); engine.restore()
        f.api.status = "paid"; engine.poll(key)
        assertNull(f.store.records.single().fulfilledCoinAmount)
        assertFalse(f.tracker.events.any { it.values.containsKey("coin_amount") })
        f.api.fulfillment = "fulfilled"; engine.poll(key); engine.poll(key); engine.restore()
        assertEquals(180L, f.store.records.single().fulfilledCoinAmount)
        val success = f.tracker.events.filter { it.name == "coin_pay_result" && it.values["pay_result"] == "success" }
        assertEquals(1, success.size)
        assertEquals(180L, success.single().values["coin_amount"])
    }

    @Test fun `legacy order without quantity never borrows selected catalog on reconciliation`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        engine.buy("coins", "store")
        val key = engine.state.value.record!!.key
        engine.buy("coins", "store", CoinProduct("coins", "diamond", "Coins", 2.99, coins = 100, bonus = 10))
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"; engine.poll(key)
        assertNull(f.store.records.single().originalCoinAmount)
        assertNull(f.store.records.single().fulfilledCoinAmount)
        assertFalse(f.tracker.events.single { it.name == "coin_pay_result" && it.values["pay_result"] == "success" }.values.containsKey("coin_amount"))
    }

    @Test fun `real Play pending is not reclassified as a missing callback`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        var engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        engine.officialResult(key, cancelledOrUnavailable = false, pendingStorePurchase = true)
        engine.officialResultUnconfirmed(key)
        assertTrue(engine.state.value.record!!.officialPurchasePending)
        assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
        assertNull(engine.state.value.record!!.error)
        engine = f.engine(); engine.restore(); engine.officialResultUnconfirmed(key)
        assertTrue(engine.state.value.record!!.officialPurchasePending)
        assertFalse(engine.state.value.record!!.officialResultUnconfirmed)
    }
    @Test fun `unknown official callback stays checkable across pending polls and restart`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        var engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        engine.officialResultUnconfirmed(key)
        engine.poll(key)
        assertEquals(PaymentStage.UNCERTAIN, engine.state.value.record?.stage)
        assertEquals("payment_unconfirmed", engine.state.value.record?.error)
        assertTrue(engine.state.value.record!!.unresolved)
        engine = f.engine(); engine.restore(); engine.poll(key)
        assertNull(engine.state.value.record)
        assertEquals("payment_unconfirmed", f.store.records.single().error)
        assertTrue(f.store.records.single().selectionReleased)
        assertEquals(1, f.orders)
        engine.officialResult(key, cancelledOrUnavailable = true, userCancelled = true)
        assertTrue(f.store.records.single().locallyReleased)
        assertNull(engine.state.value.record)
    }
    @Test fun `unknown result never downgrades fulfillment`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.api.status = "paid"; engine.poll(key)
        engine.officialResultUnconfirmed(key)
        assertEquals(PaymentStage.AWAITING_FULFILLMENT, engine.state.value.record?.stage)
        f.api.fulfillment = "fulfilled"; engine.poll(key)
        engine.officialResultUnconfirmed(key)
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
    }
    @Test fun `business create forwards frozen context and keeps it across restoration`() = runBlocking {
        val f = Fixture(); f.login()
        var sent: Map<String, String>? = null
        val factory = object : PaymentOrderFactory {
            override val creationSource = "business"
            override suspend fun create(productId: String, requestId: String, session: Session): PaymentBusinessOrder = error("unexpected legacy create")
            override suspend fun createWithContext(productId: String, requestId: String, trigger: String, session: Session, context: Map<String, String>?): PaymentBusinessOrder {
                assertEquals("live_room", trigger)
                sent = context
                return PaymentBusinessOrder("order", "user", "order")
            }
        }
        fun engine() = PaymentEngine(f.store, f.api, factory, f.sessions,
            PaymentEventSink { _, _, _, _, _ -> }, PaymentClock { f.now }, f.config)
        val context = mutableMapOf("room_id" to "original-room")
        engine().buy("coins", "live_room", triggerContext = context)
        context["room_id"] = "another-room"
        assertEquals("original-room", sent?.get("room_id"))
        engine().restore()
        assertEquals("original-room", f.store.records.single().orderTriggerContext?.get("room_id"))
    }

    @Test fun `unknown business create is not automatically repeated on retry or restart`() = runBlocking {
        val f = Fixture(); f.login()
        var creates = 0
        val factory = object : PaymentOrderFactory {
            override val creationSource = "business"
            override suspend fun create(productId: String, requestId: String, session: Session): PaymentBusinessOrder = error("legacy create called")
            override suspend fun createBusiness(productId: String, requestId: String, trigger: String, session: Session): PaymentBusinessOrder {
                creates++
                assertEquals("business", f.store.records.single().orderCreationSource)
                assertTrue(f.store.records.single().orderCreateStarted)
                throw java.io.IOException("response lost")
            }
        }
        fun engine() = PaymentEngine(f.store, f.api, factory, f.sessions,
            PaymentEventSink { _, _, _, _, _ -> }, PaymentClock { f.now }, f.config)
        var engine = engine()
        engine.buy("coins", "profile")
        val key = engine.state.value.record!!.key
        assertEquals(PaymentStage.UNCERTAIN, engine.state.value.record!!.stage)
        engine.retry(key)
        engine = engine(); engine.restore(); engine.retry(key)
        assertEquals(1, creates)
        assertNull(engine.state.value.record)
        assertNull(f.store.records.single().orderId)
        assertEquals(PaymentStage.UNCERTAIN, f.store.records.single().stage)
        assertTrue(f.store.records.single().selectionReleased)
    }
    @Test fun `lost create response restores durable intent and retries original product`() = runBlocking {
        val f = Fixture(); f.login(); f.createFailure = true
        var engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        assertTrue(engine.state.value.record!!.unresolved)
        engine = f.engine(); engine.restore()
        assertEquals(key, engine.state.value.record?.key)
        f.createFailure = false; engine.buy("other", "main")
        assertEquals(key, engine.state.value.record?.key)
        assertEquals("coins", engine.state.value.record?.productId)
        assertNotNull(engine.state.value.record?.initialized)
    }

    @Test fun `initialization 409 retries the known order without a replacement`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(409, "PAYMENT_INITIALIZATION_IN_PROGRESS")
        engine.buy("coins", "main"); val key = engine.state.value.record!!.key
        f.api.initializeFailure = null; engine.retry(key)
        assertEquals(1, f.orders)
        assertEquals(listOf("order-1", "order-1"), f.api.initialized)
        assertTrue(engine.state.value.checkoutVisible)
    }

    @Test fun `offline close survives restart in ledger and fresh same amount uses new checkout`() = runBlocking {
        val f = Fixture(); f.login(); var engine = f.engine(); engine.buy("coins", "main")
        val old = engine.state.value.record!!; engine.opened(old.key)
        f.api.queryFailure = true; engine.close(old.key)
        assertFalse(engine.state.value.checkoutVisible)
        assertTrue(engine.state.value.record!!.unresolved)
        engine = f.engine(); engine.restore()
        assertNull(engine.state.value.record)
        assertTrue(f.store.records.single().selectionReleased)
        assertEquals(PaymentStage.CLOSED, f.store.records.single().stage)
        f.api.queryFailure = false; engine.buy("coins", "main")
        val current = engine.state.value.record!!
        assertEquals(2, f.orders)
        assertNotEquals(old.key, current.key)
        assertNotEquals(old.orderId, current.orderId)
        assertTrue(engine.state.value.checkoutVisible)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.recharge(old.orderId); engine.recharge(old.orderId)
        assertEquals(current.key, engine.state.value.record!!.key)
        assertEquals(PaymentStage.SUCCESS, f.store.records.single { it.key == old.key }.stage)
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }

    @Test fun `checkout query transport failure retains usable visible state`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key; engine.opened(key)
        f.api.queryFailure = true; engine.poll(key)
        assertEquals(PaymentStage.CHECKOUT, engine.state.value.record?.stage)
        assertEquals("network_error", engine.state.value.record?.error)
        assertTrue(engine.state.value.checkoutVisible)
    }

    @Test fun `server expiration applies before opened timestamp exists`() = runBlocking {
        val f = Fixture(); f.login(); f.api.checkoutExpiresAt = paymentTimestamp(f.now + 1000)
        val engine = f.engine(); engine.buy("coins", "main")
        val record = engine.state.value.record!!
        assertNull(record.openedAt)
        assertEquals(f.now + 1000, record.deadline)
        f.now += 1000; assertTrue(record.expired(f.now))
    }

    @Test fun `late official callback recognizes durable success after presentation was acknowledged`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.poll(key); engine.shown(key); engine.acknowledge(key)
        assertNull(engine.state.value.record)

        assertEquals(true, engine.officialResult(key, cancelledOrUnavailable = false))
        assertNull(engine.state.value.record)
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }

    @Test fun `official reconciliation survives local deadline and restores historical timeout`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        var engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.now += 600_001
        engine.poll(key)
        assertEquals(PaymentStage.OFFICIAL_LAUNCHED, engine.state.value.record?.stage)

        f.store.records = f.store.records.map { it.copy(stage = PaymentStage.TIMED_OUT) }
        engine = f.engine(); engine.restore()
        assertNull(engine.state.value.record)
        val historical = f.store.records.single { it.key == key }
        assertTrue(historical.selectionReleased)
        assertTrue(historical.officialResultUnconfirmed)
        assertEquals(PaymentStage.UNCERTAIN, historical.stage)
        assertEquals("payment_unconfirmed", historical.error)
        engine.buy("other", "main")
        val currentKey = engine.state.value.record!!.key
        assertNotEquals(key, currentKey)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        assertTrue(engine.pollReleasedOrders())
        assertEquals(PaymentStage.SUCCESS, f.store.records.single { it.key == key }.stage)
        assertEquals(currentKey, engine.state.value.record!!.key)
        assertFalse(engine.pollReleasedOrders())
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }

    @Test fun `official accepted order is reused after status failure`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.api.queryFailure = true; engine.poll(key)
        f.api.queryFailure = false; f.api.status = "paid"; f.api.fulfillment = "fulfilled"

        engine.buy("other-pack", "main")

        assertEquals(1, f.orders)
        assertEquals(key, engine.state.value.record?.key)
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
    }

    @Test fun `official return reconciles an already fulfilled order without waiting for another notification`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"

        engine.officialResult(key, cancelledOrUnavailable = false)

        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
        assertEquals(1, f.orders)
    }

    @Test fun `official status recovers automatically after a temporary query failure and restart`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        var engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.claimOfficial(key)
        f.api.queryFailure = true
        engine.poll(key)
        engine = f.engine(); engine.restore()
        assertTrue(shouldAutoPollPayment(engine.state.value.record))

        f.api.queryFailure = false; f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.poll(key)

        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
        assertEquals(1, f.orders)
    }

    class Store : PaymentStorage { var records = emptyList<PaymentRecord>(); override suspend fun read() = records; override suspend fun write(records: List<PaymentRecord>) { this.records = records } }
    class Api : PaymentRepository {
        var recovered: RecoveredPaymentOrder? = null
        var recoverFailure: Exception? = null
        var recoverCalls = 0
        val recoverProducts = mutableListOf<String>()
        var statusCalls = 0
        override suspend fun recover(productId: String, session: Session): RecoveredPaymentOrder? {
            recoverCalls++
            recoverProducts += productId
            recoverFailure?.let { throw it }
            return recovered?.bindAuthenticatedOwner(session.userId)
        }
        override suspend fun createOrder(productId: String, requestId: String, session: Session) = error("Engine uses injected factory")
        override suspend fun close(orderId: String, session: Session) = status(orderId, session)
        var official = false; var initializeFailure: Exception? = null; var queryFailure = false
        var checkoutExpiresAt = "2099-01-01T00:00:00Z"
        var openMode = "webview"
        var status = "pending"; var fulfillment = "pending"; var failureReason: String? = null; var initialized = mutableListOf<String>()
        override suspend fun initialize(orderId: String, session: Session): InitializedPayment {
            initialized += orderId; initializeFailure?.let { throw it }
            return if (official) InitializedPayment(orderId, "official", "google_play", "sdk", PaymentSdkParams("server-sku"))
            else InitializedPayment(orderId, "third_party", "channel", openMode, paymentUrl="https://pay.example/checkout", expiresAt=checkoutExpiresAt)
        }
        override suspend fun status(orderId: String, session: Session): PaymentOrderStatus {
            statusCalls++
            if (queryFailure) throw java.io.IOException()
            return PaymentOrderStatus(orderId, status, fulfillment, failureReason)
        }
        override suspend fun event(orderId: String, event: PaymentClientEvent, session: Session) { }
    }
    class Fixture {
        val store = Store(); val api = Api(); val sessions = SessionCoordinator(MemoryStorage())
        var now = 1_000_000L; var orders = 0; var createFailure = false
        val requestKeys = mutableListOf<String>()
        val serverOrders = mutableMapOf<String, String>()
        val events = mutableListOf<String>()
        val tracker = yumo.achat.core.analytics.RecordingTracker()
        val config = PaymentConfiguration("https://test.example/", "test", 10, 600, 3000, 100, 3, 5000)
        fun engine(repository: PaymentRepository = api) = PaymentEngine(store, repository, PaymentOrderFactory { productId, key, _ ->
            assertEquals(productId, store.records.single { it.key == key }.productId)
            requestKeys += key
            val orderId = serverOrders.getOrPut(key) { "order-${++orders}" }
            if(createFailure) throw java.io.IOException()
            PaymentBusinessOrder(orderId, "account-hash", "profile-hash")
        }, sessions,
            PaymentEventSink { _, type, _, _, _ -> events += type }, PaymentClock { now }, config, tracker)
        suspend fun login(id: String = "user") { sessions.saveLogin(AuthResponse("token", "refresh", id)) }
    }
    @Test fun `第三方已支付待发币不记成功且完成后订单报价只记一次收入`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        engine.buy("coins", "generation", CoinProduct("coins", "coin", "Coins", 9.99, originalPrice = 2.99)); val key = engine.state.value.record!!.key
        engine.opened(key); engine.opened(key)
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_start" })
        f.api.status = "paid"; engine.poll(key)
        assertFalse(f.tracker.events.any { it.values["pay_result"] == "success" })
        assertTrue(f.tracker.events.any { it.name == "coin_pay_result" && it.values["pay_result"] == "pending" })
        assertFalse(f.tracker.events.any { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
        f.api.fulfillment = "fulfilled"; engine.poll(key); engine.poll(key); engine.restore()
        val successes = f.tracker.events.filter { it.values["pay_result"] == "success" }
        assertEquals(listOf("coin_pay_result"), successes.map { it.name })
        val purchase = successes.single { it.name == "coin_pay_result" && it.values["pay_result"] == "success" }
        assertEquals("coins", purchase.values["package_id"])
        assertEquals("generation", purchase.values["source"])
        assertEquals(2.99, purchase.values["price"])
        assertEquals("USD", purchase.values["currency"])
        assertEquals(2.99, f.store.records.single().quotePrice)
        assertFalse(f.tracker.events.any { it.name.startsWith("purchase_client") })
    }
    @Test fun `第三方重启后沿用建单报价且目录改价不影响原订单`() = runBlocking {
        val f = Fixture(); f.login(); var engine = f.engine()
        var catalog = CoinProduct("coins", "coin", "Coins", 9.99, originalPrice = 2.99)
        engine.buy("coins", "store", catalog)
        val key = engine.state.value.record!!.key
        catalog = catalog.copy(originalPrice = 19.99)
        assertEquals(19.99, catalog.displayPrice)
        engine = f.engine(); engine.restore()
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.poll(key); engine.poll(key)
        assertEquals(2.99, f.tracker.events.single { it.name == "coin_pay_result" && it.values["pay_result"] == "success" }.values["price"])
        assertEquals(2.99, f.store.records.single().quotePrice)
    }
    @Test fun `服务端取消订单单独记录取消不记交易失败`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        engine.buy("coins", "home_balance"); val key = engine.state.value.record!!.key
        engine.opened(key); f.api.status = "cancelled"; engine.poll(key)
        assertFalse(f.tracker.events.any { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }
    @Test fun `关闭与轮询超时埋点不是交易失败`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        engine.buy("coins", "home_balance"); val key = engine.state.value.record!!.key
        engine.opened(key); engine.close(key)
        assertFalse(f.tracker.events.any { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
        val timeout = Fixture(); timeout.login(); val waiting = timeout.engine()
        waiting.buy("coins", "home_balance"); val timeoutKey = waiting.state.value.record!!.key
        waiting.opened(timeoutKey); timeout.now += 600_001; waiting.poll(timeoutKey)
        assertTrue(timeout.events.contains("timeout_cancel"))
        assertFalse(timeout.tracker.events.any { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }
    @Test fun `外部浏览器超时也记录超时取消`() = runBlocking {
        val f = Fixture(); f.login(); f.api.openMode = "external_browser"; val engine = f.engine()
        engine.buy("coins", "home_balance"); val key = engine.state.value.record!!.key
        engine.opened(key)

        f.now += 600_001
        engine.poll(key)

        assertTrue(f.events.contains("timeout_cancel"))
        assertEquals(PaymentStage.TIMED_OUT, engine.state.value.record?.stage)
    }
    @Test fun `关闭第三方支付时按关闭结果区分用户取消和关闭时成功`() = runBlocking {
        val cancelled = Fixture(); cancelled.login(); val cancelEngine = cancelled.engine()
        cancelEngine.buy("coins", "home_balance"); val cancelKey = cancelEngine.state.value.record!!.key
        cancelEngine.opened(cancelKey); cancelEngine.close(cancelKey)
        assertTrue(cancelled.events.contains("user_cancel"))
        assertFalse(cancelled.events.contains("paid_while_open"))

        val paid = Fixture(); paid.login(); val paidEngine = paid.engine()
        paidEngine.buy("coins", "home_balance"); val paidKey = paidEngine.state.value.record!!.key
        paidEngine.opened(paidKey)
        paid.api.status = "paid"; paid.api.fulfillment = "fulfilled"
        paidEngine.close(paidKey)
        assertTrue(paid.events.contains("paid_on_close"))
        assertFalse(paid.events.contains("paid_while_open"))
    }
    @Test fun `外部浏览器回前台关闭入口按关闭结果归类`() = runBlocking {
        val f = Fixture(); f.login(); f.api.openMode = "external_browser"; val engine = f.engine()
        engine.buy("coins", "home_balance"); val key = engine.state.value.record!!.key
        engine.opened(key)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"

        engine.close(key)

        assertTrue(f.events.contains("paid_on_close"))
        assertFalse(f.events.contains("paid_while_open"))
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
    }
    @Test fun `三方页面加载事件保留页面URL和HTML摘要`() = runBlocking {
        val f = Fixture(); f.login()
        var captured: PaymentClientEventDetails? = null
        val engine = PaymentEngine(f.store, f.api, PaymentOrderFactory { _, _, _ ->
            f.orders++; PaymentBusinessOrder("order-${f.orders}")
        }, f.sessions, PaymentEventSink { _, type, _, _, details ->
            if (type == "page_loaded") captured = details
        }, PaymentClock { f.now }, f.config, f.tracker)

        engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        engine.opened(key)
        engine.pageEvent(
            key,
            "page_loaded",
            PaymentClientEventDetails(url = "https://checkout.example/pay", htmlExcerpt = "<html>ERR</html>"),
        )

        assertEquals("https://checkout.example/pay", captured?.url)
        assertEquals("<html>ERR</html>", captured?.htmlExcerpt)
    }
    @Test fun `每次支付失败发送一次提示且恢复历史订单不重放`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        val notices = mutableListOf<String>()
        var collector = launch(start = CoroutineStart.UNDISPATCHED) { engine.failureEvents.collect { notices += it } }
        try {
            for (status in listOf(401, 403, 503)) {
                f.api.initializeFailure = PaymentFailure.Http(status, null)
                engine.buy("coins", "main"); yield()
            }
            assertEquals(3, notices.size)
            assertTrue(notices.all { it == f.sessions.current!!.epoch })
            assertEquals(2, f.orders)
            engine.restore(); yield(); assertEquals(3, notices.size)
            collector.cancelAndJoin()
            collector = launch(start = CoroutineStart.UNDISPATCHED) { engine.failureEvents.collect { notices += it } }
            yield(); assertEquals(3, notices.size)
            f.api.initializeFailure = null
            engine.buy("coins", "main"); yield(); assertEquals(3, notices.size)
        } finally { collector.cancelAndJoin() }
    }
    @Test fun `官方失败提示但主动取消和等待支付不提示失败`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true; val engine = f.engine()
        val notices = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { engine.failureEvents.collect { notices += it } }
        try {
            engine.buy("coins", "main"); val key = engine.state.value.record!!.key
            engine.claimOfficial(key); engine.officialResult(key, true); yield()
            assertTrue(notices.isEmpty())
            engine.buy("coins", "main"); engine.claimOfficial(key); engine.officialResult(key, false); yield()
            assertTrue(notices.isEmpty())
            engine.officialResult(key, true, failed = true); yield()
            assertEquals(1, notices.size)
            engine.restore(); yield(); assertEquals(1, notices.size)
        } finally { collector.cancelAndJoin() }
    }
    @Test fun `收银台加载和真实失败提示而查询未知不误报支付失败`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        val notices = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { engine.failureEvents.collect { notices += it } }
        try {
            engine.buy("coins", "main"); val key = engine.state.value.record!!.key
            engine.opened(key); engine.pageEvent(key, "page_load_error"); yield()
            assertEquals(1, notices.size)
            f.api.queryFailure = true; engine.poll(key); engine.poll(key); yield()
            assertEquals(1, notices.size)
            f.api.queryFailure = false; f.api.status = "failed"
            engine.poll(key); yield(); engine.poll(key); yield()
            assertEquals(2, notices.size)
        } finally { collector.cancelAndJoin() }
    }
    @Test fun `旧账号请求失败不向新账号发送提示`() = runBlocking {
        val f = Fixture(); f.login()
        val api = object : PaymentRepository by f.api {
            override suspend fun initialize(orderId: String, session: Session): InitializedPayment {
                f.login("other")
                throw PaymentFailure.Http(403, "payment order forbidden")
            }
        }
        val engine = PaymentEngine(f.store, api, PaymentOrderFactory { _, _, _ -> PaymentBusinessOrder("order") }, f.sessions,
            PaymentEventSink { _, _, _, _, _ -> }, PaymentClock { f.now }, f.config)
        val notices = mutableListOf<String>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) { engine.failureEvents.collect { notices += it } }
        try {
            engine.buy("coins", "main"); yield()
            assertTrue(notices.isEmpty())
            assertEquals("other", f.sessions.current!!.userId)
        } finally { collector.cancelAndJoin() }
    }
    @Test fun `先完成建单再初始化且只能按初始化结果进入支付`() = runBlocking {
        for (channel in listOf("official", "third_party", "failure")) {
            val f = Fixture(); f.login()
            val calls = mutableListOf<String>()
            val orderStarted = CompletableDeferred<Unit>(); val orderReady = CompletableDeferred<Unit>()
            val initStarted = CompletableDeferred<Unit>(); val initReady = CompletableDeferred<Unit>()
            val api = object : PaymentRepository by f.api {
                override suspend fun initialize(orderId: String, session: Session): InitializedPayment {
                    calls += "initialize:$orderId"; initStarted.complete(Unit); initReady.await()
                    if (channel == "failure") throw PaymentFailure.Http(503, "PAYMENT_CHANNEL_UNAVAILABLE")
                    f.api.official = channel == "official"
                    return f.api.initialize(orderId, session)
                }
            }
            val engine = PaymentEngine(f.store, api, PaymentOrderFactory { _, _, _ ->
                calls += "create"; orderStarted.complete(Unit); orderReady.await(); PaymentBusinessOrder("server-order")
            }, f.sessions, PaymentEventSink { _, _, _, _, _ -> }, PaymentClock { f.now }, f.config)
            val buying = launch { engine.buy("coins", "main") }
            orderStarted.await()
            assertEquals(listOf("create"), calls)
            assertEquals(PaymentStage.CREATING, engine.state.value.record?.stage)
            assertFalse(engine.state.value.checkoutVisible)
            orderReady.complete(Unit); initStarted.await()
            assertEquals(listOf("create", "initialize:server-order"), calls)
            assertEquals(PaymentStage.INITIALIZING, engine.state.value.record?.stage)
            assertFalse(engine.state.value.checkoutVisible)
            initReady.complete(Unit); buying.join()
            val record = engine.state.value.record!!
            if (channel == "official") {
                assertEquals("server-sku", engine.claimOfficial(record.key)?.initialized?.sdkParams?.productId)
                assertFalse(engine.state.value.checkoutVisible)
            } else {
                assertNull(engine.claimOfficial(record.key))
                assertEquals(channel == "third_party", engine.state.value.checkoutVisible)
            }
            assertEquals(1, calls.count { it == "create" })
        }
    }
    @Test fun `初始化失败后再次购买复用业务单且第三方不依赖Play`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(409,"PAYMENT_INITIALIZATION_IN_PROGRESS")
        engine.buy("coins", "generation"); f.api.initializeFailure = null
        engine.buy("coins", "generation")
        assertEquals(1,f.orders); assertEquals(listOf("order-1","order-1"),f.api.initialized)
        assertTrue(engine.state.value.checkoutVisible)
    }
    @Test fun `带错误的未决旧单不拦截新商品购买`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.store.records = listOf(
            PaymentRecord(
                key = "old",
                userId = "user",
                productId = "coins_100",
                source = "main",
                orderId = "old-order",
                stage = PaymentStage.OFFICIAL_CONSUMED,
                error = "payment_channel_unavailable",
            ),
        )

        engine.buy("coins_200", "main")

        assertEquals(1, f.orders)
        assertEquals("coins_200", engine.state.value.record?.productId)
        assertEquals(listOf("order-1"), f.api.initialized)
    }
    @Test fun `初始化返回已过期收银台时不暴露支付页面`() = runBlocking {
        val f = Fixture(); f.login(); f.now = paymentTime("2026-09-24T12:00:00Z")!!
        f.api.checkoutExpiresAt = "2026-09-24T11:59:59Z"
        val engine = f.engine()

        engine.buy("coins", "main")

        assertEquals(1, f.orders)
        assertEquals(PaymentStage.TIMED_OUT, engine.state.value.record?.stage)
        assertEquals("timeout", engine.state.value.record?.error)
        assertFalse(engine.state.value.checkoutVisible)
    }
    @Test fun `403停止旧单仅下一次主动购买才创建新单`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(403, "payment order forbidden")
        engine.buy("coins", "main")
        val rejected = engine.state.value.record!!
        assertEquals(PaymentStage.ACCESS_DENIED, rejected.stage)
        assertEquals("payment_order_forbidden", rejected.error)
        assertEquals(1, f.orders)
        assertFalse(engine.state.value.checkoutVisible)
        assertNotNull(f.sessions.current)
        engine.retry(rejected.key)
        assertEquals(listOf("order-1"), f.api.initialized)
        f.api.initializeFailure = null
        engine.buy("coins", "main")
        assertEquals(2, f.orders)
        assertEquals(listOf("order-1", "order-2"), f.api.initialized)
        assertEquals(rejected, f.store.records.first { it.key == rejected.key })
        assertTrue(engine.state.value.checkoutVisible)
    }
    @Test fun `升级保留被拒绝旧单并迁移恢复策略但不自动发起购买`() = runBlocking {
        val f = Fixture(); f.login()
        val old = PaymentRecord("legacy", f.sessions.current!!.userId, "coins", "main", orderId = "legacy-order",
            stage = PaymentStage.INITIALIZING, error = "payment_order_forbidden")
        f.store.records = listOf(old)
        var engine = f.engine(); engine.restore()
        assertEquals(0, f.orders)
        assertTrue(f.api.initialized.isEmpty())
        assertEquals(old.copy(stage = PaymentStage.ACCESS_DENIED, productType = "diamond"), f.store.records.single())
        assertNull(engine.state.value.record)
        engine.buy("coins", "main")
        assertEquals(listOf("order-1"), f.api.initialized)
        assertEquals(2, f.store.records.size)
        engine = f.engine(); engine.restore(); engine.buy("coins", "main")
        assertEquals(1, f.orders)
        assertEquals(PaymentStage.ACCESS_DENIED, f.store.records.first { it.key == old.key }.stage)
    }
    @Test fun `恢复不激活初始化失败旧单但保留已拿到渠道的订单`() = runBlocking {
        val f = Fixture(); f.login()
        val base = PaymentRecord("auth", f.sessions.current!!.userId, "coins", "main", orderId = "auth-order",
            stage = PaymentStage.INITIALIZING, error = "payment_auth_failed")
        val channel = base.copy(key = "channel", orderId = "channel-order", error = "payment_channel_unavailable")
        val initialized = base.copy(key = "initialized", orderId = "initialized-order", error = "payment_order_forbidden",
            initialized = InitializedPayment("initialized-order", "official", "google_play", "sdk", PaymentSdkParams("sku")))
        f.store.records = listOf(base, channel, initialized)
        val engine = f.engine(); engine.restore()
        assertEquals(listOf(PaymentStage.INITIALIZING, PaymentStage.INITIALIZING, PaymentStage.INITIALIZING), f.store.records.map { it.stage })
        assertEquals(0, f.orders)
        assertTrue(f.api.initialized.isEmpty())
        assertEquals("initialized", engine.state.value.record?.key)
    }
    @Test fun `渠道不可用提示具体原因且下次购买复用原单`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(503, "PAYMENT_CHANNEL_UNAVAILABLE")
        engine.buy("coins", "main")
        assertEquals("payment_channel_unavailable", engine.state.value.record?.error)
        assertFalse(engine.state.value.checkoutVisible)
        f.api.initializeFailure = null
        engine.buy("coins", "main")
        assertEquals(1, f.orders)
        assertEquals(listOf("order-1", "order-1"), f.api.initialized)
        assertTrue(engine.state.value.checkoutVisible)
        assertNull(engine.state.value.record?.error)
    }
    @Test fun `渠道不可用即使有Google SKU也不能合成官方兜底`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(503, "PAYMENT_CHANNEL_UNAVAILABLE")

        engine.buy(
            "coins",
            "main",
            CoinProduct("coins", "diamond", "Coins", 1.99, googleProductId = "play.coins"),
        )

        val record = engine.state.value.record!!
        assertEquals(1, f.orders)
        assertEquals(PaymentStage.INITIALIZING, record.stage)
        assertNull(record.initialized)
        assertEquals("payment_channel_unavailable", record.error)
        assertEquals("order-1", record.orderId)
    }
    @Test fun `建单响应失败无订单号时下一次仍恢复原商品和请求键`() = runBlocking {
        val f=Fixture(); f.login(); f.createFailure=true; val engine=f.engine()
        engine.buy("coins","main")
        assertEquals(1,f.orders); assertEquals(PaymentStage.UNCERTAIN,engine.state.value.record?.stage)
        assertNull(engine.state.value.record?.orderId)

        f.createFailure=false
        engine.buy("other-coins","main")

        assertEquals(1,f.orders)
        assertEquals("coins", engine.state.value.record?.productId)
        assertEquals("order-1", engine.state.value.record?.orderId)
        assertEquals(1, f.requestKeys.distinct().size)
    }
    @Test fun `建单响应失败无订单号重启后保留原请求`() = runBlocking {
        val f=Fixture(); f.login(); f.createFailure=true; var engine=f.engine()
        engine.buy("coins","main")

        engine = f.engine()
        engine.restore()

        assertEquals(f.requestKeys.single(), engine.state.value.record?.key)
        assertTrue(engine.state.value.record!!.unresolved)
    }
    @Test fun `已有订单终态失败后重启不恢复且下次按新商品新建单`() = runBlocking {
        val f=Fixture(); f.login()
        f.store.records = listOf(
            PaymentRecord("failed", f.sessions.current!!.userId, "coins", "main", orderId = "order-old", stage = PaymentStage.FAILED, error = "payment_failed"),
        )

        var engine = f.engine()
        engine.restore()
        assertNull(engine.state.value.record)

        engine.buy("other-coins", "main")

        assertEquals(1, f.orders)
        assertEquals("other-coins", engine.state.value.record?.productId)
        assertEquals("order-1", engine.state.value.record?.orderId)
    }
    @Test fun `支付鉴权失败提示独立错误且重启后复用订单`() = runBlocking {
        val f = Fixture(); f.login(); var engine = f.engine()
        f.api.initializeFailure = PaymentFailure.Http(401, "invalid authorization token")
        engine.buy("coins", "main")
        assertEquals("payment_auth_failed", engine.state.value.record?.error)
        assertFalse(engine.state.value.checkoutVisible)
        assertNotNull(f.sessions.current)
        engine = f.engine(); engine.restore()
        assertEquals("order-1", engine.state.value.record?.orderId)
        f.api.initializeFailure = null
        engine.buy("coins", "main")
        assertEquals(1, f.orders)
        assertEquals(listOf("order-1", "order-1"), f.api.initialized)
        assertNull(engine.state.value.record?.error)
        assertTrue(engine.state.value.checkoutVisible)
    }
    @Test fun `官方指令仅领取一次返回服务端SKU且恢复不自动再次付款`() = runBlocking {
        val f=Fixture(); f.login(); f.api.official=true; val engine=f.engine(); engine.buy("coins","main")
        val key=engine.state.value.record!!.key
        val claimed = engine.claimOfficial(key)
        assertEquals("server-sku", claimed?.initialized?.sdkParams?.productId)
        assertEquals("account-hash", claimed?.obfuscatedAccountId)
        assertEquals("profile-hash", claimed?.obfuscatedProfileId)
        assertNull(engine.claimOfficial(key)); engine.officialResult(key,true)
        assertEquals(PaymentStage.CLOSED,engine.state.value.record?.stage)
        engine.buy("coins","main")
        val nextKey = engine.state.value.record!!.key
        assertEquals(key, nextKey)
        assertNotNull(engine.claimOfficial(nextKey))
        assertEquals(1,f.orders)
    }
    @Test fun `官方购买回调后由服务端状态推进到发币成功`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        assertNotNull(engine.claimOfficial(key))
        engine.officialResult(key, cancelledOrUnavailable = false, consumed = false)
        engine.officialQuote(key, 4.99, "USD")
        f.api.status = "paid"; f.api.fulfillment = "pending"

        engine.poll(key)
        assertEquals(PaymentStage.AWAITING_FULFILLMENT, engine.state.value.record?.stage)

        f.api.fulfillment = "fulfilled"
        engine.poll(key)
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
        val purchase = f.tracker.events.single { it.name == "coin_pay_result" && it.values["pay_result"] == "success" }
        assertEquals(4.99, purchase.values["price"])
        assertEquals("main", purchase.values["source"])
        assertEquals(4.99, purchase.values["price"])
    }
    @Test fun `待发币不是成功关闭与轮询并发只认一次成功`() = runBlocking {
        val f=Fixture(); f.login(); val engine=f.engine(); engine.buy("coins","generation")
        val key=engine.state.value.record!!.key; engine.opened(key)
        f.api.status="paid"; engine.poll(key)
        assertEquals(PaymentStage.AWAITING_FULFILLMENT,engine.state.value.record?.stage)
        f.api.fulfillment="fulfilled"
        coroutineScope { launch { engine.poll(key) }; launch { engine.close(key) } }
        assertEquals(PaymentStage.SUCCESS,engine.state.value.record?.stage)
        assertEquals(1,f.events.count { it.startsWith("paid_") })
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
        engine.shown(key); val shown=engine.state.value.record?.successShownAt
        f.now+=1000; engine.shown(key); assertEquals(shown,engine.state.value.record?.successShownAt)
    }
    @Test fun `延迟确认旧成功不能清除已开始的新支付`() = runBlocking {
        val f = Fixture(); f.login(); val engine = f.engine()
        engine.buy("first", "main")
        val firstKey = engine.state.value.record!!.key
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.recharge("order-1")
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)

        f.api.status = "pending"; f.api.fulfillment = "pending"
        engine.buy("second", "main")
        val secondKey = engine.state.value.record!!.key
        assertNotEquals(firstKey, secondKey)

        engine.acknowledge(firstKey)

        assertEquals(secondKey, engine.state.value.record?.key)
        assertEquals(PaymentStage.CHECKOUT, engine.state.value.record?.stage)
    }
    @Test fun `关闭后重启仅保留旧单对账且新金额独立建单`() = runBlocking {
        val f = Fixture(); f.login(); var engine = f.engine(); engine.buy("coins", "main")
        val old = engine.state.value.record!!; engine.opened(old.key)
        f.api.queryFailure = true; engine.close(old.key)
        assertEquals(PaymentStage.CLOSED, engine.state.value.record?.stage)
        engine = f.engine(); engine.restore()
        assertNull(engine.state.value.record)
        assertTrue(f.store.records.single().selectionReleased)
        assertEquals(old.orderId, f.store.records.single().orderId)
        f.api.queryFailure = false
        engine.buy("other-coins", "main")
        val current = engine.state.value.record!!
        assertEquals(2, f.orders)
        assertEquals("other-coins", current.productId)
        assertNotEquals(old.key, current.key)
        assertNotEquals(old.orderId, current.orderId)
        f.api.status = "paid"; f.api.fulfillment = "fulfilled"
        engine.recharge(old.orderId); engine.recharge(old.orderId)
        assertEquals(current.key, engine.state.value.record!!.key)
        assertEquals(PaymentStage.SUCCESS, f.store.records.single { it.key == old.key }.stage)
        assertEquals(1, f.tracker.events.count { it.name == "coin_pay_result" && it.values["pay_result"] == "success" })
    }

    @Test fun `其他账号不能查询或确认旧订单`() = runBlocking {
        val f=Fixture();f.login();val engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
        f.login("other");engine.restore();engine.poll(key);engine.acknowledge(key)
        assertNull(engine.state.value.record);assertFalse(f.store.records.single().successAcknowledged)
    }
    @Test fun `无法关联的通知只查三方且不能跳过发币条件`() = runBlocking {
        val f=Fixture();f.login();val engine=f.engine();engine.buy("coins","main")
        assertTrue(engine.recharge(null));assertNotEquals(PaymentStage.SUCCESS,engine.state.value.record?.stage)
        f.api.status="paid";f.api.fulfillment="fulfilled";assertTrue(engine.recharge("order-1"))
        assertEquals(PaymentStage.SUCCESS,engine.state.value.record?.stage)
    }
    @Test fun `官方充值通知仍需查单确认服务端已发币`() = runBlocking {
        val f = Fixture(); f.login(); f.api.official = true
        val engine = f.engine(); engine.buy("coins", "main")
        val key = engine.state.value.record!!.key
        assertNotNull(engine.claimOfficial(key))
        engine.officialResult(key, cancelledOrUnavailable = false, consumed = false)
        f.api.status = "paid"; f.api.fulfillment = "pending"

        assertTrue(engine.recharge("order-1"))
        assertEquals(PaymentStage.AWAITING_FULFILLMENT, engine.state.value.record?.stage)

        f.api.fulfillment = "fulfilled"
        assertTrue(engine.recharge("order-1"))
        assertEquals(PaymentStage.SUCCESS, engine.state.value.record?.stage)
    }
    @Test fun `失败终态允许明确新购而本地时钟回拨不会延长窗口`() = runBlocking {
        val f=Fixture();f.login();val engine=f.engine();engine.buy("coins","main");val key=engine.state.value.record!!.key
        engine.opened(key);f.now--;engine.poll(key);assertEquals(PaymentStage.TIMED_OUT,engine.state.value.record?.stage)
        f.api.status="failed";engine.poll(key);engine.buy("coins","main");assertEquals(2,f.orders)
    }
    @Test fun `未决订单完成前不能创建另一商品订单`() = runBlocking {
        val f=Fixture(); f.login(); val engine=f.engine()
        engine.buy("first","generation");val first=engine.state.value.record!!
        engine.buy("second","main")
        assertEquals(first.key, engine.state.value.record?.key)
        assertEquals(1, f.orders)
        f.api.status="paid";f.api.fulfillment="fulfilled";engine.recharge(first.orderId)
        assertEquals(PaymentStage.SUCCESS,f.store.records.first { it.key==first.key }.stage)
        engine.buy("second", "main")
        assertEquals(2, f.orders)
        assertEquals("second", engine.state.value.record?.productId)
    }
    @Test fun `关闭后前台单次核对不会重新开始轮询窗口`() = runBlocking {
        val f=Fixture(); f.login();val engine=f.engine();engine.buy("coins","main")
        val key=engine.state.value.record!!.key;engine.opened(key);engine.close(key);engine.poll(key)
        assertEquals(PaymentStage.CLOSED,engine.state.value.record?.stage);assertFalse(engine.state.value.checkoutVisible)
        engine.retry(key);assertEquals(PaymentStage.CHECKOUT,engine.state.value.record?.stage);assertTrue(engine.state.value.checkoutVisible)
    }
    @Test fun `保存失败禁止调用业务建单或初始化`() = runBlocking {
        val f=Fixture(); f.login()
        val broken=object:PaymentStorage {
            override suspend fun read()=emptyList<PaymentRecord>()
            override suspend fun write(records:List<PaymentRecord>){throw java.io.IOException()}
        }
        val engine=PaymentEngine(broken,f.api,PaymentOrderFactory { _,_,_ -> f.orders++; PaymentBusinessOrder("order") },f.sessions,
            PaymentEventSink { _,_,_,_,_ -> },PaymentClock { f.now },f.config)
        engine.buy("coins","main");assertTrue(engine.state.value.storageFailed);assertEquals(0,f.orders);assertTrue(f.api.initialized.isEmpty())
    }

    @Test fun `重启前尚未拉起的官方订单需用户再次点击而消费完成允许下一次购买`() = runBlocking {
        val f=Fixture();f.login();f.api.official=true;var engine=f.engine();engine.buy("coins","main")
        val key=engine.state.value.record!!.key;engine=f.engine();engine.restore();assertNull(engine.claimOfficial(key))
        engine.buy("coins","main")
        val nextKey = engine.state.value.record!!.key
        assertEquals(key, nextKey)
        assertNotNull(engine.claimOfficial(nextKey));engine.officialResult(nextKey,false,true)
        assertEquals(PaymentStage.OFFICIAL_CONSUMED,engine.state.value.record?.stage)
        assertFalse(engine.state.value.record!!.successAcknowledged)
        engine.buy("coins","main");assertEquals(2,f.orders)
    }

    @Test fun `backend failure carries safe reason for official and third party without inventing unknown states`() = runBlocking {
        for (official in listOf(true,false)) {
            for(reason in listOf("card_declined",null,"raw bearer secret")) {
                val f=Fixture();f.login();f.api.official=official
                val engine=f.engine();engine.buy("coins","profile_coin")
                val key=engine.state.value.record!!.key
                if(official)assertNotNull(engine.claimOfficial(key))
                f.api.status="failed";f.api.failureReason=reason;engine.poll(key)
                val event=f.tracker.events.single {it.name=="coin_pay_result" && it.values["pay_result"]=="fail"}
                assertEquals(if(reason=="card_declined")"card_declined" else "payment_failed",event.values["error_code"])
                assertEquals(if(reason=="card_declined")"Card was declined" else "Payment could not be completed",event.values["error_msg"])
                assertEquals(f.sessions.current!!.userId,event.user)
                assertEquals(engine.state.value.record!!.orderId,event.values["pay_id"])
                assertFalse(event.values.values.contains("raw bearer secret"))
                engine.poll(key)
                assertEquals(1,f.tracker.events.count {it.name=="coin_pay_result" && it.values["pay_result"]=="fail"})
            }
        }
    }
    @Test fun `new order freshness proof is local stable on replay and rejects historical records`() = runBlocking {
        val f=Fixture();f.login();val engine=f.engine();val before=System.nanoTime();engine.buy("coins","profile_coin")
        val original=f.store.records.single();assertTrue(PaymentProcessEvidence.fresh(original,before))
        assertFalse(PaymentProcessEvidence.fresh(original,System.nanoTime()))
        assertFalse(PaymentProcessEvidence.fresh(original.copy(creationProcessId="previous-process"),before))
        assertFalse(PaymentProcessEvidence.fresh(original.copy(recoveryRequired=true),before))
        assertFalse(PaymentProcessEvidence.fresh(original.copy(creationProcessId=null,creationNanos=null),before))
        engine.buy("coins","profile_coin");assertEquals(original.creationNanos,f.store.records.single().creationNanos)
    }
    @Test fun `business source freezes on original order across current page retry and restart`() = runBlocking {
        val f=Fixture();f.login();var engine=f.engine()
        engine.buy("coins","generation",businessSource="video")
        val original=f.store.records.single();assertEquals("video",original.businessSource)
        engine.buy("coins","profile_coin",businessSource="mine")
        assertEquals(original.key,f.store.records.single().key);assertEquals("video",f.store.records.single().businessSource)
        engine=f.engine();engine.restore();f.api.status="paid";f.api.fulfillment="fulfilled";engine.poll(original.key)
        val detail=f.tracker.events.single{it.name=="coin_pay_result" && it.values["pay_result"]=="success"}
        assertEquals("restored",detail.values["source"]);assertEquals("video",detail.values["business_source"])
        val totals=yumo.achat.core.analytics.projectSpreadsheetEvents(detail.name,detail.values)
        assertTrue(totals.all{it.parameters["source"]=="video"})
        engine.poll(original.key)
        assertEquals(1,f.tracker.events.count{it.name=="coin_pay_result" && it.values["pay_result"]=="success"})
    }
}
