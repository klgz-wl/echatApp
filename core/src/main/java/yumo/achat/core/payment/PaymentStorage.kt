package yumo.achat.core.payment

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import javax.inject.Inject
import javax.inject.Singleton

@Serializable enum class PaymentStage { CREATING, INITIALIZING, OFFICIAL_READY, OFFICIAL_LAUNCHED, OFFICIAL_CONSUMED, CHECKOUT, VERIFYING, AWAITING_FULFILLMENT, UNCERTAIN, CLOSED, TIMED_OUT, FAILED, SUCCESS, ACCESS_DENIED }
@Serializable data class PaymentRecord(
    val key: String, val userId: String, val productId: String, val source: String,
    val orderId: String? = null, val initialized: InitializedPayment? = null,
    val stage: PaymentStage = PaymentStage.CREATING, val openedAt: Long? = null,
    val deadline: Long? = null, val successShownAt: Long? = null, val successAcknowledged: Boolean = false,
    val error: String? = null,
    val quotePrice: Double? = null, val quoteCurrency: String? = null,
    val quoteSource: String = "catalog_quote",
    val obfuscatedAccountId: String? = null,
    val obfuscatedProfileId: String? = null,
    val officialFallbackProductId: String? = null,
    val retryAction: String? = null,
    val recoveryRequired: Boolean = false,
    val recoveredPaymentMethod: String? = null,
    val recoveredTrigger: String? = null,
    val orderCreationSource: String? = null,
    val orderCreateStarted: Boolean = false,
    val orderCreationTrigger: String? = null,
    val officialCheckoutReleased: Boolean = false,
    val productType: String? = null,
    val officialResultUnconfirmed: Boolean = false,
    val officialPurchasePending: Boolean = false,
    val officialLaunchRequiresUserAction: Boolean = false,
    val officialPreparationStage:String? = null,
    val officialPreparationCode:Int? = null,
    val officialSdkLaunchAccepted:Boolean = false,
    val officialUserCancelled:Boolean = false,
    val selectionReleased:Boolean = false,
    val paymentPreference: String? = null,
    val quoteId: String? = null,
    val rewardQuote: PaymentRewardQuote? = null,
    val checkoutExitReason: String? = null,
    val fallbackRequestId: String? = null,
    val fallbackLaunchClaimed: Boolean = false,
    val fallbackFromOrderId: String? = null,
) {
    val thirdParty get() = initialized?.channelType == "third_party"
    val orderCreationUnknown get() = stage == PaymentStage.UNCERTAIN && orderId == null
    val initializationFailed get() = stage == PaymentStage.INITIALIZING && initialized == null && error != null
    // ACCESS_DENIED 只表示本客户端不得继续使用该订单，不代表服务器取消、退款或已完成。
    val locallyReleased get() = officialCheckoutReleased && initialized?.channelType == "official" && stage == PaymentStage.CLOSED
    val needsContinuationReconciliation get() = fallbackLaunchClaimed && paymentPreference == "third_party" &&
        stage !in setOf(PaymentStage.SUCCESS, PaymentStage.ACCESS_DENIED)
    val unresolved get() = productType != "membership" && !locallyReleased && stage !in setOf(
        PaymentStage.SUCCESS,
        PaymentStage.FAILED,
        PaymentStage.OFFICIAL_CONSUMED,
        PaymentStage.ACCESS_DENIED,
    )
    val checkoutDeadline get() = listOfNotNull(deadline, initialized?.expiresAt?.let(::paymentTime)).minOrNull()
    fun expired(now: Long) = checkoutDeadline?.let { now >= it || (openedAt != null && now < openedAt) } ?: false
    override fun toString() = "PaymentRecord(订单及支付链接已隐藏, stage=$stage)"
}
interface PaymentStorage {
    suspend fun read(): List<PaymentRecord>
    /** Same-app historical CLOSED evidence only; never an active-order migration. */
    suspend fun priorOfficialClosures(): List<PaymentRecord> = emptyList()
    suspend fun priorOfficialClosures(expectedUserId:String):List<PaymentRecord> = priorOfficialClosures().filter{it.userId==expectedUserId}
    suspend fun write(records: List<PaymentRecord>)
}
@Singleton
class PreferencePaymentStorage @Inject constructor(@ApplicationContext context: Context,
    config: PaymentConfiguration, private val json: Json) : PaymentStorage {
    private val preferences = context.getSharedPreferences(config.storageName, Context.MODE_PRIVATE)
    private val priorPreferences = if(config.storageName=="social03_payment_storage_name") null else context.getSharedPreferences("social03_payment_storage_name",Context.MODE_PRIVATE)
    override suspend fun read(): List<PaymentRecord> = withContext(Dispatchers.IO) {
        preferences.getString("orders", null)?.let { json.decodeFromString<List<PaymentRecord>>(it) } ?: emptyList()
    }
    override suspend fun priorOfficialClosures():List<PaymentRecord> = readPriorClosures(null)
    override suspend fun priorOfficialClosures(expectedUserId:String):List<PaymentRecord> = readPriorClosures(expectedUserId)
    private suspend fun readPriorClosures(expectedUserId:String?):List<PaymentRecord> = withContext(Dispatchers.IO) {
        val raw=priorPreferences?.getString("orders",null)?:return@withContext emptyList()
        val values=json.parseToJsonElement(raw) as? JsonArray ?: error("Invalid historical payment evidence")
        values.mapNotNull { value ->
            val record=value as? JsonObject ?: return@mapNotNull null
            fun text(objectValue:JsonObject,key:String)=(objectValue[key] as? JsonPrimitive)?.takeIf{it.isString}?.content
            // Never decode or migrate unrelated legacy success/active records.
            if(text(record,"stage")!="CLOSED")return@mapNotNull null
            val initialized=record["initialized"] as? JsonObject ?: return@mapNotNull null
            if(text(initialized,"channelType")!="official" && text(initialized,"channel_type")!="official")return@mapNotNull null
            val owner=text(record,"userId")?:error("Unknown historical payment owner")
            if(expectedUserId!=null&&owner!=expectedUserId)return@mapNotNull null
            json.decodeFromJsonElement<PaymentRecord>(record).takeIf{it.productType!="membership" && !it.orderId.isNullOrBlank()}
        }
    }
    override suspend fun write(records: List<PaymentRecord>) = withContext(Dispatchers.IO) {
        check(preferences.edit().putString("orders", json.encodeToString(records)).commit()) { "支付记录保存失败" }
    }
}
fun interface PaymentClock { fun now(): Long }

/** Release the checkout presentation without changing the original order's accounting state. */
fun PaymentRecord.canReleaseUnconfirmedSelection(checkoutVisible: Boolean = false): Boolean {
    if (productType != "diamond" || !unresolved || officialPurchasePending ||
        stage == PaymentStage.AWAITING_FULFILLMENT || recoveryRequired || checkoutVisible) return false
    return when (stage) {
        PaymentStage.OFFICIAL_READY -> initialized?.channelType == "official" &&
            officialLaunchRequiresUserAction &&
            !officialSdkLaunchAccepted && openedAt == null
        PaymentStage.UNCERTAIN -> officialResultUnconfirmed ||
            error in setOf("order_unknown", "verification_failed", "payment_unconfirmed")
        PaymentStage.INITIALIZING -> initialized == null && openedAt == null && !officialSdkLaunchAccepted &&
            error in setOf("initialize_failed", "network_error", "payment_channel_unavailable")
        PaymentStage.CHECKOUT -> thirdParty && openedAt != null
        PaymentStage.CLOSED, PaymentStage.TIMED_OUT -> thirdParty
        else -> false
    }
}

fun allowsUnconfirmedPaymentReplacement(state: PaymentViewState): Boolean =
    !state.busy && !state.storageFailed && state.record?.canReleaseUnconfirmedSelection(state.checkoutVisible) == true

/** Checkout termination is distinct from pending/status transport and lifecycle facts. */
fun PaymentRecord.canAutomaticallyContinue(reason: String): Boolean =
    paymentPreference == "third_party" && orderId != null &&
        checkoutExitReason !in setOf("user_cancel", "timeout") && !fallbackLaunchClaimed &&
        !selectionReleased && !officialPurchasePending && !officialSdkLaunchAccepted &&
        stage !in setOf(PaymentStage.AWAITING_FULFILLMENT, PaymentStage.SUCCESS, PaymentStage.ACCESS_DENIED) &&
        reason in setOf("checkout_failed", "page_error", "unknown_error")
