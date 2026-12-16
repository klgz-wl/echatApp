package yumo.achat.core.backend

import java.math.BigDecimal
import org.json.JSONObject

object AchatBackendParsers {
    fun parseRefreshedAccessToken(json: String): String {
        val data = authDataObject(json)
        return data.optNullableString("token") ?: error("Missing refreshed access token")
    }

    fun parseStoreOrder(json: String): StoreOrder {
        val data = dataObject(json)
        return StoreOrder(
            id = data.getString("order_id"),
            number = data.optNullableString("order_number") ?: "",
            productId = data.getString("product_id"),
            productName = data.optNullableString("product_name") ?: "",
            amount = data.requiredBigDecimal("amount"),
            currency = data.optNullableString("currency") ?: "",
            status = data.optNullableString("status") ?: "",
            createdAt = data.optNullableString("created_at") ?: "",
            paymentUrl = data.optNullableString("payment_url") ?: "",
            obfuscatedAccountId = data.optNullableString("obfuscated_account_id") ?: "",
            obfuscatedProfileId = data.optNullableString("obfuscated_profile_id") ?: "",
        )
    }

    fun parsePaymentInitialization(json: String): PaymentInitialization {
        val data = dataObject(json)
        return PaymentInitialization(
            orderId = data.getString("order_id"),
            channelType = data.optNullableString("channel_type") ?: "",
            channelCode = data.optNullableString("channel_code") ?: "",
            openMode = data.optNullableString("open_mode") ?: "",
            paymentUrl = data.optNullableString("payment_url") ?: "",
            expiresAt = data.optNullableString("expires_at"),
            queryIntervalSeconds = data.optInt("query_interval_seconds", 0),
            maxQuerySeconds = data.optInt("max_query_seconds", 0),
            sdkProductId = data.optJSONObject("sdk_params")?.optNullableString("product_id") ?: "",
        )
    }

    fun parsePaymentOrderStatus(json: String): PaymentOrderStatus {
        val data = dataObject(json)
        return PaymentOrderStatus(
            orderId = data.getString("order_id"),
            status = data.optNullableString("status") ?: "",
            paymentMethod = data.optNullableString("payment_method") ?: "",
            fulfillmentStatus = data.optNullableString("fulfillment_status") ?: "",
            paidAt = data.optNullableString("paid_at"),
            verifiedAt = data.optNullableString("verified_at"),
            fulfilledAt = data.optNullableString("fulfilled_at"),
            thirdPartyPayment = data.optJSONObject("third_party_payment")?.let { payment ->
                ThirdPartyPaymentStatus(
                    channelCode = payment.optNullableString("channel_code") ?: "",
                    status = payment.optNullableString("status") ?: "",
                    openMode = payment.optNullableString("open_mode") ?: "",
                    expiresAt = payment.optNullableString("expires_at"),
                )
            },
        )
    }

    fun parseStoreCatalog(json: String): StoreCatalog {
        val data = dataObject(json)
        val productsJson = data.optJSONArray("products")
        val providersJson = data.optJSONArray("payment_providers")
        val products = buildList {
            if (productsJson != null) {
                for (index in 0 until productsJson.length()) {
                    val item = productsJson.getJSONObject(index)
                    add(
                        StoreProduct(
                            id = item.getString("id"),
                            name = item.optNullableString("name") ?: "Diamond pack",
                            description = item.optNullableString("description") ?: "",
                            type = item.optNullableString("type") ?: "",
                            value = item.optInt("value", 0),
                            bonusValue = item.optInt("bonus_value", 0),
                            firstBuyBonusValue = item.optInt("first_buy_bonus_value", 0),
                            currency = item.optNullableString("currency") ?: "",
                            originalPrice = item.optNullableBigDecimal("original_price"),
                            price = item.requiredBigDecimal("price"),
                            firstBuyPrice = item.optNullableBigDecimal("first_buy_price"),
                            discountRate = item.optBigDecimal("discount_rate"),
                            firstBuyDiscount = item.optBigDecimal("first_buy_discount"),
                            icon = item.optNullableString("icon") ?: "",
                            isFirstBuyPromotion = item.optBoolean("is_first_buy_promotion", false),
                            isPromotion = item.optBoolean("is_promotion", false),
                            isSubscription = item.optBoolean("is_subscription", false),
                            promotionType = item.optNullableString("promotion_type") ?: "",
                            sortOrder = item.optInt("sort_order", 0),
                            tags = item.optNullableString("tags") ?: "",
                            thirdPartyProductId = item.optNullableString("third_party_product_id") ?: "",
                            googleProductId = item.optNullableString("google_product_id") ?: "",
                            vipLevel = item.optInt("vip_level", 0),
                        ),
                    )
                }
            }
        }.sortedWith(compareBy<StoreProduct> { it.sortOrder }.thenBy { it.id })
        val providers = buildList {
            if (providersJson != null) {
                for (index in 0 until providersJson.length()) {
                    val item = providersJson.getJSONObject(index)
                    val platforms = item.optJSONArray("supported_platforms")
                    add(
                        StorePaymentProvider(
                            priority = item.optInt("priority", 0),
                            code = item.optNullableString("provider_code") ?: "",
                            name = item.optNullableString("provider_name") ?: "",
                            supportedPlatforms = buildList {
                                if (platforms != null) {
                                    for (platformIndex in 0 until platforms.length()) {
                                        add(platforms.optString(platformIndex))
                                    }
                                }
                            }.filter { it.isNotBlank() },
                        ),
                    )
                }
            }
        }.sortedWith(compareByDescending<StorePaymentProvider> { it.priority }.thenBy { it.code })
        val userInfo = data.optJSONObject("user_info")?.let { item ->
            StoreUserInfo(
                currentDiamond = item.optInt("current_diamond", 0),
                hasMadeFirstPurchase = item.optBoolean("has_made_first_purchase", false),
                isVip = item.optBoolean("is_vip", false),
            )
        }
        return StoreCatalog(
            products = products,
            paymentProviders = providers,
            userInfo = userInfo,
        )
    }

    fun parseAuthSession(json: String): AuthSession {
        val data = authDataObject(json)
        return AuthSession(
            userId = data.getString("user_id").takeIf(String::isNotBlank) ?: error("Missing user id"),
            token = data.getString("token").takeIf(String::isNotBlank) ?: error("Missing access token"),
            refreshToken = data.getString("refresh_token").takeIf(String::isNotBlank) ?: error("Missing refresh token"),
            sessionId = data.optNullableString("session_id") ?: "",
            isAnonymous = data.optBoolean("is_anonymous", true),
            isNewUser = if (!data.has("is_new_user") || data.isNull("is_new_user")) null
                else data.get("is_new_user").let { value ->
                    require(value is Boolean) { "Invalid is_new_user" }
                    value
                },
        )
    }

    fun parseUserProfile(json: String): UserProfile {
        val data = dataObject(json)
        return UserProfile(
            id = data.getString("id"),
            username = data.optNullableString("username"),
            nickname = data.optNullableString("nickname"),
            name = data.optNullableString("name"),
            avatarUrl = data.optNullableString("avatar"),
            largeAvatarUrl = data.optNullableString("avatar_large"),
            isNew = data.opt("is_new") as? Boolean,
        )
    }

    fun parseUploadedFile(json: String): UploadedFile {
        val data = dataObject(json)
        return UploadedFile(
            id = data.getString("id"),
            fileUrl = data.optNullableString("file_url") ?: error("Missing uploaded file URL"),
            storagePath = data.optNullableString("storage_path") ?: "",
            mimeType = data.optNullableString("mime_type") ?: "",
        )
    }

    fun parseUserCurrency(json: String): UserCurrency {
        val data = dataObject(json)
        return UserCurrency(
            userId = data.getString("user_id"),
            diamondBalance = data.optInt("diamond_balance", 0),
            diamondEarned = data.optInt("diamond_earned", 0),
            diamondSpent = data.optInt("diamond_spent", 0),
        )
    }

    fun parseVipInfo(json: String): VipInfo {
        val root = JSONObject(json)
        check(root.opt("code") == 0 && root.optString("type", "").isBlank()) { "Invalid VIP response" }
        val data = root.optJSONObject("data") ?: error("Missing VIP data")
        return VipInfo(data.opt("is_vip") as? Boolean ?: error("Missing or invalid VIP status"))
    }

    fun parseTemplatePage(json: String): PagedResult<VisualTemplate> {
        val data = dataObject(json)
        val items = data.opt("items") as? org.json.JSONArray ?: error("Missing or invalid template items")
        val templates = buildList {
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                val prices = item.optJSONObject("prices")
                add(
                    VisualTemplate(
                        id = item.getString("id"),
                        categoryId = item.optNullableString("category_id"),
                        categoryName = item.optNullableString("category_name"),
                        name = item.optNullableString("name") ?: "Visual Template",
                        fileUrl = item.optNullableString("file_url") ?: "",
                        previewUrl = item.optNullableString("preview_url") ?: "",
                        mimeType = item.optNullableString("mime_type") ?: "",
                        width = item.optInt("width", 0),
                        height = item.optInt("height", 0),
                        durationSeconds = item.optDouble("duration", 0.0).toInt(),
                        hotScore = item.optDouble("hot_score", 0.0).toInt(),
                        fastPrice = prices?.optNullableInt("fast"),
                        qualityPrice = prices?.optNullableInt("quality"),
                        vip = if (!item.has("vip")) false else item.opt("vip") as? Boolean ?: error("Invalid template VIP flag"),
                    ),
                )
            }
        }
        return PagedResult(
            items = templates,
            page = data.optInt("page", 1).coerceAtLeast(1),
            pageSize = data.optInt("page_size", templates.size.coerceAtLeast(1)).coerceAtLeast(1),
            total = data.optLong("total", templates.size.toLong()).coerceAtLeast(templates.size.toLong()),
        )
    }

    fun parseTemplates(json: String): List<VisualTemplate> = parseTemplatePage(json).items

    fun parseCategories(json: String): List<VisualCategory> {
        val data = dataArray(json)
        return buildList {
            for (index in 0 until data.length()) {
                val item = data.getJSONObject(index)
                add(
                    VisualCategory(
                        id = item.getString("id"),
                        name = item.optNullableString("name") ?: "Category",
                        sortOrder = item.optInt("sort_order", 0),
                    ),
                )
            }
        }.sortedBy { it.sortOrder }
    }

    fun parseVisualResource(json: String): VisualResource {
        val data = dataObject(json)
        return parseVisualResourceObject(data)
    }

    fun parseVisualResourcePage(json: String): PagedResult<VisualResource> {
        val data = dataObject(json)
        val items = data.optJSONArray("items") ?: org.json.JSONArray()
        val resources = buildList {
            for (index in 0 until items.length()) {
                add(parseVisualResourceObject(items.getJSONObject(index)))
            }
        }
        return PagedResult(
            items = resources,
            page = data.optInt("page", 1).coerceAtLeast(1),
            pageSize = data.optInt("page_size", resources.size.coerceAtLeast(1)).coerceAtLeast(1),
            total = data.optLong("total", resources.size.toLong()).coerceAtLeast(resources.size.toLong()),
        )
    }

    fun parseVisualResources(json: String): List<VisualResource> = parseVisualResourcePage(json).items

    fun parseWalletTransactionPage(json: String): WalletTransactionPage {
        val data = dataObject(json)
        val valid = data.optJSONArray("transactions") != null || data.optJSONArray("items") != null
        return WalletTransactionPage(if (valid) parseWalletTransactions(json) else emptyList(), valid)
    }

    fun parseWalletTransactions(json: String): List<WalletTransaction> {
        val data = dataObject(json)
        val items = data.optJSONArray("transactions") ?: data.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                add(
                    WalletTransaction(
                        id = item.getString("id"),
                        type = item.optNullableString("type") ?: "",
                        amount = item.walletExactInt("amount") ?: 0,
                        hasAmount = item.walletExactInt("amount") != null,
                        description = item.optNullableString("description"),
                        category = item.optNullableString("category"),
                        createdAt = item.optNullableString("created_at") ?: "",
                        balanceAfter = item.walletExactInt("balance_after"),
                        balanceBefore = item.walletExactInt("balance_before"),
                        subCategory = item.optNullableString("sub_category"),
                        userId = item.optNullableString("user_id"),
                        appId = item.optNullableString("app_id"),
                        relatedId = item.optNullableString("related_id"),
                        relatedType = item.optNullableString("related_type"),
                    ),
                )
            }
        }
    }

    internal fun generationCreationRejection(json: String): GenerationCreationRejectedException? {
        val root = try {
            JSONObject(json)
        } catch (_: org.json.JSONException) {
            return null
        }
        // Do not coerce missing, string, fractional or out-of-range codes into rejection evidence.
        val code = root.opt("code") as? Int ?: return null
        if (code == 0 || code == 200) return null
        return GenerationCreationRejectedException(code, root.optString("message", "Backend request failed"))
    }

    fun parseVisualGenerationCreation(json: String): VisualGenerationTask {
        generationCreationRejection(json)?.let { throw it }
        return parseVisualGenerationTask(json)
    }

    fun parseVisualGenerationTask(json: String): VisualGenerationTask {
        val data = dataObject(json)
        val debit = yumo.achat.core.wallet.WalletDebitSnapshot.fromJson(data)
        val chargeOnly = if(!data.has("balance_before") && !data.has("balance_after"))
            (data.opt("charged_amount") as? Number)?.toString()?.toLongOrNull()?.takeIf {it>=0} else null
        return VisualGenerationTask(
            taskId = data.getString("task_id"),
            status = data.optNullableString("status") ?: "",
            modality = data.optNullableString("modality") ?: "",
            quality = data.optNullableString("quality") ?: "",
            templateId = data.optNullableString("template_id") ?: "",
            diamondCost = data.get("diamond_cost").let { value ->
                require(value is Number && value.toDouble() == value.toInt().toDouble() && value.toInt() >= 0) { "Invalid diamond_cost" }
                value.toInt()
            },
            estimatedPollIntervalSeconds = data.optNullableInt("estimated_poll_interval_seconds"),
            refunded = data.optBoolean("refunded", false),
            errorMessage = data.optNullableString("error_message"),
            resource = data.optJSONObject("resource")?.let(::parseTaskResourceObject),
            debitSnapshot = debit,
            confirmedChargedAmount = debit?.chargedAmount ?: chargeOnly,
        )
    }

    private fun parseVisualResourceObject(data: JSONObject): VisualResource {
        return VisualResource(
            id = data.getString("id"),
            taskId = data.optNullableString("task_id"),
            resourceType = data.optNullableString("resource_type") ?: "",
            modality = data.optNullableString("modality") ?: "",
            templateId = data.optNullableString("template_id"),
            templateName = data.optNullableString("template_name"),
            url = data.optNullableString("url") ?: "",
            thumbnailUrl = data.optNullableString("thumbnail_url"),
            mimeType = data.optNullableString("mime_type") ?: "",
            width = data.optInt("width", 0),
            height = data.optInt("height", 0),
            durationSeconds = data.optDouble("duration", 0.0).toInt(),
            createdAt = data.optNullableString("created_at"),
            expiresAt = data.optNullableString("expires_at"),
        )
    }

    private fun parseTaskResourceObject(data: JSONObject): VisualResource =
        VisualResource(
            id = data.optNullableString("id") ?: "",
            taskId = null,
            resourceType = "generated",
            modality = "",
            url = data.optNullableString("url") ?: "",
            thumbnailUrl = null,
            mimeType = data.optNullableString("mime_type") ?: "",
            width = data.optInt("width", 0),
            height = data.optInt("height", 0),
            durationSeconds = data.optDouble("duration", 0.0).toInt(),
        )

    private fun authDataObject(json: String): JSONObject {
        val root = JSONObject(json)
        check(root.optInt("code", -1) == 0) {
            root.optString("message").takeIf(String::isNotBlank) ?: "Authentication rejected"
        }
        return root.optJSONObject("data") ?: error("Missing authentication response data")
    }

    private fun dataObject(json: String): JSONObject {
        val root = JSONObject(json)
        val code = root.optInt("code", 0)
        if (code != 0 && code != 200) {
            error(root.optString("message", "Backend request failed"))
        }
        return root.optJSONObject("data") ?: error(root.optString("message", "Missing response data"))
    }

    private fun dataArray(json: String): org.json.JSONArray {
        val root = JSONObject(json)
        val code = root.optInt("code", 0)
        if (code != 0 && code != 200) {
            error(root.optString("message", "Backend request failed"))
        }
        return root.optJSONArray("data") ?: error(root.optString("message", "Missing response data"))
    }
}

private fun JSONObject.optNullableBigDecimal(name: String): BigDecimal? {
    val value = opt(name)
    if (value == null || value == JSONObject.NULL) return null
    return value.toString().toBigDecimalOrNull()
}

private fun JSONObject.optBigDecimal(name: String): BigDecimal {
    val value = opt(name)
    if (value == null || value == JSONObject.NULL) return BigDecimal.ZERO
    return value.toString().toBigDecimalOrNull() ?: BigDecimal.ZERO
}

private fun JSONObject.requiredBigDecimal(name: String): BigDecimal {
    val value = opt(name)
    check(value != null && value != JSONObject.NULL) { "Missing $name" }
    return value.toString().toBigDecimalOrNull() ?: error("Invalid $name")
}

private fun JSONObject.optNullableString(name: String): String? =
    if (has(name) && !isNull(name)) optString(name).takeIf { it.isNotBlank() } else null

private fun JSONObject.optNullableInt(name: String): Int? =
    if (has(name) && !isNull(name)) optInt(name) else null

// Wallet facts must be integral JSON numbers within the model's actual range.
private fun JSONObject.walletExactInt(name: String): Int? {
    val raw = opt(name) as? Number ?: return null
    return try {
        raw.toString().toBigDecimal().intValueExact()
    } catch (_: ArithmeticException) {
        null
    } catch (_: NumberFormatException) {
        null
    }
}
