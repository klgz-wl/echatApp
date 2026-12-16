package yumo.achat.core.backend

import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import yumo.achat.core.network.ServiceFailure

data class AuthSession(
    val userId: String,
    val token: String,
    val refreshToken: String,
    val sessionId: String,
    val isAnonymous: Boolean,
    val epoch: String = java.util.UUID.randomUUID().toString(),
    /** True only when this authentication created the identity; absent on older servers. */
    val isNewUser: Boolean? = null,
)

data class UserProfile(
    val id: String,
    val username: String?,
    val nickname: String?,
    val name: String?,
    val avatarUrl: String?,
    val largeAvatarUrl: String?,
    val isNew: Boolean?,
) {
    val displayName: String
        get() = nickname?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: username?.takeIf { it.isNotBlank() }
            ?: "Quiet wanderer"
}

data class UploadedFile(
    val id: String,
    val fileUrl: String,
    val storagePath: String,
    val mimeType: String,
)

data class UserCurrency(
    val userId: String,
    val diamondBalance: Int,
    val diamondEarned: Int,
    val diamondSpent: Int,
)

data class WalletTransactionEvidence(
    val transactions: List<WalletTransaction>,
    val complete: Boolean,
    val ownerUserId: String,
    val ownerEpoch: String,
)

data class WalletTransactionPage(val transactions: List<WalletTransaction>, val valid: Boolean)

data class WalletTransaction(
    val id: String,
    val type: String,
    val amount: Int,
    val description: String?,
    val category: String?,
    val createdAt: String,
    val balanceAfter: Int?,
    val relatedId: String?,
    val relatedType: String?,
    val hasAmount: Boolean = true,
    val balanceBefore: Int? = null,
    val subCategory: String? = null,
    val userId: String? = null,
    val appId: String? = null,
)

data class StorePaymentProvider(
    val priority: Int,
    val code: String,
    val name: String,
    val supportedPlatforms: List<String>,
)

data class StoreProduct(
    val id: String,
    val name: String,
    val description: String,
    val type: String,
    val value: Int,
    val bonusValue: Int,
    val firstBuyBonusValue: Int,
    val currency: String,
    val originalPrice: BigDecimal?,
    val price: BigDecimal,
    val firstBuyPrice: BigDecimal?,
    val discountRate: BigDecimal,
    val firstBuyDiscount: BigDecimal,
    val icon: String,
    val isFirstBuyPromotion: Boolean,
    val isPromotion: Boolean,
    val isSubscription: Boolean,
    val promotionType: String,
    val sortOrder: Int,
    val tags: String,
    val thirdPartyProductId: String,
    val googleProductId: String,
    val vipLevel: Int,
) {
    val officialProductId: String
        get() = googleProductId.ifBlank { thirdPartyProductId }.ifBlank { id }
}

data class StoreUserInfo(
    val currentDiamond: Int,
    val hasMadeFirstPurchase: Boolean,
    val isVip: Boolean,
)

data class StoreCatalog(
    val products: List<StoreProduct>,
    val paymentProviders: List<StorePaymentProvider>,
    val userInfo: StoreUserInfo?,
)

data class StoreOrder(
    val id: String,
    val number: String,
    val productId: String,
    val productName: String,
    val amount: BigDecimal,
    val currency: String,
    val status: String,
    val createdAt: String,
    val paymentUrl: String,
    val obfuscatedAccountId: String,
    val obfuscatedProfileId: String,
)

data class PaymentInitialization(
    val orderId: String,
    val channelType: String,
    val channelCode: String,
    val openMode: String,
    val paymentUrl: String,
    val expiresAt: String?,
    val queryIntervalSeconds: Int,
    val maxQuerySeconds: Int,
    val sdkProductId: String,
)

data class PreparedStorePayment(
    val order: StoreOrder,
    val initialization: PaymentInitialization,
)

data class ThirdPartyPaymentStatus(
    val channelCode: String,
    val status: String,
    val openMode: String,
    val expiresAt: String?,
)

data class PaymentOrderStatus(
    val orderId: String,
    val status: String,
    val paymentMethod: String,
    val fulfillmentStatus: String,
    val paidAt: String?,
    val verifiedAt: String?,
    val fulfilledAt: String?,
    val thirdPartyPayment: ThirdPartyPaymentStatus?,
)

data class VipInfo(val isVip: Boolean)

data class VisualTemplate(
    val id: String,
    val categoryId: String?,
    val categoryName: String?,
    val name: String,
    val fileUrl: String,
    val previewUrl: String = "",
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationSeconds: Int,
    val hotScore: Int,
    val fastPrice: Int?,
    val qualityPrice: Int?,
    val vip: Boolean = false,
) {
    val displayPrice: Int?
        get() = fastPrice ?: qualityPrice
}

data class VisualCategory(
    val id: String,
    val name: String,
    val sortOrder: Int,
)

typealias PagedResult<T> = yumo.achat.core.visual.VisualPage<T>
val <T> PagedResult<T>.hasMore: Boolean get() = page.toLong() * pageSize < total

data class TemplateLoadResult(
    val templates: List<VisualTemplate>,
    val errorMessage: String?,
    val page: Int = 1,
    val pageSize: Int = templates.size.coerceAtLeast(1),
    val total: Long = templates.size.toLong(),
    val sessionUnavailable: Boolean = false,
)

internal suspend inline fun loadTemplateResult(
    fallbackMessage: String,
    crossinline load: suspend () -> PagedResult<VisualTemplate>,
): TemplateLoadResult = try {
    load().let { page ->
        TemplateLoadResult(
            templates = page.items,
            errorMessage = null,
            page = page.page,
            pageSize = page.pageSize,
            total = page.total,
        )
    }
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    TemplateLoadResult(
        templates = emptyList(),
        errorMessage = error.message?.takeIf { it.isNotBlank() } ?: fallbackMessage,
        sessionUnavailable = error is SignedOutException || error is ServiceFailure.SignedOut || error is ServiceFailure.Superseded,
    )
}

data class VisualResource(
    val id: String,
    val taskId: String?,
    val resourceType: String,
    val modality: String,
    val templateId: String? = null,
    val templateName: String? = null,
    val url: String,
    val thumbnailUrl: String?,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val durationSeconds: Int,
    val createdAt: String? = null,
    val expiresAt: String? = null,
)

data class VisualGenerationTask(
    val taskId: String,
    val status: String,
    val modality: String,
    val quality: String,
    val templateId: String,
    val diamondCost: Int,
    val estimatedPollIntervalSeconds: Int?,
    val refunded: Boolean,
    val errorMessage: String?,
    val resource: VisualResource?,
    val debitSnapshot: yumo.achat.core.wallet.WalletDebitSnapshot? = null,
    /** Original charged_amount for calculation only; never the task quote. */
    val confirmedChargedAmount: Long? = debitSnapshot?.chargedAmount,
)

data class AchatHomeData(
    val session: AuthSession,
    val profile: UserProfile?,
    val currency: UserCurrency?,
    val videoTemplates: List<VisualTemplate>,
    val imageTemplates: List<VisualTemplate>,
    val videoTemplateErrorMessage: String?,
    val imageTemplateErrorMessage: String?,
    val videoTemplatePage: Int = 1,
    val videoTemplatesHasMore: Boolean = false,
    val imageTemplatePage: Int = 1,
    val imageTemplatesHasMore: Boolean = false,
    val videoTemplateSessionUnavailable: Boolean = false,
    val imageTemplateSessionUnavailable: Boolean = false,
)
